package cc.novelia.app.data.model

import cc.novelia.app.data.backup.mergeLibraryBackup
import cc.novelia.app.data.catalog.CharacterCountFilter
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.library.ShelfVolumeIndex
import cc.novelia.app.data.library.matchingShelfGroups
import cc.novelia.app.data.library.shelfGroups
import cc.novelia.app.data.network.CloudWebFilter
import cc.novelia.app.data.storage.appJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class SavedShelfFilterTest {
    private val web = LocalShelfFilter(bookType = ShelfBookType.Web, query = "森林", status = "在读", sort = 2,
        characters = CharacterCountFilter(300_000, 800_000, true))
    private val saved = SavedShelfFilter("在读长篇", web)

    @Test fun serializesAllSectionsAndOldDataGetsAnEmptyList() {
        val cloud = CloudShelfFilter("reader", folderId = "special", sort = "create",
            web = CloudWebFilter("星光", "syosetu", 2, 1, 2))
        val all = listOf(saved, saved.copy(conditions = LocalShelfFilter(files = true)),
            saved.copy(conditions = cloud), saved.copy(conditions = cloud.copy(account = "other")))
        all.requireValidShelfFilters()
        val json = appJson.encodeToString(LibraryState(savedShelfFilters = all))
        assertEquals(all, appJson.decodeFromString<LibraryState>(json).savedShelfFilters)
        assertTrue(appJson.decodeFromString<LibraryState>("{}").savedShelfFilters.isEmpty())
        assertTrue(cloud.sameSection(cloud.copy(kind = 1)))
        assertFalse(cloud.sameSection(cloud.copy(account = "other")))
        assertFalse(web.sameSection(web.copy(files = true)))
    }

    @Test fun ignoresHiddenFieldsAndKeepsEmptySourceSelection() {
        assertEquals(CharacterCountFilter(), web.copy(bookType = ShelfBookType.All).normalized().characters)
        assertEquals("森林", web.copy(query = " 森林 ").normalized().query)
        val filter = CloudShelfFilter("me", web = CloudWebFilter(source = "", query = " 光 "))
        assertEquals("", filter.normalized().web.source)
        assertEquals("光", filter.normalized().web.query)
        assertEquals(CloudWebFilter(), filter.copy(kind = 1).normalized().web)
    }

    @Test fun editingAndReorderingNeverChangeBooksAndRejectStaleOrDuplicateWrites() {
        val other = SavedShelfFilter("待阅读", LocalShelfFilter(status = "想读"))
        val original = LibraryState(books = listOf(SavedBook(BookCard(BookRef("local","one"), "森林"))))
        val added = original.changeShelfFilter(null, saved).changeShelfFilter(null, other)
        assertEquals(listOf(other, saved), added.savedShelfFilters)
        val renamed = saved.copy(name = "长篇")
        val changed = added.changeShelfFilter(saved, renamed).changeShelfFilter(renamed, renamed, true)
        assertEquals(listOf(renamed, other), changed.savedShelfFilters)
        assertThrows(IllegalArgumentException::class.java) { changed.changeShelfFilter(null, saved) }
        assertThrows(IllegalArgumentException::class.java) { changed.changeShelfFilter(renamed, renamed.copy(name = other.name)) }
        assertThrows(IllegalArgumentException::class.java) { changed.changeShelfFilter(saved, null) }
        assertEquals(original, changed.changeShelfFilter(renamed, null).changeShelfFilter(other, null))
    }

    @Test fun foldersSurviveRenameAndMapToTheLocalIdWhenRestoring() {
        val source = LibraryState().createShelfFolder("科幻")
        val id = source.folderIds.getValue("科幻")
        val item = saved.copy(conditions = web.copy(folderId = id))
        val renamed = source.changeShelfFilter(null, item).renameShelfFolder("科幻", "幻想")
        assertEquals(renamed.folderIds["幻想"], renamed.savedShelfFilters.single().conditions.folderId)
        val target = LibraryState().createShelfFolder("幻想")
        val merged = mergeLibraryBackup(target, renamed)
        assertEquals(target.folderIds["幻想"], merged.savedShelfFilters.single().conditions.folderId)
        assertEquals(merged.savedShelfFilters, mergeLibraryBackup(merged, renamed).savedShelfFilters)
        val deleted = renamed.deleteShelfFolder("幻想").createShelfFolder("幻想")
        assertNotEquals(deleted.folderIds["幻想"], deleted.savedShelfFilters.single().conditions.folderId)
    }

    @Test fun settingsKeepLocalFiltersAndLibraryBackupKeepsAccountFilters() {
        val cloud = saved.copy(conditions = CloudShelfFilter("reader"))
        val state = LibraryState(savedShelfFilters = listOf(saved, cloud))
        val backup = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(state.settingsBackup()))
        backup.requireValid()
        val restored = backup.applyTo(LibraryState())
        assertEquals(listOf(saved), restored.savedShelfFilters)
        assertEquals(state.savedShelfFilters, backup.applyTo(state).savedShelfFilters)
        assertEquals(state.savedShelfFilters, mergeLibraryBackup(restored, state).savedShelfFilters)
        assertEquals(state.savedShelfFilters, appJson.decodeFromString<SettingsBackup>("{}").applyTo(state).savedShelfFilters)
    }

    @Test fun rejectsInvalidRangesScopesAndCollisions() {
        fun invalid(filter: ShelfFilter) {
            assertThrows(IllegalArgumentException::class.java) { saved.copy(conditions = filter).requireValid() }
        }
        invalid(web.copy(files = true))
        invalid(web.copy(characters = CharacterCountFilter(100, 10)))
        invalid(web.copy(sort = 4))
        invalid(web.copy(query = "a".repeat(513)))
        invalid(CloudShelfFilter("me", web = CloudWebFilter(level = 3)))
        invalid(CloudShelfFilter("me", web = CloudWebFilter(source = "unknown")))
        assertThrows(IllegalArgumentException::class.java) { saved.copy(name = " ").requireValid() }
        assertThrows(IllegalArgumentException::class.java) { listOf(saved, saved).requireValidShelfFilters() }
    }

    @Test fun menuPreviewUsesTheSameVolumeAndStatusRulesWithoutStoringResults() {
        val entries = listOf("森林", "海边", "森林来信").mapIndexed { i, title ->
            SavedBook(BookCard(BookRef("syosetu", i.toString()), title, totalCharacters = if(i == 0) null else 400_000))
        }
        val state = LibraryState(books = entries, savedShelfFilters = listOf(saved))
        fun count(s: LibraryState): Int {
            val matched = s.matchingShelfGroups(ShelfVolumeIndex(s.books), false, "全部", web.query, web.bookType, web.status)
                .filter { web.characters.matches(it.saved.book.totalCharacters) }.toList()
            val visible = s.shelfGroups(false, "全部", web.query, web.sort, web.bookType, web.status)
                .filter { web.characters.matches(it.saved.book.totalCharacters) }
            assertEquals(visible.toSet(), matched.toSet())
            return matched.size
        }
        assertEquals(2, count(state))
        assertEquals(1, count(state.copy(books = entries.drop(1) + entries.first().copy(status = "读完"))))
    }
}
