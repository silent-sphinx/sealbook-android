package com.sealbook.app.data.devices

import android.os.Build
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import uniffi.sealbook_core.CoreDeviceEntry
import uniffi.sealbook_core.CoreDeviceKind
import uniffi.sealbook_core.CoreDeviceLabelObject
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.androidModelName
import uniffi.sealbook_core.deviceEntries
import uniffi.sealbook_core.deviceLabelEnsure
import uniffi.sealbook_core.deviceLabelRename
import uniffi.sealbook_core.payloadKind
import uniffi.sealbook_core.staleDeviceLabels

/**
 * The sealed labels each device writes about itself, joined onto the verified
 * roster for display. Every decision is core's; this only adapts the shapes.
 */
object DeviceLabels {
    /** Mirrors `DEVICE_LABEL_CONTENT_TYPE` in sealbook-protocol. */
    const val CONTENT_TYPE = "application/sealbook.device+json"

    /** Mirrors `MAX_DEVICE_NAME_CHARS` in sealbook-core. */
    const val MAX_NAME_CHARS = 40

    /** "Google Pixel 8a". */
    fun platform(): String = androidModelName(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty())

    fun labelsOf(objects: List<VaultObject>): List<CoreDeviceLabelObject> =
        objects
            .filter { payloadKind(it.contentType, it.payload) == CorePayloadKind.DEVICE_LABEL }
            .map { CoreDeviceLabelObject(objectId = it.id, payload = it.payload) }

    /** The label this device owes, or null when its stored one is current. */
    fun ensure(session: Session, objects: List<VaultObject>, platform: String = platform()): CoreDeviceLabelObject? =
        deviceLabelEnsure(labelsOf(objects), session.state.deviceId, CoreDeviceKind.ANDROID, platform)

    fun rename(objects: List<VaultObject>, deviceId: String, name: String): CoreDeviceLabelObject =
        deviceLabelRename(labelsOf(objects), deviceId, name)

    fun entries(session: Session, roster: List<String>, objects: List<VaultObject>): List<CoreDeviceEntry> =
        deviceEntries(roster, labelsOf(objects), session.state.deviceId)

    fun stale(roster: List<String>, objects: List<VaultObject>): List<String> =
        staleDeviceLabels(roster, labelsOf(objects))

    /** This device's name from what is already listed, with no request. */
    fun thisDeviceName(session: Session, objects: List<VaultObject>): String {
        val id = session.state.deviceId
        return runCatching { deviceEntries(listOf(id), labelsOf(objects), id).firstOrNull()?.name }
            .getOrNull()
            .orEmpty()
    }
}
