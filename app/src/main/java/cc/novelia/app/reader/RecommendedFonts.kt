package cc.novelia.app.reader

import android.content.Context
import android.os.SystemClock
import cc.novelia.app.data.model.*
import cc.novelia.app.data.network.awaitBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal data class RecommendedFont(val label: String, val file: ReaderCustomFont, val bytes: Long, val url: String)
internal data class FontDownloadProgress(val label: String, val received: Long, val total: Long) {
    val percent get() = if (total > 0) (received * 100 / total).toInt().coerceIn(0, 100) else 0
    val detail get() = java.lang.String.format(java.util.Locale.ROOT, "%d%% · %.1f / %.1f MiB",
        percent, received / 1048576.0, total / 1048576.0)
}

internal object RecommendedFonts {
    val chinese = RecommendedFont("源泉圆体 TW", ReaderCustomFont(
        "092285878f1d9441c790e5d6a98e806bd508602ad0a8a55511b6fb0a71a25fed", "GenSenRounded2TW-R.otf"), 16_177_104,
        "https://raw.githubusercontent.com/ButTaiwan/gensen-font/v2.100/otf/TW/GenSenRounded2TW-R.otf")
    val japanese = RecommendedFont("源柔黑体", ReaderCustomFont(
        "ebddad282fb7a57357bfe63fe6f5d09c5323d470cb2374c821757c8fc594510e", "GenJyuuGothic-Regular.ttf"), 10_551_344,
        "https://raw.githubusercontent.com/fontsource/font-files/b93e5ae6abc42a1a0e29fb8cd0395aa4b730314d/sources/genjyuu-gothic/files/GenJyuuGothic-Regular.ttf")
    val fonts = LanguageFonts(FontChoice("custom", chinese.file), FontChoice("custom", japanese.file), FontChoice("nunito"),
        LanguageFontStyles(FontAppearance.Regular, FontAppearance.Regular, FontAppearance.Bold))

    suspend fun missing(context: Context) = withContext(Dispatchers.IO) {
        listOf(chinese, japanese).filter { ReaderFontStore.installedSize(context, it.file) != it.bytes }
    }

    fun download(context: Context, client: OkHttpClient) = channelFlow {
        val pending = missing(context)
        val total = pending.sumOf { it.bytes }
        var completed = 0L
        for (font in pending) {
            send(FontDownloadProgress(font.label, completed, total))
            var lastUpdate = SystemClock.elapsedRealtime()
            ReaderFontStore.install(context, font.file.name, expectedId = font.file.id, onBytes = { received ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= 400 || received == font.bytes) {
                    trySend(FontDownloadProgress(font.label, completed + received.coerceAtMost(font.bytes), total))
                    lastUpdate = now
                }
            }) { copy ->
                val call = client.newCall(Request.Builder().url(font.url).build())
                call.timeout().timeout(5, TimeUnit.MINUTES)
                call.awaitBody { response ->
                    check(response.isSuccessful) { "下载失败（HTTP ${response.code}）" }
                    copy(requireNotNull(response.body).byteStream())
                }
            }
            completed += font.bytes
        }
    }.buffer(Channel.CONFLATED)
}

internal val FontChoice.shortLabel: String get() {
    val file = custom?.takeIf { family == "custom" } ?: return label
    return when (file.id) {
        RecommendedFonts.chinese.file.id -> RecommendedFonts.chinese.label
        RecommendedFonts.japanese.file.id -> RecommendedFonts.japanese.label
        "bb55a5ca5c2042335b3991af27c4d0705d0ef41cac6164ac737fd8f2a1e85207" -> "Nunito"
        else -> if (file.name.substringAfterLast('.').lowercase() in setOf("ttf", "otf", "ttc"))
            file.name.substringBeforeLast('.').ifBlank { file.name } else file.name
    }
}
