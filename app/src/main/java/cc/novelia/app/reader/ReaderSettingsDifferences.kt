package cc.novelia.app.reader

import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.readingFonts
import cc.novelia.app.data.model.summary
import cc.novelia.app.data.model.activeBrightness

internal data class ReaderSettingDifference(val label: String, val book: String, val default: String)

/** 比较实际生效的设置，兼容旧主题/分页字段，避免把内部迁移字段显示为用户差异。 */
internal fun readerSettingsDifferences(book: ReaderSettings, defaults: ReaderSettings): List<ReaderSettingDifference> {
    fun ReaderSettings.values(): Map<String, String> = linkedMapOf(
        "显示语言" to when(mode) { "jp" -> "日文"; "zh-jp" -> "中日"; "jp-zh" -> "日中"; else -> "中文" },
        "译文优先顺序" to engines.joinToString(" → "), "并列展示译文" to parallel.label(),
        "自动刷新译文" to autoRefreshTranslations.label(),
        "阅读字体" to readingFonts.summary("跟随界面"),
        "字号" to (typographyDp?.let { "${it.fontSize} dp" } ?: "$fontSize sp"),
        "行距" to (typographyDp?.let { "${it.lineSpacing} dp" } ?: "$lineHeight 倍"),
        "字距" to (typographyDp?.let { "${it.letterSpacing} dp" } ?: "$letterSpacing em"), "段距" to "$resolvedParagraphSpacing dp",
        "内容宽度" to "$width dp", "首行缩进" to "$resolvedIndentSize 格",
        "左右页边距" to "$resolvedHorizontalMargin dp", "上下页边距" to "$resolvedVerticalMargin dp",
        "宽屏目录" to showWideToc.label(),
        "宽屏双页" to horizontalDualPage.label(),
        "双页最小宽度" to "$resolvedDualPageMinWidthDp dp",
        "横向分页翻页方向" to ReaderSettings.PAGE_DIRECTION_LABELS[if (horizontalRightToLeft) 1 else 0],
        "行带分页翻页方向" to ReaderSettings.PAGE_DIRECTION_LABELS[if (rowRightToLeft) 1 else 0],
        "显示假名注音" to showEpubRuby.label(), "点击脚注弹窗" to epubFootnotePopup.label(), "显示原书强调样式" to showEpubStyles.label(),
        "正文词条速查" to showReferenceMarks.label(),
        "文字替换" to "${if(textReplacementsEnabled) "开启" else "关闭"} · ${textReplacements.size} 条规则",
        "自动阅读速度" to "$resolvedAutoReadSpeed dp/秒", "自动翻页停留" to "$resolvedAutoReadIntervalSeconds 秒",
        "阅读方向" to when(resolvedOrientation) { "portrait" -> "竖屏"; "landscape" -> "横屏"; else -> "跟随系统" },
        "阅读主题" to when(resolvedTheme) { "paper" -> "纸张"; "light" -> "浅色"; "dark" -> "深色"; "monochrome" -> "黑白"; "custom" -> "自定义"; else -> "跟随应用" },
        "自定义配色" to if(resolvedTheme == "custom") resolvedCustomColors.let { "文字 #${"%06X".format(it.text)}；背景 #${"%06X".format(it.background)}；工具栏 #${"%06X".format(it.toolbar)}" } else "未启用",
        "辅文本不透明度" to "${(secondaryAlpha * 100).toInt()}%", "辅文本下划线" to underline.label(),
        "屏幕常亮" to keepScreenOn.label(), "音量键翻页" to volumeKeys.label(), "电子纸阅读模式" to eInkMode.label(),
        "分页模式" to if(staticPagination) "自动分页" else "连续滚动", "滚动翻页" to scrollPageTurn.label(),
        "显示底部不完整行" to rowShowPartialLines.label(), "跨章连续阅读" to continuousChapters.label(),
        "左右翻页" to horizontalPageTurn.label(), "点击区域翻页" to tapPageTurn.label(), "翻页按钮" to showPageButtons.label(),
        "点击翻页高亮" to tapPageTurnFeedbackEnabled().label(),
        "章节末尾按钮" to showScrollPageButtons.label(), "上拉加载下一章" to pullToNextChapter.label(), "阅读进度条" to showProgressBar.label(),
        "底部阅读信息" to showReadingStatusBar.label(),
        "顶部阅读信息" to showTopReadingStatusBar.label(),
        "顶栏内容顺序" to resolvedTopReadingStatusItems.joinToString(" → ") { cc.novelia.app.data.model.ReaderStatusItems.labels.getValue(it) }.ifEmpty { "无" },
        "底栏内容顺序" to resolvedReadingStatusItems.joinToString(" → ") { cc.novelia.app.data.model.ReaderStatusItems.labels.getValue(it) }.ifEmpty { "无" },
        "列表与面板翻屏按钮" to showEInkScreenButtons.label(), "阅读时隐藏状态栏" to hideStatusBar.label(),
        "夜间阅读模式" to nightReading.label(),
        "屏幕亮度" to activeBrightness.let { when(it.mode) {
            "adaptive" -> "自适应 ${(it.minimum * 100).toInt()}%～${(it.maximum * 100).toInt()}% · 偏好 ${(it.adjustment * 100).toInt()}%"
            "manual" -> "${(it.level * 100).toInt()}%"
            else -> "跟随系统"
        } },
        "工具栏透明度" to "${(resolvedToolbarTransparency * 100).toInt()}%", "繁体显示" to traditional.label(),
        "朗读速度" to ReaderSettings.speechRateLabel(resolvedSpeechRate), "朗读定时停止" to ReaderSettings.speechTimerLabel(resolvedSpeechMinutes),
        "朗读语言" to when(speechLanguage) { "jp" -> "日文"; "zh" -> "中文"; else -> "随显示模式" },
        "连续听书" to speechContinueChapters.label(), "联网续章" to speechNetworkContinuation.label(),
        "自动预读后续章节" to "$prefetchChapters 章", "仅 Wi-Fi 自动预读" to prefetchWifiOnly.label()
    )
    fun differences(bookValues: Map<String, String>, defaultValues: Map<String, String>, prefix: String = "") =
        bookValues.mapNotNull { (label, value) -> defaultValues.getValue(label).takeIf { it != value }
            ?.let { ReaderSettingDifference(prefix + label, value, it) } }
    val current = differences(book.values(), defaults.values())
    val hasInactive = if(book.eInkMode) book.beforeEInk != null || defaults.beforeEInk != null
        else book.eInkPreferences != null || defaults.eInkPreferences != null
    val inactive = if(book.eInkMode == defaults.eInkMode && hasInactive) {
        val mode = !book.eInkMode
        differences(book.withEInkMode(mode).values(), defaults.withEInkMode(mode).values(),
            if(mode) "电子纸模式 · " else "普通模式 · ")
    } else emptyList()
    return current + inactive
}

private fun Boolean.label() = if(this) "开启" else "关闭"
