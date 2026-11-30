package app.truenascompanion

import app.truenascompanion.data.update.UpdateCheckWorker
import kotlinx.coroutines.launch

/** Full-flavor startup: daily GitHub update check (opt-out). */
object DistributionHooks {
    fun onAppStart(app: TrueNasApp, container: AppContainer) {
        container.appScope.launch {
            UpdateCheckWorker.createChannel(app)
        }
        container.appScope.launch {
            container.settings.autoUpdateCheck.collect { UpdateCheckWorker.sync(app, it) }
        }
    }
}
