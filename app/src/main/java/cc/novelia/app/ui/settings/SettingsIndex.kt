package cc.novelia.app.ui.settings

import cc.novelia.app.data.model.ReaderSettings

internal val preferenceTabs = listOf("常用", "翻页", "界面", "更多")
private val groupNames = mapOf("epub" to "EPUB 附加显示", "offline" to "离线预读", "layout" to "进阶排版", "speech" to "朗读")

internal data class SettingTarget(
    val key: String,
    val title: String,
    val aliases: String,
    val section: SettingsSection = SettingsSection.READING,
    val tab: Int? = null,
    val group: String = "",
) {
    val path = if(tab == null) section.title else listOfNotNull(preferenceTabs[tab], groupNames[group]).joinToString(" › ")
    val name = title.normalized()
    val keywords = (aliases + " " + path).normalized()

    // 条件控件被隐藏时，定位至控制它的选项。搜索不改变用户的阅读模式或开关。
    fun destination(settings: ReaderSettings): String = when(key) {
        "font-size", "font", "reader-theme", "line", "letter", "paragraph" -> if(settings.nightReading) "night" else key
        "horizontal", "direction" -> if(settings.staticPagination) key else "pagination"
        "dual", "dual-width" -> when {
            settings.paginationMode != "auto" -> "pagination"
            key == "dual-width" && !settings.horizontalDualPage -> "dual"
            else -> key
        }
        "partial" -> if(settings.rowPagination) key else "pagination"
        "continuous" -> if(settings.staticPagination) "pagination" else key
        "pull" -> when {
            settings.rowPagination -> key
            settings.staticPagination -> "pagination"
            settings.continuousChapters -> "continuous"
            else -> key
        }
        "buttons" -> if(settings.staticPagination && !settings.rowPagination) "pagination" else key
        "tap-highlight" -> if(settings.tapPageTurn) key else "tap"
        "prefetch-wifi" -> if(settings.prefetchChapters > 0) key else "prefetch"
        "speech-net" -> if(settings.speechContinueChapters) key else "continue"
        else -> key
    }
}

private fun String.normalized() = lowercase().filter(Char::isLetterOrDigit)

