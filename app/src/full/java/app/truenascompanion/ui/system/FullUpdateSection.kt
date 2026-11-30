package app.truenascompanion.ui.system

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.truenascompanion.AppContainer
import app.truenascompanion.BuildConfigInfo
import app.truenascompanion.data.update.ReleaseInfo
import app.truenascompanion.data.update.UpdateCheckWorker
import app.truenascompanion.data.update.UpdateChannel
import app.truenascompanion.data.update.UpdateInstaller
import app.truenascompanion.data.update.UpdateResult
import app.truenascompanion.data.update.UpdateVerificationException
import app.truenascompanion.ui.appViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import android.content.Intent

class UpdateViewModel(private val c: AppContainer, private val app: Application) : ViewModel() {
    val result: StateFlow<UpdateResult?> = c.updates.latest
    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()
    private val _download = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val download: StateFlow<DownloadState> = _download.asStateFlow()
    val autoCheck: StateFlow<Boolean> = c.settings.autoUpdateCheck.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val channel: StateFlow<UpdateChannel> = c.settings.updateChannel.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), UpdateChannel.defaultForBuild(),
    )
    private val installer = UpdateInstaller(app)
    val currentVersion: String = BuildConfigInfo.versionName(app)

    fun check() {
        if (_checking.value) return
        _checking.value = true
        viewModelScope.launch {
            c.updates.check(currentVersion, channel.value)
            _checking.value = false
        }
    }

    fun setAutoCheck(on: Boolean) = viewModelScope.launch {
        c.settings.setAutoUpdateCheck(on)
        UpdateCheckWorker.sync(app, on)
    }

    fun setChannel(ch: UpdateChannel) = viewModelScope.launch {
        if (ch == channel.value) return@launch
        c.settings.setUpdateChannel(ch)
        // Re-check against the new channel's APK asset / signer.
        _checking.value = true
        c.updates.check(currentVersion, ch)
        _checking.value = false
        resetDownload()
    }

    fun download(release: ReleaseInfo) {
        if (_download.value is DownloadState.Downloading) return
        _download.value = DownloadState.Downloading(0f)
        viewModelScope.launch {
            _download.value = try {
                DownloadState.Ready(installer.download(release) { p -> _download.value = DownloadState.Downloading(p) })
            } catch (e: UpdateVerificationException) {
                DownloadState.Failed(e.message ?: "The download couldn't be verified.")
            } catch (e: Throwable) {
                DownloadState.Failed("Download failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    val canInstall: Boolean get() = installer.canInstall()
    fun askInstallPermission() = installer.openInstallPermissionSettings()
    fun install(file: File) = runCatching { installer.install(file) }.onFailure { _download.value = DownloadState.Failed("Couldn't open the installer: ${it.message}") }
    fun resetDownload() { if (_download.value !is DownloadState.Downloading) _download.value = DownloadState.Idle }
}

/** About › updates: check now, daily auto-check, and the update dialog. */
@Composable
fun UpdateSection() {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val vm = appViewModel { UpdateViewModel(it, app) }
    val result by vm.result.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val auto by vm.autoCheck.collectAsStateWithLifecycle()
    val channel by vm.channel.collectAsStateWithLifecycle()
    val download by vm.download.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    AppUpdateContent(result, checking, auto, channel, onCheck = vm::check, onView = { showDialog = true }, onChannel = vm::setChannel, onAutoCheck = vm::setAutoCheck)

    val available = result as? UpdateResult.Available
    if (showDialog && available != null) {
        UpdateDialog(
            current = vm.currentVersion, release = available.release, download = download,
            onDownload = { vm.download(available.release) },
            onInstall = { file -> if (vm.canInstall) vm.install(file) else vm.askInstallPermission() },
            needsPermission = !vm.canInstall,
            onOpenPage = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, available.release.pageUrl.toUri())) } },
            onDismiss = { showDialog = false; vm.resetDownload() },
        )
    }
}
