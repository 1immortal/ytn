package app.truenascompanion.ui.system

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import app.truenascompanion.data.update.ReleaseInfo
import app.truenascompanion.data.update.UpdateChecker
import app.truenascompanion.data.update.UpdateChannel
import app.truenascompanion.data.update.UpdateResult
import app.truenascompanion.ui.components.GlowButton
import app.truenascompanion.ui.theme.LocalStatusColors
import app.truenascompanion.data.model.Health
import app.truenascompanion.util.Format
import java.io.File

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val progress: Float) : DownloadState
    data class Ready(val file: File) : DownloadState
    data class Failed(val message: String) : DownloadState
}

@Composable
fun UpdateChannelRow(channel: UpdateChannel, onSelect: (UpdateChannel) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Update channel", style = MaterialTheme.typography.titleSmall)
        Text(
            "Release is the signed production APK. Debug is for developers (different package id and signing key). " +
                "Switching channels usually requires uninstalling the other build first — Android will not replace an app with a different signature or package name.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            UpdateChannel.entries.forEachIndexed { index, ch ->
                SegmentedButton(
                    selected = channel == ch,
                    onClick = { onSelect(ch) },
                    shape = SegmentedButtonDefaults.itemShape(index, UpdateChannel.entries.size),
                ) { Text(ch.label, maxLines = 1) }
            }
        }
    }
}
/** Stateless app-update block: status, check / view button, update channel and daily check (also used by previews). */
@Composable
fun AppUpdateContent(
    result: UpdateResult?,
    checking: Boolean,
    auto: Boolean,
    channel: UpdateChannel,
    onCheck: () -> Unit,
    onView: () -> Unit,
    onChannel: (UpdateChannel) -> Unit,
    onAutoCheck: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        UpdateStatusLine(result, checking)
        val available = result as? UpdateResult.Available
        if (available != null) {
            GlowButton(onClick = onView, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("View update ${available.release.version}", maxLines = 1)
            }
        } else {
            OutlinedButton(onClick = onCheck, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                if (checking) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                Text("Check for updates", maxLines = 1)
            }
        }
        UpdateChannelRow(channel = channel, onSelect = onChannel)
        SettingRow(Icons.Rounded.SystemUpdate, "Check for updates daily", "Asks GitHub once a day and notifies you about new versions. Nothing else is sent.", checked = auto, onCheckedChange = onAutoCheck)
    }
}

@Composable
private fun UpdateStatusLine(result: UpdateResult?, checking: Boolean) {
    val (health, text) = when {
        checking -> Health.UNKNOWN to "Checking GitHub for a newer version…"
        result is UpdateResult.Available -> Health.WARNING to "Version ${result.release.version} is available"
        result is UpdateResult.UpToDate -> Health.HEALTHY to "You have the latest version"
        result is UpdateResult.Unavailable -> Health.UNKNOWN to result.message
        else -> return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (health == Health.HEALTHY) { Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = LocalStatusColors.current.of(health)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (health == Health.WARNING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Changelog + download/verify/install. No text fields, so it renders in previews. */
@Composable
fun UpdateDialog(
    current: String, release: ReleaseInfo, download: DownloadState, needsPermission: Boolean,
    onDownload: () -> Unit, onInstall: (File) -> Unit, onOpenPage: () -> Unit, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (download !is DownloadState.Downloading) onDismiss() },
        icon = { Icon(Icons.Rounded.SystemUpdate, null) },
        title = { Text("Update to ${release.version}") },
        text = {
            Column {
                Text("You have $current." + (release.apkSize?.let { " Download size ${Format.bytes(it)}." } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text("What's new", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(UpdateChecker.plainNotes(release.notes).ifBlank { "See the release page for details." }, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                when (download) {
                    DownloadState.Idle -> Text("The app is downloaded from GitHub, checked against its published SHA-256 and signature, then installed by Android.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is DownloadState.Downloading -> {
                        LinearProgressIndicator(progress = { download.progress }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text("Downloading… ${(download.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                    is DownloadState.Ready -> Text(
                        if (needsPermission) "Downloaded and verified. Android asks you once to allow YTN to install updates; turn it on, come back and tap Install."
                        else "Downloaded and verified. Android asks you to confirm the update.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    is DownloadState.Failed -> Text(download.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when (download) {
                DownloadState.Idle, is DownloadState.Failed -> GlowButton(onClick = onDownload) { Text(if (download is DownloadState.Failed) "Try again" else "Download & install", maxLines = 1) }
                is DownloadState.Downloading -> GlowButton(onClick = {}, enabled = false) { Text("Downloading…", maxLines = 1) }
                is DownloadState.Ready -> GlowButton(onClick = { onInstall(download.file) }) { Text(if (needsPermission) "Allow & install" else "Install", maxLines = 1) }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenPage) { Text("Release page", maxLines = 1) }
                if (download !is DownloadState.Downloading) TextButton(onClick = onDismiss) { Text("Later", maxLines = 1) }
            }
        },
    )
}
