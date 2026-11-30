package cc.novelia.app.files.comic

import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.storage.hashName

/** 去掉整包共有的包装目录，再以首层目录分话。直接放在该层的图片也必须保留。 */
internal fun LocalDocument.archiveChapterChoices(): List<LocalChapter> {
    if (comicSeries || archivePages.isEmpty()) return emptyList()
    val paths = archivePages.map { it.path.replace('\\', '/').split('/') }
    var depth = 0
    while (paths.all { it.lastIndex > depth && it[depth] == paths.first()[depth] }) depth++
    val groups = paths.indices.groupBy { i -> paths[i].getOrNull(depth)?.takeIf { depth < paths[i].lastIndex } }
    if (groups.keys.count { it != null } < 2) return emptyList()
    return groups.map { (folder, indices) ->
        LocalChapter(hashName("archive-directory/" + folder.orEmpty()), folder ?: "散页",
            indices.map { "novelia-archive:$it" })
    }
}
