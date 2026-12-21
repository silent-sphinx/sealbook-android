package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DriveFilter
import com.sealbook.app.data.drive.DriveFilters
import com.sealbook.app.data.drive.DriveListing
import com.sealbook.app.data.drive.DriveMove
import com.sealbook.app.data.drive.DriveNames
import com.sealbook.app.data.drive.DriveQuery
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.ThumbFetches
import com.sealbook.app.data.drive.list
import com.sealbook.app.data.drive.moveInDrive
import com.sealbook.app.data.drive.moveToNewFolder
import com.sealbook.app.data.drive.putAsNamed
import com.sealbook.app.data.drive.undoMove
import com.sealbook.app.data.drive.undoTrash
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_NAME
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.HeldFiles
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.storage.ViewSelectionStore
import com.sealbook.app.data.trashIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_android.newUuid

/** What the last move or trip to the trash takes to undo. */
sealed interface DriveUndo {
    data class Move(val move: DriveMove) : DriveUndo
    data class Trash(val ids: List<String>) : DriveUndo
}

data class DriveUiState(
    val tree: DriveTree = DriveTree(emptyList()),
    /** The folder in view, or null for the top of the drive. */
    val currentFolderId: String? = null,
    val sort: DriveSort = DriveSort.NAME,
    val grid: Boolean = false,
    val searchQuery: String = "",
    /** Keeps a search to the folder in view and those inside it. */
    val onlyHere: Boolean = false,
    val filters: DriveFilters = DriveFilters(),
    /** Worked out from the fields above by [listed], rather than on every read. */
    val path: List<DriveFolder> = emptyList(),
    val listing: DriveListing = DriveListing(),
    /** The files and folders ticked. Selecting is on while there are any. */
    val selected: Set<String> = emptySet(),
    /** Whether [tree] has been read yet, rather than being empty until it is. */
    val loaded: Boolean = false,
    /** Whether only the files on this device can be had. */
    val offline: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    /** Offered beside [successMessage]. */
    val undo: DriveUndo? = null,
) {
    private val query get() = DriveQuery(currentFolderId, searchQuery, onlyHere, filters, sort)

    val searching: Boolean get() = query.searching

    /** What is ticked is always on screen, so nothing out of sight is moved or deleted. */
    fun listed(): DriveUiState {
        val listing = tree.list(query)
        val shown = if (selected.isEmpty()) selected else listing.ids
        return copy(path = tree.path(currentFolderId), listing = listing, selected = selected intersect shown)
    }
}

class DriveViewModel(val session: Session) : ViewModel() {

    private val vault: VaultRepository = VaultStore.of(session)

    private val _uiState = MutableStateFlow(
        DriveUiState(
            sort = DriveSort.fromKey(ViewSelectionStore.loadChoice(session, ViewSelectionStore.DRIVE_SORT)),
            grid = ViewSelectionStore.loadChoice(session, ViewSelectionStore.DRIVE_GRID) == "grid",
        ),
    )
    val uiState: StateFlow<DriveUiState> = _uiState.asStateFlow()

    private var ensuredRoot = false

    val thumbs = ThumbFetches()

    init {
        observeVault()
    }

    val repository: VaultRepository get() = vault

    /** Which files are on this device, and so open without the server. */
    val held: StateFlow<HeldFiles> = session.driveChunks?.held ?: MutableStateFlow(HeldFiles())

    fun clearMessages() = _uiState.update { it.copy(errorMessage = null, successMessage = null, undo = null) }

    fun setSearchQuery(query: String) = _uiState.update { it.copy(searchQuery = query).listed() }

    fun setOnlyHere(onlyHere: Boolean) = _uiState.update { it.copy(onlyHere = onlyHere).listed() }

    fun toggleFilter(filter: DriveFilter) = _uiState.update { it.copy(filters = it.filters.toggle(filter)).listed() }

    fun clearFilters() = _uiState.update { it.copy(filters = DriveFilters()).listed() }

