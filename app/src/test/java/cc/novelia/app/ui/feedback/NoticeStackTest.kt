package cc.novelia.app.ui.feedback

import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NoticeStackTest {
    @Test fun identicalMessagesKeepIndependentResultsAndCancellationRemovesOnlyItsOwnRequest() = runTest {
        val stack = NoticeStack()
        val requests = List(4) {
            async(start = CoroutineStart.UNDISPATCHED) {
                stack.showSnackbar("笔记已删除", actionLabel = "撤销")
            }
        }
        val hosts = stack.active
        assertEquals(4, hosts.size)
        requests[3].cancelAndJoin()
        requests[1].cancelAndJoin()
        assertEquals(listOf(hosts[0], hosts[2]), stack.active)
        hosts[2].currentSnackbarData!!.performAction()
        assertEquals(SnackbarResult.ActionPerformed, requests[2].await())
        assertTrue(requests.first().isActive)
        hosts[0].currentSnackbarData!!.dismiss()
        assertEquals(SnackbarResult.Dismissed, requests.first().await())
        assertTrue(stack.active.isEmpty())
    }
}
