package cc.novelia.app.data.webdav

import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.ReaderSettings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ReaderTranslationSyncTest {
    @Test fun automaticNetworkRefreshFollowsDevicePreferencesAndAcceptsOlderBackups() {
        val source = LibraryState(reader = ReaderSettings(autoRefreshTranslations = false))
        val domains = setOf(SyncDomain.SETTINGS)
        val projection = WebDavProjection.library(source, domains, includeDevicePreferences = true)
        val docs = SyncReplica(deviceId = "translation-test").track(emptyMap(), projection).bind("dataset").documents
        WebDavProjection.validateRecords(docs.getValue(SyncDomain.SETTINGS))
        assertTrue(WebDavProjection.applyLibrary(LibraryState(), docs, domains).reader.autoRefreshTranslations)
        assertFalse(WebDavProjection.applyLibrary(LibraryState(), docs, domains, includeDevicePreferences = true).reader.autoRefreshTranslations)
        val device = projection.getValue(SyncDomain.SETTINGS).getValue("@reader").getValue("devicePreferences").jsonObject
        val legacy = JsonObject((device - "autoRefreshTranslations").mapValues { (key, value) ->
            if(key == "activeModeSettings") JsonObject(value.jsonObject - "autoRefreshTranslations") else value
        })
        WebDavProjection.validateField(SyncDomain.SETTINGS, "@reader", "devicePreferences", legacy)
    }
}
