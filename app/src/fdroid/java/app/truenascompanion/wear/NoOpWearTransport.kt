package app.truenascompanion.wear

import android.content.Context

/** F-Droid builds have no Play services Wearable Data Layer. */
object NoOpWearTransport : WearTransport {
    override suspend fun watchReachable(): Boolean = false
    override suspend fun put(path: String, bytes: ByteArray, urgent: Boolean) = Unit
}

object WearTransports {
    fun create(context: Context): WearTransport = NoOpWearTransport
}
