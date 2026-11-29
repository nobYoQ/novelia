package cc.novelia.app.data.cache

import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

data class ChapterCacheSummary(val ref: BookRef?, val title: String, val chapters: Int, val bytes: Long)

/** 与正文分开保存归属；旧版本的哈希文件只能通过已知书章标识精确匹配，不能按书名猜测。 */
internal class ChapterCacheCatalog(private val directory: File, private val indexFile: File) {
    @Serializable private data class Owner(val ref: BookRef, val title: String, val chapterId: String? = null)
    private var owners: MutableMap<String, Owner>? = null
    private val fileName = Regex("[a-f0-9]{64}\\.json")

    private fun entries(): MutableMap<String, Owner> = owners ?: runCatching {
        appJson.decodeFromString<Map<String, Owner>>(indexFile.readText(Charsets.UTF_8))
            .filterKeys { fileName.matches(it) }.toMutableMap()
    }.getOrDefault(mutableMapOf()).also { owners = it }

    fun register(ref: BookRef, title: String, ids: Collection<String>) {
        if(ref.isLocal || ref.isWenku) return
        val entries = entries()
        val bookTitle = title.ifBlank { entries.values.firstOrNull { it.ref == ref }?.title ?: ref.key }
        val updates = ids.associate { hashName("${ref.key}/$it") + ".json" to Owner(ref, bookTitle, it) }
            .filter { (name, owner) -> entries[name] != owner }
        if(updates.isEmpty()) return
        val alive = if(updates.size == 1) updates.keys.filter { File(directory, it).isFile }.toSet()
            else directory.listFiles().orEmpty().filter { it.isFile }.mapTo(hashSetOf()) { it.name }
        val changed = updates.filterKeys { it in alive }
        entries.putAll(changed)
        if(changed.isNotEmpty()) save()
    }

    fun recover(books: Map<BookRef, String>, ids: Collection<String>) {
        val unknown = files(null).mapTo(hashSetOf()) { it.name }
        if(unknown.isEmpty()) return
        val entries = entries()
        var changed = false
        for((ref, title) in books) {
            if(ref.isLocal || ref.isWenku) continue
            for(id in ids) {
                val name = hashName("${ref.key}/$id") + ".json"
                if(unknown.remove(name)) {
                    entries[name] = Owner(ref, title.ifBlank { ref.key }, id)
                    changed = true
                }
            }
            if(unknown.isEmpty()) break
        }
        if(changed) save()
    }

    fun files(ref: BookRef?): List<File> {
        val entries = entries()
        return directory.listFiles().orEmpty().filter {
            it.isFile && fileName.matches(it.name) && entries[it.name]?.ref == ref
        }
    }

    fun knownBooks() = entries().values.mapTo(mutableSetOf()) { it.ref }

    fun collectLinkIds(ids: MutableSet<String>, read: (File) -> Chapter?) {
        for(file in directory.listFiles().orEmpty()) {
            if(!fileName.matches(file.name) || !file.isFile) continue
            read(file)?.let { chapter -> ids.addAll(listOfNotNull(chapter.prevId, chapter.nextId)) }
        }
    }

    fun ownedFile(ref: BookRef?, name: String): File? {
        if(!fileName.matches(name) || entries()[name]?.ref != ref) return null
        return File(directory, name).takeIf { it.isFile }
    }

    fun chapterList(ref: BookRef?, hints: Collection<String>, read: (File) -> Chapter?): List<CachedChapterEntry> {
        val owners = entries()
        val headers = files(ref).mapNotNull { file ->
            val chapter = read(file) ?: return@mapNotNull null
            val owner = owners[file.name]
            CachedChapterEntry(file.name, owner?.chapterId, chapter.title,
                chapter.novelTitleZh?.takeIf(String::isNotBlank) ?: chapter.novelTitleJp.orEmpty().ifBlank { owner?.title.orEmpty() },
                chapter.prevId, chapter.nextId)
        }
        return orderCachedChapters(ref, headers, hints)
    }

    fun keepDetailWithChapters(file: File): Boolean {
        if (!file.name.startsWith("detail-")) return false
        val bookHash = file.name.removePrefix("detail-").substringBefore('-')
        val owners = entries()
        val ref = owners.values.asSequence().map { it.ref }.distinct().firstOrNull { hashName(it.key) == bookHash } ?: return false
        return owners.any { (name, owner) -> owner.ref == ref && File(directory, name).isFile }
    }

    fun summaries(): List<ChapterCacheSummary> {
        val entries = entries()
        return directory.listFiles().orEmpty().filter { it.isFile && fileName.matches(it.name) }
            .groupBy { entries[it.name]?.ref }.map { (ref, files) ->
                ChapterCacheSummary(ref, files.firstNotNullOfOrNull { entries[it.name]?.title }
                    ?: "未识别的旧版章节缓存", files.size, files.sumOf { it.length() })
            }.sortedWith(compareByDescending<ChapterCacheSummary> { it.bytes }.thenBy { it.title })
    }

    fun prune() {
        if(entries().keys.removeAll { !File(directory, it).isFile }) save()
    }

    fun clear() {
        check(!indexFile.exists() || indexFile.delete()) { "无法清理章节缓存索引" }
        owners = mutableMapOf()
    }

    private fun save() {
        val entries = entries()
        entries.keys.removeAll { !File(directory, it).isFile }
        val pending = File.createTempFile("chapter-index-", ".tmp", indexFile.parentFile)
        try {
            pending.writeText(appJson.encodeToString(entries.toMap()), Charsets.UTF_8)
            Files.move(pending.toPath(), indexFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally { pending.delete() }
    }
}

data class ChapterCacheGeneration(val all: Long, val book: Long)