internal val settingsIndex = listOf(
    SettingTarget("preferences", "默认阅读偏好", "字号排版配色", SettingsSection.READING),
    SettingTarget("status", "阅读时隐藏状态栏", "沉浸全屏", SettingsSection.READING),
    SettingTarget("eink", "电子纸阅读模式", "墨水屏水墨屏eink", SettingsSection.READING),
    SettingTarget("paging-buttons", "列表与面板翻屏按钮", "电子纸墨水屏", SettingsSection.READING),
    SettingTarget("engine", "系统朗读引擎", "听书tts语音合成", SettingsSection.READING),
    SettingTarget("notifications", "朗读通知", "听书tts通知栏", SettingsSection.READING),
    SettingTarget("interface-font", "界面字体", "导入字形", SettingsSection.APPEARANCE),
    SettingTarget("fonts", "推荐字体", "下载", SettingsSection.APPEARANCE),
    SettingTarget("theme", "应用主题", "浅色深色外观跟随系统", SettingsSection.APPEARANCE),
    SettingTarget("custom", "自定义主题", "壁纸背景图片配色", SettingsSection.APPEARANCE),
    SettingTarget("black", "纯黑显示模式", "amoled深色夜间", SettingsSection.APPEARANCE),
    SettingTarget("icon", "应用图标", "启动器桌面图标", SettingsSection.APPEARANCE),
    SettingTarget("sticker", "贴纸包", "表情", SettingsSection.APPEARANCE),
    SettingTarget("motion", "减少动态效果", "动画转场过渡减少动效", SettingsSection.APPEARANCE),
    SettingTarget("corners", "圆角与直角", "形状", SettingsSection.APPEARANCE),
    SettingTarget("edge", "边缘工具栏", "悬浮球快捷入口", SettingsSection.APPEARANCE),
    SettingTarget("clipboard", "剪贴板链接提示", "复制网址", SettingsSection.APPEARANCE),
    SettingTarget("saved-page", "记住保存搜索的页码", "恢复搜索页", SettingsSection.APPEARANCE),
    SettingTarget("grid", "书架网格样式", "封面", SettingsSection.LIBRARY),
    SettingTarget("columns", "书架网格列数", "密度", SettingsSection.LIBRARY),
    SettingTarget("resume", "点击书架列表直接续读", "打开方式", SettingsSection.LIBRARY),
    SettingTarget("folder", "记住上次打开的收藏夹", "默认书架", SettingsSection.LIBRARY),
    SettingTarget("reading-status", "自动记录阅读状态", "在读读完自动管理", SettingsSection.LIBRARY),
    SettingTarget("updates", "书架更新提醒", "更新通知", SettingsSection.LIBRARY),
    SettingTarget("local", "云端收藏同时保存到本地", "同步收藏夹", SettingsSection.LIBRARY),
    SettingTarget("cloud", "本地收藏同时保存到云端", "同步收藏夹", SettingsSection.LIBRARY),
    SettingTarget("concurrent", "同时下载的书籍数", "并发下载", SettingsSection.LIBRARY),
    SettingTarget("wifi", "仅在 Wi-Fi 下载", "流量网络", SettingsSection.LIBRARY),
    SettingTarget("delete-download", "导入书架后删除下载", "自动清理文件", SettingsSection.LIBRARY),
    SettingTarget("delete-local", "移出书架时删除本地副本", "自动清理文件", SettingsSection.LIBRARY),
    SettingTarget("account-status", "同步状态", "待同步账号", SettingsSection.NETWORK),
    SettingTarget("automatic-sync", "联网自动同步", "收藏阅读进度", SettingsSection.NETWORK),
    SettingTarget("webdav", "WebDAV 多设备同步", "坚果云备份", SettingsSection.NETWORK),
    SettingTarget("book-source", "书源与线路", "镜像原站切换", SettingsSection.NETWORK),
    SettingTarget("ech", "启用 ECH", "加密", SettingsSection.NETWORK),
    SettingTarget("network-diagnostics", "网络诊断与日志", "连接检查", SettingsSection.NETWORK),
    SettingTarget("app-updates", "启动时检查应用更新", "版本升级", SettingsSection.NETWORK),
    SettingTarget("blocked", "屏蔽管理", "黑名单作者用户作品标签", SettingsSection.CONTENT),
    SettingTarget("hide-local", "屏蔽本地已收藏书籍", "过滤书架", SettingsSection.CONTENT),
    SettingTarget("hide-cloud", "屏蔽云端已收藏书籍", "过滤书架", SettingsSection.CONTENT),
    SettingTarget("comments", "隐藏小说评论", "屏蔽评论", SettingsSection.CONTENT),
    SettingTarget("unavailable", "不显示已删除或已隐藏的评论", "过滤评论", SettingsSection.CONTENT),
    SettingTarget("tags", "标签库与分类", "词库译名", SettingsSection.KEYWORDS),
    SettingTarget("limit", "标签库容量", "词库上限", SettingsSection.KEYWORDS),
    SettingTarget("transfer", "标签库导入与导出", "词库迁移", SettingsSection.KEYWORDS),
    SettingTarget("chapters", "书籍章节缓存", "按书清理空间", SettingsSection.STORAGE),
    SettingTarget("cache", "阅读与图片缓存", "清理空间", SettingsSection.STORAGE),
    SettingTarget("backup", "备份与恢复阅读资料", "迁移进度书架笔记", SettingsSection.STORAGE),
    SettingTarget("export", "导出普通设置", "备份", SettingsSection.STORAGE),
    SettingTarget("import", "导入普通设置", "恢复", SettingsSection.STORAGE),
    SettingTarget("uninstall", "卸载时保留应用数据", "迁移", SettingsSection.STORAGE),
    SettingTarget("data", "本地数据", "小说文件书签权限", SettingsSection.STORAGE),
    SettingTarget("language", "显示语言", "双语对照中日文原文译文", tab = 0),
    SettingTarget("translation", "优先译文", "翻译sakuragpt有道", tab = 0),
    SettingTarget("parallel", "并列展示译文", "多种翻译", tab = 0),
    SettingTarget("auto-refresh-translations", "自动刷新译文", "原站译文更新 自动更新译文 翻译更新", tab = 0),
    SettingTarget("traditional", "繁体显示", "简繁转换", tab = 0),
    SettingTarget("font-size", "字号", "字体大小文字大小", tab = 0),
    SettingTarget("font", "阅读字体", "字形导入", tab = 0),
    SettingTarget("reader-theme", "阅读主题", "背景颜色纸张自定义深色浅色", tab = 0),
    SettingTarget("line", "行距", "行间距行高", tab = 0),
    SettingTarget("letter", "字距", "字间距", tab = 0),
    SettingTarget("paragraph", "段距", "段间距", tab = 0),
    SettingTarget("night", "夜间预设", "夜间模式夜间亮度配色", tab = 0),
    SettingTarget("reader-eink", "电子纸阅读模式", "墨水屏水墨屏eink", tab = 1),
    SettingTarget("pagination", "分页模式", "翻页方式连续滚动横向分页行带分页", tab = 1),
    SettingTarget("horizontal", "左右翻页", "滑动", tab = 1),
    SettingTarget("direction", "翻页方向", "从右向左漫画模式", tab = 1),
    SettingTarget("dual", "宽屏双页", "双栏分栏横屏", tab = 1),
    SettingTarget("dual-width", "双页最小宽度", "平板折叠屏", tab = 1),
    SettingTarget("partial", "显示底部不完整行", "行带分页", tab = 1),
    SettingTarget("continuous", "跨章连续阅读", "自动加载下一章", tab = 1),
    SettingTarget("pull", "上拉加载下一章", "下拉", tab = 1),
    SettingTarget("buttons", "章节末尾按钮", "下一章", tab = 1),
    SettingTarget("tap", "点击区域翻页", "点击分区单击双击手势热区", tab = 1),
    SettingTarget("tap-highlight", "点击翻页高亮", "触控反馈", tab = 1),
    SettingTarget("page-buttons", "显示翻页按钮", "上一页下一页", tab = 1),
    SettingTarget("reader-paging-buttons", "列表与面板翻屏按钮", "电子纸墨水屏", tab = 1),
    SettingTarget("volume", "音量键翻页", "物理按键", tab = 1),
    SettingTarget("orientation", "阅读方向", "旋转横屏竖屏", tab = 2),
    SettingTarget("awake", "屏幕常亮", "息屏", tab = 2),
    SettingTarget("brightness", "阅读亮度", "护眼屏幕跟随系统", tab = 2),
    SettingTarget("toc", "宽屏显示目录", "侧栏平板横屏", tab = 2),
    SettingTarget("unlisted", "显示原书目录之外的条目", "epub目录", tab = 2),
    SettingTarget("reading-order", "按实际阅读顺序排序", "epub目录", tab = 2),
    SettingTarget("bars", "顶部与底部阅读信息", "顶栏底栏内容与顺序时间电量进度", tab = 2),
    SettingTarget("reader-status", "阅读时隐藏状态栏", "沉浸全屏", tab = 2),
    SettingTarget("progress", "阅读进度条", "跳转", tab = 2),
    SettingTarget("toolbar", "工具栏透明度", "背景", tab = 2),
    SettingTarget("ruby", "显示假名注音", "日语读音ruby", tab = 3, group = "epub"),
    SettingTarget("note", "点击脚注弹窗", "注释", tab = 3, group = "epub"),
    SettingTarget("styles", "显示原书强调样式", "加粗斜体下划线", tab = 3, group = "epub"),
    SettingTarget("reference-marks", "正文词条速查", "人名 角色 术语 别名 标记 点击 简介", tab = 3),
    SettingTarget("replace", "本书文字替换", "词句替换", tab = 3),
    SettingTarget("prefetch", "自动预读后续章节", "离线缓存预下载", tab = 3, group = "offline"),
    SettingTarget("prefetch-wifi", "仅 Wi-Fi 自动预读", "离线流量", tab = 3, group = "offline"),
    SettingTarget("width", "内容宽度", "正文宽度", tab = 3, group = "layout"),
    SettingTarget("margin-x", "左右页边距", "横向留白", tab = 3, group = "layout"),
    SettingTarget("margin-y", "上下页边距", "纵向留白", tab = 3, group = "layout"),
    SettingTarget("alpha", "辅文本不透明度", "双语译文透明度", tab = 3, group = "layout"),
    SettingTarget("indent", "首行缩进", "段首空格", tab = 3, group = "layout"),
    SettingTarget("underline", "辅文本下划线", "双语对照", tab = 3, group = "layout"),
    SettingTarget("speech-language", "朗读语言", "听书tts语音", tab = 3, group = "speech"),
    SettingTarget("continue", "连续听书", "朗读自动下一章", tab = 3, group = "speech"),
    SettingTarget("speech-net", "允许联网续章", "连续听书朗读网络", tab = 3, group = "speech"),
    SettingTarget("speed", "朗读速度", "语速倍速听书tts语音", tab = 3, group = "speech"),
    SettingTarget("sleep", "朗读定时停止", "睡眠定时器听书tts", tab = 3, group = "speech"),
)

internal fun findSettings(
    query: String, readerOnly: Boolean = false, replacements: Boolean = false,
    unlisted: Boolean = false, readingOrder: Boolean = false,
): List<SettingTarget> {
    val words = query.split(' ', '　').map { it.normalized() }.filter { it.isNotEmpty() }
    if(query.isNotBlank() && words.isEmpty()) return emptyList()
    return settingsIndex.mapNotNull { entry ->
        if(readerOnly && entry.tab == null || entry.key == "replace" && !replacements ||
            entry.key == "unlisted" && !unlisted || entry.key == "reading-order" && !readingOrder) return@mapNotNull null
        var score = 0
        for(word in words) {
            score += when {
                entry.name == word -> 10
                entry.name.startsWith(word) -> 7
                word in entry.name -> 5
                word in entry.keywords -> 3
                else -> {
                    var index = 0
                    for(char in entry.name) if(char == word[index] && ++index == word.length) break
                    if(index < word.length) return@mapNotNull null
                    1
                }
            }
        }
        entry to score
    }.sortedByDescending { it.second }.map { it.first }
}
