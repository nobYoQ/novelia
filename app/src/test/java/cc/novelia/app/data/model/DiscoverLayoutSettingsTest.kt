package cc.novelia.app.data.model

import cc.novelia.app.data.webdav.WebDavProjection
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class DiscoverLayoutSettingsTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Test fun searchTextMotionDefaultsOnAndCanBeRestoredDisabled() {
        val legacy = json.decodeFromString<LibraryState>("{}")
        assertTrue(legacy.textInputMotion)
        assertFalse(json.decodeFromString<LibraryState>("""{"discoverSearchTextMotion":false}""").textInputMotion)
        assertFalse(json.decodeFromString<SettingsBackup>("""{"discoverSearchTextMotion":false}""").textInputMotion)
        assertTrue(json.decodeFromString<SettingsBackup>("{}").textInputMotion)
        val disabled = legacy.copy(textInputMotion = false)
        assertFalse(json.decodeFromString<LibraryState>(json.encodeToString(disabled)).textInputMotion)
        val backup = json.decodeFromString<SettingsBackup>(json.encodeToString(disabled.settingsBackup()))
        assertFalse(backup.applyTo(legacy).textInputMotion)
    }

    @Test fun oldSettingsDefaultToGridAndBothChoicesSurviveBackup() {
        assertTrue(json.decodeFromString<LibraryState>("{}").discoverWenkuGrid)
        assertTrue(json.decodeFromString<SettingsBackup>("{}").discoverWenkuGrid)
        for(grid in listOf(true, false)) {
            val state = LibraryState(discoverWenkuGrid = grid)
            assertEquals(grid, json.decodeFromString<LibraryState>(json.encodeToString(state)).discoverWenkuGrid)
            val backup = SettingsBackup(discoverWenkuGrid = grid)
            assertEquals(grid, json.decodeFromString<SettingsBackup>(json.encodeToString(backup)).discoverWenkuGrid)
        }
    }

    @Test fun changingLayoutDoesNotQueueWebDavChangesOrAlterItsProjection() {
        val before = LibraryState()
        val after = before.copy(discoverWenkuGrid = false)
        assertTrue(WebDavProjection.affectedLibraryDomains(before, after).isEmpty())
        assertEquals(WebDavProjection.library(before), WebDavProjection.library(after))
    }
}
