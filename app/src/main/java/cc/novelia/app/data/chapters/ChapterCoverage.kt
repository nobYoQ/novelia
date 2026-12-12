package cc.novelia.app.data.chapters

import cc.novelia.app.data.model.TocItem

internal fun List<TocItem>.chapterIds(): List<String> = mapNotNull { it.chapterId }.distinct()

internal data class ChapterCoverage(
    val total: Int, val cached: Int, val continuous: Int?, val nextMissing: List<String>,
) {
    val missing get() = total - cached
    val percent get() = if(total == 0) 0 else (cached * 100L / total).toInt()
}

/** 正序去重后的正文目录。只收集下一批缺章，连续范围在第一个缺口处停止。 */
internal fun chapterCoverage(directory: List<String>, cached: Set<String>, current: String?): ChapterCoverage {
    val start = if(current == null) 0 else directory.indexOf(current)
    var available = 0
    var continuous = 0
    val missing = ArrayList<String>(minOf(MAX_CACHE_BATCH, directory.size))
    for((index, id) in directory.withIndex()) {
        if(id in cached) {
            available++
            if(start >= 0 && index == start + continuous) continuous++
        } else if(missing.size < MAX_CACHE_BATCH) missing.add(id)
    }
    return ChapterCoverage(directory.size, available, continuous.takeIf { start >= 0 }, missing)
}
