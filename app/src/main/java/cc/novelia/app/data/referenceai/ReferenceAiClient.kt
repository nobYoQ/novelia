package cc.novelia.app.data.referenceai

import cc.novelia.app.data.network.awaitBody
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/** 错误只使用本地文案。不得将模型响应、URL、请求头或解析异常带到 UI 和日志。 */
internal class ReferenceAiError(message: String) : Exception(message)

@Serializable
internal data class ReferenceAiConfig(
    val endpoint: String = "",
    val model: String = "",
    val batchSize: Int = 10,
    val contextChars: Int = 6000,
    val disableThinking: Boolean = false,
) {
    fun url(): HttpUrl {
        val base = endpoint.trim().trimEnd('/').toHttpUrlOrNull()
        if(base == null || !base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty() ||
            base.query != null || base.fragment != null || endpoint.length > 2048 || endpoint.any(Char::isISOControl)) {
            throw ReferenceAiError("请填写 HTTPS 接口地址，不要包含账号、密码、查询参数或片段")
        }
        if(base.encodedPath.endsWith("/chat/completions")) return base
        return base.newBuilder().apply {
            if(base.encodedPath == "/") addPathSegment("v1")
            addPathSegments("chat/completions")
        }.build()
    }

    fun checked(): ReferenceAiConfig {
        url()
        if(model.isBlank() || model.length > 200 || model.any(Char::isISOControl)) throw ReferenceAiError("请填写有效的模型名称")
        if(batchSize !in 1..15 || contextChars !in 3000..12000) throw ReferenceAiError("请检查分批设置")
        return copy(endpoint = endpoint.trim(), model = model.trim())
    }
}

internal data class AiReply(val content: String, val input: Long?, val output: Long?)

/** 独立传输，不接入小说账号、镜像、Cookie、诊断和自动重试。 */
internal class ReferenceAiClient(private val http: OkHttpClient = transport) {
    private companion object {
        val transport by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS).build()
        }
        const val MAX_BYTES = 512L * 1024
    }

    suspend fun complete(config: ReferenceAiConfig, key: String, instruction: String, data: String): AiReply {
        val settings = config.checked()
        checkAiKey(key)
        val payload = buildJsonObject {
            put("model", settings.model)
            put("stream", false)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", instruction) }
                addJsonObject { put("role", "user"); put("content", data) }
            }
            // 标准兼容接口默认不发送供应商专用参数。
            if(settings.disableThinking) putJsonObject("thinking") { put("type", "disabled") }
        }
        val request = Request.Builder().url(settings.url())
            .apply { if(key.isNotEmpty()) header("Authorization", "Bearer $key") }
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        try {
            return http.newCall(request).awaitBody { response ->
                if(!response.isSuccessful) throw ReferenceAiError(when(response.code) {
                    401, 403 -> "认证失败，请检查密钥与模型权限"
                    404 -> "找不到接口，请检查地址和模型名称"
                    429 -> "请求过于频繁或额度不足，请稍后重试"
                    in 300..399 -> "接口返回重定向，请填写最终地址"
                    else -> "模型请求失败（HTTP ${response.code}），请检查接口配置或稍后重试"
                })
                val source = response.body?.source() ?: throw ReferenceAiError("接口未返回内容")
                if(source.request(MAX_BYTES + 1)) throw ReferenceAiError("返回内容过大，请缩小批次")
                parseReply(source.readUtf8())
            }
        } catch(e: CancellationException) { throw e }
        catch(e: ReferenceAiError) { throw e }
        catch(_: InterruptedIOException) { throw ReferenceAiError("请求超时，请缩小批次或稍后重试") }
        catch(_: Exception) { throw ReferenceAiError("无法连接模型，请检查网络与接口地址") }
    }

    private fun parseReply(body: String): AiReply {
        try {
            val json = Json.parseToJsonElement(body).jsonObject
            val choice = json.getValue("choices").jsonArray.first().jsonObject
            if(choice["finish_reason"]?.jsonPrimitive?.content == "length") throw ReferenceAiError("模型输出被截断，请缩小批次")
            val text = choice.getValue("message").jsonObject.getValue("content").jsonPrimitive
            require(text.isString && text.content.isNotBlank())
            val usage = json["usage"] as? JsonObject
            fun count(field: String) = (usage?.get(field) as? JsonPrimitive)?.longOrNull?.takeIf { it in 0..Int.MAX_VALUE.toLong() }
            return AiReply(text.content.trim(), count("prompt_tokens"), count("completion_tokens"))
        } catch(e: ReferenceAiError) { throw e }
        catch(_: Exception) { throw ReferenceAiError("未收到有效的 Chat Completions 回复，请检查模型或重试") }
    }
}

internal fun checkAiKey(key: String) {
    if(key.length > 4096 || key.any { it.code !in 33..126 }) throw ReferenceAiError("密钥格式不正确")
}
