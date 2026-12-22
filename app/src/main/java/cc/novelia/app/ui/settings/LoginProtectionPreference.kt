package cc.novelia.app.ui.settings

import androidx.compose.runtime.*
import cc.novelia.app.data.auth.AuthTarget
import cc.novelia.app.data.auth.SessionSlot
import cc.novelia.app.data.auth.SessionStorageException
import cc.novelia.app.ui.account.ProfileToggle
import cc.novelia.app.ui.components.base.ConfirmDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LoginProtectionPreference(
    enabled: Boolean,
    change: suspend (Boolean, Set<SessionSlot>) -> Set<SessionSlot>,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var unreadable by remember { mutableStateOf(emptySet<SessionSlot>()) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun migrate(protect: Boolean, discard: Set<SessionSlot> = emptySet()) {
        busy = true
        notice = null
        scope.launch {
            try {
                val affected = change(protect, discard)
                if (!discard.containsAll(affected)) unreadable = affected
                else if (affected.isNotEmpty()) notice = "已清除无法读取的登录凭据，请重新登录对应账号。"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: SessionStorageException) { notice = error.message }
            catch (_: Exception) { notice = "无法更改登录凭据保护设置，请稍后重试。" }
            finally { busy = false }
        }
    }

    ProfileToggle("使用 Android Keystore 保护登录凭据", when {
        busy -> "正在迁移登录凭据…"
        notice != null -> notice.orEmpty()
        enabled -> "加密保存小说和论坛的登录令牌及镜像 Cookie。设备无法使用 Keystore 时可关闭。"
        else -> "登录令牌和镜像 Cookie 正以明文保存在本机应用私有目录中。"
    }, enabled, enabled = !busy) { protect ->
        if (protect) migrate(true) else confirmDisable = true
    }
    if (confirmDisable) ConfirmDialog("关闭登录凭据保护？",
        "原站和镜像的小说、论坛登录令牌及镜像 Cookie 将以明文保存在应用私有目录中。能读取这些文件的人可能使用你的账号。仅建议在设备无法使用 Keystore 时关闭。",
        { confirmDisable = false }, "关闭保护") { migrate(false) }
    if (unreadable.isNotEmpty()) {
        val affected = unreadable
        val names = affected.joinToString("、") { it.source.title + if (it.target == AuthTarget.NOVEL) "小说" else "论坛" }
        ConfirmDialog("部分登录凭据无法解密",
            "无法读取以下登录凭据：$names。继续将清除这些会话并关闭保护，之后需重新登录。其他可读取的凭据会迁移，书架和阅读资料不受影响。取消可保留原数据。",
            { unreadable = emptySet() }, "清除并关闭保护") { migrate(false, affected) }
    }
}
