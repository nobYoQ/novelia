package cc.novelia.app.ui.reader.comic

import cc.novelia.app.reader.ComicPage
import cc.novelia.app.reader.ReaderTapAction
import cc.novelia.app.reader.ReaderTapZoneMap

internal data class ComicFrame(val page: Int, val half: Int = -1, val partner: Int? = null)

/** 阅读位置以原页编号保存；双页和拆页只改变屏幕上的组合。 */
internal class ComicFrames(pages: List<ComicPage>, sections: List<ComicSection>, spread: Boolean, split: Boolean, rtl: Boolean) {
    val first = IntArray(pages.size)
    val frames = buildList {
        var i = 0
        while (i < pages.size) {
            val page = pages[i]
            first[i] = size
            if (split && page.text == null && page.width > page.height) {
                add(ComicFrame(i, if (rtl) 1 else 0))
                add(ComicFrame(i, if (rtl) 0 else 1))
            } else {
                val next = pages.getOrNull(i + 1)
                val section = sections[sections.sectionIndexAt(i)]
                val sameChapter = i + 1 < section.first + section.count
                val canPair = spread && next != null && page.text == null && next.text == null &&
                    page.width <= page.height && next.width <= next.height &&
                    (sameChapter || section.count == 1 && sections[sections.sectionIndexAt(i + 1)].count == 1)
                if (canPair) {
                    first[i + 1] = size
                    add(ComicFrame(i, partner = i + 1))
                    i++
                } else add(ComicFrame(i))
            }
            i++
        }
    }
    fun frameFor(page: Int, half: Int): Int {
        val start = first[page]
        return if (half >= 0 && frames[start].half >= 0 && frames[start].half != half) start + 1 else start
    }
    fun lastFrame(page: Int) = first[page] + if (frames[first[page]].half >= 0) 1 else 0
}

internal fun comicDefaultTapMap(rtl: Boolean, webtoon: Boolean) = ReaderTapZoneMap(
    singleActions = (0..8).associateWith { cell ->
        when {
            webtoon || cell % 3 == 1 -> ReaderTapAction.Menu
            (cell % 3 == 0) == rtl -> ReaderTapAction.NextPage
            else -> ReaderTapAction.PreviousPage
        }
    }, columnStops = listOf(.25f, .75f))
