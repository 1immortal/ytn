package app.truenascompanion.ui.connection

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.truenascompanion.data.model.ServerConfig
import app.truenascompanion.data.net.LocalNetworkAccess
import app.truenascompanion.ui.components.ConfirmDialog

/**
 * Issue #22: on Android 17 explains, then asks for, local network access when a saved server is on the home network
 * (or before the first setup). Re-checks on every resume (the user may change it in Settings) and reconnects once
 * it's granted. "Not now" hides it until the next app start.
 */
@Composable
fun LocalNetworkGate(servers: List<ServerConfig>, onGranted: () -> Unit) {
    if (!LocalNetworkAccess.enforced()) return
    val context = LocalContext.current
    var granted by remember { mutableStateOf(LocalNetworkAccess.refresh(context)) }
    var dismissed by rememberSaveable { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                val now = LocalNetworkAccess.refresh(context)
                if (now && !granted) onGranted()
                granted = now
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = LocalNetworkAccess.refresh(context)
        if (ok) onGranted()
        else if (context.activity()?.shouldShowRequestPermissionRationale(LocalNetworkAccess.PERMISSION) == false) blocked = true
        else dismissed = true
    }
    val relevant = servers.isEmpty() || servers.any(LocalNetworkAccess::needsLan)
    if (granted || dismissed || !relevant) return
    if (blocked) {
        ConfirmDialog(
            title = "Local network access is off",
            text = "YTN can't reach your NAS on your home network. In Android settings, open Permissions › " +
                "Nearby devices and choose Allow.",
            confirmLabel = "Open settings",
            icon = Icons.Rounded.Lan,
            onConfirm = { blocked = false; dismissed = true; openAppSettings(context) },
            onDismiss = { blocked = false; dismissed = true },
        )
    } else {
        ConfirmDialog(
            title = "Allow access to your home network",
            text = "Android 17 asks apps for permission before they connect to devices on your local network, " +
                "like your TrueNAS server. YTN only uses it to talk to your own NAS (and to send Wake-on-LAN). " +
                "It doesn't scan your network or share anything.\n\nAndroid will ask about \"Nearby devices\" next.",
            confirmLabel = "Continue",
            icon = Icons.Rounded.Lan,
            onConfirm = { launcher.launch(LocalNetworkAccess.PERMISSION) },
            onDismiss = { dismissed = true },
        )
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun openAppSettings(context: Context) = runCatching {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
