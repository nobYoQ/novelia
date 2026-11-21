package cc.novelia.app.data.backup

import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.data.model.ReferenceQuote
import cc.novelia.app.data.model.ReferenceRelation
import cc.novelia.app.data.model.hasReferenceHistory
import cc.novelia.app.data.model.updateReference
import cc.novelia.app.data.model.referenceDirectory
import cc.novelia.app.data.model.validateReferences
import cc.novelia.app.data.library.saveLocalGlossary
import cc.novelia.app.data.library.localGlossary
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.DownloadEntry
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.data.model.NoteSelection
import cc.novelia.app.data.model.PendingAction
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.ReaderCustomColors
import cc.novelia.app.data.model.ReaderNightPreset
import cc.novelia.app.data.model.ReaderBrightness
import cc.novelia.app.data.model.ReaderTypographyDp
import cc.novelia.app.data.model.withDpTypography
import cc.novelia.app.data.model.ReadingHistoryEntry
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.loadLibraryState
import cc.novelia.app.data.webdav.SyncReplica
import cc.novelia.app.data.webdav.WebDavProjection
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class LibraryBackupTest {
    @Test fun versionSevenPreservesChapterProfilesAndRebindsMergedRelationships() {
        val book = BookRef("syosetu", "story")
        val teacher = ReaderReference("t", "导师")
        val person = ReaderReference("p", "旅人", sinceChapter = "1",
            quotes = listOf(ReferenceQuote("1", "相遇", 2, "开始\n\n结束", endParagraph = 5)))
        val identity = person.copy(name = "露娜", relations = listOf(ReferenceRelation("t", "老师")))
        val row = person.copy(revisions = mapOf("2" to identity.profile()))
        val library = LibraryState(readerReferences = mapOf(book.key to listOf(teacher, row)))
        assertTrue(library.hasReferenceHistory())
        val root = temp()
        try {
            fun read(version: Int, source: LibraryState, dir: String): LibraryState {
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(source, version)).toByteArray()))
                return LibraryBackupArchive.extract(ByteArrayInputStream(bytes), File(root, dir).apply { mkdir() }).library
            }
            fails { read(6, library, "old") }
            fails { read(7, library.copy(readerReferences = mapOf(book.key to listOf(row))), "broken") }
            val restored = read(7, library, "valid")
            assertEquals(library, restored)
            val existing = LibraryState(readerReferences = mapOf(book.key to listOf(teacher.copy(id = "local"))))
            val merged = mergeLibraryBackup(existing, restored)
            merged.validateReferences()
            val link = merged.readerReferences.getValue(book.key).last().revisions.getValue("2").relations.single()
            assertEquals("local", link.targetId)
        } finally { root.deleteRecursively() }
    }

    @Test fun versionSixKeepsReferenceProfilesPrivateAndMergesByIdentity() {
        val book = BookRef("syosetu", "test")
        val glossary = mapOf("Luna" to cc.novelia.app.data.library.GlossaryDraft("露娜", false, null))
        val original = LibraryState().saveLocalGlossary(book, glossary)
        val projected = original.referenceDirectory(book).single()
        assertTrue(projected.matches("luna"))
        val excerpt = ReferenceQuote("intro", "序章", 1, "露娜是管理员")
        val entry = projected.copy(description = "管理员", aliases = listOf("小露"), quotes = listOf(excerpt))
        val incoming = original.updateReference(book, projected, entry)
        val root = temp()
        try {
            fun read(version: Int): LibraryState {
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(incoming, version)).toByteArray()))
                return LibraryBackupArchive.extract(ByteArrayInputStream(bytes), File(root, "v$version").apply { mkdir() }).library
            }
            fails { read(5) }
            val restored = read(6)
            assertEquals(incoming, restored)
            val profile = restored.referenceDirectory(book).single()
            assertTrue(profile.matches("小露"))
            assertEquals(listOf(excerpt), profile.quotes)
            assertEquals(glossary, restored.localGlossary(book))
            val edited = restored.updateReference(book, profile, profile.copy(name = "月亮"))
            assertEquals("月亮", mergeLibraryBackup(edited, restored).referenceDirectory(book).single().name)
            assertEquals(original.readerReferences, restored.updateReference(book, profile, null).readerReferences)
            assertEquals(glossary, restored.updateReference(book, profile, null).localGlossary(book))
        } finally { root.deleteRecursively() }
    }

    @Test fun referencesRemapLocalDocumentsAndRejectInvalidOrStaleUpdates() {
        val ref = BookRef("local", "a")
        val state = LibraryState().updateReference(ref, null, ReaderReference(name = "露娜"))
        val item = state.readerReferences.getValue(ref.key).single()
        assertEquals(setOf("a"), localDocumentIds(state))
        val mapped = remapBackupLibrary(state, mapOf("a" to "b")) { null }
        assertEquals(listOf(item), mapped.readerReferences["local/b"])
        assertFalse(ref.key in mapped.readerReferences)
        assertThrows(IllegalArgumentException::class.java) { state.updateReference(ref, item.copy(name = "旧名称"), null) }
        assertThrows(IllegalArgumentException::class.java) { state.updateReference(ref, item, item.copy(aliases = listOf(""))) }
        assertThrows(IllegalArgumentException::class.java) {
            state.copy(readerReferences = mapOf(ref.key to listOf(item, item))).validateReferences()
        }
    }

    @Test fun versionFiveRoundTripsWholeTablesAndMergesLegacyPersonalEntries() {
        val ref = BookRef("local", "personal")
        val other = BookRef("wenku", "another")
        val term = cc.novelia.app.data.library.GlossaryDraft("备份译名", false, null)
        val incoming = LibraryState(localGlossaries = mapOf(
            ref.key to cc.novelia.app.data.library.LocalGlossary("个人术语表", mapOf("旧词" to term, "新词" to term)),
            other.key to cc.novelia.app.data.library.LocalGlossary("另一作品")))
        val root = temp()
        try {
            fun read(version: Int): LibraryState {
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(incoming, version)).toByteArray()))
                return LibraryBackupArchive.extract(ByteArrayInputStream(bytes), File(root, "v$version").apply { mkdir() }).library
            }
            fails { read(4) }
            val restored = read(5)
            assertEquals(incoming, restored)
            val previous = LibraryState(personalGlossaries = mapOf(ref.key to mapOf("旧词" to "本机译名")))
            val merged = mergeLibraryBackup(previous, restored)
            assertEquals("本机译名", merged.localGlossaries[ref.key]?.entries?.get("旧词")?.translation)
            assertEquals(term, merged.localGlossaries[ref.key]?.entries?.get("新词"))
            assertEquals("另一作品", merged.localGlossaries[other.key]?.title)
        } finally { root.deleteRecursively() }
    }

    @Test fun glossaryCandidatesRequireVersionFourAndMergeByBookAndOriginal() {
        val term = cc.novelia.app.data.library.GlossaryDraft("", false, null)
        val key = "wenku/example"
        val incoming = LibraryState(glossaryDrafts = mapOf(key to mapOf("新词" to term, "已有" to term)))
        val current = incoming.copy(glossaryDrafts = mapOf(key to mapOf("已有" to term.copy(translation = "本机译名"))))
        val root = Files.createTempDirectory("glossary-backup").toFile()
        try {
            fun read(version: Int): LibraryState {
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(incoming, version)).toByteArray()))
                return LibraryBackupArchive.extract(ByteArrayInputStream(bytes), File(root, "v$version").apply { mkdir() }).library
            }
            fails { read(3) }
            val merged = mergeLibraryBackup(current, read(4)).glossaryDrafts.getValue(key)
            assertEquals(term, merged["新词"])
            assertEquals("本机译名", merged["已有"]?.translation)
        } finally { root.deleteRecursively() }
    }
    @Test fun crossParagraphBackupRequiresVersionThreeAndValidSegments() {
        val segments = listOf(cc.novelia.app.data.model.NoteSegment(1, "gpt", 0, 3, 4, "甲"),
            cc.novelia.app.data.model.NoteSegment(2, "gpt", 0, 0, 1, "乙"))
        val note = Note("span", "web/test", "chap", 1, "甲\n\n乙", "", bookmarked = false, segments = segments)
        fun restore(candidate: Note, version: Int): Note {
            val root = temp()
            try {
                val value = manifest(LibraryState(notes = listOf(candidate))).copy(version = version)
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(value).toByteArray(Charsets.UTF_8)))
                return LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root).library.notes.single()
            } finally { root.deleteRecursively() }
        }
        assertEquals(note, restore(note, 3))
        fails { restore(note, 2) }
        fails { restore(note.copy(paragraph = 0), 3) }
    }

    @Test fun automaticReadingManagementBacksUpWithoutLosingManualProtectionOrDeviceSwitch() {
        val root = temp()
        try {
            val saved = SavedBook(BookCard(BookRef("syosetu", "status-backup"), "手动状态"), status = "想读",
                readingStatusControl = cc.novelia.app.data.model.ReadingStatusControl(false, "manual", setOf("automatic"), 10, 10))
            val state = LibraryState(books = listOf(saved), autoReadingStatus = false)
            val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray(Charsets.UTF_8)))
            val restored = LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root).library
            assertEquals(state, restored)
            assertFalse(mergeLibraryBackup(LibraryState(), restored).autoReadingStatus)
            assertEquals(saved, mergeLibraryBackup(LibraryState(), restored).books.single())
            val invalid = state.copy(books = listOf(saved.copy(readingStatusControl = saved.readingStatusControl!!.copy(revision = ""))))
            val invalidBytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(invalid)).toByteArray(Charsets.UTF_8)))
            fails { LibraryBackupArchive.extract(ByteArrayInputStream(invalidBytes), root) }
        } finally { root.deleteRecursively() }
    }
    @Test fun dpTypographyBacksUpBothProfilesAndRejectsInvalidDormantValues() {
        val reader = ReaderSettings().withDpTypography { it }.withEInkMode(true)
            .copy(typographyDp = ReaderTypographyDp(128f, 256f, 32f))
        val valid = LibraryState(reader = reader, bookSettings = mapOf("web/test" to reader))
        val invalid = valid.copy(reader = reader.copy(beforeEInk = reader.beforeEInk!!.copy(typographyDp = ReaderTypographyDp(lineSpacing = -1f))))
        listOf(valid, invalid).forEachIndexed { index, state ->
            val root = temp()
            try {
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray(Charsets.UTF_8)))
                if(index == 0) assertEquals(state, LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root).library)
                else fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root) }
            } finally { root.deleteRecursively() }
        }
    }

    @Test fun stickerPackRestoresIntoEmptyLibraryAndKeepsExistingLibraryPreference() {
        val root = temp()
        try {
            val incoming = LibraryState(stickerPackId = "incoming-pack")
            val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(incoming)).toByteArray(Charsets.UTF_8)))
            val restored = LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root).library
            assertEquals("incoming-pack", mergeLibraryBackup(LibraryState(), restored).stickerPackId)
            val current = LibraryState(stickerPackId = "local-pack",
                books = listOf(SavedBook(BookCard(BookRef("syosetu", "n1"), "已有书籍"))))
            assertEquals("local-pack", mergeLibraryBackup(current, restored).stickerPackId)
        } finally { root.deleteRecursively() }
    }

    @Test fun nightPresetAndBrightnessBackupRoundTripAndRejectInvalidInactivePresets() {
        val reader = ReaderSettings(theme = "paper", nightReading = true, fontSize = 64f, paragraphSpacing = 128f,
            nightPreset = ReaderNightPreset(fontSize = 64f, paragraphSpacing = 128f, lineHeight = 2.1f, letterSpacing = .06f),
            nightBrightness = ReaderBrightness.night().copy(adjustment = -.04f))
            .withEInkMode(true).copy(nightReading = false)
        val valid = LibraryState(reader = reader, bookSettings = mapOf("web/test" to reader))
        val invalid = valid.copy(reader = reader.copy(beforeEInk = reader.beforeEInk!!.copy(
            nightPreset = ReaderNightPreset(letterSpacing = 1f))))
        listOf(valid, invalid).forEachIndexed { index, state ->
            val root = temp()
            try {
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray(Charsets.UTF_8)))
                if(index == 0) assertEquals(state, LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root).library)
                else fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root) }
            } finally { root.deleteRecursively() }
        }
    }

    private fun temp() = Files.createTempDirectory("novelia-backup-test-").toFile()
    private fun archive(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip -> entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }.toByteArray()

    private fun manifest(state: LibraryState = LibraryState(), version: Int = 1, assets: Map<String, BackupAsset> = emptyMap(), documents: List<String> = emptyList()) =
        LibraryBackupManifest("novelia-library", version, 1, state, documents, assets = assets)

    private fun fails(block: () -> Unit) {
        try { block(); fail("expected backup validation failure") }
        catch (expected: IllegalArgumentException) { /* 拒绝恢复时不改动当前书库。 */ }
    }

    @Test fun cbzBackupCanRestoreWithOrWithoutTheOriginalArchive() {
        val root = temp()
        try {
            val image = File(root, "page").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val hash = LibraryBackupArchive.digest(image).sha256
            val doc = LocalDocument("comic", "漫画", "cbz",
                listOf(LocalChapter("0", "全册", listOf("novelia-image:$hash"))), coverImage = hash)
            val json = File(root, "document").apply { writeText(appJson.encodeToString(doc)) }
            val cbz = File(root, "source.cbz").apply { writeBytes(archive(mapOf("1.png" to image.readBytes()))) }
            for (original in listOf(false, true)) {
                val files = mutableMapOf("documents/comic.json" to json, "documents/comic-images/$hash" to image)
                if (original) files["documents/comic.cbz"] = cbz
                val metadata = manifest(documents = listOf("comic"), assets = files.mapValues { LibraryBackupArchive.digest(it.value) })
                    .copy(originalsIncluded = original)
                val output = ByteArrayOutputStream()
                LibraryBackupArchive.write(output, metadata, files)
                val directory = File(root, "restore-$original").apply { mkdirs() }
                assertEquals(metadata, LibraryBackupArchive.extract(output.toByteArray().inputStream(), directory))
                assertEquals(original, File(directory, "documents/comic.cbz").isFile)
                assertArrayEquals(image.readBytes(), File(directory, "documents/comic-images/$hash").readBytes())
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun modeSnapshotsRestoreAndRejectInvalidDormantPreferences() {
        val root = temp()
        try {
            val normal = ReaderSettings(fontSize = 22f, toolbarTransparency = .7f, speechRate = .25f)
            val ink = normal.withEInkMode(true).copy(fontSize = 28f, toolbarTransparency = 0f, speechRate = 4f)
            val valid = LibraryState(reader = ink, bookSettings = mapOf("syosetu/n1" to ink.withEInkMode(false)))
            val invalid = valid.copy(reader = ink.copy(beforeEInk = ink.beforeEInk?.copy(fontSize = 100f)))
            val tooSlow = valid.copy(reader = ink.copy(beforeEInk = ink.beforeEInk?.copy(speechRate = .24f)))
            val tooFast = valid.copy(reader = ink.copy(speechRate = 4.01f))
            listOf(valid, invalid, tooSlow, tooFast).forEachIndexed { index, state ->
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray(Charsets.UTF_8)))
                val stage = File(root, "modes-$index").apply { mkdirs() }
                if(index == 0) {
                    val restored = LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage).library
                    assertEquals(valid, restored)
                    assertEquals(22f, restored.reader.withEInkMode(false).fontSize, 0f)
                    assertEquals(28f, restored.bookSettings.getValue("syosetu/n1").withEInkMode(true).fontSize, 0f)
                } else fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage) }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun customPaletteRestoresForGlobalAndPerBookButOutOfRangeRgbIsRejected() {
        val root = temp()
        try {
            for(color in listOf(0L, 0xFFFFFFL, -1L, 0x1000000L)) for(perBook in listOf(false, true)) {
                val settings = ReaderSettings(theme = "custom", customColors = ReaderCustomColors(text = color))
                val state = if(perBook) LibraryState(bookSettings = mapOf("syosetu/n1" to settings)) else LibraryState(reader = settings)
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray(Charsets.UTF_8)))
                val stage = File(root, "color-$color-$perBook").apply { mkdirs() }
                if(color in 0L..0xFFFFFFL) assertEquals(state, LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage).library)
                else fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage) }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun oldForumFavoritesAreIgnoredWhenRestoringABackupButDraftsAndBooksRemain() {
        val root = temp()
        try {
            val state = LibraryState(books = listOf(SavedBook(BookCard(BookRef("syosetu", "n1"), "保留的书架"))),
                drafts = mapOf("article:new" to "保留的草稿"))
            val json = appJson.encodeToJsonElement(LibraryBackupManifest.serializer(), manifest(state)).jsonObject
            val library = JsonObject(json.getValue("library").jsonObject +
                ("savedArticles" to appJson.parseToJsonElement("""[{"id":"f-5","content":"旧文章收藏正文"}]""")))
            val oldManifest = JsonObject(json + ("library" to library)).toString()
            val bytes = archive(mapOf("manifest.json" to oldManifest.toByteArray(Charsets.UTF_8)))
            val restored = LibraryBackupArchive.extract(ByteArrayInputStream(bytes), root).library
            assertEquals(state, restored)
            assertFalse("savedArticles" in appJson.encodeToJsonElement(LibraryState.serializer(), restored).jsonObject)
        } finally { root.deleteRecursively() }
    }

    @Test fun lineHeightBelowOneRestoresForGlobalAndPerBookSettingsButInvalidValuesAreRejected() {
        val root = temp()
        try {
            for(multiplier in listOf(.5f, .8f, 4f, .49f, 4.1f)) {
                for(perBook in listOf(false, true)) {
                    val settings = ReaderSettings(lineHeight = multiplier)
                    val state = if(perBook) LibraryState(bookSettings = mapOf("syosetu/n1" to settings)) else LibraryState(reader = settings)
                    val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray()))
                    val stage = File(root, "$multiplier-$perBook").apply { mkdirs() }
                    if(multiplier in .5f..4f) {
                        assertEquals(state, LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage).library)
                    } else fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage) }
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun keywordCapacityPreferenceSurvivesBackupAndRejectsInvalidLimits() {
        val root = temp()
        try {
            for(limit in listOf(null, 30_000, 0, -1)) {
                val state = LibraryState(keywordLimit = limit)
                val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(state)).toByteArray()))
                val stage = File(root, "limit-$limit").apply { mkdirs() }
                if(limit == null || limit > 0) assertEquals(state, LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage).library)
                else fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), stage) }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun unsafeZipPathsAreRejectedBeforeWritingOutsideStage() {
        val root = temp()
        try {
            listOf("../library.json", "/library.json", "documents/../../library.json", "documents\\book.json", "C:/library.json", "documents/book-images/../../outside").forEachIndexed { index, path ->
                val stage = File(root, "stage-$index").apply { mkdirs() }
                fails { LibraryBackupArchive.extract(ByteArrayInputStream(archive(mapOf(path to byteArrayOf(1)))), stage) }
            }
            assertFalse(File(root, "library.json").exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun unsupportedVersionAndMismatchedAssetIndexAreRejected() {
        val root = temp()
        try {
            val unsupported = archive(mapOf("manifest.json" to appJson.encodeToString(manifest(version = 99)).toByteArray()))
            fails { LibraryBackupArchive.extract(ByteArrayInputStream(unsupported), File(root, "version").apply { mkdirs() }) }
            val extra = archive(mapOf("manifest.json" to appJson.encodeToString(manifest()).toByteArray(), "documents/unindexed.txt" to byteArrayOf(1)))
            fails { LibraryBackupArchive.extract(ByteArrayInputStream(extra), File(root, "extra").apply { mkdirs() }) }
        } finally { root.deleteRecursively() }
    }

    @Test fun failedIntegrityCheckDoesNotTouchExistingLibraryOrDocuments() {
        val root = temp()
        try {
            val existing = File(root, "library.json").apply { writeText("valuable current state") }
            val doc = File(root, "original.json").apply { writeText("original reading copy") }
            val manifest = manifest(assets = mapOf("documents/book.json" to LibraryBackupArchive.digest(doc)), documents = listOf("book"))
            val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(manifest).toByteArray(), "documents/book.json" to "corrupt".toByteArray()))
            fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), File(root, "stage").apply { mkdirs() }) }
            assertEquals("valuable current state", existing.readText())
            assertEquals("original reading copy", doc.readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun parsedTextAndIllustrationsRoundTripWithoutOriginalEpubAndKeepRelationships() {
        val root = temp()
        try {
            val imageHash = "a".repeat(64)
            val document = LocalDocument("volume", "卷一", "epub", listOf(LocalChapter("chapter-1", "第一章", listOf("正文", "novelia-image:$imageHash"))), coverImage = imageHash)
            val json = File(root, "volume.json").apply { writeText(appJson.encodeToString(document)) }
            val image = File(root, "image").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val files = mapOf("documents/volume.json" to json, "documents/volume-images/$imageHash" to image)
            val local = BookRef("local", "volume"); val parent = BookRef("wenku", "series")
            val state = LibraryState(
                books = listOf(SavedBook(BookCard(parent, "系列"), volumeOrder = listOf(local.key)), SavedBook(BookCard(local, "卷一"), parentWenkuKey = parent.key)),
                positions = mapOf(local.key to Position("chapter-1", index = 1, textOffset = 2)),
                readingHistory = mapOf(local.key to ReadingHistoryEntry(local.key, "卷一", "chapter-1", "第一章", 123)),
                notes = listOf(Note("n1", local.key, "chapter-1", 0, "正文", "笔记", bookmarked = false,
                    selection = NoteSelection("original", start = 0, end = 2), markColor = NoteColor.Green)),
                bookSettings = mapOf(local.key to ReaderSettings(fontSize = 24f)),
                epubTocIncludeUnlisted = mapOf(local.key to true),
                epubTocByReadingOrder = mapOf(local.key to true),
                personalGlossaries = mapOf(local.key to mapOf("word" to "译文")),
                downloadLinks = listOf(cc.novelia.app.data.model.DownloadedBookLink("download", local, parent, "卷一.epub"))
            )
            val backup = manifest(state, assets = files.mapValues { LibraryBackupArchive.digest(it.value) }, documents = listOf("volume"))
            val output = ByteArrayOutputStream()
            LibraryBackupArchive.write(output, backup, files)
            val stage = File(root, "stage").apply { mkdirs() }
            val read = LibraryBackupArchive.extract(ByteArrayInputStream(output.toByteArray()), stage)
            assertEquals(state, read.library)
            assertFalse(File(stage, "documents/volume.epub").exists())
            assertArrayEquals(image.readBytes(), File(stage, "documents/volume-images/$imageHash").readBytes())

            val mapped = remapBackupLibrary(read.library, mapOf("volume" to "new-volume")) { "/new/$it/cover" }
            assertEquals(listOf("local/new-volume"), mapped.books.first().volumeOrder)
            assertEquals("wenku/series", mapped.books.last().parentWenkuKey)
            assertEquals("/new/new-volume/cover", mapped.books.last().book.cover)
            assertTrue("local/new-volume" in mapped.positions)
            assertFalse("local/volume" in mapped.readingHistory)
            assertEquals(ReadingHistoryEntry("local/new-volume", "卷一", "chapter-1", "第一章", 123), mapped.readingHistory["local/new-volume"])
            assertEquals("local/new-volume", mapped.notes.single().key)
            assertEquals(24f, mapped.bookSettings["local/new-volume"]!!.fontSize, 0f)
            assertEquals(mapOf("local/new-volume" to true), mapped.epubTocIncludeUnlisted)
            assertEquals(mapOf("local/new-volume" to true), mapped.epubTocByReadingOrder)
            val orderOnly = LibraryState(epubTocByReadingOrder = mapOf("local/new-volume" to false))
            assertEquals(setOf("new-volume"), localDocumentIds(orderOnly))
            assertEquals(false, mergeLibraryBackup(orderOnly, mapped).epubTocByReadingOrder["local/new-volume"])
            val preferenceOnly = LibraryState(epubTocIncludeUnlisted = mapOf("local/new-volume" to false))
            assertEquals(setOf("new-volume"), localDocumentIds(preferenceOnly))
            assertEquals(false, mergeLibraryBackup(preferenceOnly, mapped).epubTocIncludeUnlisted["local/new-volume"])
            assertEquals("译文", mapped.personalGlossaries["local/new-volume"]!!["word"])
            assertEquals(BookRef("local", "new-volume"), mapped.downloadLinks.single().localBook)
            assertEquals(parent, mapped.downloadLinks.single().sourceBook)
        } finally { root.deleteRecursively() }
    }

    @Test fun mergeKeepsCurrentChoicesAndTasksButTakesNewerProgress() {
        val ref = BookRef("syosetu", "n1")
        val action = PendingAction("p", "account", "PUT", "safe/path")
        val download = DownloadEntry("d", "current", "current.epub", "https://example.test/file")
        val current = LibraryState(books = listOf(SavedBook(BookCard(ref, "本机标题"), folder = "本机")),
            positions = mapOf(ref.key to Position("old", updatedAt = 10)), notes = listOf(Note("same", ref.key, "old", 0, "", "本机笔记")),
            bookSettings = mapOf(ref.key to ReaderSettings(fontSize = 22f)), theme = "dark", pending = listOf(action), downloads = listOf(download))
        val imported = LibraryState(books = listOf(SavedBook(BookCard(ref, "备份标题"), folder = "备份")),
            positions = mapOf(ref.key to Position("new", updatedAt = 20)), notes = listOf(Note("same", ref.key, "new", 0, "", "备份笔记"), Note("new", ref.key, "new", 0, "", "新增笔记")),
            bookSettings = mapOf(ref.key to ReaderSettings(fontSize = 30f)), theme = "light")
        val merged = mergeLibraryBackup(current, imported)
        assertEquals("本机标题", merged.books.single().book.title)
        assertEquals("本机", merged.books.single().folder)
        assertEquals("new", merged.positions[ref.key]!!.chapterId)
        assertEquals(listOf("本机笔记", "新增笔记"), merged.notes.map { it.text })
        assertEquals(22f, merged.bookSettings[ref.key]!!.fontSize, 0f)
        assertEquals("dark", merged.theme)
        assertEquals(listOf(action), merged.pending)
        assertEquals(listOf(download), merged.downloads)
        assertEquals(merged, mergeLibraryBackup(merged, imported))
        assertEquals("light", mergeLibraryBackup(LibraryState(), imported).theme)
    }

    @Test fun exportRemovesAccountActionsAndDownloadRuntime() {
        val state = LibraryState(pending = listOf(PendingAction("id", "account", "POST", "path", "private queued content")),
            downloads = listOf(DownloadEntry("d", "download", "file", "url", workId = "work")))
        val text = appJson.encodeToString(state.forBackup())
        assertFalse(text.contains("private queued content"))
        assertTrue(state.forBackup().pending.isEmpty())
        assertTrue(state.forBackup().downloads.isEmpty())
    }

    @Test fun backupExcludesInstalledSyncIdentityLogicalClockAndDocuments() {
        val data = LibraryState(notes = listOf(Note("sync-note", "syosetu/book", "chapter", 0, "摘录", "正文")),
            readingHistory = mapOf("syosetu/book" to ReadingHistoryEntry("syosetu/book", "小说", "chapter", "章节", 100)))
        val replica = SyncReplica(deviceId = "device-to-omit").track(emptyMap(), WebDavProjection.library(data)).bind("dataset-to-omit")
        assertTrue(replica.clock > 0)
        assertTrue(replica.documents.isNotEmpty())
        val exported = data.copy(syncReplica = replica).forBackup()
        assertEquals("", exported.syncReplica.deviceId)
        assertEquals(0L, exported.syncReplica.clock)
        assertTrue(exported.syncReplica.documents.isEmpty())
        assertEquals(data.notes, exported.notes)
        assertEquals(data.readingHistory, exported.readingHistory)
        val encoded = appJson.encodeToString(exported)
        assertFalse(encoded.contains("device-to-omit"))
        assertFalse(encoded.contains("dataset-to-omit"))
    }

    @Test fun missingIllustrationAndDanglingVolumeIndexAreRejected() {
        val root = temp()
        try {
            val document = LocalDocument("book", "book", "epub", listOf(LocalChapter("c", "c", listOf("novelia-image:${"a".repeat(64)}"))))
            val source = File(root, "book.json").apply { writeText(appJson.encodeToString(document)) }
            val backup = manifest(assets = mapOf("documents/book.json" to LibraryBackupArchive.digest(source)), documents = listOf("book"))
            val bytes = archive(mapOf("manifest.json" to appJson.encodeToString(backup).toByteArray(), "documents/book.json" to source.readBytes()))
            fails { LibraryBackupArchive.extract(ByteArrayInputStream(bytes), File(root, "images").apply { mkdirs() }) }
            val invalid = manifest(LibraryState(books = listOf(SavedBook(BookCard(BookRef("wenku", "w"), "series"), volumeOrder = listOf("local/missing")))))
            fails { LibraryBackupArchive.extract(ByteArrayInputStream(archive(mapOf("manifest.json" to appJson.encodeToString(invalid).toByteArray()))), File(root, "index").apply { mkdirs() }) }
        } finally { root.deleteRecursively() }
    }

    @Test fun recoveryDistinguishesFirstRunAndKeepsLastGoodReadOnlyAfterCorruption() {
        var attemptedRead = false
        val first = loadLibraryState(false, { attemptedRead = true; "bad" }, { "bad" })
        assertFalse(attemptedRead); assertNull(first.issue)
        val valid = LibraryState(notes = listOf(Note("n", "local/book", "c", 0, "keep", "keep")))
        val protected = loadLibraryState(true, { "{ corrupt" }, { appJson.encodeToString(valid) })
        assertEquals(valid, protected.state)
        assertTrue(protected.issue!!.hasLastGood)
        val unrecoverable = loadLibraryState(true, { "{ corrupt" }, { "also corrupt" })
        assertNotNull(unrecoverable.issue); assertFalse(unrecoverable.issue!!.hasLastGood)
    }

    @Test fun missingMainFileCanRecoverLastGoodAndHealthyMainDoesNotUseFallback() {
        val good = LibraryState(savedSearches = listOf("recover me"))
        val missing = loadLibraryState(true, { throw java.io.FileNotFoundException() }, { appJson.encodeToString(good) })
        assertEquals(good, missing.state)
        assertTrue(missing.issue!!.hasLastGood)
        var readFallback = false
        val healthy = loadLibraryState(true, { appJson.encodeToString(good) }, { readFallback = true; "bad backup" })
        assertEquals(good, healthy.state)
        assertNull(healthy.issue)
        assertFalse(readFallback)
    }
}
