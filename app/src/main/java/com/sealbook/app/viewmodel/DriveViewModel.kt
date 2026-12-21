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
import com.sealbook.app.data.drive.DriveNames
import com.sealbook.app.data.drive.DriveQuery
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.list
import com.sealbook.app.data.drive.putAsNamed
import com.sealbook.app.data.drive.putKeepingApart
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_NAME
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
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
import uniffi.sealbook_core.CorePayloadKind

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
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
) {
    private val query get() = DriveQuery(currentFolderId, searchQuery, onlyHere, filters, sort)

    val searching: Boolean get() = query.searching

    fun listed(): DriveUiState = copy(path = tree.path(currentFolderId), listing = tree.list(query))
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

    init {
        observeVault()
    }

    val repository: VaultRepository get() = vault

    fun clearMessages() = _uiState.update { it.copy(errorMessage = null, successMessage = null) }

    fun setSearchQuery(query: String) = _uiState.update { it.copy(searchQuery = query).listed() }

    fun setOnlyHere(onlyHere: Boolean) = _uiState.update { it.copy(onlyHere = onlyHere).listed() }

    fun toggleFilter(filter: DriveFilter) = _uiState.update { it.copy(filters = it.filters.toggle(filter)).listed() }

    fun clearFilters() = _uiState.update { it.copy(filters = DriveFilters()).listed() }

    fun openFolder(id: String?) =
        _uiState.update { it.copy(currentFolderId = id, searchQuery = "", filters = DriveFilters()).listed() }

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
                applyLoaded(mapper.of(vs.objects), vs)
                if (vs.synced && vs.error == null) ensureRoot()
            }
        }
        vault.start()
    }

    private fun mapDrive(objects: List<VaultObject>): DriveTree {
        val folders = mutableListOf<DriveFolder>()
        val files = mutableListOf<DriveFile>()
        val settings = AccountSettingsCollector()
        for (obj in objects) {
            val kind = kindOf(obj.contentType, obj.payload)
            when {
                settings.offer(obj.id, kind, obj.payload) -> Unit
                kind == CorePayloadKind.DRIVE_FOLDER ->
                    folders += vault.parsed.of("driveFolder", obj) { DriveSerialization.parseFolder(it.id, it.payload) }
                kind == CorePayloadKind.DRIVE_FILE ->
                    files += vault.parsed.of("driveFile", obj) { DriveSerialization.parseFile(it.id, it.payload) }
                else -> Unit
            }
        }
        settings.publish()
        return DriveTree(folders, files)
    }

    private fun applyLoaded(tree: DriveTree, vs: VaultState) {
        _uiState.update { state ->
            val next = state.copy(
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
            _uiState.update { it.copy(isLoading = true, errorMessage = null, successMessage = null) }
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

    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val parent = _uiState.value.currentFolderId
        write("Failed to create the folder") {
            vault.putAsNamed(Queued(newUuid(), DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(trimmed, parent)))
            null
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

    fun moveFolder(folder: DriveFolder, parentId: String?) {
        if (folder.id == DEFAULT_DRIVE_FOLDER_ID || !_uiState.value.tree.canMove(folder.id, parentId)) {
            _uiState.update { it.copy(errorMessage = "A folder cannot go inside itself.") }
            return
        }
        write("Failed to move the folder") {
            val payload = DriveSerialization.serializeFolder(folder.name, parentId, folder)
            moved(Queued(folder.id, DRIVE_FOLDER_CONTENT_TYPE, payload), parentId)
        }
    }

    /** Writes a move into [folderId], or the top of the drive when null, and says where the item went. */
    private suspend fun moved(write: Queued, folderId: String?): String {
        val renames = vault.putKeepingApart(listOf(write))
        val place = _uiState.value.tree.folders.firstOrNull { it.id == folderId }?.name ?: DEFAULT_DRIVE_FOLDER_NAME
        return "Moved to “${DriveFileNames.forDisplay(place)}”." + DriveNames.renamedText(renames)
    }

    fun trashFolder(folder: DriveFolder) {
        if (folder.id == DEFAULT_DRIVE_FOLDER_ID) return
        val parent = _uiState.value.tree.parentOf(folder.id)
        write("Failed to delete the folder") {
            // Everything inside goes with it, and comes back with it.
            vault.trashIds(listOf(folder.id))
            "Folder moved to the trash"
        }
        _uiState.update { s -> if (s.currentFolderId == folder.id) s.copy(currentFolderId = parent).listed() else s }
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

    fun moveFile(file: DriveFile, folderId: String?) {
        write("Failed to move the file") {
            val payload = DriveSerialization.serializeFile(file.name, folderId ?: DEFAULT_DRIVE_FOLDER_ID, file)
            moved(Queued(file.id, DRIVE_FILE_CONTENT_TYPE, payload), folderId)
        }
    }

    fun trashFile(file: DriveFile) {
        write("Failed to delete the file") {
            vault.trashIds(listOf(file.id))
            "File moved to the trash"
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
