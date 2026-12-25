package cc.novelia.app.ui.navigation

import cc.novelia.app.data.library.CloudCopyResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfFavoritesTest {
    @Test fun successfulLocalFavoritesNeedNoExtraMessage() {
        assertNull(CloudCopyResult.LocalOnly.localFavoriteWarning("待读"))
        assertNull(CloudCopyResult.AlreadySaved.localFavoriteWarning("待读"))
        assertNull(CloudCopyResult.Saved.localFavoriteWarning("待读"))
    }

    @Test fun incompleteCloudCopiesStillExplainWhatHappened() {
        assertEquals("已加入本地「待读」，登录后可在书架同步到云端", CloudCopyResult.LoginRequired.localFavoriteWarning("待读"))
        assertEquals("已加入本地「待读」，云端收藏待同步", CloudCopyResult.Queued.localFavoriteWarning("待读"))
    }
}
