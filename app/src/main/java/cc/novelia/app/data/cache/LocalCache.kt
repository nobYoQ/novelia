package cc.novelia.app.data.cache

import java.io.File

/**
 * 同时限制条目数和估算内存占用的 LRU 缓存，LinkedHashMap 的访问顺序决定淘汰顺序。
 * weigh 由领域对象提供近似权重；单个对象超过总预算时不缓存，避免大章节挤爆内存。
 * 替换同键对象时先扣除旧权重，即使新对象被拒绝也不会残留错误的容量统计。
 */
internal class WeightedMemoryCache<K, V>(
    private val maxEntries: Int,
    private val maxWeight: Long,
    private val weigh: (V) -> Long
) {
    private data class Entry<V>(val value: V, val weight: Long)
    private val entries = LinkedHashMap<K, Entry<V>>(16, .75f, true)
    private var weight = 0L

    init { require(maxEntries > 0 && maxWeight > 0) }

    @Synchronized operator fun get(key: K): V? = entries[key]?.value

    @Synchronized fun put(key: K, value: V) {
        entries.remove(key)?.let { weight -= it.weight }
        val itemWeight = weigh(value).coerceAtLeast(1)
        if (itemWeight > maxWeight) return
        entries[key] = Entry(value, itemWeight)
        weight += itemWeight
        val iterator = entries.entries.iterator()
        while (entries.size > maxEntries || weight > maxWeight) {
            weight -= iterator.next().value.weight
            iterator.remove()
        }
    }

    @Synchronized fun remove(key: K) { entries.remove(key)?.let { weight -= it.weight } }
    @Synchronized fun clear() { entries.clear(); weight = 0 }
}

/**
 * 章节磁盘缓存的增量索引，首次使用扫描目录，之后按写入和访问维护容量及 LRU 顺序。
 * 文件修改时间在此表示最近访问，与 MetadataCache 的响应获取时间语义不同。
 * accessed 对磁盘时间戳更新限频，但内存访问顺序每次命中都会更新。
 */
internal class ChapterCacheIndex(private val directory: File, private val maxBytes: Long,
    private val keepWithChapters: (File) -> Boolean = { false }) {
    private data class Entry(val file: File, val bytes: Long, var touchedAt: Long)
    private val entries = LinkedHashMap<String, Entry>(16, .75f, true)
    private var initialized = false
    private var bytes = 0L

    init { require(maxBytes > 0) }

    @Synchronized fun accessed(file: File) {
        initialize()
        val entry = entries[file.name] ?: return
        val now = System.currentTimeMillis()
        // 跨启动保留有效的 LRU 顺序，同时避免每次命中都写入磁盘时间戳。
        if (now - entry.touchedAt >= 60_000 && file.setLastModified(now)) entry.touchedAt = now
    }

    /** 返回已淘汰的文件名，让解码后的内存缓存同步移除对应条目。 */
    @Synchronized fun written(file: File): List<String> {
        initialize()
        entries.remove(file.name)?.let { bytes -= it.bytes }
        val entry = Entry(file, file.length(), file.lastModified())
        entries[file.name] = entry
        bytes += entry.bytes
        val evicted = mutableListOf<String>()
        val retained = mutableListOf<Entry>()
        val iterator = entries.entries.iterator()
        while (bytes > maxBytes && iterator.hasNext()) {
            val oldest = iterator.next()
            if (keepWithChapters(oldest.value.file)) {
                retained += oldest.value
                iterator.remove()
            } else if (oldest.value.file.delete() || !oldest.value.file.exists()) {
                bytes -= oldest.value.bytes
                evicted += oldest.key
                iterator.remove()
            }
        }
        // 先淘汰正文。若所有正文均已被淘汰，再回收刚刚失去归属的目录。
        for (entry in retained) {
            if (bytes > maxBytes && !keepWithChapters(entry.file) && (entry.file.delete() || !entry.file.exists())) {
                bytes -= entry.bytes
                evicted += entry.file.name
            } else entries[entry.file.name] = entry
        }
        return evicted
    }

    @Synchronized fun removed(file: File) {
        initialize()
        entries.remove(file.name)?.let { bytes -= it.bytes }
    }

    @Synchronized fun size(): Long { initialize(); return bytes }

    /** 按较小的集合求交集。containsKey 不会将整本书的缓存提升到 LRU 队尾。 */
    @Synchronized fun matchingIds(idsByFile: Map<String, String>): Set<String> {
        initialize()
        return if(entries.size < idsByFile.size) entries.keys.mapNotNullTo(hashSetOf()) { idsByFile[it] }
        else buildSet { for((file, id) in idsByFile) if(entries.containsKey(file)) add(id) }
    }

    @Synchronized fun reset() { entries.clear(); bytes = 0; initialized = false }

    private fun initialize() {
        if (initialized) return
        directory.listFiles()?.filter { it.isFile && it.extension == "json" }
            ?.sortedBy { it.lastModified() }?.forEach { file ->
                val entry = Entry(file, file.length(), file.lastModified())
                entries[file.name] = entry
                bytes += entry.bytes
            }
        initialized = true
    }
}
