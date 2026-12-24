package cc.novelia.app.reader

import cc.novelia.app.data.model.ReaderReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class AiStage { Extract, Verify, Merge, Summarize, Complete }

internal data class AiRunProgress(
    val stage: AiStage = AiStage.Extract,
    val extracted: Int = 0, val summarized: Int = 0,
    val findings: Int = 0, val skipped: Int = 0,
)

/** 一次确认对应一个计划。由同一协程顺序推进，只有通过校验的结果才能推进游标。 */
internal class ReferenceAiPipeline(
    val plan: ReferenceAiPlan, private val entries: List<ReaderReference>, private val charLimit: Int,
) {
    private val extracted = ArrayList<AiExtraction>()
    private val summaries = mutableMapOf<String, AiSummary>()
    private var merged: AiMerge? = null
    var groups: List<AiSummaryGroup> = emptyList()
        private set
    var progress = AiRunProgress()
        private set

    fun result(index: Int) = extracted.getOrNull(index)

    private suspend fun merge() = withContext(Dispatchers.Default) {
        mergeReferenceAi(entries, extracted, plan.batches.first().mainOnly)
    }

    suspend fun run(
        onProgress: (AiRunProgress) -> Unit = {},
        request: suspend (instruction: String, data: String) -> String,
    ) {
        fun publish(next: AiRunProgress) {
            progress = next
            onProgress(next)
        }
        val batches = plan.batches
        for(i in extracted.size until batches.size) {
            currentCoroutineContext().ensureActive()
            publish(progress.copy(stage = AiStage.Extract))
            val batch = batches[i]
            val payload = withContext(Dispatchers.Default) { batch.payload(extracted) }
            val reply = request(batch.instruction(), payload)
            publish(progress.copy(stage = AiStage.Verify))
            val result = withContext(Dispatchers.Default) { batch.extract(reply) }
            extracted.add(result)
            publish(progress.copy(extracted = extracted.size, findings = progress.findings + result.findings.size,
                skipped = progress.skipped + result.skipped))
        }
        if(merged == null) {
            publish(progress.copy(stage = AiStage.Merge))
            val collected = merge()
            groups = withContext(Dispatchers.Default) { collected.groups(charLimit) }
            merged = collected
        }
        for(i in progress.summarized until groups.size) {
            currentCoroutineContext().ensureActive()
            publish(progress.copy(stage = AiStage.Summarize))
            val group = groups[i]
            val reply = request(referenceAiSummaryInstruction, group.payload)
            val verified = withContext(Dispatchers.Default) { group.parse(reply) }
            summaries.putAll(verified)
            publish(progress.copy(summarized = i + 1))
        }
        publish(progress.copy(stage = AiStage.Complete))
    }

    /** 预览不推进任务，不提前固定部分结果的身份或汇总分组。 */
    suspend fun preview(): AiPreview {
        val collected = merged ?: merge()
        return withContext(Dispatchers.Default) { collected.preview(summaries) }
    }
}
