package me.cloudmain.boxmanager

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal object Palette {
    val Canvas = Color(0xFFFFFFFF)
    val Surface = Color(0xFFFFFFFF)
    val Subtle = Color(0xFFF6F6F6)
    val Inset = Color(0xFFEBEBEB)
    val Border = Color(0xFFE6E6E6)
    val BorderStrong = Color(0xFFD1D1D1)
    val Divider = Color(0xFFF0F0F0)
    val Ink = Color(0xFF0D0D0D)
    val TextBody = Color(0xFF262626)
    val TextSecondary = Color(0xFF666666)
    val TextMuted = Color(0xFF999999)
    val Emerald = Color(0xFF15803D)
    val EmeraldSoft = Color(0xFFECFDF3)
    val EmeraldBorder = Color(0xFFBBF7D0)
    val Amber = Color(0xFFB45309)
    val AmberSoft = Color(0xFFFFFBEB)
    val AmberBorder = Color(0xFFFDE68A)
    val Red = Color(0xFFDC2626)
    val RedSoft = Color(0xFFFEF2F2)
    val RedBorder = Color(0xFFFECACA)
}

private enum class AuthPollPhase {
    WAITING,
    CHECKING,
    RETRYING,
    SUCCEEDED
}

private data class DeviceAuthState(
    val deviceCode: String,
    val userCode: String,
    val browser: Uri,
    val intervalMs: Long,
    val deadlineMs: Long,
    val openedBrowser: Boolean = false,
    val phase: AuthPollPhase = AuthPollPhase.WAITING,
    val statusNote: String = "",
    val lastCheckedAt: String = ""
)

private data class ConfirmDialogState(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val destructive: Boolean = false,
    val onConfirm: () -> Unit
)

private sealed interface UpdateDialogState {
    data class Available(val release: ReleaseInfo) : UpdateDialogState
    data class Downloading(val release: ReleaseInfo, val downloaded: Long, val total: Long) : UpdateDialogState
    data class NeedPermission(val release: ReleaseInfo, val file: File) : UpdateDialogState
    data class Error(val release: ReleaseInfo, val message: String) : UpdateDialogState
}

private sealed interface ScreenState {
    data class Login(val error: String = "") : ScreenState
    data class DevicePrompt(val auth: DeviceAuthState) : ScreenState
    data class Loading(val message: String, val signedIn: Boolean) : ScreenState
    data class Servers(val boxes: List<Machine>, val updatedAt: String, val selected: Machine? = null) : ScreenState
    data class Spending(val usage: JSONObject) : ScreenState
    data class Profile(val me: JSONObject) : ScreenState
    data class Error(val message: String, val signedIn: Boolean) : ScreenState
}

class MainActivity : ComponentActivity() {
    private lateinit var session: Session
    private lateinit var api: Api

    private var activeTab by mutableIntStateOf(0)
    private var signedIn by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private val machineProgress = mutableStateMapOf<String, String>()
    private var screen by mutableStateOf<ScreenState>(ScreenState.Loading("正在连接", false))
    private var confirmDialog by mutableStateOf<ConfirmDialogState?>(null)
    private var idlePickerMachine by mutableStateOf<Machine?>(null)
    private var availableUpdate by mutableStateOf<ReleaseInfo?>(null)
    private var checkingUpdate by mutableStateOf(false)
    private var updateChecked by mutableStateOf(false)
    private var updateDialog by mutableStateOf<UpdateDialogState?>(null)

