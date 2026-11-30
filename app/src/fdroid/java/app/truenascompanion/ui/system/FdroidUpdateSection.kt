package app.truenascompanion.ui.system

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

/** About › updates in the F-Droid flavor: no in-app APK installer; point at the store and GitHub. */
@Composable
fun UpdateSection() {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "This build is updated through F-Droid or IzzyOnDroid, not from inside the app. " +
                "It also doesn't include the Wear OS companion; that stays in the GitHub release build.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/1immortal/ytn/releases".toUri()))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("View releases on GitHub", maxLines = 1) }
    }
}
