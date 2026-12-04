package cc.novelia.app.data.model

private data class TocPosition(val spine: Int, val paragraph: Int) : Comparable<TocPosition> {
    override fun compareTo(other: TocPosition): Int = compareValuesBy(this, other, TocPosition::spine, TocPosition::paragraph)
}

internal fun LocalDocument.navigationInReadingOrder(navigation: List<TocItem>): List<TocItem> {
    val spine = chapters.withIndex().associate { it.value.id to it.index }
    val positions = navigation.map { item ->
        spine[item.chapterId]?.let { index ->
            val paragraph = chapters[index].readingContent.anchors[item.epubFragment] ?: 0
            TocPosition(index, paragraph)
        }
    }.toMutableList()

    // 分组标题随最早出现的子项移动。可点击的父项始终按自己的跳转位置排序。
    val ancestors = ArrayDeque<Int>()
    val parents = IntArray(navigation.size)
    val subtreeEnd = IntArray(navigation.size) { it }
    for ((index, item) in navigation.withIndex()) {
        while (ancestors.isNotEmpty() && navigation[ancestors.last()].depth >= item.depth) ancestors.removeLast()
        parents[index] = ancestors.lastOrNull() ?: -1
        ancestors.addLast(index)
    }
    val earliest = positions.toMutableList()
    for (index in navigation.indices.reversed()) {
        if (navigation[index].chapterId == null) positions[index] = earliest[index]
        val parent = parents[index]
        if (parent < 0) continue
        subtreeEnd[parent] = maxOf(subtreeEnd[parent], subtreeEnd[index])
        earliest[index]?.let { first -> earliest[parent] = earliest[parent]?.let { minOf(it, first) } ?: first }
    }

    // 稳定排序保留同一位置的别名。若原分组在正文中交错，脱离该组的条目回到仍有效的层级。
    val order = navigation.indices.sortedWith(compareBy(nullsLast<TocPosition>()) { positions[it] })
    ancestors.clear()
    return order.map { index ->
        while (ancestors.isNotEmpty() && index !in ancestors.last()..subtreeEnd[ancestors.last()]) ancestors.removeLast()
        val item = navigation[index]
        val depth = ancestors.size
        if (subtreeEnd[index] > index) ancestors.addLast(index)
        if (item.depth == depth) item else item.copy(depth = depth)
    }
}