    private var authState: DeviceAuthState? = null
    private var pollJob: Job? = null
    private var downloadJob: Job? = null
    private var pendingInstallFile: File? = null
    private var active = false
    private var lastRefresh = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.WHITE, AndroidColor.WHITE),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.WHITE, AndroidColor.WHITE)
        )
        session = Session(getPreferences(MODE_PRIVATE))
        api = Api(session)

        setContent {
            InstaBoxTheme {
                AppRoot()
            }
        }

        runTask("正在连接", false, { session.load() != null }) { exists ->
            if (exists) refresh() else showLogin("")
        }
        checkForUpdate(silent = true)
    }

    override fun onResume() {
        super.onResume()
        active = true
        pendingInstallFile?.let { apk ->
            if (apk.exists() && packageManager.canRequestPackageInstalls()) {
                pendingInstallFile = null
                updateDialog = null
                launchApkInstaller(apk)
                return
            }
        }
        if (authState != null) {
            val current = authState!!
            startAuthPolling(immediate = current.openedBrowser)
        } else if (!busy && signedIn && machineProgress.isEmpty() && (screen as? ScreenState.Servers)?.selected == null &&
            SystemClock.elapsedRealtime() - lastRefresh > 15_000L) {
            refresh()
        }
    }

    override fun onPause() {
        active = false
        pollJob?.cancel()
        pollJob = null
        super.onPause()
    }

    private fun showLogin(error: String) {
        pollJob?.cancel()
        pollJob = null
        authState = null
        signedIn = false
        activeTab = 0
        confirmDialog = null
        idlePickerMachine = null
        screen = ScreenState.Login(error)
    }

    private fun startLogin() {
        runTask("正在获取授权码", false, { api.begin() }) { code ->
            val rawUrl = code.optString("verificationUriComplete").ifEmpty { code.optString("verificationUri") }
            val uri = Uri.parse(rawUrl)
            val deviceCode = code.optString("deviceCode")
            val userCode = code.optString("userCode")
            val allowedHosts = setOf(
                "auth.instabox.sh",
                "dashboard.instabox.sh",
                "instabox.sh",
                "api.instabox.sh",
                "github.com"
            )
            if (uri.scheme != "https" || uri.host !in allowedHosts || deviceCode.isEmpty() || userCode.isEmpty()) {
                showLogin("未能验证官方授权地址，请重试")
                return@runTask
            }
            val state = DeviceAuthState(
                deviceCode = deviceCode,
                userCode = userCode,
                browser = uri,
                intervalMs = maxOf(2, code.optInt("interval", 5)) * 1000L,
                deadlineMs = SystemClock.elapsedRealtime() + code.optInt("expiresIn", 900) * 1000L
            )
            updateAuthState(state)
            startAuthPolling(immediate = false)
        }
    }

    private fun updateAuthState(state: DeviceAuthState) {
        authState = state
        if (screen is ScreenState.DevicePrompt || screen is ScreenState.Loading) {
            screen = ScreenState.DevicePrompt(state)
        }
    }

    private fun openAuthBrowser() {
        val current = authState ?: return
        updateAuthState(
            current.copy(
                openedBrowser = true,
                phase = AuthPollPhase.WAITING,
                statusNote = "在浏览器点击确认后，切回本应用将自动完成登录"
            )
        )
        openBrowser(current.browser)
    }

    private fun copyUserCode(code: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("InstaBox 授权码", code))
        Toast.makeText(this, "已复制授权码 $code", Toast.LENGTH_SHORT).show()
    }

    private fun checkAuthNow() {
        if (authState == null) return
        startAuthPolling(immediate = true)
    }

    private fun startAuthPolling(immediate: Boolean) {
        pollJob?.cancel()
        if (!active || authState == null) return
        pollJob = lifecycleScope.launch {
            var nextDelay = if (immediate) 0L else (authState?.intervalMs ?: 5000L)
            while (isActive) {
                if (nextDelay > 0L) delay(nextDelay)
                val latest = authState ?: return@launch
                if (SystemClock.elapsedRealtime() >= latest.deadlineMs) {
                    showLogin("授权码已过期，请重试")
                    return@launch
                }
                updateAuthState(
                    latest.copy(
                        phase = AuthPollPhase.CHECKING,
                        statusNote = if (latest.openedBrowser) "正在验证授权结果，请稍候..." else "正在检测授权状态..."
                    )
                )
                try {
                    val outcome = withContext(Dispatchers.IO) {
                        try {
                            api.authorize(latest.deviceCode)
                            "ok"
                        } catch (e: Api.Failure) {
                            when (e.code) {
                                "slow_down" -> "slow_down"
                                "authorization_pending" -> "pending"
                                else -> throw e
                            }
                        }
                    }
                    val now = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
                    val refreshed = authState ?: return@launch
                    when (outcome) {
                        "ok" -> {
                            updateAuthState(
                                refreshed.copy(
                                    phase = AuthPollPhase.SUCCEEDED,
                                    statusNote = "授权成功，正在进入...",
                                    lastCheckedAt = now
                                )
                            )
                            delay(420L)
                            authState = null
                            refresh()
                            return@launch
                        }
                        "slow_down" -> {
                            val updatedInterval = minOf(refreshed.intervalMs + 3000L, 12_000L)
                            updateAuthState(
                                refreshed.copy(
                                    intervalMs = updatedInterval,
                                    phase = AuthPollPhase.WAITING,
                                    statusNote = if (refreshed.openedBrowser) {
                                        "尚未收到网页确认，正在持续自动检测..."
                                    } else {
                                        "等待在官方网页确认授权"
                                    },
                                    lastCheckedAt = now
                                )
                            )
                            nextDelay = updatedInterval
                        }
                        else -> {
                            updateAuthState(
                                refreshed.copy(
                                    phase = AuthPollPhase.WAITING,
                                    statusNote = if (refreshed.openedBrowser) {
                                        "尚未收到网页确认，正在持续自动检测..."
                                    } else {
                                        "等待在官方网页确认授权"
                                    },
                                    lastCheckedAt = now
                                )
                            )
                            nextDelay = refreshed.intervalMs
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    val refreshed = authState ?: return@launch
                    updateAuthState(
                        refreshed.copy(
                            phase = AuthPollPhase.RETRYING,
                            statusNote = "网络波动，正在自动重试..."
                        )
                    )
                    nextDelay = 2500L
                } catch (e: Exception) {
                    showLogin(errorMessage(e))
                    return@launch
                }
            }
        }
    }

    private fun refresh() {
        signedIn = true
        when (activeTab) {
            1 -> runTask("正在读取花费", true, { api.usage() }) { usage ->
                screen = ScreenState.Spending(usage)
            }
            2 -> runTask("正在读取账号信息", true, { api.profile() }) { me ->
                screen = ScreenState.Profile(me)
            }
            else -> {
                val pending = machineProgress.keys.toList()
                runTask("正在读取机器状态", true, { api.list() }) { boxes ->
                    // A change may have finished after its page was read.
                    if (pending.any { it !in machineProgress }) {
                        refresh()
                    } else {
                        val time = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
                        screen = ScreenState.Servers(boxes, time)
                    }
                }
            }
        }
    }

    private fun changeMachine(box: Machine, action: String, seconds: Int, loadingText: String) {
        if (box.id in machineProgress || screen !is ScreenState.Servers) return
        machineProgress[box.id] = loadingText
        lifecycleScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { api.change(box, action, seconds) }
                if (action == "delete" && latest != null) {
                    Toast.makeText(this@MainActivity, "${box.name} 已安排在最低租期结束时删除", Toast.LENGTH_LONG).show()
                }
                val current = screen as? ScreenState.Servers ?: return@launch
                screen = current.copy(
                    boxes = current.boxes.mapNotNull { if (it.id == box.id) latest else it },
                    updatedAt = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
                )
                lastRefresh = SystemClock.elapsedRealtime()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = errorMessage(e)
                if (e is Api.Failure && e.status == 401) showLogin(message)
                else Toast.makeText(this@MainActivity, "${box.name} · $message", Toast.LENGTH_LONG).show()
            } finally {
                machineProgress.remove(box.id)
            }
        }
    }

    private fun logout() {
        if (machineProgress.isNotEmpty()) {
            Toast.makeText(this, "请等待机器操作完成后再退出", Toast.LENGTH_SHORT).show()
            return
        }
        confirmDialog = ConfirmDialogState(
            title = "退出登录",
            message = "删除保存在这台手机上的登录凭据，不会影响其他设备。",
            confirmLabel = "退出",
            destructive = true
        ) {
            runTask("正在退出", true, {
                session.clear()
                true
            }) {
                showLogin("")
            }
        }
    }

    private fun <T> runTask(
        loading: String?,
        keepSignedIn: Boolean,
        action: () -> T,
        onDone: (T) -> Unit
    ) {
        if (busy) return
        busy = true
        if (loading != null) {
            screen = ScreenState.Loading(loading, keepSignedIn)
        }
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { action() }
                busy = false
                if (keepSignedIn && !signedIn) return@launch
                lastRefresh = SystemClock.elapsedRealtime()
                onDone(result)
            } catch (e: CancellationException) {
                busy = false
                throw e
            } catch (e: Exception) {
                busy = false
                val failure = e as? Api.Failure
                val message = errorMessage(e)
                if ((failure != null && failure.status == 401) || authState != null) {
                    showLogin(message)
                } else {
                    screen = ScreenState.Error(message, signedIn)
                }
            }
        }
    }

    private fun errorMessage(e: Exception): String = when (e) {
        is Api.Failure -> e.message()
        is IOException -> "网络异常，请检查连接后重试"
        is JSONException -> "数据格式异常，请重试"
        else -> "处理失败，请重新登录"
    }

    private fun openBrowser(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "没有可用的浏览器", Toast.LENGTH_LONG).show()
        }
    }

    private fun checkForUpdate(silent: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        lifecycleScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { Updater.checkLatest() }
                checkingUpdate = false
                updateChecked = true
                availableUpdate = release
                if (release != null) {
                    updateDialog = UpdateDialogState.Available(release)
                } else if (!silent) {
                    Toast.makeText(this@MainActivity, "当前已是最新版本 (${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                }
            } catch (_: CancellationException) {
                checkingUpdate = false
            } catch (_: Exception) {
                checkingUpdate = false
                if (!silent) {
                    Toast.makeText(this@MainActivity, "检查更新失败，请稍后重试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startDownloadUpdate(release: ReleaseInfo) {
        downloadJob?.cancel()
        updateDialog = UpdateDialogState.Downloading(release, 0L, release.sizeBytes)
        var cancelled = false
        downloadJob = lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    Updater.downloadApk(
                        cacheDir = cacheDir,
                        release = release,
                        isCancelled = { cancelled }
                    ) { downloaded, total ->
                        runOnUiThread {
                            val current = updateDialog
                            if (current is UpdateDialogState.Downloading && current.release == release) {
                                updateDialog = current.copy(downloaded = downloaded, total = total)
                            }
                        }
                    }
                }
                if (packageManager.canRequestPackageInstalls()) {
                    updateDialog = null
                    launchApkInstaller(file)
                } else {
                    pendingInstallFile = file
                    updateDialog = UpdateDialogState.NeedPermission(release, file)
                }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } catch (e: Exception) {
                if (!cancelled) {
                    updateDialog = UpdateDialogState.Error(release, e.message ?: "下载失败，请稍后重试")
                }
            }
        }
    }

    private fun cancelDownloadUpdate() {
        downloadJob?.cancel()
        downloadJob = null
        updateDialog = null
    }

    private fun requestInstallPermission(file: File) {
        pendingInstallFile = file
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "请在系统设置中允许此应用安装更新", Toast.LENGTH_LONG).show()
        }
    }

    private fun launchApkInstaller(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "无法调起系统安装器，请改用浏览器下载", Toast.LENGTH_LONG).show()
        }
    }

    @Composable
    private fun AppRoot() {
        val current = screen
        val showChrome = when (current) {
            is ScreenState.Servers, is ScreenState.Spending, is ScreenState.Profile -> true
            is ScreenState.Loading -> current.signedIn
            is ScreenState.Error -> current.signedIn
            is ScreenState.Login, is ScreenState.DevicePrompt -> false
        }

        val serverScroll = rememberScrollState()
        if (current is ScreenState.Servers && current.selected != null) {
            MachineDetails(current.selected, api, lifecycle, onError = { e ->
                val message = errorMessage(e)
                if (e is Api.Failure && e.status == 401) showLogin(message)
                message
            }) { latest ->
                screen = current.copy(selected = null, boxes = current.boxes.map { if (it.id == latest.id) latest else it })
            }
        } else Scaffold(
            containerColor = Palette.Canvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                if (showChrome) {
                    TopHeader(
                        title = tabTitle(activeTab),
                        onRefresh = { if (!busy) refresh() }
                    )
                } else if (current is ScreenState.DevicePrompt) {
                    TopHeader(title = "InstaBox", onRefresh = null)
                }
            },
            bottomBar = {
                if (showChrome) {
                    BottomNavBar(
                        selected = activeTab,
                        hasUpdateBadge = availableUpdate != null,
                        onSelect = { idx ->
                            if (activeTab != idx && !busy) {
                                activeTab = idx
                                refresh()
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (current) {
                    is ScreenState.Login -> LoginView(
                        error = current.error,
                        onLogin = { startLogin() }
                    )
                    is ScreenState.DevicePrompt -> DevicePromptView(
                        auth = current.auth,
                        onOpenBrowser = { openAuthBrowser() },
                        onCheckNow = { checkAuthNow() },
                        onCopyCode = { copyUserCode(current.auth.userCode) },
                        onCancel = { showLogin("") }
                    )
                    is ScreenState.Loading -> LoadingView(message = current.message)
                    is ScreenState.Servers -> ServersView(
                        boxes = current.boxes,
                        progress = machineProgress,
                        updatedAt = current.updatedAt,
                        scroll = serverScroll,
                        onOpenDetails = { screen = current.copy(selected = it) },
                        onPickIdle = { idlePickerMachine = it },
                        onAction = { box, action, label ->
                            val execute = { changeMachine(box, action, 0, "${label}中") }
                            when (action) {
                                "delete" -> confirmDialog = ConfirmDialogState(
                                    title = "删除 ${box.name}？",
                                    message = "这台服务器和磁盘上的所有数据将永久删除，无法恢复。" +
                                        if (box.mac) "如仍在最低租期内，将在租期结束时删除。" else "",
                                    confirmLabel = "确认删除",
                                    destructive = true,
                                    onConfirm = execute
                                )
                                "suspend" -> confirmDialog = ConfirmDialogState(
                                    title = "暂停 ${box.name}？",
                                    message = "运行中的任务将会暂停，连接会断开。手动暂停后需要手动恢复。",
                                    confirmLabel = "确认暂停",
                                    destructive = true,
                                    onConfirm = execute
                                )
                                else -> execute()
                            }
                        }
                    )
                    is ScreenState.Spending -> SpendingView(usage = current.usage)
                    is ScreenState.Profile -> ProfileView(
                        me = current.me,
                        availableUpdate = availableUpdate,
                        checkingUpdate = checkingUpdate,
                        updateChecked = updateChecked,
                        onCheckUpdate = {
                            val cached = availableUpdate
                            if (cached != null) {
                                updateDialog = UpdateDialogState.Available(cached)
                            } else {
                                checkForUpdate(silent = false)
                            }
                        },
                        onLogout = { logout() }
                    )
                    is ScreenState.Error -> ErrorView(
                        message = current.message,
                        showLogout = !current.signedIn || activeTab == 2,
                        onRetry = { refresh() },
                        onLogout = { logout() }
                    )
                }
            }
        }

        idlePickerMachine?.let { machine ->
            IdlePickerDialog(
                machine = machine,
                onDismiss = { idlePickerMachine = null },
                onPicked = { seconds ->
                    idlePickerMachine = null
                    if (seconds != machine.idle) {
                        val note = if (seconds == 0) {
                            "关闭后，机器可能持续运行并消耗额度。"
                        } else {
                            "设置在下次唤醒后仍生效。"
                        }
                        confirmDialog = ConfirmDialogState(
                            title = "修改 ${machine.name} 的休眠时间？",
                            message = "${idleLabel(machine.idle)}  →  ${idleLabel(seconds)}\n$note",
                            confirmLabel = "保存",
                            onConfirm = { changeMachine(machine, "idle", seconds, "保存中") }
                        )
                    }
                }
            )
        }

        confirmDialog?.let { dlg ->
            ConfirmModal(
                state = dlg,
                onDismiss = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    dlg.onConfirm()
                }
            )
        }

        updateDialog?.let { state ->
            UpdateModal(
                state = state,
                onDismiss = {
                    if (state is UpdateDialogState.Downloading) cancelDownloadUpdate()
                    else updateDialog = null
                },
                onDownload = { startDownloadUpdate(it) },
                onOpenBrowser = { release ->
                    val target = release.htmlUrl.ifEmpty { release.apkUrl }
                    if (target.isNotEmpty()) openBrowser(Uri.parse(target))
                },
                onRequestPermission = { requestInstallPermission(it) }
            )
        }
    }
}

@Composable
private fun InstaBoxTheme(content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = Palette.Ink,
        onPrimary = Color.White,
        secondary = Palette.TextBody,
        onSecondary = Color.White,
        background = Palette.Canvas,
        onBackground = Palette.Ink,
        surface = Palette.Surface,
        onSurface = Palette.Ink,
        surfaceVariant = Palette.Subtle,
        onSurfaceVariant = Palette.TextSecondary,
        outline = Palette.Border,
        error = Palette.Red
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun tabTitle(index: Int): String = when (index) {
    1 -> "花费"
    2 -> "个人中心"
    else -> "云服务器"
}

internal fun idleLabel(seconds: Int): String = if (seconds == 0) "不休眠" else "${seconds / 60} 分钟"

private fun formatMoney(amount: Double): String {
    if (!amount.isFinite()) return "—"
    return if (amount > 0.0 && amount < 0.01) {
        String.format(Locale.US, "$%.4f", amount)
    } else {
        String.format(Locale.US, "$%.2f", amount)
    }
}

private fun fieldText(obj: JSONObject?, key: String, fallback: String): String {
    if (obj == null || obj.isNull(key)) return fallback
    val value = obj.optString(key).trim()
    return value.ifEmpty { fallback }
}

@Composable
private fun BrandHeroMark(size: Dp, cornerRadius: Dp) {
    Surface(
        modifier = Modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = Palette.Surface,
        border = BorderStroke(1.dp, Palette.Border)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.icon),
                contentDescription = "InstaBox",
                modifier = Modifier.size(size * 0.64f)
            )
        }
    }
}

