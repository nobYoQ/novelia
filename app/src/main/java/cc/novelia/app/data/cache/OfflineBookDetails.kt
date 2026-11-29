package cc.novelia.app.data.cache

import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 与正文共用容量预算。文件名按书、书源和账号隔离，章节归属索引只统计纯哈希文件名。 */
internal class OfflineBookDetails(private val directory: File, private val metadata: MetadataCache) {
    private fun file(ref: BookRef, account: String) = File(directory, "detail-${hashName(ref.key)}-${hashName(account)}.json")
    private fun metadataSnapshot(ref: BookRef, account: String) =
        metadata.storedSnapshot(hashName("$account:novel/${ref.key}"))

    private fun decode(text: String) = runCatching { appJson.decodeFromString<WebDetail>(text) }.getOrNull()
    private fun WebDetail.readingCopy() = copy(favored = null, lastReadChapterId = null)

    /** 返回新写入的文件，让正文 LRU 计入字节数。重复缓存章节时无需重复写目录。 */
    fun retain(ref: BookRef, account: String, displayed: WebDetail? = null): File? {
        val destination = file(ref, account)
        val latest = metadataSnapshot(ref, account)
        if (destination.isFile && (latest == null || destination.lastModified() >= latest.fetchedAt)) return null
        val detail = latest?.let { decode(it.text) } ?: displayed ?: return null
        val pending = File.createTempFile("detail-", ".tmp", directory)
        try {
            pending.writeText(appJson.encodeToString(detail.readingCopy()), Charsets.UTF_8)
            if(latest != null) check(pending.setLastModified(latest.fetchedAt)) { "无法保存离线目录时间" }
            Files.move(pending.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return destination
        } finally { pending.delete() }
    }

    fun read(ref: BookRef, account: String): WebDetail? {
        return metadataSnapshot(ref, account)?.let { decode(it.text)?.readingCopy() }
            ?: runCatching { decode(file(ref, account).readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun files(ref: BookRef): List<File> {
        val prefix = "detail-${hashName(ref.key)}-"
        return directory.listFiles().orEmpty().filter { it.name.startsWith(prefix) && it.extension == "json" }
    }
}
