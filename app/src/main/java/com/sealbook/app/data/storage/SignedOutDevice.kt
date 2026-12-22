package com.sealbook.app.data.storage

/**
 * The device last signed out here. A sign-in or a sync still running can hold its
 * keys for longer, so the stores that keep them refuse this device from then on.
 *
 * An enrollment always makes a new device id, so this never has to be lifted.
 */
object SignedOutDevice {
    @Volatile
    private var id: String? = null

    /** Called before the stores are cleared, so that a write is either refused or cleared with the rest. */
    fun mark(deviceId: String) { id = deviceId }

    fun matches(deviceId: String): Boolean = deviceId == id
}
