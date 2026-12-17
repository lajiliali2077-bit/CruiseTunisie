package tn.cruisetunisie.ui.groups

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.ValidationError
import tn.cruisetunisie.core.Validators
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.GroupRepo
import tn.cruisetunisie.ui.common.toMessageRes

/** Form state of "Nouveau groupe". [uploadPercent] is non-null while the cover is being uploaded. */
data class CreateGroupUi(
    val coverUri: Uri? = null,
    val isPublic: Boolean = true,
    @StringRes val nameError: Int? = null,
    @StringRes val descriptionError: Int? = null,
    val saving: Boolean = false,
    val uploadPercent: Int? = null,
    val banned: Boolean = false,
)

/** Create a group (SPEC §5.2): validation, optional cover upload with progress, then the new group id. */
class CreateGroupViewModel(
    private val groupRepo: GroupRepo,
    private val authRepo: AuthRepo,
) : ViewModel() {

    private val _state = MutableStateFlow(CreateGroupUi(banned = !authRepo.canWrite()))
    val state: StateFlow<CreateGroupUi> = _state.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _created = Channel<String>(Channel.BUFFERED)
    /** Emits the id of the created group once, to navigate to its detail screen. */
    val created: Flow<String> = _created.receiveAsFlow()

    /** Camera output Uri, kept here so it survives a configuration change while the camera is open. */
    var pendingCaptureUri: Uri? = null

    fun onCoverChosen(uri: Uri) = _state.update { it.copy(coverUri = uri) }

    fun onCaptureResult(success: Boolean) {
        val uri = pendingCaptureUri
        pendingCaptureUri = null
        if (success && uri != null) onCoverChosen(uri)
    }

    fun setPublic(isPublic: Boolean) = _state.update { it.copy(isPublic = isPublic) }

    fun clearErrors() = _state.update { it.copy(nameError = null, descriptionError = null) }

    fun create(name: String, description: String) {
        val current = _state.value
        if (current.saving) return
        if (!authRepo.canWrite()) {
            _state.update { it.copy(banned = true) }
            _messages.trySend(R.string.error_banned)
            return
        }
        val cleanName = name.trim()
        val cleanDescription = description.trim()
        val nameError = when (val e = Validators.required(cleanName) ?: Validators.maxLength(cleanName, NAME_MAX)) {
            null -> null
            ValidationError.REQUIRED -> R.string.group_error_name_required
            else -> e.toMessageRes()
        }
        val descriptionError = Validators.maxLength(cleanDescription, DESCRIPTION_MAX)?.toMessageRes()
        if (nameError != null || descriptionError != null) {
            _state.update { it.copy(nameError = nameError, descriptionError = descriptionError) }
            return
        }

        _state.update { it.copy(saving = true, uploadPercent = if (it.coverUri != null) 0 else null) }
        viewModelScope.launch {
            val result = groupRepo.createGroup(
                name = cleanName,
                description = cleanDescription,
                isPublic = current.isPublic,
                coverUri = current.coverUri,
                onProgress = { percent -> _state.update { it.copy(uploadPercent = percent.coerceIn(0, 100)) } },
            )
            when (result) {
                is Result.Success -> {
                    _state.update { it.copy(saving = false, uploadPercent = null) }
                    _created.send(result.data)
                }
                is Result.Failure -> {
                    _state.update { it.copy(saving = false, uploadPercent = null) }
                    _messages.send(result.messageRes)
                }
            }
        }
    }

    companion object {
        const val NAME_MAX = 40
        const val DESCRIPTION_MAX = 280
    }
}
