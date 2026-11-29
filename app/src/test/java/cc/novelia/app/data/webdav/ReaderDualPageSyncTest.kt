package cc.novelia.app.data.webdav

import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.ReaderSettings
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ReaderDualPageSyncTest {
    @Test fun dualPageFollowsDevicePreferencesAndLegacyModeGroupsRemainValid() {
        val enabled = ReaderSettings(paginationMode = "auto", horizontalDualPage = true, dualPageMinWidthDp = 600)
        val source = LibraryState(reader = enabled, bookSettings = mapOf("syosetu/example" to enabled.copy(dualPageMinWidthDp = 540)))
        val projection = WebDavProjection.library(source, setOf(SyncDomain.SETTINGS), includeDevicePreferences = true)
        val docs = SyncReplica(deviceId = "dual-page-test").track(emptyMap(), projection).bind("dataset").documents
        WebDavProjection.validateRecords(docs.getValue(SyncDomain.SETTINGS))
        val target = LibraryState()
        val portable = WebDavProjection.applyLibrary(target, docs, setOf(SyncDomain.SETTINGS))
        assertFalse(portable.reader.horizontalDualPage)
        assertEquals(720, portable.reader.dualPageMinWidthDp)
        val restored = WebDavProjection.applyLibrary(target, docs, setOf(SyncDomain.SETTINGS), includeDevicePreferences = true)
        assertTrue(restored.reader.horizontalDualPage)
        assertTrue(restored.bookSettings.getValue("syosetu/example").horizontalDualPage)
        assertEquals(600, restored.reader.dualPageMinWidthDp)
        assertEquals(540, restored.bookSettings.getValue("syosetu/example").dualPageMinWidthDp)
        val device = projection.getValue(SyncDomain.SETTINGS).getValue("@reader").getValue("devicePreferences").jsonObject
        val newFields = setOf("horizontalDualPage", "dualPageMinWidthDp")
        val legacy = JsonObject((device - newFields).mapValues { (key, value) ->
            if(key == "activeModeSettings") JsonObject(value.jsonObject - newFields) else value
        })
        WebDavProjection.validateField(SyncDomain.SETTINGS, "@reader", "devicePreferences", legacy)
    }
}
