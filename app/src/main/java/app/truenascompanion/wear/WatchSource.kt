package app.truenascompanion.wear

/**
 * Which watch messages the phone listens to. Google Play services already only delivers messages from a paired device
 * running an app with our package name and signing key; on top of that, the sending node must advertise the YTN watch
 * capability ([app.truenascompanion.wearlink.WearLink.CAPABILITY_WATCH]). Power requests still only post a
 * notification that opens the confirmation in the app ([WatchPower]).
 */
object WatchSource {
    /** Pure, unit tested: unknown or blank senders, or an empty / unavailable capability list, are refused. */
    fun accepts(sourceNodeId: String?, watchNodeIds: Set<String>?): Boolean =
        !sourceNodeId.isNullOrBlank() && watchNodeIds != null && sourceNodeId in watchNodeIds
}
