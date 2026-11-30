package app.truenascompanion

/** F-Droid flavor: updates come from the store, not from GitHub inside the app. */
object DistributionHooks {
    fun onAppStart(app: TrueNasApp, container: AppContainer) = Unit
}
