package com.sealbook.app.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import com.sealbook.app.data.model.Session
import java.io.Serializable

/** Names the code that takes a pick, which may not be the instance that asked for it. */
object PickSlot {
    const val DRIVE_UPLOAD = "drive-upload"
    const val DRIVE_UPLOAD_FOLDER = "drive-upload-folder"
    const val DRIVE_EXPORT = "drive-export"
    const val NOTE_PHOTO = "note-photo"
    const val NOTES_FILE = "notes-file"
    const val CONTACT_FILES = "contact-files"
    const val CONTACT_PHOTO = "contact-photo"
    const val ACCOUNT_RESTORE = "account-restore"

    fun import(noun: String) = "import-$noun"
}

internal data class HeldPick(
    val slot: String,
    val route: String,
    val accountId: String,
    val target: ArrayList<String>,
    /** Empty until the picker returns. */
    val uris: ArrayList<String> = arrayListOf(),
) : Serializable

class PickLaunchers internal constructor(
    val photo: ActivityResultLauncher<PickVisualMediaRequest>,
    val photos: ActivityResultLauncher<PickVisualMediaRequest>,
    val content: ActivityResultLauncher<String>,
    val contents: ActivityResultLauncher<String>,
    val document: ActivityResultLauncher<Array<String>>,
    val documents: ActivityResultLauncher<Array<String>>,
    val folder: ActivityResultLauncher<Uri?>,
)

/**
 * Every picker that brings a file into the vault goes through here, as does the
 * choice of a folder to save several into.
 *
 * Android may kill the app while the picker is up, and the idle lock may fire, so
 * the pickers live above the navigation graph and what they return waits in saved
 * state. Once the same account is unlocked, the app goes back to the screen that
 * asked, and its [OnFilesPicked] takes the files.
 */
class FilePicks internal constructor(
    private val held: MutableState<HeldPick?>,
    private val launchers: PickLaunchers,
    private val liveSession: () -> Session?,
    private val currentRoute: () -> String?,
) {
    /** Opens a picker. [target] is whatever [slot] needs to know where the files go. */
    fun pick(slot: String, target: List<String> = emptyList(), launch: PickLaunchers.() -> Unit) {
        val session = liveSession() ?: return
        val route = currentRoute() ?: return
        held.value = HeldPick(slot, route, session.state.accountId, ArrayList(target))
        launchers.launch()
    }

    /** The target of the files waiting for [slot], or null when none are. */
    fun waiting(slot: String): List<String>? =
        held.value?.takeIf { it.slot == slot && it.uris.isNotEmpty() }?.target

    internal fun take(slot: String): Pair<List<Uri>, List<String>>? {
        // Read afresh: the idle lock runs just before the picker's result arrives,
        // while the screen that asked is still composed.
        val session = liveSession() ?: return null
        val pick = held.value?.takeIf {
            it.slot == slot && it.uris.isNotEmpty() && it.accountId == session.state.accountId
        } ?: return null
        held.value = null
        return pick.uris.map(Uri::parse) to pick.target
    }
}

val LocalFilePicks = staticCompositionLocalOf<FilePicks> { error("No file picks provided") }

/** Must be called above the navigation graph, so that a picker's result always finds it. */
@Composable
fun rememberFilePicks(
    session: Session?,
    liveSession: () -> Session?,
    currentRoute: () -> String?,
    openRoute: (String) -> Unit,
): FilePicks {
    val held = rememberSaveable { mutableStateOf<HeldPick?>(null) }

    fun receive(uris: List<Uri>) {
        held.value = if (uris.isEmpty()) null else held.value?.copy(uris = ArrayList(uris.map(Uri::toString)))
    }
    val launchers = PickLaunchers(
        photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { receive(listOfNotNull(it)) },
        photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { receive(it) },
        content = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { receive(listOfNotNull(it)) },
        contents = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { receive(it) },
        document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { receive(listOfNotNull(it)) },
        documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { receive(it) },
        folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { receive(listOfNotNull(it)) },
    )

    val returned = held.value?.takeIf { it.uris.isNotEmpty() }
    LaunchedEffect(session, returned) {
        if (returned == null) return@LaunchedEffect
        val open = liveSession() ?: return@LaunchedEffect
        if (open.state.accountId != returned.accountId) {
            held.value = null
        } else if (currentRoute() != returned.route) {
            openRoute(returned.route)
        }
    }

    return remember { FilePicks(held, launchers, liveSession, currentRoute) }
}

/** Hands [onPicked] the files waiting for [slot], as soon as the screen is [ready] for them. */
@Composable
fun OnFilesPicked(slot: String, ready: Boolean = true, onPicked: (uris: List<Uri>, target: List<String>) -> Unit) {
    val picks = LocalFilePicks.current
    val waiting = picks.waiting(slot) != null
    LaunchedEffect(waiting, ready) {
        if (waiting && ready) picks.take(slot)?.let { (uris, target) -> onPicked(uris, target) }
    }
}
