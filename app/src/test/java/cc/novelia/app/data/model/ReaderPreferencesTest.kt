package cc.novelia.app.data.model

import cc.novelia.app.data.storage.appJson
import cc.novelia.app.reader.ReaderTapAction
import cc.novelia.app.reader.ReaderTapZoneMap
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ReaderPreferencesTest {
    @Test fun resetCountsDistinctRulesAcrossActiveAndDormantModesEvenWhenDisabled() {
        assertEquals(0, ReaderSettings().bookReplacementCount())
        val regular = ReaderSettings(textReplacements = mapOf("甲" to "乙"), textReplacementsEnabled = false)
        val eink = regular.withEInkMode(true)
        assertEquals(1, eink.bookReplacementCount())
        assertEquals(1, eink.copy(textReplacements = emptyMap()).bookReplacementCount())
        val both = eink.copy(textReplacements = mapOf("甲" to "丙", "丁" to "戊")).withEInkMode(false)
        assertEquals(3, both.bookReplacementCount())
    }

    @Test fun translationRefreshDefaultsOnAndPreservesBookAndModeChoices() {
        val defaults = appJson.decodeFromString<ReaderSettings>("{}")
        assertTrue(defaults.autoRefreshTranslations)
        val manual = defaults.copy(autoRefreshTranslations = false)
        val book = manual.withEInkMode(true).copy(autoRefreshTranslations = true).withEInkMode(false)
        val state = LibraryState(reader = defaults, bookSettings = mapOf("syosetu/example" to book))
        val restored = appJson.decodeFromString<LibraryState>(appJson.encodeToString(state))
        val custom = restored.bookSettings.getValue("syosetu/example")
        assertTrue(restored.reader.autoRefreshTranslations)
        assertFalse(custom.autoRefreshTranslations)
        assertTrue(custom.withEInkMode(true).autoRefreshTranslations)
        assertEquals("自动刷新译文", cc.novelia.app.reader.readerSettingsDifferences(manual, defaults).single().label)
        val backup = SettingsBackup(reader = manual)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
    }

    @Test fun speechRatesKeepBothEndpointsAndTwoDecimalLabels() {
        assertEquals(.25f, ReaderSettings.resolveSpeechRate(.1f), 0f)
        assertEquals(4f, ReaderSettings.resolveSpeechRate(5f), 0f)
        assertEquals(1f, ReaderSettings.resolveSpeechRate(Float.NaN), 0f)
        assertEquals(1f, ReaderSettings().resolvedSpeechRate, 0f)
        val options = ReaderSettings.SPEECH_RATE_OPTIONS
        assertEquals(.25f, options.first(), 0f)
        assertEquals(4f, options.last(), 0f)
        assertTrue(options.zipWithNext().all { (a, b) -> a < b })
        for((rate, label) in listOf(.25f to "0.25×", .9f to "0.9×", 1.25f to "1.25×", 4f to "4×")) {
            assertEquals(rate, ReaderSettings.resolveSpeechRate(rate), 0f)
            assertEquals(label, ReaderSettings.speechRateLabel(rate))
        }
    }

    @Test fun pageDirectionsAreIndependentAcrossPaginationModesAndReadingProfiles() {
        val legacy = appJson.decodeFromString<ReaderSettings>("""{"paginationMode":"auto"}""")
        assertFalse(legacy.rightToLeftPageTurn)
        val normal = legacy.copy(horizontalRightToLeft = true)
        assertTrue(normal.rightToLeftPageTurn)
        assertFalse(normal.withPaginationMode("row").rightToLeftPageTurn)
        assertFalse(normal.withPaginationMode("scroll").rightToLeftPageTurn)
        val ink = normal.withEInkMode(true).withPaginationMode("row")
            .copy(horizontalRightToLeft = false, rowRightToLeft = true)
        val saved = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(SettingsBackup(reader = ink)))
        val restored = requireNotNull(saved.reader)
        assertTrue(restored.rightToLeftPageTurn)
        assertFalse(restored.withPaginationMode("auto").rightToLeftPageTurn)
        val regular = restored.withEInkMode(false)
        assertTrue(regular.rightToLeftPageTurn)
        assertFalse(regular.withPaginationMode("row").rightToLeftPageTurn)
        assertTrue(regular.withEInkMode(true).rightToLeftPageTurn)
    }

    @Test fun defaultTapZonesFollowPageDirectionWithoutMovingCustomizedZones() {
        val normal = ReaderSettings(paginationMode = "auto")
        val rtl = normal.copy(horizontalRightToLeft = true)
        assertEquals(ReaderTapAction.PreviousPage, normal.resolvedTapZoneMap.singleAt(0, 1))
        assertEquals(ReaderTapAction.NextPage, rtl.resolvedTapZoneMap.singleAt(0, 1))
        assertEquals(ReaderTapAction.PreviousPage, rtl.resolvedTapZoneMap.singleAt(2, 1))
        assertEquals(ReaderTapAction.PreviousPage, rtl.resolvedTapZoneMap.singleAt(1, 0))
        assertEquals(ReaderTapAction.NextPage, rtl.resolvedTapZoneMap.singleAt(1, 2))
        assertEquals(ReaderTapAction.Menu, rtl.resolvedTapZoneMap.singleAt(1, 1))
        assertEquals(rtl.resolvedTapZoneMap, rtl.copy(tapZoneMap = ReaderTapZoneMap.encode(ReaderTapZoneMap.Default)).resolvedTapZoneMap)
        val edited = normal.resolvedTapZoneMap.withAction(0, 1, false, ReaderTapAction.Navigate)
        assertEquals(edited, rtl.withTapZoneMap(edited).resolvedTapZoneMap)
        assertEquals("", rtl.withTapZoneMap(rtl.defaultTapZoneMap).tapZoneMap)
    }

    @Test fun readingModesRestoreIndependentConfigurationsAfterBackupAndRepeatedSwitches() {
        val normal = ReaderSettings(fontSize = 21f, theme = "dark", toolbarTransparency = .6f,
            fontFamily = "serif", lineHeight = 1.4f, tapPageTurn = true, hideStatusBar = true)
        val firstEInk = normal.withEInkMode(true)
        assertEquals(0f, firstEInk.toolbarTransparency, 0f)
        assertEquals(normal.fontSize, firstEInk.fontSize, 0f)
        val ink = firstEInk.copy(mode = "jp", engines = normal.engines.reversed(), parallel = true,
            fontSize = 26f, lineHeight = 2f, weight = true, width = 500f, indent = false,
            theme = "custom", secondaryAlpha = .8f, underline = true, keepScreenOn = true,
            volumeKeys = false, paged = true, monochrome = true, scrollPageTurn = false,
            horizontalPageTurn = false, brightness = .5f, speechRate = 1.5f, speechMinutes = 60,
            traditional = true, speechLanguage = "jp", paginationMode = "scroll", showPageButtons = false,
            toolbarTransparency = .1f, prefetchChapters = 5, prefetchWifiOnly = false,
            paragraphSpacing = 16f, showScrollPageButtons = false, showProgressBar = false,
            showReadingStatusBar = false, speechContinueChapters = false, speechNetworkContinuation = false,
            showEInkScreenButtons = false, hideStatusBar = false, tapPageTurn = false, tapZoneMap = "custom-test-map",
            customColors = ReaderCustomColors(0x111111, 0xEEEEEE, 0xCCCCCC), fontFamily = "custom",
            customFont = ReaderCustomFont("a".repeat(64), "测试字体"), horizontalMargin = 32f, verticalMargin = 24f,
            showWideToc = false, orientation = "portrait", autoReadSpeed = 30f, autoReadIntervalSeconds = 25,
            textReplacements = mapOf("原文" to "替换"), textReplacementsEnabled = false,
            readingStatusItems = listOf("time"), showTopReadingStatusBar = true, topReadingStatusItems = listOf("book", "pages"),
            showEpubRuby = false, epubFootnotePopup = false, showEpubStyles = false)
        fun ReaderSettings.active() = copy(beforeEInk = null, eInkPreferences = null)
        val saved = LibraryState(reader = ink, bookSettings = mapOf("local/book" to normal.withEInkMode(true).copy(fontSize = 30f)))
        val restored = appJson.decodeFromString<LibraryState>(appJson.encodeToString(saved))
        var regular = restored.reader.withEInkMode(false)
        assertEquals(normal, regular.active())
        repeat(3) {
            val eInk = regular.withEInkMode(true)
            assertEquals(ink.active(), eInk.active())
            regular = eInk.withEInkMode(false)
            assertEquals(normal, regular.active())
        }
        val changedNormal = regular.copy(fontSize = 17f, theme = "light", toolbarTransparency = .8f)
        assertEquals(ink.active(), changedNormal.withEInkMode(true).active())
        assertEquals(changedNormal.active(), changedNormal.withEInkMode(true).withEInkMode(false).active())
        assertEquals(30f, restored.bookSettings.getValue("local/book").fontSize, 0f)
        assertEquals(normal.fontSize, restored.bookSettings.getValue("local/book").withEInkMode(false).fontSize, 0f)
    }

    @Test fun legacyModesInheritUnrecordedPreferencesAndDefaultToOpaqueEInkToolbars() {
        assertEquals(0f, appJson.decodeFromString<ReaderSettings>("""{"eInkMode":true}""").toolbarTransparency, 0f)
        assertEquals(.6f, appJson.decodeFromString<ReaderSettings>("""{"eInkMode":true,"toolbarTransparency":0.6}""").toolbarTransparency, 0f)
        val legacy = appJson.decodeFromString<ReaderSettings>("""{"fontSize":23,"theme":"dark","toolbarTransparency":0.6,"eInkPreferences":{"paginationMode":"auto","showPageButtons":true}}""")
        val ink = legacy.withEInkMode(true)
        assertEquals(23f, ink.fontSize, 0f)
        assertEquals("dark", ink.theme)
        assertEquals(0f, ink.toolbarTransparency, 0f)
        assertEquals(.6f, ink.withEInkMode(false).toolbarTransparency, 0f)
        assertFalse(ink.copy(beforeEInk = ink.beforeEInk?.copy(toolbarTransparency = 2f)).validToolbarTransparency)
    }

    @Test fun perBookDifferencesIncludeIndependentlySavedInactiveMode() {
        val defaults = ReaderSettings().withEInkMode(true).withEInkMode(false)
        val book = defaults.withEInkMode(true).copy(fontSize = 27f).withEInkMode(false)
        val differences = cc.novelia.app.reader.readerSettingsDifferences(book, defaults)
        assertEquals("电子纸模式 · 字号", differences.single().label)
        assertEquals("27.0 sp", differences.single().book)
    }

    @Test fun referenceMarksDefaultOnAndPreserveExplicitChoicesWithoutChangingTextAnchors() {
        val defaults = appJson.decodeFromString<ReaderSettings>("{}")
        assertTrue(defaults.showReferenceMarks)
        val custom = defaults.copy(showReferenceMarks = false)
        val state = LibraryState(reader = defaults, bookSettings = mapOf("local/book" to custom))
        assertEquals(state, appJson.decodeFromString<LibraryState>(appJson.encodeToString(state)))
        assertFalse(custom.withEInkMode(true).withEInkMode(false).showReferenceMarks)
        assertEquals("正文词条速查", cc.novelia.app.reader.readerSettingsDifferences(custom, defaults).single().label)
        assertEquals(cc.novelia.app.data.webdav.WebDavProjection.anchorSource(defaults),
            cc.novelia.app.data.webdav.WebDavProjection.anchorSource(custom))
    }

    @Test fun epubDisplaySwitchesPersistIndependentlyInDefaultsBookOverridesAndBackups() {
        val defaults = appJson.decodeFromString<ReaderSettings>("{}")
        assertTrue(defaults.showEpubRuby && defaults.epubFootnotePopup && defaults.showEpubStyles)
        val custom = defaults.copy(showEpubRuby = false, epubFootnotePopup = false, showEpubStyles = false)
        val state = LibraryState(reader = defaults, bookSettings = mapOf("local/book" to custom))
        assertEquals(state, appJson.decodeFromString<LibraryState>(appJson.encodeToString(state)))
        val backup = SettingsBackup(reader = custom)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        val restored = custom.withEInkMode(true).withEInkMode(false)
        assertFalse(restored.showEpubRuby || restored.epubFootnotePopup || restored.showEpubStyles)
        assertEquals(setOf("显示假名注音", "点击脚注弹窗", "显示原书强调样式"),
            cc.novelia.app.reader.readerSettingsDifferences(custom, defaults).map { it.label }.toSet())
        assertEquals(cc.novelia.app.data.webdav.WebDavProjection.anchorSource(defaults),
            cc.novelia.app.data.webdav.WebDavProjection.anchorSource(custom))
    }
    @Test fun orientationDefaultsToSystemAndSurvivesBookOverridesBackupAndEInk() {
        assertEquals("system", appJson.decodeFromString<ReaderSettings>("{}").orientation)
        val settings = ReaderSettings(orientation = "landscape")
        val state = LibraryState(bookSettings = mapOf("local/book" to settings))
        assertEquals(state, appJson.decodeFromString<LibraryState>(appJson.encodeToString(state)))
        assertEquals("landscape", settings.withEInkMode(true).withEInkMode(false).orientation)
        assertEquals("system", settings.copy(orientation = "invalid").resolvedOrientation)
    }
    @Test fun marginsAndSidebarUseDefaultsAndSurvivePerBookBackupsAndEInk() {
        val old = appJson.decodeFromString<ReaderSettings>("{}")
        assertEquals(24f, old.horizontalMargin)
        assertEquals(0f, old.verticalMargin)
        assertTrue(old.showWideToc)
        val custom = old.copy(horizontalMargin = 0f, verticalMargin = 48f, showWideToc = false)
        val state = LibraryState(reader = old, bookSettings = mapOf("local/book" to custom))
        assertEquals(state, appJson.decodeFromString<LibraryState>(appJson.encodeToString(state)))
        assertEquals(SettingsBackup(reader = custom), appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(SettingsBackup(reader = custom))))
        assertEquals(custom, custom.withEInkMode(true).withEInkMode(false).copy(beforeEInk = custom.beforeEInk, eInkPreferences = custom.eInkPreferences))
        assertEquals(24f, custom.copy(horizontalMargin = Float.NaN).resolvedHorizontalMargin)
        assertEquals(64f, custom.copy(verticalMargin = 100f).resolvedVerticalMargin)
    }
    @Test fun readingStatusBarDefaultsOnAndPersistsIndependentlyAcrossProfilesAndBackups() {
        assertTrue(appJson.decodeFromString<ReaderSettings>("{}").showReadingStatusBar)
        assertTrue(appJson.decodeFromString<ReaderSettings>("""{"paginationMode":"auto"}""").showReadingStatusBar)
        val hidden = ReaderSettings(showReadingStatusBar = false)
        assertTrue(hidden.showProgressBar)
        assertFalse(hidden.withPaginationMode("auto").withPaginationMode("scroll").showReadingStatusBar)
        assertFalse(hidden.withEInkMode(true).withEInkMode(false).showReadingStatusBar)
        val backup = SettingsBackup(reader = hidden)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        val library = LibraryState(reader = ReaderSettings(), bookSettings = mapOf("local/book" to hidden))
        val restored = appJson.decodeFromString<LibraryState>(appJson.encodeToString(library))
        assertTrue(restored.reader.showReadingStatusBar)
        assertFalse(restored.bookSettings.getValue("local/book").showReadingStatusBar)
    }

    @Test fun tapTutorialAcknowledgementMigratesAndPersistsOutsideBookPreferences() {
        assertFalse(appJson.decodeFromString<LibraryState>("{}").readerTapTutorialSeen)
        val library = LibraryState(readerTapTutorialSeen = true, reader = ReaderSettings(tapPageTurn = true),
            bookSettings = mapOf("local/book" to ReaderSettings(tapPageTurn = false)))
        val restored = appJson.decodeFromString<LibraryState>(appJson.encodeToString(library))
        assertEquals(library, restored)
        assertTrue(restored.copy(reader = restored.reader.withEInkMode(true).copy(tapPageTurn = false), bookSettings = emptyMap()).readerTapTutorialSeen)
    }

    @Test fun tapPageTurnDefaultsOffAndSurvivesModesBackupsAndBookOverrides() {
        assertFalse(appJson.decodeFromString<ReaderSettings>("{}").tapPageTurn)
        assertFalse(appJson.decodeFromString<ReaderSettings>("""{"eInkMode":true}""").tapPageTurn)
        val settings = ReaderSettings(tapPageTurn = true)
        val paged = settings.withPaginationMode("auto")
        assertTrue(paged.tapPageTurn)
        assertFalse(paged.scrollPageTurn)
        assertFalse(paged.horizontalPageTurn)
        assertTrue(paged.withPaginationMode("scroll").tapPageTurn)
        assertTrue(settings.withEInkMode(true).withEInkMode(false).tapPageTurn)
        assertTrue(settings.withEInkMode(true).copy(tapPageTurn = false).withEInkMode(false).tapPageTurn)
        val backup = SettingsBackup(reader = settings)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        val library = LibraryState(reader = ReaderSettings(), bookSettings = mapOf("local/book" to settings))
        assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
    }

    @Test fun hiddenStatusBarAndScreenButtonsRemainIndependentAcrossProfilesAndBackups() {
        val legacy = appJson.decodeFromString<ReaderSettings>("{}")
        assertTrue(legacy.showEInkScreenButtons)
        assertFalse(legacy.hideStatusBar)
        val custom = ReaderSettings(hideStatusBar = true, showEInkScreenButtons = false).withEInkMode(true).copy(showPageButtons = false)
        val backup = SettingsBackup(reader = custom)
        val restored = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)).reader
        assertFalse(restored.showPageButtons)
        assertFalse(restored.showEInkScreenButtons)
        assertTrue(restored.hideStatusBar)
        val toggled = restored.withEInkMode(false).withEInkMode(true)
        assertFalse(toggled.showPageButtons)
        assertFalse(toggled.showEInkScreenButtons)
        assertTrue(toggled.hideStatusBar)
        val library = LibraryState(reader = legacy, bookSettings = mapOf("local/book" to restored))
        assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
    }

    @Test fun progressBarDefaultsRemainCompatibleAndItsSwitchSurvivesBackupAndEInkChanges() {
        assertTrue(appJson.decodeFromString<ReaderSettings>("{}").showProgressBar)
        val hidden = ReaderSettings(showProgressBar = false)
        assertFalse(hidden.withPaginationMode("auto").showProgressBar)
        assertFalse(hidden.withEInkMode(true).withEInkMode(false).showProgressBar)
        val backup = SettingsBackup(reader = hidden)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        val library = LibraryState(reader = ReaderSettings(), bookSettings = mapOf("local/book" to hidden))
        val restored = appJson.decodeFromString<LibraryState>(appJson.encodeToString(library))
        assertTrue(restored.reader.showProgressBar)
        assertFalse(restored.bookSettings.getValue("local/book").showProgressBar)
    }

    @Test fun halfLineHeightSurvivesSettingsBackupsAndPerBookOverrides() {
        val settings = ReaderSettings(lineHeight = .5f)
        val library = LibraryState(reader = settings, bookSettings = mapOf("local/book" to settings))
        assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
        val backup = SettingsBackup(reader = settings)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        assertEquals(.5f, settings.withEInkMode(true).withEInkMode(false).lineHeight, 0f)
    }

    @Test fun chapterPullDefaultsOnAndPersistsIndependentlyAcrossModesAndBackups() {
        assertTrue(appJson.decodeFromString<ReaderSettings>("{}").pullToNextChapter)
        val disabled = ReaderSettings(pullToNextChapter = false)
        assertTrue(disabled.showScrollPageButtons)
        assertFalse(disabled.withPaginationMode("row").withPaginationMode("scroll").pullToNextChapter)
        val eInk = disabled.withEInkMode(true).copy(pullToNextChapter = true)
        assertFalse(eInk.withEInkMode(false).pullToNextChapter)
        assertTrue(eInk.withEInkMode(false).withEInkMode(true).pullToNextChapter)
        // 旧电子纸快照缺少新字段时继承当前选择。
        assertFalse(disabled.copy(eInkPreferences = ReaderPagingState()).withEInkMode(true).pullToNextChapter)
        val library = LibraryState(reader = eInk, bookSettings = mapOf("local/book" to disabled))
        assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
        val backup = SettingsBackup(reader = eInk)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        assertTrue(cc.novelia.app.reader.readerSettingsDifferences(disabled, ReaderSettings()).any { it.label == "上拉加载下一章" })
    }

    @Test fun scrollingPageButtonsSurviveModeSwitchesBackupsAndPerBookOverrides() {
        assertTrue(appJson.decodeFromString<ReaderSettings>("{}").showScrollPageButtons)
        val hidden = ReaderSettings(showScrollPageButtons = false, showPageButtons = true)
        assertFalse(hidden.withEInkMode(true).withEInkMode(false).showScrollPageButtons)
        assertFalse(hidden.withPaginationMode("auto").showScrollPageButtons)
        assertTrue(hidden.withPaginationMode("auto").showPageButtons)
        val library = LibraryState(reader = hidden, bookSettings = mapOf("local/book" to hidden.copy(showScrollPageButtons = true)))
        assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
        val backup = SettingsBackup(reader = hidden)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
    }

    @Test fun paragraphSpacingMigratesAndPersistsInBackupsAndPerBookPreferences() {
        assertEquals(8f, appJson.decodeFromString<ReaderSettings>("{}").paragraphSpacing, 0f)
        val settings = ReaderSettings(paragraphSpacing = 0f)
        val library = LibraryState(reader = settings, bookSettings = mapOf("local/book" to settings.copy(paragraphSpacing = 16f)))
        assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
        val backup = SettingsBackup(reader = settings)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        assertEquals(0f, settings.withEInkMode(true).withEInkMode(false).paragraphSpacing, 0f)
        assertEquals(0f, ReaderSettings(paragraphSpacing = -1f).resolvedParagraphSpacing, 0f)
        assertEquals(50f, ReaderSettings(paragraphSpacing = 50f).resolvedParagraphSpacing, 0f)
        assertEquals(128f, ReaderSettings(paragraphSpacing = 129f).resolvedParagraphSpacing, 0f)
    }

    @Test fun toolbarsAreOpaqueUnlessAnExistingPreferenceSpecifiesTransparency() {
        assertEquals(0f, ReaderSettings().resolvedToolbarTransparency, 0f)
        assertEquals(0f, appJson.decodeFromString<ReaderSettings>("{}").toolbarTransparency, 0f)
        val legacyInk = ReaderSettings(eInkMode = true, toolbarTransparency = .6f)
        assertEquals(0f, legacyInk.withEInkMode(false).toolbarTransparency, 0f)
        val saved = appJson.decodeFromString<ReaderSettings>("""{"toolbarTransparency":0.25}""")
        assertEquals(.25f, saved.resolvedToolbarTransparency, 0f)
    }

    @Test fun toolbarTransparencyMigratesAndPersistsAcrossModesBooksAndBackups() {
        for (transparency in listOf(0f, .25f, .6f, 1f)) {
            val settings = ReaderSettings(toolbarTransparency = transparency)
            assertEquals(transparency, settings.withEInkMode(true).withEInkMode(false).toolbarTransparency, 0f)
            assertEquals(transparency, settings.withPaginationMode("auto").toolbarTransparency, 0f)
            val backup = SettingsBackup(reader = settings)
            assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
            val library = LibraryState(reader = settings, bookSettings = mapOf("local/book" to settings.copy(toolbarTransparency = .8f)))
            assertEquals(library, appJson.decodeFromString<LibraryState>(appJson.encodeToString(library)))
        }
    }

    @Test fun importedToolbarTransparencyStaysWithinValidRenderingLimits() {
        assertEquals(0f, ReaderSettings(toolbarTransparency = -1f).resolvedToolbarTransparency, 0f)
        assertEquals(1f, ReaderSettings(toolbarTransparency = 2f).resolvedToolbarTransparency, 0f)
        assertEquals(0f, ReaderSettings(toolbarTransparency = Float.NaN).resolvedToolbarTransparency, 0f)
        assertEquals(0f, ReaderSettings(toolbarTransparency = Float.POSITIVE_INFINITY).resolvedToolbarTransparency, 0f)
    }

    @Test fun eInkToggleRestoresBothProfilesWithoutOverwritingOtherPreferences() {
        val normal = ReaderSettings(paginationMode = "scroll", showPageButtons = false, scrollPageTurn = false,
            horizontalPageTurn = true, volumeKeys = false, theme = "paper")
        val enabled = normal.withEInkMode(true)
        val customEInk = enabled.copy(scrollPageTurn = true, horizontalPageTurn = false, showPageButtons = false,
            volumeKeys = true, theme = "dark", fontSize = 24f)
        val restored = customEInk.withEInkMode(false)
        assertEquals(normal.paginationMode, restored.paginationMode)
        assertEquals(normal.scrollPageTurn, restored.scrollPageTurn)
        assertEquals(normal.horizontalPageTurn, restored.horizontalPageTurn)
        assertEquals(normal.showPageButtons, restored.showPageButtons)
        assertEquals(normal.volumeKeys, restored.volumeKeys)
        assertEquals(normal.theme, restored.theme)
        assertEquals(normal.fontSize, restored.fontSize, 0f)
        assertNull(restored.beforeEInk)
        val secondNormal = restored.copy(paginationMode = "auto", showPageButtons = true, volumeKeys = true)
        val reenabled = secondNormal.withEInkMode(true)
        assertEquals(customEInk.paginationMode, reenabled.paginationMode)
        assertEquals(customEInk.scrollPageTurn, reenabled.scrollPageTurn)
        assertEquals(customEInk.horizontalPageTurn, reenabled.horizontalPageTurn)
        assertEquals(customEInk.showPageButtons, reenabled.showPageButtons)
        assertEquals(customEInk.volumeKeys, reenabled.volumeKeys)
        assertEquals(secondNormal, reenabled.withEInkMode(false))
    }

    @Test fun eInkSnapshotsSurviveBackupAndStaySeparateForEachBook() {
        val normal = ReaderSettings(paginationMode = "scroll", showPageButtons = true)
        val book = ReaderSettings(paginationMode = "auto", horizontalPageTurn = true, showPageButtons = false)
        val enabled = normal.withEInkMode(true)
        val backup = SettingsBackup(reader = enabled)
        val decoded = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup))
        val disabled = decoded.reader.withEInkMode(false)
        assertEquals(normal.paginationMode, disabled.paginationMode)
        assertEquals(normal.showPageButtons, disabled.showPageButtons)
        val library = LibraryState(reader = disabled, bookSettings = mapOf("local/book" to book.withEInkMode(true)))
        val reloaded = appJson.decodeFromString<LibraryState>(appJson.encodeToString(library))
        assertEquals(library, reloaded)
        val restoredBook = reloaded.bookSettings.getValue("local/book").withEInkMode(false)
        assertEquals(book.paginationMode, restoredBook.paginationMode)
        assertEquals(book.showPageButtons, restoredBook.showPageButtons)
        assertEquals("scroll", reloaded.reader.paginationMode)
        assertEquals(enabled.paginationMode, reloaded.reader.withEInkMode(true).paginationMode)
    }

    @Test fun repeatedToggleValuesDoNotOverwriteSnapshotsAndLegacyModeReturnsToScrolling() {
        val normal = ReaderSettings()
        assertSame(normal, normal.withEInkMode(false))
        val enabled = normal.withEInkMode(true).copy(showPageButtons = false)
        assertSame(enabled, enabled.withEInkMode(true))
        val restored = enabled.withEInkMode(false)
        assertFalse(restored.staticPagination)
        assertFalse(restored.showPageButtons)
        assertSame(restored, restored.withEInkMode(false))
        val legacy = appJson.decodeFromString<ReaderSettings>("""{"eInkMode":true,"paginationMode":"auto","showPageButtons":true,"volumeKeys":true}""")
        val legacyOff = legacy.withEInkMode(false)
        assertFalse(legacyOff.staticPagination)
        assertFalse(legacyOff.volumeKeys)
        assertTrue(legacyOff.withEInkMode(true).staticPagination)
        assertTrue(legacyOff.withEInkMode(true).showPageButtons)
    }

    @Test fun enablingEInkPreservesThemeAndSelectsHorizontalPaging() {
        val settings = ReaderSettings(theme = "dark").withEInkMode(true)
        assertEquals("dark", settings.theme)
        assertFalse(settings.monochrome)
        assertFalse(settings.scrollPageTurn)
        assertTrue(settings.horizontalPageTurn)
        assertTrue(settings.staticPagination)
        assertTrue(settings.showPageButtons)
        assertTrue(settings.copy(scrollPageTurn = false, horizontalPageTurn = false).staticPagination)
        assertTrue(ReaderSettings(monochrome = true).withEInkMode(true).monochrome)
    }

    @Test fun paginationModeIsIndependentOfGesturesAndButtons() {
        val flowing = ReaderSettings()
        assertFalse(flowing.staticPagination)
        assertFalse(flowing.showPageButtons)
        val automatic = flowing.withPaginationMode("auto")
        assertTrue(automatic.staticPagination)
        assertFalse(automatic.scrollPageTurn)
        assertTrue(automatic.horizontalPageTurn)
        assertFalse(automatic.eInkMode)
        val buttonsOnly = automatic.copy(scrollPageTurn = false, horizontalPageTurn = false, showPageButtons = true)
        assertTrue(buttonsOnly.staticPagination)
        assertTrue(buttonsOnly.withPaginationMode("scroll").showPageButtons)
        assertFalse(automatic.withPaginationMode("scroll").staticPagination)
        assertTrue(automatic.withPaginationMode("scroll").horizontalPageTurn)
        assertFalse(ReaderSettings(eInkMode = true).withPaginationMode("scroll").staticPagination)
        assertEquals(buttonsOnly, appJson.decodeFromString<ReaderSettings>(appJson.encodeToString(buttonsOnly)))
    }

    @Test fun olderEInkSettingsKeepGesturesAndNewChoicesRoundTrip() {
        val migrated = appJson.decodeFromString<ReaderSettings>("""{"eInkMode":true,"theme":"paper"}""")
        assertTrue(migrated.scrollPageTurn)
        assertTrue(migrated.horizontalPageTurn)
        assertFalse(migrated.monochrome)
        assertTrue(migrated.staticPagination)
        assertTrue(migrated.showPageButtons)
        assertTrue(appJson.decodeFromString<ReaderSettings>("""{"paged":true}""").showPageButtons)
        assertTrue(appJson.decodeFromString<ReaderSettings>("""{"horizontalPageTurn":true,"paged":false}""").showPageButtons)
        val hidden = migrated.copy(showPageButtons = false).withPaginationMode("scroll")
        assertEquals(hidden, appJson.decodeFromString<ReaderSettings>(appJson.encodeToString(hidden)))
        assertFalse(hidden.staticPagination)
        assertFalse(hidden.showPageButtons)
        val backup = SettingsBackup(reader = migrated.copy(scrollPageTurn = false, monochrome = true), autoCollapseCloudFilters = false)
        assertEquals(backup, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup)))
        val legacy = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(backup))
        assertEquals("monochrome", legacy.reader.resolvedTheme)
        for (theme in listOf("system", "paper", "light", "dark", "monochrome")) {
            val selected = legacy.copy(reader = legacy.reader.withTheme(theme))
            assertEquals(theme, selected.reader.resolvedTheme)
            assertFalse(selected.reader.monochrome)
            assertEquals(selected, appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(selected)))
        }
        assertTrue(appJson.decodeFromString<SettingsBackup>("{}").autoCollapseCloudFilters)
    }
}
