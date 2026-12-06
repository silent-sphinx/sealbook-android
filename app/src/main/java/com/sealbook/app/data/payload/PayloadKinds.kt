package com.sealbook.app.data.payload

import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.model.ACCOUNT_SETTINGS_CONTENT_TYPE
import com.sealbook.app.data.model.ADDRESS_BOOK_CONTENT_TYPE
import com.sealbook.app.data.model.BOOKMARK_COLLECTION_CONTENT_TYPE
import com.sealbook.app.data.model.BOOKMARK_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_EVENT_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.NOTEBOOK_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.TASK_CONTENT_TYPE
import com.sealbook.app.data.model.TASK_LIST_CONTENT_TYPE
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.payloadKind

/** Mirrors the content-type table at the top of `payload_kind` in sealbook-core. */
internal val KINDS_BY_CONTENT_TYPE: Map<String, CorePayloadKind> = mapOf(
    JSCONTACT_CONTENT_TYPE to CorePayloadKind.CONTACT,
    CALENDAR_EVENT_CONTENT_TYPE to CorePayloadKind.CALENDAR_EVENT,
    CALENDAR_CONTENT_TYPE to CorePayloadKind.CALENDAR,
    ADDRESS_BOOK_CONTENT_TYPE to CorePayloadKind.ADDRESS_BOOK,
    NOTE_CONTENT_TYPE to CorePayloadKind.NOTE,
    NOTEBOOK_CONTENT_TYPE to CorePayloadKind.NOTEBOOK,
    BOOKMARK_CONTENT_TYPE to CorePayloadKind.BOOKMARK,
    BOOKMARK_COLLECTION_CONTENT_TYPE to CorePayloadKind.BOOKMARK_COLLECTION,
    TASK_CONTENT_TYPE to CorePayloadKind.TASK,
    TASK_LIST_CONTENT_TYPE to CorePayloadKind.TASK_LIST,
    ACCOUNT_SETTINGS_CONTENT_TYPE to CorePayloadKind.ACCOUNT_SETTINGS,
    DeviceLabels.CONTENT_TYPE to CorePayloadKind.DEVICE_LABEL,
    DRIVE_FOLDER_CONTENT_TYPE to CorePayloadKind.DRIVE_FOLDER,
    DRIVE_FILE_CONTENT_TYPE to CorePayloadKind.DRIVE_FILE,
)

/**
 * Core's [payloadKind], answered here for a known content type.
 *
 * Every screen classifies every object in the vault, and the FFI call copies
 * the whole payload across JNA only for core to match the content type first.
 * Core still decides for a type this table does not know, which is where it
 * reads the payload's `@type`.
 */
fun kindOf(contentType: String, payload: String): CorePayloadKind =
    KINDS_BY_CONTENT_TYPE[contentType] ?: payloadKind(contentType, payload)
