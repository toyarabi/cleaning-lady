package cleaninglady.core.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The folder the user is working on, shared by every screen. App-scoped, like the background jobs. */
class FolderSelection {
    private val _selectedId = MutableStateFlow<Long?>(null)

    /** Id of the selected [Folder], null when none is chosen. */
    val selectedId: StateFlow<Long?> = _selectedId.asStateFlow()

    fun select(folderId: Long?) {
        _selectedId.value = folderId
    }
}