@Composable
private fun SectionFrame(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Palette.Surface,
        border = BorderStroke(1.dp, Palette.Border)
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
private fun TopHeader(title: String, onRefresh: (() -> Unit)?) {
    Surface(
        color = Palette.Canvas,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.icon),
                    contentDescription = "InstaBox",
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Ink,
                    letterSpacing = (-0.25).sp,
                    modifier = Modifier.weight(1f)
                )
                if (onRefresh != null) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "刷新",
                                onClick = onRefresh
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.refresh),
                            contentDescription = "刷新",
                            tint = Palette.TextBody,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Palette.Border)
        }
    }
}

@Composable
private fun BottomNavBar(
    selected: Int,
    hasUpdateBadge: Boolean,
    onSelect: (Int) -> Unit
) {
    val tabs = listOf(
        Triple("云服务器", R.drawable.server, 0),
        Triple("花费", R.drawable.wallet, 1),
        Triple("个人中心", R.drawable.user, 2)
    )
    Surface(
        color = Palette.Canvas,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.5.dp, color = Palette.Border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { (label, iconRes, idx) ->
                    val isSelected = selected == idx
                    val tint = if (isSelected) Palette.Ink else Palette.TextMuted
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(idx) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = label,
                                tint = tint,
                                modifier = Modifier.size(18.dp)
                            )
                            if (idx == 2 && hasUpdateBadge) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 1.dp, end = 1.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Palette.Red)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginView(error: String, onLogin: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1.1f))
        BrandHeroMark(size = 54.dp, cornerRadius = 14.dp)
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "InstaBox",
            fontSize = 23.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Ink,
            letterSpacing = (-0.5).sp
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "管理云服务器实例、休眠策略与实时用量",
            fontSize = 13.sp,
            color = Palette.TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "设备码授权  ·  本机 Keystore 加密",
            fontSize = 11.5.sp,
            color = Palette.TextMuted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.weight(1.4f))
        if (error.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                shape = RoundedCornerShape(10.dp),
                color = Palette.RedSoft,
                border = BorderStroke(1.dp, Palette.RedBorder)
            ) {
                Text(
                    text = error,
                    fontSize = 12.sp,
                    color = Palette.Red,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)
                )
            }
        }
        Button(
            onClick = onLogin,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.Ink,
                contentColor = Color.White
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
        ) {
            Text(
                text = "使用 InstaBox 登录",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "在官方网页完成授权后，请返回此应用",
            fontSize = 11.5.sp,
            color = Palette.TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "非官方客户端 · 凭据仅保存在本机",
            fontSize = 11.sp,
            color = Palette.TextMuted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun DevicePromptView(
    auth: DeviceAuthState,
    onOpenBrowser: () -> Unit,
    onCheckNow: () -> Unit,
    onCopyCode: () -> Unit,
    onCancel: () -> Unit
) {
    val isChecking = auth.phase == AuthPollPhase.CHECKING
    val isSucceeded = auth.phase == AuthPollPhase.SUCCEEDED
    val isRetrying = auth.phase == AuthPollPhase.RETRYING

    val (bannerBg, bannerInk) = when {
        isSucceeded -> Palette.EmeraldSoft to Palette.Emerald
        isRetrying -> Palette.AmberSoft to Palette.Amber
        isChecking || auth.openedBrowser -> Palette.Surface to Palette.Ink
        else -> Palette.Surface to Palette.TextSecondary
    }
    val statusText = auth.statusNote.ifEmpty {
        if (auth.openedBrowser) "已打开官方页面，授权后切回将自动登录" else "点击下方按钮前往官方页面核对授权码"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 22.dp)
    ) {
        Text(
            text = "确认设备授权",
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Ink,
            letterSpacing = (-0.3).sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "打开官方页面并核对下方授权码，确认后切回本应用即可自动完成登录。",
            fontSize = 13.sp,
            color = Palette.TextSecondary,
            lineHeight = 19.sp
        )
        Spacer(modifier = Modifier.height(18.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = Palette.Subtle,
            border = BorderStroke(1.dp, when {
                isSucceeded -> Palette.EmeraldBorder
                isRetrying -> Palette.AmberBorder
                else -> Palette.Border
            })
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "设备授权码",
                        fontSize = 11.5.sp,
                        color = Palette.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Palette.Surface)
                            .border(1.dp, Palette.Border, RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button, onClick = onCopyCode)
                            .padding(horizontal = 10.dp, vertical = 4.5.dp)
                    ) {
                        Text(
                            text = "复制授权码",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Palette.Ink
                        )
                    }
                }
                SelectionContainer {
                    Text(
                        text = auth.userCode,
                        fontSize = 27.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 3.sp,
                        color = Palette.Ink,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    )
                }
                HorizontalDivider(thickness = 0.75.dp, color = Palette.Border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bannerBg)
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSucceeded) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Palette.Emerald),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "✓",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.7.dp,
                            color = bannerInk,
                            trackColor = Palette.Inset
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = statusText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = bannerInk,
                            lineHeight = 17.sp
                        )
                        if (auth.lastCheckedAt.isNotEmpty() && !isSucceeded) {
                            Spacer(modifier = Modifier.height(1.dp))
                            Text(
                                text = "上次检测 ${auth.lastCheckedAt}",
                                style = TextStyle(
                                    fontSize = 10.5.sp,
                                    color = Palette.TextMuted,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        if (auth.openedBrowser) {
            Button(
                onClick = onCheckNow,
                enabled = !isChecking && !isSucceeded,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Ink,
                    contentColor = Color.White,
                    disabledContainerColor = Palette.Ink.copy(alpha = 0.55f),
                    disabledContentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "正在验证授权...", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                } else {
                    Text(text = "我已完成授权，立即检查", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenBrowser,
                    enabled = !isSucceeded,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Palette.BorderStrong),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Palette.Surface,
                        contentColor = Palette.TextBody
                    )
                ) {
                    Text(text = "重新打开授权页", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !isSucceeded,
                    modifier = Modifier
                        .width(88.dp)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Palette.Border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Palette.Surface,
                        contentColor = Palette.TextSecondary
                    )
                ) {
                    Text(text = "取消", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        } else {
            Button(
                onClick = onOpenBrowser,
                enabled = !isSucceeded,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Ink,
                    contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
            ) {
                Text(text = "打开官方授权页", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onCancel,
                enabled = !isSucceeded,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Palette.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Palette.Surface,
                    contentColor = Palette.TextBody
                )
            ) {
                Text(text = "取消", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun LoadingView(message: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp,
            color = Palette.Ink,
            trackColor = Palette.Inset
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            fontSize = 12.5.sp,
            color = Palette.TextSecondary
        )
    }
}

@Composable
private fun ErrorView(
    message: String,
    showLogout: Boolean,
    onRetry: () -> Unit,
    onLogout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        SectionFrame(padding = PaddingValues(18.dp)) {
            Text(
                text = "暂未确认结果",
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Palette.Ink
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                fontSize = 12.5.sp,
                color = Palette.Red,
                lineHeight = 19.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Ink,
                    contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
            ) {
                Text(text = "重新读取状态", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (showLogout) {
            Spacer(modifier = Modifier.height(12.dp))
            LogoutOutlineButton(onClick = onLogout)
        }
    }
}

@Composable
private fun ServersView(
    boxes: List<Machine>,
    progress: Map<String, String>,
    updatedAt: String,
    scroll: ScrollState,
    onOpenDetails: (Machine) -> Unit,
    onPickIdle: (Machine) -> Unit,
    onAction: (Machine, String, String) -> Unit
) {
    val runningCount = boxes.count { it.state == "running" }
    val standbyCount = boxes.size - runningCount

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (runningCount > 0) Palette.Emerald else Palette.TextMuted)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = "运行中 $runningCount  ·  待机 $standbyCount  ·  共 ${boxes.size} 台",
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.TextSecondary,
                    fontFeatureSettings = "tnum"
                ),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$updatedAt 更新",
                style = TextStyle(
                    fontSize = 11.sp,
                    color = Palette.TextMuted,
                    fontFeatureSettings = "tnum"
                )
            )
        }

        if (boxes.isEmpty()) {
            SectionFrame(padding = PaddingValues(vertical = 36.dp, horizontal = 16.dp)) {
                Text(
                    text = "当前账号下没有机器",
                    fontSize = 12.5.sp,
                    color = Palette.TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            boxes.forEach { box ->
                MachineItem(
                    box = box,
                    progress = progress[box.id],
                    onOpenDetails = { onOpenDetails(box) },
                    onPickIdle = { onPickIdle(box) },
                    onAction = { action, label -> onAction(box, action, label) }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

internal fun Machine.statusColor() = when (state) {
    "running" -> Palette.Emerald
    "error" -> Palette.Red
    "stopped" -> Palette.TextSecondary
    else -> Palette.Amber
}

@Composable
private fun MachineItem(
    box: Machine,
    progress: String?,
    onOpenDetails: () -> Unit,
    onPickIdle: () -> Unit,
    onAction: (String, String) -> Unit
) {
    val enabled = progress == null
    val statusColor = if (enabled) box.statusColor() else Palette.Amber
    val memText = if (box.memory % 1024 == 0) "${box.memory / 1024} GiB" else "${box.memory} MiB"
    val specLine = buildString {
        append("${box.cores} 核 · $memText · ${box.disk} GiB")
        if (box.gpu.isNotEmpty()) append(" · ${box.gpu}")
        append("  /  ${box.template}")
    }

    SectionFrame {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = "查看 ${box.name} 详情",
                    onClick = onOpenDetails
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = box.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.Ink,
                        letterSpacing = (-0.25).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (box.main) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "主力机",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = Palette.TextBody,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Palette.Subtle)
                                .border(0.75.dp, Palette.Border, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.5.dp, vertical = 1.5.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                if (!enabled) {
                    CircularProgressIndicator(Modifier.size(12.dp), color = statusColor, strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = progress ?: box.label(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = statusColor
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = specLine,
                    style = TextStyle(
                        fontSize = 12.5.sp,
                        color = Palette.TextSecondary,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.Subtle)
                        .padding(start = 8.dp, end = 5.dp, top = 3.dp, bottom = 3.dp)
                ) {
                    Text(
                        text = "详情",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Palette.TextBody
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        painter = painterResource(id = R.drawable.chevron_right),
                        contentDescription = null,
                        tint = Palette.TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.75.dp, color = Palette.Divider)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "空闲休眠",
                    fontSize = 12.sp,
                    color = Palette.TextSecondary
                )
                Spacer(modifier = Modifier.width(8.dp))
                val idleText = idleLabel(box.idle)
                if (box.editable()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Palette.Subtle)
                            .border(0.75.dp, Palette.Border, RoundedCornerShape(6.dp))
                            .clickable(enabled = enabled, role = Role.Button, onClick = onPickIdle)
                            .padding(horizontal = 9.dp, vertical = 4.5.dp)
                    ) {
                        Text(
                            text = "$idleText  ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Palette.Ink
                        )
                    }
                } else {
                    Text(
                        text = idleText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Palette.TextBody
                    )
                }
            }

            if (box.deletable()) {
                TextButton(
                    onClick = { onAction("delete", "删除") },
                    enabled = enabled,
                    modifier = Modifier.height(34.dp).width(48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("删除", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }

            val action = box.action()
            if (action.isNotEmpty()) {
                val isPause = action == "suspend"
                val buttonLabel = when (action) {
                    "suspend" -> "暂停"
                    "wake" -> "唤醒"
                    "resume" -> "恢复"
                    else -> "启动"
                }
                Spacer(modifier = Modifier.width(10.dp))
                if (isPause) {
                    OutlinedButton(
                        onClick = { onAction(action, buttonLabel) },
                        enabled = enabled,
                        modifier = Modifier
                            .height(34.dp)
                            .widthIn(min = 82.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Palette.BorderStrong),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Palette.Surface,
                            contentColor = Palette.Ink
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp)
                    ) {
                        Text(text = buttonLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    Button(
                        onClick = { onAction(action, buttonLabel) },
                        enabled = enabled,
                        modifier = Modifier
                            .height(34.dp)
                            .widthIn(min = 82.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.Ink,
                            contentColor = Color.White
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp)
                    ) {
                        Text(text = buttonLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        if (box.pending) {
            Text(
                text = "操作进行中，请稍后刷新",
                fontSize = 11.5.sp,
                color = Palette.Amber,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
            )
        }
    }
}

@Composable
private fun SpendingView(usage: JSONObject) {
    val cost = usage.optJSONObject("cost")
    val total = cost?.optDouble("costUSD") ?: Double.NaN
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (cost == null || !total.isFinite()) {
            SectionFrame(padding = PaddingValues(vertical = 36.dp, horizontal = 16.dp)) {
                Text(
                    text = "本月暂无费用数据",
                    fontSize = 12.5.sp,
                    color = Palette.TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            return
        }

        val allowance = cost.optDouble("allowanceUSD")
        val remaining = cost.optDouble("creditRemainingUSD")
        val overage = cost.optDouble("overageUSD")
        val period = cost.optString("periodStart", "")
        val month = if (period.length >= 7) period.substring(0, 7) else "本月"

        val hasRatio = allowance > 0.0 && remaining.isFinite()
        val usedRatio = if (hasRatio) ((1.0 - remaining / allowance).coerceIn(0.0, 1.0)).toFloat() else 0f
        val barColor = when {
            overage > 0.0 -> Palette.Red
            usedRatio > 0.8f -> Palette.Amber
            else -> Palette.Ink
        }
        val ratioLabelColor = when {
            overage > 0.0 -> Palette.Red
            usedRatio > 0.8f -> Palette.Amber
            else -> Palette.TextSecondary
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$month · 用量费用",
                    fontSize = 12.5.sp,
                    color = Palette.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                if (hasRatio) {
                    Text(
                        text = String.format(Locale.US, "已用 %.1f%%", usedRatio * 100f),
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = ratioLabelColor,
                            fontFeatureSettings = "tnum"
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row {
                Text(
                    text = formatMoney(total),
                    modifier = Modifier.alignByBaseline(),
                    style = TextStyle(
                        fontSize = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.Ink,
                        letterSpacing = (-0.9).sp,
                        fontFeatureSettings = "tnum"
                    )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "USD",
                    modifier = Modifier.alignByBaseline(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.TextMuted
                )
            }

            if (hasRatio) {
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Palette.Inset)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(usedRatio.coerceAtLeast(0.015f))
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(barColor)
                    )
                }
            }
        }

        SectionFrame {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                MetricCell(
                    label = "剩余额度",
                    value = formatMoney(remaining),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .fillMaxHeight()
                        .background(Palette.Divider)
                )
                MetricCell(
                    label = "包含额度",
                    value = formatMoney(allowance),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .fillMaxHeight()
                        .background(Palette.Divider)
                )
                MetricCell(
                    label = "超额费用",
                    value = formatMoney(overage),
                    valueColor = if (overage > 0.0) Palette.Red else Palette.Ink,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "费用明细",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Palette.TextSecondary,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            SectionFrame {
                val keys = listOf("vcpuUSD", "memUSD", "storageUSD", "egressUSD", "gpuUSD", "macosUSD", "extraStartsUSD")
                val labels = listOf("处理器", "内存", "存储", "出站流量", "GPU", "macOS", "额外启动")
                var accounted = 0.0
                val rows = mutableListOf<Pair<String, Double>>()
                keys.forEachIndexed { idx, key ->
                    val amount = cost.optDouble(key)
                    if (amount.isFinite() && (amount != 0.0 || idx < 4)) {
                        accounted += amount
                        rows.add(labels[idx] to amount)
                    }
                }
                if (total - accounted > 0.00005) {
                    rows.add("其他用量" to (total - accounted))
                }
                rows.forEachIndexed { index, (label, amount) ->
                    KeyValueRow(
                        label = label,
                        value = String.format(Locale.US, "$%.4f", amount),
                        monospaceValue = true
                    )
                    if (index < rows.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = Palette.Divider,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val rated = cost.optString("ratedUntil", "")
            if (rated.length >= 16) {
                Text(
                    text = "计费截至 ${rated.substring(0, 16).replace('T', ' ')} UTC",
                    fontSize = 11.sp,
                    color = Palette.TextMuted
                )
            }
            Text(
                text = "用量费用为抵扣前金额，实际扣款以账单为准。",
                fontSize = 11.sp,
                color = Palette.TextMuted
            )
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    valueColor: Color = Palette.Ink,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = Palette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = TextStyle(
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                letterSpacing = (-0.3).sp,
                fontFeatureSettings = "tnum"
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ProfileView(
    me: JSONObject,
    availableUpdate: ReleaseInfo?,
    checkingUpdate: Boolean,
    updateChecked: Boolean,
    onCheckUpdate: () -> Unit,
    onLogout: () -> Unit
) {
    val mail = fieldText(me, "email", "未提供邮箱")
    val login = fieldText(me, "login", "InstaBox 用户")
    val name = fieldText(me, "name", login)
    val org = me.optJSONObject("org")
    val initial = name.substring(0, name.offsetByCodePoints(0, 1)).uppercase(Locale.ROOT)
    val tier = fieldText(org, "tier", "—").uppercase(Locale.ROOT)
    val orgName = fieldText(org, "name", "个人空间")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Palette.Ink),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initial,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
            Spacer(modifier = Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = mail,
                    fontSize = 12.5.sp,
                    color = Palette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = tier,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                color = Palette.Ink,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Palette.Subtle)
                    .border(1.dp, Palette.Border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.5.dp, vertical = 3.5.dp)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "账号与客户端",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Palette.TextSecondary,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            SectionFrame {
                KeyValueRow(label = "登录名", value = fieldText(me, "login", "—"))
                HorizontalDivider(thickness = 0.5.dp, color = Palette.Divider, modifier = Modifier.padding(horizontal = 14.dp))
                KeyValueRow(label = "当前空间", value = orgName)
                HorizontalDivider(thickness = 0.5.dp, color = Palette.Divider, modifier = Modifier.padding(horizontal = 14.dp))
                KeyValueRow(label = "客户端", value = "InstaBox ${BuildConfig.VERSION_NAME}")
                HorizontalDivider(thickness = 0.5.dp, color = Palette.Divider, modifier = Modifier.padding(horizontal = 14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clickable(enabled = !checkingUpdate, onClick = onCheckUpdate)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "检查更新",
                        fontSize = 13.sp,
                        color = Palette.TextBody,
                        modifier = Modifier.weight(1f)
                    )
                    when {
                        checkingUpdate -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.6.dp,
                                color = Palette.Ink
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "检查中",
                                fontSize = 12.sp,
                                color = Palette.TextMuted
                            )
                        }
                        availableUpdate != null -> {
                            Text(
                                text = "发现 v${availableUpdate.version}  ›",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Palette.Ink,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Palette.Subtle)
                                    .border(0.75.dp, Palette.Border, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 7.5.dp, vertical = 2.5.dp)
                            )
                        }
                        updateChecked -> {
                            Text(
                                text = "已是最新  ›",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Palette.Emerald
                            )
                        }
                        else -> {
                            Text(
                                text = "GitHub Releases  ›",
                                fontSize = 12.sp,
                                color = Palette.TextMuted
                            )
                        }
                    }
                }
            }
        }

        LogoutOutlineButton(onClick = onLogout)

        Text(
            text = "非官方客户端 · 登录凭据仅在本机加密保存",
            fontSize = 11.sp,
            color = Palette.TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        )
    }
}

@Composable
private fun KeyValueRow(
    label: String,
    value: String,
    monospaceValue: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = Palette.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = TextStyle(
                fontSize = 13.sp,
                fontFamily = if (monospaceValue) FontFamily.Monospace else FontFamily.Default,
                fontWeight = FontWeight.Medium,
                color = Palette.Ink,
                fontFeatureSettings = if (monospaceValue) "tnum" else null
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LogoutOutlineButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Palette.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Palette.Surface,
            contentColor = Palette.Red
        )
    ) {
        Text(text = "退出登录", fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun IdlePickerDialog(
    machine: Machine,
    onDismiss: () -> Unit,
    onPicked: (Int) -> Unit
) {
    val options = buildList {
        add(0 to "不自动休眠")
        for (min in 5..30) add(min * 60 to "$min 分钟")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = "空闲休眠 · ${machine.name}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Palette.Ink
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(options) { _, (seconds, label) ->
                    val selected = seconds == machine.idle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Palette.Subtle else Color.Transparent)
                            .clickable { onPicked(seconds) }
                            .padding(horizontal = 12.dp, vertical = 9.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (selected) 4.dp else 1.2.dp,
                                    color = if (selected) Palette.Ink else Palette.BorderStrong,
                                    shape = CircleShape
                                )
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = Palette.Ink
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", fontSize = 13.sp, color = Palette.TextSecondary)
            }
        }
    )
}

@Composable
private fun ConfirmModal(
    state: ConfirmDialogState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = state.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Palette.Ink
            )
        },
        text = {
            Text(
                text = state.message,
                fontSize = 13.sp,
                color = Palette.TextSecondary,
                lineHeight = 19.sp
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", fontSize = 13.sp, color = Palette.TextSecondary)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.destructive) Palette.Red else Palette.Ink,
                    contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                contentPadding = PaddingValues(horizontal = 15.dp, vertical = 6.dp)
            ) {
                Text(text = state.confirmLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
    else String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

@Composable
private fun UpdateModal(
    state: UpdateDialogState,
    onDismiss: () -> Unit,
    onDownload: (ReleaseInfo) -> Unit,
    onOpenBrowser: (ReleaseInfo) -> Unit,
    onRequestPermission: (File) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(14.dp),
        title = {
            when (state) {
                is UpdateDialogState.Available -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "发现新版本",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Ink,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "v${state.release.version}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Ink,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Palette.Subtle)
                                .border(0.75.dp, Palette.Border, RoundedCornerShape(5.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                is UpdateDialogState.Downloading -> {
                    Text(
                        text = "正在下载 v${state.release.version}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.Ink
                    )
                }
                is UpdateDialogState.NeedPermission -> {
                    Text(
                        text = "需要安装权限",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.Ink
                    )
                }
                is UpdateDialogState.Error -> {
                    Text(
                        text = "更新失败",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.Ink
                    )
                }
            }
        },
        text = {
            when (state) {
                is UpdateDialogState.Available -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val sizeText = formatFileSize(state.release.sizeBytes)
                        Text(
                            text = buildString {
                                append("当前 v${BuildConfig.VERSION_NAME} → 最新 v${state.release.version}")
                                if (sizeText.isNotEmpty()) append(" · $sizeText")
                            },
                            fontSize = 12.sp,
                            color = Palette.TextSecondary
                        )
                        if (state.release.notes.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = Palette.Subtle,
                                border = BorderStroke(0.75.dp, Palette.Border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                            ) {
                                Text(
                                    text = state.release.notes,
                                    fontSize = 12.sp,
                                    color = Palette.TextBody,
                                    lineHeight = 18.sp,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(11.dp)
                                )
                            }
                        }
                    }
                }
                is UpdateDialogState.Downloading -> {
                    val ratio = if (state.total > 0L) {
                        (state.downloaded.toFloat() / state.total.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Palette.Inset)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio.coerceAtLeast(0.04f))
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Palette.Ink)
                            )
                        }
                        val detail = if (state.total > 0L) {
                            "${(ratio * 100).toInt()}%  ·  ${formatFileSize(state.downloaded)} / ${formatFileSize(state.total)}"
                        } else {
                            formatFileSize(state.downloaded).ifEmpty { "连接中..." }
                        }
                        Text(
                            text = detail,
                            style = TextStyle(
                                fontSize = 12.sp,
                                color = Palette.TextSecondary,
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                }
                is UpdateDialogState.NeedPermission -> {
                    Text(
                        text = "安装包已下载完成。请在系统设置中开启「允许来自此来源的应用」，返回后将自动继续安装。",
                        fontSize = 12.5.sp,
                        color = Palette.TextSecondary,
                        lineHeight = 19.sp
                    )
                }
                is UpdateDialogState.Error -> {
                    Text(
                        text = state.message,
                        fontSize = 12.5.sp,
                        color = Palette.Red,
                        lineHeight = 19.sp
                    )
                }
            }
        },
        dismissButton = {
            when (state) {
                is UpdateDialogState.Available -> {
                    Row {
                        TextButton(onClick = { onOpenBrowser(state.release) }) {
                            Text(text = "浏览器", fontSize = 12.5.sp, color = Palette.TextSecondary)
                        }
                        TextButton(onClick = onDismiss) {
                            Text(text = "稍后", fontSize = 12.5.sp, color = Palette.TextSecondary)
                        }
                    }
                }
                is UpdateDialogState.Downloading -> {
                    TextButton(onClick = onDismiss) {
                        Text(text = "取消", fontSize = 12.5.sp, color = Palette.TextSecondary)
                    }
                }
                is UpdateDialogState.NeedPermission -> {
                    TextButton(onClick = onDismiss) {
                        Text(text = "取消", fontSize = 12.5.sp, color = Palette.TextSecondary)
                    }
                }
                is UpdateDialogState.Error -> {
                    TextButton(onClick = { onOpenBrowser(state.release) }) {
                        Text(text = "浏览器下载", fontSize = 12.5.sp, color = Palette.TextSecondary)
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateDialogState.Available -> {
                    Button(
                        onClick = { onDownload(state.release) },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.Ink,
                            contentColor = Color.White
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 6.dp)
                    ) {
                        Text(text = "立即更新", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateDialogState.Downloading -> {}
                is UpdateDialogState.NeedPermission -> {
                    Button(
                        onClick = { onRequestPermission(state.file) },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.Ink,
                            contentColor = Color.White
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 6.dp)
                    ) {
                        Text(text = "去开启权限", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateDialogState.Error -> {
                    Button(
                        onClick = { onDownload(state.release) },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.Ink,
                            contentColor = Color.White
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 6.dp)
                    ) {
                        Text(text = "重试", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    )
}
