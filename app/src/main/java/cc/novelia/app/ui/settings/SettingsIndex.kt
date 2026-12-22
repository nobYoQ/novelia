package cc.novelia.app.ui.settings

import cc.novelia.app.data.model.ReaderSettings
import java.text.Normalizer

internal val preferenceTabs = listOf("常用", "翻页", "界面", "更多")
internal const val BOOK_SCOPE_KEY = "book-scope"
private val groupNames = mapOf("epub" to "EPUB 附加显示", "offline" to "离线预读", "layout" to "进阶排版", "speech" to "朗读")

internal data class SettingTarget(
    val key: String,
    val title: String,
    val aliases: String,
    val section: SettingsSection = SettingsSection.READING,
    val tab: Int? = null,
    val group: String = "",
) {
    private val categories = when {
        key == BOOK_SCOPE_KEY -> listOf("阅读偏好")
        tab == null -> listOf(section.title)
        else -> listOfNotNull(preferenceTabs[tab], groupNames[group])
    }
    val path = categories.joinToString(" › ")
    private val name = title.normalized()
    // 空格分隔独立别名，避免在两个词的交界处误命中。分类和分组只用于辅助检索。
    private val keywords = aliases.split(' ').map { it.normalized() }
    private val categoryNames = categories.map { it.normalized() }

    fun score(word: String): Int = when {
        name == word -> 10
        word in keywords -> 8
        name.startsWith(word) -> 7
        word in name -> 6
        keywords.any { word in it } -> 4
        categoryNames.any { word in it } -> 3
        name.containsInOrder(word) -> 2
        keywords.any { it.containsInOrder(word) } -> 1
        else -> 0
    }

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

private fun String.normalized() = Normalizer.normalize(this, Normalizer.Form.NFKC).lowercase().filter(Char::isLetterOrDigit)

private fun String.containsInOrder(word: String): Boolean {
    var index = 0
    for(char in this) if(char == word[index] && ++index == word.length) return true
    return false
}

private const val STATUS_ALIASES = "全屏 全屏阅读 沉浸式 沉浸模式 系统状态栏 隐藏通知栏 隐藏顶栏"
private const val EINK_ALIASES = "墨水屏 水墨屏 电子墨水 电子书阅读器 电纸书 E-Ink 按屏翻动 关闭滚动惯性"
private const val PAGING_BUTTON_ALIASES = "电子纸翻屏 墨水屏按钮 上一屏 下一屏 列表翻页按钮 面板翻页按钮"
private const val FONT_ALIASES = "导入字体 本机字体 自定义字体 安装字体 删除字体 切换字体 字体库 中文字体 日文字体 英文字体 字形 字重 字体粗细 粗体 斜体 无衬线 等宽 TTF OTF TTC"

internal val settingsIndex = listOf(
    SettingTarget("preferences", "默认阅读偏好",
        "阅读设置 阅读器设置 默认设置 全局阅读偏好 看书设置 阅读排版 字号 配色", SettingsSection.READING),
    SettingTarget("status", "阅读时隐藏状态栏", STATUS_ALIASES, SettingsSection.READING),
    SettingTarget("eink", "电子纸阅读模式", EINK_ALIASES, SettingsSection.READING),
    SettingTarget("paging-buttons", "列表与面板翻屏按钮", PAGING_BUTTON_ALIASES, SettingsSection.READING),
    SettingTarget("engine", "系统朗读引擎",
        "听书 TTS TTS引擎 MultiTTS 语音引擎 第三方引擎 语音合成 文字转语音 语音服务 发音人 音色 语音包 语音数据 试听", SettingsSection.READING),
    SettingTarget("notifications", "朗读通知", "听书通知 TTS通知 通知栏控制 播放通知 后台朗读 通知权限", SettingsSection.READING),

    SettingTarget("interface-font", "界面字体",
        "$FONT_ALIASES 应用字体 全局字体 UI字体 Nunito", SettingsSection.APPEARANCE),
    SettingTarget("fonts", "推荐字体", "下载字体 字体下载 字体包 源泉圆体TW 源柔黑体 Nunito", SettingsSection.APPEARANCE),
    SettingTarget("theme", "应用主题",
        "浅色 深色 黑白 跟随系统 暗色模式 深色模式 浅色模式 黑白模式 日间模式 暗黑模式 黑暗模式 亮色主题 外观主题 dark", SettingsSection.APPEARANCE),
    SettingTarget("custom", "自定义主题",
        "壁纸 自定义背景 图片背景 背景图片 主题色 主色 配色 底色遮罩 毛玻璃 图片模糊 顶栏模糊 底栏模糊 卡片不透明度 新建主题 编辑主题", SettingsSection.APPEARANCE),
    SettingTarget("black", "纯黑显示模式", "AMOLED OLED A屏黑 纯黑模式 纯黑背景 黑底 深色主题 夜间黑底", SettingsSection.APPEARANCE),
    SettingTarget("icon", "应用图标", "桌面图标 启动器图标 更换图标 切换图标 app图标 icon", SettingsSection.APPEARANCE),
    SettingTarget("sticker", "贴纸包", "贴纸集 表情包 我的贴纸 内置贴纸 自定义贴纸 sticker", SettingsSection.APPEARANCE),
    SettingTarget("motion", "减少动态效果",
        "动画 关闭动画 无动画 动效 减少动效 关闭动效 页面转场 过渡动画 输入框动画", SettingsSection.APPEARANCE),
    SettingTarget("corners", "圆角与直角",
        "形状 fuck圆角 取消圆角 去圆角 方角 卡片圆角 封面圆角 按钮圆角 弹窗圆角 直角元素", SettingsSection.APPEARANCE),
    SettingTarget("edge", "边缘工具栏",
        "悬浮球 浮动按钮 悬浮按钮 小圆点 边缘圆点 侧边栏 侧边工具栏 快捷入口 快捷操作 闲置半隐藏", SettingsSection.APPEARANCE),
    SettingTarget("clipboard", "剪贴板链接提示",
        "剪切板 复制链接 复制网址 链接识别 识别原站链接 粘贴板 自动识别链接", SettingsSection.APPEARANCE),
    SettingTarget("saved-page", "记住保存搜索的页码",
        "记住页码 记录页码 保存搜索页码 恢复搜索页 搜索进度 搜索翻页 搜索页数 上次搜索页", SettingsSection.APPEARANCE),

    SettingTarget("grid", "书架网格样式", "书架布局 书架样式 经典 完整封面 封面裁切 网格布局 宫格", SettingsSection.LIBRARY),
    SettingTarget("columns", "书架网格列数", "书架列数 每行本数 一行几本 网格密度 2列 3列 4列 两列 三列 四列", SettingsSection.LIBRARY),
    SettingTarget("resume", "点击书架列表直接续读",
        "继续阅读 点击续读 一键续读 书架打开方式 直接阅读 点封面 打开详情 从上次进度", SettingsSection.LIBRARY),
    SettingTarget("folder", "记住上次打开的收藏夹", "默认书架 默认收藏夹 上次书架 记住书架 记忆分组 恢复收藏夹 书架分区", SettingsSection.LIBRARY),
    SettingTarget("reading-status", "自动记录阅读状态",
        "自动管理 在读 读完 已读 自动标记 阅读状态自动更新 将已有书籍恢复自动管理", SettingsSection.LIBRARY),
    SettingTarget("updates", "书架更新提醒", "追更 追更通知 更新通知 新章提醒 新章节通知 书籍更新 小说更新 检查书架更新", SettingsSection.LIBRARY),
    SettingTarget("local", "云端收藏同时保存到本地",
        "同步收藏夹 云端同步到本地 云端转本地 云端收藏同步 本地副本 自动保存到本地", SettingsSection.LIBRARY),
    SettingTarget("cloud", "本地收藏同时保存到云端",
        "同步收藏夹 本地同步到云端 本地转云端 本地收藏同步 上传收藏 自动保存到云端", SettingsSection.LIBRARY),
    SettingTarget("concurrent", "同时下载的书籍数",
        "并发下载 下载并发数 下载数量 下载上限 同时下载几本 下载线程 多任务下载", SettingsSection.LIBRARY),
    SettingTarget("wifi", "仅在 Wi-Fi 下载", "WiFi下载 仅无线网络 流量下载 移动数据 蜂窝网络 非计费网络 WLAN", SettingsSection.LIBRARY),
    SettingTarget("delete-download", "导入书架后删除下载", "自动清理文件 清理下载 导入后删除 下载文件 下载任务", SettingsSection.LIBRARY),
    SettingTarget("delete-local", "移出书架时删除本地副本",
        "自动清理文件 移除书籍 删除本地文件 删除副本 移出后删除 删除导入副本", SettingsSection.LIBRARY),

    SettingTarget("account-status", "同步状态",
        "原站账号同步 账户同步 待同步操作 同步失败 同步记录 立即重试 手动同步 重新登录", SettingsSection.NETWORK),
    SettingTarget("automatic-sync", "联网自动同步", "自动重试 进度同步 同步阅读进度 收藏同步 同步收藏 自动上传进度", SettingsSection.NETWORK),
    SettingTarget("login-protection", "使用 Android Keystore 保护登录凭据",
        "登录失败 登录保护 凭证加密 登录凭证 密钥存储 登录令牌 账号安全 明文存储", SettingsSection.NETWORK),
    SettingTarget("webdav", "WebDAV 多设备同步",
        "坚果云 云备份 网盘 云盘 云同步 跨设备同步 同步服务器 服务器地址 同步目录 同步内容 同步冲突 后台检查间隔 同步书签 同步笔记", SettingsSection.NETWORK),
    SettingTarget("book-source", "书源与线路",
        "书源线路 换源 切换书源 切换线路 反代镜像 原站直连 镜像站 XKVI 反向代理", SettingsSection.NETWORK),
    SettingTarget("ech", "启用 ECH", "加密握手 加密连接 握手加密 加密DNS TLS", SettingsSection.NETWORK),
    SettingTarget("network-diagnostics", "网络诊断与日志",
        "连接诊断 网络检测 连接检查 检查连接 连不上 连接失败 网络异常 问题日志 记录日志 导出日志 ECH诊断", SettingsSection.NETWORK),
    SettingTarget("app-updates", "启动时检查应用更新",
        "检查更新 版本更新 自动更新 自动检查更新 新版本 应用升级 版本升级 软件更新 启动检查", SettingsSection.NETWORK),

    SettingTarget("blocked", "屏蔽管理",
        "黑名单 屏蔽名单 拉黑 取消屏蔽 解除屏蔽 屏蔽作者 屏蔽用户 屏蔽作品 屏蔽标签 屏蔽小说 标签过滤", SettingsSection.CONTENT),
    SettingTarget("hide-local", "屏蔽本地已收藏书籍",
        "过滤书架 隐藏已收藏 过滤已收藏 本地收藏过滤 隐藏本地收藏 屏蔽已收藏", SettingsSection.CONTENT),
    SettingTarget("hide-cloud", "屏蔽云端已收藏书籍",
        "过滤书架 隐藏已收藏 过滤已收藏 云端收藏过滤 隐藏云端收藏 屏蔽已收藏", SettingsSection.CONTENT),
    SettingTarget("comments", "隐藏小说评论", "屏蔽评论 关闭评论 隐藏评论 不看评论 书评 小说评论区", SettingsSection.CONTENT),
    SettingTarget("unavailable", "不显示已删除或已隐藏的评论",
        "过滤评论 已删除评论 隐藏无效评论 隐藏已删除评论 已屏蔽评论 过滤回复 论坛评论", SettingsSection.CONTENT),

    SettingTarget("tags", "标签库与分类",
        "标签管理 标签分类 关键词库 关键字库 标签词典 标签翻译 中文译名 自定义分类 tag", SettingsSection.KEYWORDS),
    SettingTarget("limit", "标签库容量", "标签数量上限 标签上限 标签数量限制 最多保存的标签数 词库容量 标签不限量", SettingsSection.KEYWORDS),
    SettingTarget("transfer", "标签库导入与导出",
        "导入标签库 导出标签库 合并标签库 标签迁移 词库迁移 词表导入 词表导出", SettingsSection.KEYWORDS),

    SettingTarget("chapters", "书籍章节缓存", "章节缓存管理 按书清理 单本清理 清理章节缓存 缓存章节 缓存大小 占用空间", SettingsSection.STORAGE),
    SettingTarget("cache", "阅读与图片缓存",
        "清缓存 清理缓存 清空缓存 清除缓存 删除缓存 图片清理 清理图片 释放空间 缓存大小 存储空间", SettingsSection.STORAGE),
    SettingTarget("backup", "备份与恢复阅读资料",
        "书库备份 本地备份 数据备份 恢复备份 资料迁移 换机 迁移书架 阅读进度 书签 笔记 本地小说 ZIP", SettingsSection.STORAGE),
    SettingTarget("export", "导出普通设置", "导出设置 设置导出 备份设置 设置备份 导出配置 导出偏好 JSON", SettingsSection.STORAGE),
    SettingTarget("import", "导入普通设置", "导入设置 设置导入 恢复设置 设置恢复 导入配置 导入偏好 JSON", SettingsSection.STORAGE),
    SettingTarget("uninstall", "卸载时保留应用数据", "卸载保留数据 重装应用 重新安装 数据保留 数据迁移", SettingsSection.STORAGE),
    SettingTarget("data", "本地数据", "小说文件 本地存储 数据保存位置 书签 文件权限 存储权限 文件选择器", SettingsSection.STORAGE),

    SettingTarget(BOOK_SCOPE_KEY, "仅应用于这本书", "本书偏好 单书设置 单书偏好 仅修改本书 本书设置 独立设置 跟随默认 恢复默认设置"),
    SettingTarget("language", "显示语言",
        "中文 日文 日语 中日 日中 中日对照 日中对照 中日双语 双语对照 双语模式 原文 译文 只看原文 只看译文 原文对照 语言切换", tab = 0),
    SettingTarget("translation", "优先译文",
        "翻译 翻译引擎 翻译源 机翻 优先翻译 翻译优先级 译文顺序 默认译文 Sakura 樱花 GPT ChatGPT 有道 Youdao", tab = 0),
    SettingTarget("parallel", "并列展示译文", "多译文 多种译文 多种翻译 多个翻译 译文对比 并排翻译 同时显示译文 多引擎", tab = 0),
    SettingTarget("auto-refresh-translations", "自动刷新译文",
        "原站译文更新 自动更新译文 翻译更新 刷新翻译 译文刷新 自动更新翻译 联网刷新当前章", tab = 0),
    SettingTarget("traditional", "繁体显示", "简体 简繁转换 繁简转换 简转繁 繁转简 简体转繁体 繁體中文 簡體中文", tab = 0),
    SettingTarget("font-size", "字号", "字体大小 文字大小 正文字号 字体尺寸 大字 调大字体 放大文字 缩小文字", tab = 0),
    SettingTarget("font", "阅读字体", "$FONT_ALIASES 正文字体 跟随界面", tab = 0),
    SettingTarget("reader-theme", "阅读主题",
        "阅读配色 跟随应用 纸张 浅色模式 深色模式 黑白模式 自定义配色 阅读背景 阅读器背景 背景颜色 字体颜色 文字颜色 正文颜色 字色 底色 工具栏颜色 取色盘 黑底白字 白底黑字", tab = 0),
    SettingTarget("line", "行距", "行间距 行高 行间隔 行间空白 文字行距", tab = 0),
    SettingTarget("letter", "字距", "字间距 字符间距 文字间距 字间隔 字体间距", tab = 0),
    SettingTarget("paragraph", "段距", "段间距 段落间距 段落间隔 段落间空行 段落空白 段落距离", tab = 0),
    SettingTarget("night", "夜间预设", "夜间阅读 夜间模式 夜间亮度 夜间配色 编辑夜间预设 夜间字体 夜间排版 夜间主题 夜读模式 晚上模式", tab = 0),

    SettingTarget("reader-eink", "电子纸阅读模式", EINK_ALIASES, tab = 1),
    SettingTarget("pagination", "分页模式",
        "翻页 翻页方式 翻页模式 分页方式 连续滚动 滚动 滚动模式 上下滚动 上下滑动 上下翻页 竖向滚动 横向分页 固定分页 行带分页 按行对齐 纵向滚动", tab = 1),
    SettingTarget("horizontal", "左右翻页", "滑动翻页 左右滑动 横向滑动 左滑翻页 右滑翻页 横向翻页", tab = 1),
    SettingTarget("direction", "翻页方向", "从左到右 从右到左 从右向左 从左向右 反向翻页 左翻 右翻 漫画模式 日式翻页 RTL LTR", tab = 1),
    SettingTarget("dual", "宽屏双页", "双页 双栏 分栏 分屏阅读 并排显示两页 横屏双页 平板双页 双页模式 左右两页", tab = 1),
    SettingTarget("dual-width", "双页最小宽度", "双页宽度 双栏宽度 最小屏宽 双页阈值 平板 折叠屏", tab = 1),
    SettingTarget("partial", "显示底部不完整行", "行带分页 半行 半截字 残行 底部截断 不完整文字 局部行 完整行", tab = 1),
    SettingTarget("continuous", "跨章连续阅读", "自动加载下一章 自动下一章 连续章节 无缝切章 自动切章 自动跳章 连续滚动跨章", tab = 1),
    SettingTarget("pull", "上拉加载下一章", "上拉下一章 上滑切章 上拉换章 上滑下一章 下拉 松手进入下一章", tab = 1),
    SettingTarget("buttons", "章节末尾按钮", "章末按钮 下一章按钮 下一分卷 返回目录 章节切换按钮", tab = 1),
    SettingTarget("tap", "点击区域翻页",
        "点击翻页 点按翻页 触屏翻页 点击分区 单击 双击 手势 热区 九宫格 点击动作 触摸区域 配置点击区域 编辑点击区域 点击分区教程", tab = 1),
    SettingTarget("tap-highlight", "点击翻页高亮", "触控反馈 点击反馈 翻页反馈 点击高亮 点击区域提示 翻页闪烁", tab = 1),
    SettingTarget("page-buttons", "显示翻页按钮", "翻页键 上一页 下一页 上一屏 下一屏 正文翻页按钮 翻页按键", tab = 1),
    SettingTarget("reader-paging-buttons", "列表与面板翻屏按钮", PAGING_BUTTON_ALIASES, tab = 1),
    SettingTarget("volume", "音量键翻页", "音量按键 音量键控制 音量翻页 物理按键 实体键翻页 音量加减 音量上下键 侧键翻页", tab = 1),

    SettingTarget("orientation", "阅读方向", "横屏 竖屏 横竖屏 屏幕方向 屏幕旋转 自动旋转 锁定方向 锁定横屏 锁定竖屏 跟随系统", tab = 2),
    SettingTarget("awake", "屏幕常亮", "保持常亮 一直亮屏 不息屏 不熄屏 防止息屏 防止锁屏 不锁屏 不黑屏 屏幕不灭", tab = 2),
    SettingTarget("brightness", "阅读亮度",
        "屏幕亮度 自动亮度 手动亮度 跟随系统 系统亮度 亮度调节 调节方式 自动调节亮度 自动调节范围 自适应亮度 舒适亮度 备用亮度 最低亮度 最高亮度 亮度上下限 偏暗 偏亮 环境光 光线传感器 护眼", tab = 2),
    SettingTarget("toc", "宽屏显示目录", "宽屏目录 常驻目录 侧边目录 目录侧栏 平板目录 横屏目录 侧边栏", tab = 2),
    SettingTarget("unlisted", "显示原书目录之外的条目", "EPUB目录 额外条目 额外章节 目录外 显示隐藏章节 未收录章节 插图 正文续页", tab = 2),
    SettingTarget("reading-order", "按实际阅读顺序排序", "EPUB目录 目录排序 章节排序 目录顺序 原书顺序 阅读顺序 章节顺序", tab = 2),
    SettingTarget("bars", "顶部与底部阅读信息",
        "顶部阅读信息 底部阅读信息 顶栏内容与顺序 底栏内容与顺序 页眉 页脚 信息栏 显示时间 时钟 显示电量 电池 书名 章节名 页码 本章页码 本章页数 本章进度 百分比 拖动排序", tab = 2),
    SettingTarget("reader-status", "阅读时隐藏状态栏", STATUS_ALIASES, tab = 2),
    SettingTarget("progress", "阅读进度条", "进度滑条 进度滑块 章节进度条 进度条跳转 拖动进度 快速跳转", tab = 2),
    SettingTarget("toolbar", "工具栏透明度", "工具栏背景 工具栏不透明度 工具栏外观 透明工具栏 菜单栏透明度", tab = 2),

    SettingTarget("ruby", "显示假名注音",
        "日语读音 汉字读音 日文注音 振假名 假名标注 ruby furigana EPUB注音", tab = 3, group = "epub"),
    SettingTarget("note", "点击脚注弹窗", "脚注 注脚 注释 尾注 脚注引用 脚注弹出 EPUB脚注 footnote", tab = 3, group = "epub"),
    SettingTarget("styles", "显示原书强调样式", "原书样式 加粗 斜体 下划线 删除线 富文本 EPUB样式", tab = 3, group = "epub"),
    SettingTarget("reference-marks", "正文词条速查",
        "人名 人物 角色 术语表 名词解释 别名 词条标记 词条高亮 点击查词 轻点查看简介 词条卡片 人物简介", tab = 3),
    SettingTarget("replace", "本书文字替换", "文字替换 文本替换 词句替换 词语替换 替换规则 替换文字 查找替换 替换词 纠错 修正错别字", tab = 3),
    SettingTarget("prefetch", "自动预读后续章节",
        "预加载 提前加载 提前缓存 自动缓存 章节预读 预读章数 预读数量 预下载 离线缓存 缓存下一章", tab = 3, group = "offline"),
    SettingTarget("prefetch-wifi", "仅 Wi-Fi 自动预读",
        "WiFi预读 无线网络 流量预读 移动数据 蜂窝网络 WLAN 预读网络限制", tab = 3, group = "offline"),
    SettingTarget("width", "内容宽度", "正文宽度 文字宽度 阅读宽度 页面宽度 版心宽度 最大宽度", tab = 3, group = "layout"),
    SettingTarget("margin-x", "左右页边距", "左右边距 水平边距 横向边距 左右留白 横向留白 左边距 右边距", tab = 3, group = "layout"),
    SettingTarget("margin-y", "上下页边距",
        "上下边距 垂直边距 纵向边距 上下留白 纵向留白 上边距 下边距 顶部留白 底部留白", tab = 3, group = "layout"),
    SettingTarget("alpha", "辅文本不透明度",
        "双语透明度 辅文本透明度 译文透明度 原文透明度 副文本透明度 辅助文字透明度 文字淡化", tab = 3, group = "layout"),
    SettingTarget("indent", "首行缩进", "段首空格 段落缩进 首行空格 首行空两格 段首缩进 空两格 缩进格数 缩进大小", tab = 3, group = "layout"),
    SettingTarget("underline", "辅文本下划线", "双语对照 双语下划线 译文下划线 原文下划线 副文本下划线", tab = 3, group = "layout"),
    SettingTarget("speech-language", "朗读语言",
        "听书语言 TTS语言 语音语言 中文朗读 日文朗读 日语朗读 普通话 随显示模式", tab = 3, group = "speech"),
    SettingTarget("continue", "连续听书",
        "连续朗读 自动续章 听书自动下一章 朗读自动下一章 跨章朗读 连播 连续播放 TTS连读", tab = 3, group = "speech"),
    SettingTarget("speech-net", "允许联网续章",
        "连续听书 联网朗读 在线听书 网络续章 听书流量 联网下一章 TTS联网", tab = 3, group = "speech"),
    SettingTarget("speed", "朗读速度",
        "语速 倍速 听书速度 听书语速 朗读语速 听书倍速 朗读倍速 语音速度 播放速度 TTS语速 TTS速度 加速朗读", tab = 3, group = "speech"),
    SettingTarget("sleep", "朗读定时停止",
        "睡眠定时器 睡眠计时 定时关闭 定时暂停 定时结束 听书定时 朗读时长 倒计时 TTS定时 不限时 取消定时 15分钟 30分钟 60分钟", tab = 3, group = "speech"),
)

internal fun findSettings(
    query: String, readerOnly: Boolean = false, replacements: Boolean = false,
    unlisted: Boolean = false, readingOrder: Boolean = false, bookOpen: Boolean = false,
): List<SettingTarget> {
    val words = query.split(' ', '　', '\t', '\n', '\r').map { it.normalized() }.filter { it.isNotEmpty() }
    if(query.isNotBlank() && words.isEmpty()) return emptyList()
    return settingsIndex.mapNotNull { entry ->
        val available = when(entry.key) {
            BOOK_SCOPE_KEY -> readerOnly && bookOpen
            "replace" -> replacements
            "unlisted" -> unlisted
            "reading-order" -> readingOrder
            else -> !readerOnly || entry.tab != null
        }
        if(!available) return@mapNotNull null
        var score = 0
        for(word in words) {
            val match = entry.score(word)
            if(match == 0) return@mapNotNull null
            score += match
        }
        entry to score
    }.sortedByDescending { it.second }.map { it.first }
}
