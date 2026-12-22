package cc.novelia.app.data.auth

import android.content.Context
import android.content.SharedPreferences
import cc.novelia.app.data.network.BookSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 固定提示，避免向界面或日志传递底层异常中的凭据、密钥别名或文件路径。 */
internal class SessionStorageException(override val message: String) : Exception(message)

internal data class SessionSlot(val target: AuthTarget, val source: BookSource) {
    val name = target.preferencesName + if (source == BookSource.ORIGINAL) "" else "-${source.id}"
}

/**
 * 调用方持有共同的 BookSources 锁。未切换过的安装沿用四份加密首选项。
 * 第一次切换起，四套登录资料和保护开关在同一份私有首选项中原子替换，
 * 以完整的槽位名隔离。旧数据清理前进程退出，也不会再次导入旧会话。
 */
internal class SessionStorage(
    context: Context,
    createCipher: (AuthTarget) -> DeviceCipher = {
        DeviceCipher(if (it == AuthTarget.NOVEL) "novelia.session" else "novelia.forum.session")
    },
) {
    private val combined = context.getSharedPreferences("login-credentials", Context.MODE_PRIVATE)
    private val legacy = AuthTarget.entries.flatMap { target ->
        BookSource.entries.map { SessionSlot(target, it) }
    }.associateWith { context.getSharedPreferences(it.name, Context.MODE_PRIVATE) }
    private val ciphers = AuthTarget.entries.associateWith { target -> lazy { createCipher(target) } }
    private val enabled = MutableStateFlow(combined.getBoolean(PROTECTED, true))
    val protection = enabled.asStateFlow()

    init {
        if (combined.contains(PROTECTED)) cleanLegacy()
    }

    private fun cleanLegacy() {
        legacy.values.forEach { prefs ->
            if (prefs.contains(TOKEN) || prefs.contains(COOKIES) || prefs.contains(DISABLED))
                prefs.edit().remove(TOKEN).remove(COOKIES).remove(DISABLED).apply()
        }
    }

    private fun preferences(slot: SessionSlot) = if (combined.contains(PROTECTED)) combined else legacy.getValue(slot)
    private fun key(slot: SessionSlot, field: String) = if (combined.contains(PROTECTED)) "${slot.name}.$field" else field

    private fun read(slot: SessionSlot, field: String): String? = try {
        val raw = preferences(slot).getString(key(slot, field), null)
        if (raw == null || !enabled.value) raw else ciphers.getValue(slot.target).value.decrypt(raw)
    } catch (_: Exception) {
        throw SessionStorageException("无法读取本机登录凭据，请在“设置 → 网络与同步”中检查登录凭据保护设置")
    }

    private fun encode(slot: SessionSlot, value: String, protect: Boolean): String {
        if (!protect) return value
        return try { ciphers.getValue(slot.target).value.encrypt(value) }
        catch (_: Exception) {
            throw SessionStorageException(if (enabled.value)
                "Android Keystore 无法加密登录凭据。请重启设备后重试，或在“设置 → 网络与同步”中关闭登录凭据保护"
            else "Android Keystore 加密失败，未开启保护。登录凭据仍以明文保存，请重启设备后重试。")
        }
    }

    fun token(slot: SessionSlot) = read(slot, TOKEN)
    fun cookies(slot: SessionSlot) = read(slot, COOKIES)
    fun autoLoginDisabled(slot: SessionSlot) = preferences(slot).getBoolean(key(slot, DISABLED), false)

    fun save(slot: SessionSlot, token: String? = null, cookies: String? = null) {
        val prefs = preferences(slot)
        val editor = prefs.edit()
        if (token != null) editor.putString(key(slot, TOKEN), encode(slot, token, enabled.value))
            .remove(key(slot, DISABLED))
        if (cookies != null) editor.putString(key(slot, COOKIES), encode(slot, cookies, enabled.value))
        commit(prefs, editor)
    }

    fun removeToken(slot: SessionSlot) {
        preferences(slot).edit().remove(key(slot, TOKEN)).apply()
    }

    fun clear(slot: SessionSlot) {
        val editor = preferences(slot).edit().remove(key(slot, TOKEN)).remove(key(slot, COOKIES))
        if (slot.target == AuthTarget.FORUM) editor.putBoolean(key(slot, DISABLED), true)
        editor.apply()
    }

    /** 非空且未授权清理时仅返回不可读的槽位，不写入任何改动。 */
    fun migrate(protect: Boolean, discard: Set<SessionSlot> = emptySet()): Set<SessionSlot> {
        if (protect == enabled.value) return emptySet()
        val editor = combined.edit().clear().putBoolean(PROTECTED, protect)
        val unreadable = mutableSetOf<SessionSlot>()
        for (slot in legacy.keys) {
            val token: String?
            val cookies: String?
            try {
                token = this.token(slot)
                cookies = this.cookies(slot)
            } catch (error: SessionStorageException) {
                if (protect) throw error
                unreadable += slot
                if (slot.target == AuthTarget.FORUM) editor.putBoolean("${slot.name}.$DISABLED", true)
                continue
            }
            if (token != null) editor.putString("${slot.name}.$TOKEN", encode(slot, token, protect))
            if (cookies != null) editor.putString("${slot.name}.$COOKIES", encode(slot, cookies, protect))
            if (autoLoginDisabled(slot)) editor.putBoolean("${slot.name}.$DISABLED", true)
        }
        if (!discard.containsAll(unreadable)) return unreadable
        commit(combined, editor)
        enabled.value = protect
        cleanLegacy()
        return unreadable
    }

    // SharedPreferences 即使 commit 返回 false 也可能已改变内存映射。恢复旧映射，
    // 避免写盘失败后在当前进程中用错误的保护模式解释凭据。
    private fun commit(prefs: SharedPreferences, editor: SharedPreferences.Editor) {
        val previous = prefs.all
        if (runCatching { editor.commit() }.getOrDefault(false)) return
        val rollback = prefs.edit().clear()
        previous.forEach { (key, value) ->
            when (value) {
                is Boolean -> rollback.putBoolean(key, value)
                is String -> rollback.putString(key, value)
            }
        }
        rollback.apply()
        throw SessionStorageException("无法保存登录凭据，请检查设备剩余存储空间后重试")
    }

    private companion object {
        const val PROTECTED = "keystore-protected"
        const val TOKEN = "value"
        const val COOKIES = "cookies"
        const val DISABLED = "auto-login-disabled"
    }
}