    fun openFolder(id: String?) =
        _uiState.update { it.copy(currentFolderId = id, searchQuery = "", filters = DriveFilters(), selected = emptySet()).listed() }

    fun toggleSelected(id: String) =
        _uiState.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }

    fun clearSelection() = _uiState.update { it.copy(selected = emptySet()) }

    fun setSort(sort: DriveSort) {
        _uiState.update { it.copy(sort = sort).listed() }
        ViewSelectionStore.saveChoice(session, ViewSelectionStore.DRIVE_SORT, sort.key)
    }

    fun setGrid(grid: Boolean) {
        _uiState.update { it.copy(grid = grid) }
        ViewSelectionStore.saveChoice(session, ViewSelectionStore.DRIVE_GRID, if (grid) "grid" else "list")
    }

    fun loadVault() = vault.refresh()

    fun report(message: String) = _uiState.update { it.copy(errorMessage = message) }

    private fun observeVault() {
        val mapper = vault.mapper("drive", ::mapDrive)
        viewModelScope.launch {
            vault.state.collect { vs ->
                if (_uiState.value.offline && !vs.offline) thumbs.backOnline()
                applyLoaded(mapper.of(vs.objects), vs)
                if (vs.synced && vs.error == null) ensureRoot()
            }
        }
        vault.start()
        viewModelScope.launch(Dispatchers.IO) { session.driveChunks?.load() }
    }

    private fun mapDrive(objects: List<VaultObject>): DriveTree {
        val settings = AccountSettingsCollector()
        objects.forEach { settings.offer(it.id, kindOf(it.contentType, it.payload), it.payload) }
        settings.publish()
        return DriveTree.of(objects, vault.parsed)
    }

    private fun applyLoaded(tree: DriveTree, vs: VaultState) {
        _uiState.update { state ->
            val next = state.copy(
                loaded = vs.loaded,
                offline = vs.offline,
                isLoading = vs.isLoading,
                errorMessage = when {
                    vs.error != null -> errorText(vs.error, "Failed to load the drive")
                    vs.isLoading -> null
                    else -> state.errorMessage
                },
                tree = tree,
                // A folder deleted on another device must not leave the view on an id that is gone.
                currentFolderId = state.currentFolderId?.takeIf { it in tree },
            )
            if (tree === state.tree) next else next.listed()
        }
    }

    /** Creates the reserved top folder once, so a drive that nobody has opened has somewhere to put things. */
    private suspend fun ensureRoot() {
        if (ensuredRoot || session.offline || session.rotationPending) return
        ensuredRoot = true
        if (_uiState.value.tree.folders.any { it.id == DEFAULT_DRIVE_FOLDER_ID }) return
        try {
            withContext(Dispatchers.IO) {
                vault.put(
                    objectId = DEFAULT_DRIVE_FOLDER_ID,
                    contentType = DRIVE_FOLDER_CONTENT_TYPE,
                    plaintext = DriveSerialization.serializeFolder(DEFAULT_DRIVE_FOLDER_NAME, null),
                )
            }
            vault.refresh()
        } catch (t: Throwable) {
            _uiState.update { it.copy(errorMessage = errorText(t, "Failed to create the drive")) }
        }
    }

    private fun errorText(error: Throwable, fallback: String): String = when (error) {
        is RosterTooOldException -> error.message ?: fallback
        is ManifestException ->
            "This vault does not match what your devices signed for, so it was not opened. " + (error.message ?: "")
        else -> error.message ?: fallback
    }

    /** Runs one write, shows the message it returns, if any, and refreshes; a failure shows its own instead. */
    private fun write(failure: String, block: suspend () -> String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, successMessage = null, undo = null) }
            try {
                val success = withContext(Dispatchers.IO) { block() }
                if (success != null) _uiState.update { it.copy(successMessage = success) }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = errorText(t, failure)) }
            }
        }
    }

    // --- Folders -------------------------------------------------------------

    /** Makes a folder in [parent], and says so when that is not the folder in view. */
    fun createFolder(name: String, parent: String?) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        write("Failed to create the folder") {
            vault.putAsNamed(Queued(newUuid(), DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(trimmed, parent)))
            "Made “${DriveFileNames.forDisplay(trimmed)}” in “${nameOf(parent)}”.".takeIf { parent != _uiState.value.currentFolderId }
        }
    }

    fun renameFolder(folder: DriveFolder, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == folder.name || folder.id == DEFAULT_DRIVE_FOLDER_ID) return
        write("Failed to rename the folder") {
            val payload = DriveSerialization.serializeFolder(trimmed, folder.parentId, folder)
            vault.putAsNamed(Queued(folder.id, DRIVE_FOLDER_CONTENT_TYPE, payload))
            null
        }
    }

    /** Gives a top-level folder a colour, which everything inside it shows, or takes it away. */
    fun setFolderColor(folder: DriveFolder, color: String?) = write("Failed to change the colour") {
        val payload = DriveSerialization.serializeFolder(folder.name, folder.parentId, folder, color)
        vault.put(folder.id, DRIVE_FOLDER_CONTENT_TYPE, payload)
        null
    }

    // --- Files ---------------------------------------------------------------

    fun renameFile(file: DriveFile, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == file.name) return
        write("Failed to rename the file") {
            val payload = DriveSerialization.serializeFile(trimmed, file.folderId, file)
            vault.putAsNamed(Queued(file.id, DRIVE_FILE_CONTENT_TYPE, payload))
            null
        }
    }

    // --- Several at once -------------------------------------------------------

    private fun nameOf(folderId: String?): String =
        DriveFileNames.forDisplay(folderId?.let { _uiState.value.tree.folder(it)?.name } ?: DEFAULT_DRIVE_FOLDER_NAME)

    /** Moves files and folders into [target], or the top of the drive when null. */
    fun move(ids: Set<String>, target: String?) {
        clearSelection()
        write("Failed to move") { vault.moveInDrive(ids, target)?.let { offerUndo(it, nameOf(target)) } }
    }

    /** Moves files and folders into a folder made for them in the one in view. */
    fun moveToNew(ids: Set<String>, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val parent = _uiState.value.currentFolderId
        write("Failed to move") {
            val move = vault.moveToNewFolder(ids, trimmed, parent)
            clearSelection()
            offerUndo(move, DriveFileNames.forDisplay(trimmed))
        }
    }

    private fun offerUndo(move: DriveMove, place: String): String {
        _uiState.update { it.copy(undo = DriveUndo.Move(move)) }
        val what = if (move.places.size == 1) "Moved" else "Moved ${move.places.size} items"
        return "$what to “$place”." + DriveNames.renamedText(move.renames)
    }

    /** Everything inside a folder goes to the trash with it, and comes back with it. */
    fun trash(ids: Set<String>) {
        val tree = _uiState.value.tree
        val outer = tree.outermost(ids)
        if (outer.isEmpty()) return
        write("Failed to delete") {
            vault.trashIds(outer)
            _uiState.update { it.copy(undo = DriveUndo.Trash(outer)) }
            when {
                outer.size > 1 -> "${outer.size} items moved to the trash."
                tree.file(outer.single()) != null -> "File moved to the trash."
                else -> "Folder moved to the trash."
            }
        }
        // A search can delete the folder in view, or one it is in.
        _uiState.update { state ->
            val left = state.path.takeWhile { it.id !in outer }.lastOrNull()?.id
            state.copy(currentFolderId = left, selected = emptySet()).listed()
        }
    }

    fun undo() {
        val undo = _uiState.value.undo ?: return
        write("Failed to undo") {
            when (undo) {
                is DriveUndo.Move -> "Moved back." + DriveNames.renamedText(vault.undoMove(undo.move))
                is DriveUndo.Trash -> "Restored." + DriveNames.renamedText(vault.undoTrash(undo.ids))
            }
        }
    }
}

class DriveViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(DriveViewModel::class.java)) return DriveViewModel(session) as T
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
