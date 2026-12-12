package cc.novelia.app.data.chapters

import java.io.IOException
import java.net.SocketTimeoutException
import cc.novelia.app.data.network.ApiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.sync.Semaphore
import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.cache.ChapterCacheGeneration
import cc.novelia.app.data.model.BookRef
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChapterBatchTest {
    @Test fun clearedCacheGenerationCancelsWholeBatch() = runTest {
        val result = runCatching {
            cacheChapterBatch(listOf("a", "b", "c"), load = { throw CancellationException("缓存已清理") }) { _, _ ->
                fail("已失效的章节不能完成")
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test fun backgroundBatchesShareSlotsAcrossBooksAndCanBeCancelledIndependently() = runTest {
        val slots = Semaphore(MAX_CONCURRENT_CHAPTERS)
        val ids = (1..8).map(Int::toString)
        fun request(book: String) = ChapterCacheRequest(ChapterCacheKey(BookRef("syosetu", book), SessionBinding(null, 1)),
            ChapterCacheGeneration(1, 1), ChapterCheckpoint(ids, false))
        val first = request("first")
        val second = request("second")
        var peak = 0
        var running = 0
        val began = mutableListOf<String>()
        val queue = ChapterCacheQueue(this) { batch, progress ->
            began += batch.key.book.id
            cacheChapterBatch(batch.ids, slots, load = {
                peak = maxOf(peak, ++running)
                try { delay(10) } finally { running-- }
            }, progress = progress)
        }
        queue.start(first)
        queue.start(first)
        queue.start(second)
        testScheduler.advanceTimeBy(25)
        assertEquals(3, peak)
        assertEquals(listOf("first", "second"), began)
        assertTrue(queue.progress.value.getValue(second.key).completed > 0)
        queue.cancel(first.key)
        testScheduler.advanceUntilIdle()
        val results = queue.progress.value
        assertTrue(results.getValue(first.key).completed < ids.size)
        assertTrue(results.getValue(first.key).result!!.contains("取消"))
        assertFalse(results.getValue(first.key).succeeded)
        assertEquals(ids.size, results.getValue(second.key).completed)
        assertTrue(results.getValue(second.key).result!!.contains("完成"))
        assertTrue(results.getValue(second.key).succeeded)
    }

    @Test fun successRequiresTheBatchToReturnNormallyEvenAfterTheLastProgressUpdate() = runTest {
        val request = ChapterCacheRequest(ChapterCacheKey(BookRef("syosetu", "finish"), SessionBinding(null, 1)),
            ChapterCacheGeneration(1, 1), ChapterCheckpoint(listOf("only"), false))
        val scope = kotlinx.coroutines.CoroutineScope(coroutineContext + kotlinx.coroutines.SupervisorJob())
        val finish = CompletableDeferred<Unit>()
        var failSave = true
        val queue = ChapterCacheQueue(scope) { _, progress ->
            progress("only", null)
            finish.await()
            if (failSave) throw IOException("写入失败")
        }
        try {
            fun status() = queue.progress.value.getValue(request.key)
            queue.start(request)
            runCurrent()
            assertEquals(1, status().completed)
            assertFalse(status().succeeded)
            finish.complete(Unit)
            runCurrent()
            assertEquals("缓存中断，请稍后继续。", status().result)
            assertFalse(status().succeeded)
            failSave = false
            queue.start(request)
            runCurrent()
            assertTrue(status().succeeded)
        } finally { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel() }
    }

    @Test fun parallelBatchIsBoundedDeduplicatedAndReportsMonotonicProgress() = runTest {
        var active = 0
        var peak = 0
        val seen = mutableListOf<String>()
        val progress = mutableListOf<String>()
        var reporting = false
        val start = testScheduler.currentTime
        cacheChapterBatch((1..12).map(Int::toString) + listOf("1", "2"), load = {
            active++
            peak = maxOf(peak, active)
            seen += it
            delay(100)
            active--
        }) { id, error ->
            assertNull(error)
            assertFalse(reporting)
            reporting = true
            progress += id
            // 即使界面更新会挂起，回调也不得重叠或重复。
            delay(1)
            reporting = false
        }
        assertEquals(3, peak)
        assertEquals(12, seen.distinct().size)
        assertEquals(12, seen.size)
        assertEquals(12, progress.size)
        assertEquals(seen.toSet(), progress.toSet())
        assertTrue(testScheduler.currentTime - start < 500)
    }

    @Test fun networkPauseCancelsOtherWorkersWithoutStartingTheRestOfTheBatch() = runTest {
        val started = mutableListOf<String>()
        val allStarted = CompletableDeferred<Unit>()
        var finished = 0
        val error = runCatching {
            cacheChapterBatch((1..20).map(Int::toString), load = { id ->
                started += id
                if(started.size == 3) allStarted.complete(Unit)
                try {
                    allStarted.await()
                    if(id == "1") throw CachePaused(CacheStop.Network)
                    awaitCancellation()
                } finally { finished++ }
            }) { _, _ -> fail("失败的章节不能计入完成进度") }
        }.exceptionOrNull()
        assertEquals(CacheStop.Network, (error as CachePaused).reason)
        assertEquals(3, started.size)
        assertEquals(3, finished)
    }

    @Test fun retriesAreBoundedAndOneBadChapterDoesNotStopTheQueue() = runTest {
        val calls = mutableMapOf<String, Int>()
        val reports = mutableMapOf<String, ChapterFailure?>()
        val ids = listOf("timeout", "missing", "temporary", "bad", "later")
        cacheChapterBatch(ids, load = { id ->
            val n = calls.getOrDefault(id, 0) + 1
            calls[id] = n
            when(id) {
                "timeout" -> throw SocketTimeoutException()
                "missing" -> throw ApiException(404, "missing")
                "temporary" -> if(n == 1) throw ApiException(503, "busy")
                "bad" -> throw IOException("broken")
            }
        }) { id, failure ->
            assertFalse(id in reports)
            reports[id] = failure
        }
        assertEquals(3, calls["timeout"])
        assertEquals(1, calls["missing"])
        assertEquals(2, calls["temporary"])
        assertEquals(ids.toSet(), reports.keys)
        assertNull(reports["later"])
        assertNull(reports["temporary"])
        assertEquals(ChapterFailure.Timeout, reports["timeout"])
        assertEquals(ChapterFailure.Unavailable, reports["missing"])
        assertEquals(ChapterFailure.Network, reports["bad"])
    }

    @Test fun pausesDoNotConsumeTheRemainingQueueAndNeverRetryAnUnauthorizedRequest() = runTest {
        for((issue, expected) in listOf(
            ApiException(401, "expired") to CacheStop.Login, ApiException(403, "no access") to CacheStop.Permission,
            ApiException(429, "busy") to CacheStop.RateLimited, CachePaused(CacheStop.Storage) to CacheStop.Storage,
            CachePaused(CacheStop.Wifi) to CacheStop.Wifi, cc.novelia.app.data.auth.SessionChangedException() to CacheStop.Session,
        )) {
            var calls = 0
            val thrown = runCatching {
                cacheChapterBatch(listOf("one", "two", "three", "four"), load = {
                    calls++
                    throw issue
                }) { _, _ -> fail("暂停不计作单章失败") }
            }.exceptionOrNull()
            assertEquals(expected, (thrown as CachePaused).reason)
            assertEquals(1, calls)
        }
    }

    @Test fun timeoutReleasesSlotAndCancellationDuringBackoffDoesNotRestart() = runTest {
        val slots = Semaphore(1)
        val attempts = mutableListOf<String>()
        val job = launch {
            cacheChapterBatch(listOf("slow", "next"), slots, load = {
                attempts += it
                if(it == "slow") throw SocketTimeoutException()
            }) { id, error -> assertEquals("next", id); assertNull(error) }
        }
        runCurrent()
        assertEquals(listOf("slow", "next"), attempts)
        job.cancelAndJoin()
        testScheduler.advanceUntilIdle()
        assertEquals(2, attempts.size)
        assertEquals(1, slots.availablePermits)
    }

    @Test fun partialRetryKeepsFailuresAndUnprocessedChaptersInTheOriginalPlan() = runTest {
        val key = ChapterCacheKey(BookRef("syosetu", "resume"), SessionBinding(null, 3))
        val generation = ChapterCacheGeneration(1, 2)
        val directory = listOf("new", "d", "c", "b", "a")
        val plan = ChapterCheckpoint(listOf("a", "b", "removed", "c", "d"), true,
            mapOf("b" to ChapterFailure.Timeout, "c" to ChapterFailure.Network, "removed" to ChapterFailure.Unavailable))
        val single = requireNotNull(plan.resume(key, generation, directory, setOf("a"), false, null, setOf("b")))
        assertEquals(listOf("b"), single.ids)
        assertEquals(listOf("d", "c", "b", "a"), single.plan.ids)
        assertFalse(single.plan.wifiOnly)
        val queue = ChapterCacheQueue(this) { request, report -> request.ids.forEach { report(it, null) } }
        queue.start(single)
        testScheduler.advanceUntilIdle()
        val state = queue.progress.value.getValue(key)
        assertEquals(setOf("a", "b"), state.cached)
        assertEquals(mapOf("c" to ChapterFailure.Network), state.plan.failures)
        assertEquals(1, state.remaining)
        assertFalse(state.succeeded)
        val retry = requireNotNull(state.plan.resume(key, generation, directory, state.cached, true, null, state.plan.failures.keys))
        assertEquals(listOf("c"), retry.ids)
        val complete = requireNotNull(state.plan.resume(key, generation, directory, state.cached, true, null))
        assertEquals(listOf("d", "c"), complete.ids)
        queue.start(complete)
        testScheduler.advanceUntilIdle()
        assertTrue(queue.progress.value.getValue(key).succeeded)
        assertNull(plan.resume(key, generation, directory, directory.toSet(), true, null))
    }

    @Test fun newGenerationCanReplaceAnActiveBookWithoutLateCallbacksOverwritingItsResult() = runTest {
        val key = ChapterCacheKey(BookRef("syosetu", "replaced"), SessionBinding(null, 1))
        val old = ChapterCacheRequest(key, ChapterCacheGeneration(0, 0), ChapterCheckpoint(listOf("old"), false))
        val fresh = ChapterCacheRequest(key, ChapterCacheGeneration(0, 1), ChapterCheckpoint(listOf("new"), false))
        val queue = ChapterCacheQueue(this) { request, report ->
            if(request == old) awaitCancellation()
            report("new", null)
        }
        queue.start(old)
        runCurrent()
        queue.start(fresh)
        testScheduler.advanceUntilIdle()
        val state = queue.progress.value.getValue(key)
        assertEquals(fresh.generation, state.generation)
        assertTrue(state.succeeded)
    }

    @Test fun cancellingBatchStopsAllLoadsAndDoesNotReportCompletion() = runTest {
        var cancelled = 0
        val job = launch {
            cacheChapterBatch((1..20).map(Int::toString), load = {
                try { awaitCancellation() } finally { cancelled++ }
            }) { _, _ -> fail("取消的任务不能报告完成") }
        }
        runCurrent()
        job.cancelAndJoin()
        assertEquals(3, cancelled)
    }
}
