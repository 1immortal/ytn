package app.truenascompanion.wear

/** The Data Layer, behind an interface so tests (and phones without Google Play services) don't need it. */
interface WearTransport {
    suspend fun watchReachable(): Boolean
    suspend fun put(path: String, bytes: ByteArray, urgent: Boolean)
}
