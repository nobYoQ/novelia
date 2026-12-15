package cc.novelia.app.data.referenceai

import android.annotation.SuppressLint
import android.content.SharedPreferences
import cc.novelia.app.data.auth.DeviceCipher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 仅设备保存。表单只有用户新输入的密钥，不回填已保存的密钥。 */
internal class ReferenceAiStore(private val prefs: SharedPreferences) {
    private val cipher = DeviceCipher("novelia.reference.ai")

    fun read(): ReferenceAiConfig = prefs.getString("config", null)?.let {
        runCatching { Json.decodeFromString<ReferenceAiConfig>(it).checked() }.getOrNull()
    } ?: ReferenceAiConfig()

    fun hasKey(config: ReferenceAiConfig): Boolean = prefs.contains("key") && config.endpoint.isNotBlank() &&
        runCatching { read().url() == config.url() }.getOrDefault(false)

    @Synchronized fun key(config: ReferenceAiConfig): String {
        if(!hasKey(config)) return ""
        return try { cipher.decrypt(checkNotNull(prefs.getString("key", null))) }
        catch(_: Exception) { throw ReferenceAiError("无法读取本机密钥，请重新填写或清除") }
    }

    /** 更换接口时不会把旧密钥带到新地址。null 保留同一地址的密钥，空串明确清除。 */
    @SuppressLint("UseKtx")
    @Synchronized fun save(config: ReferenceAiConfig, replacement: String?) {
        val checked = config.checked()
        replacement?.let(::checkAiKey)
        val edit = prefs.edit().putString("config", Json.encodeToString(checked))
        when {
            !replacement.isNullOrEmpty() -> edit.putString("key", cipher.encrypt(replacement))
            replacement != null || !hasKey(checked) -> edit.remove("key")
        }
        if(!edit.commit()) throw ReferenceAiError("无法保存模型设置")
    }
}
