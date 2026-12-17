package tn.cruisetunisie.ui.profile

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.UserRepo

/** Which picture the photo sheet is choosing for. */
enum class PhotoTarget { AVATAR, CAR }

/** Upload in progress: the screen shows a determinate bar with this percentage (0..100). */
data class UploadProgress(val target: PhotoTarget, val percent: Int)

data class EditProfileUiState(
    val user: UserEntity? = null,
    val banned: Boolean = false,
    val errors: ProfileFieldErrors = ProfileFieldErrors(),
    /** New pictures chosen but not uploaded yet (shown as previews). */
    val avatarUri: Uri? = null,
    val carPhotoUri: Uri? = null,
    val saving: Boolean = false,
    val upload: UploadProgress? = null,
    @StringRes val message: Int? = null,
    val saved: Boolean = false,
)

/**
 * Edit my profile (SPEC §5.5). Saving = upload the new pictures one after the other (determinate progress),
 * then one updateProfile (Room + offline queue). A banned user can't save.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EditProfileViewModel(
    private val authRepo: AuthRepo,
    private val userRepo: UserRepo,
) : ViewModel() {

    private val _state = MutableStateFlow(EditProfileUiState())
    val state: StateFlow<EditProfileUiState> = _state.asStateFlow()

    /** True once the fields were filled from the stored profile (not again after rotation). */
    var prefilled: Boolean = false

    /** Target and file of the photo being taken with the camera (kept across the camera activity). */
    var photoTarget: PhotoTarget = PhotoTarget.AVATAR
    var pendingCaptureUri: Uri? = null

    init {
        viewModelScope.launch {
            authRepo.currentSession
                .map { it?.uid }
                .filterNotNull()
                .distinctUntilChanged()
                .flatMapLatest { userRepo.observeUser(it) }
                .collect { user ->
                    _state.update {
                        it.copy(user = user, banned = user?.banned == true || !authRepo.canWrite())
                    }
                }
        }
    }

    fun onPhotoChosen(target: PhotoTarget, uri: Uri) {
        _state.update {
            when (target) {
                PhotoTarget.AVATAR -> it.copy(avatarUri = uri)
                PhotoTarget.CAR -> it.copy(carPhotoUri = uri)
            }
        }
    }

    /** Result of TakePicture: the file at [pendingCaptureUri] is only valid when [success]. */
    fun onCaptureResult(success: Boolean) {
        val uri = pendingCaptureUri
        pendingCaptureUri = null
        if (success && uri != null) onPhotoChosen(photoTarget, uri)
    }

    fun clearFieldErrors() {
        if (!_state.value.errors.isValid) _state.update { it.copy(errors = ProfileFieldErrors()) }
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    fun save(input: ProfileInput) {
        val current = _state.value
        val user = current.user ?: return
        if (current.saving) return
        if (current.banned || !authRepo.canWrite()) {
            _state.update { it.copy(message = R.string.error_banned) }
            return
        }
        val errors = ProfileFormValidation.validate(input)
        if (!errors.isValid) {
            _state.update { it.copy(errors = errors, message = R.string.profile_edit_fix_errors) }
            return
        }
        _state.update { it.copy(errors = errors, saving = true) }

        viewModelScope.launch {
            var avatarUrl = user.avatarUrl
            var carPhotoUrl = user.carPhotoUrl

            current.avatarUri?.let { uri ->
                _state.update { it.copy(upload = UploadProgress(PhotoTarget.AVATAR, 0)) }
                when (val r = userRepo.uploadAvatar(user.uid, uri) { p -> reportProgress(PhotoTarget.AVATAR, p) }) {
                    is Result.Success -> {
                        avatarUrl = r.data
                        _state.update { it.copy(avatarUri = null) }
                    }
                    is Result.Failure -> return@launch fail(r.messageRes)
                }
            }

            val carUri = current.carPhotoUri
            if (carUri != null && ProfileFormValidation.hasCar(input)) {
                _state.update { it.copy(upload = UploadProgress(PhotoTarget.CAR, 0)) }
                when (val r = userRepo.uploadCarPhoto(user.uid, carUri) { p -> reportProgress(PhotoTarget.CAR, p) }) {
                    is Result.Success -> {
                        carPhotoUrl = r.data
                        _state.update { it.copy(carPhotoUri = null) }
                    }
                    is Result.Failure -> return@launch fail(r.messageRes)
                }
            }

            _state.update { it.copy(upload = null) }
            val base = _state.value.user ?: user
            val updated = ProfileFormValidation.applyTo(base, input, avatarUrl, carPhotoUrl)
            when (val r = userRepo.updateProfile(updated)) {
                is Result.Success -> _state.update {
                    it.copy(saving = false, saved = true, message = R.string.profile_edit_saved)
                }
                is Result.Failure -> fail(r.messageRes)
            }
        }
    }

    /** Called from the upload thread: StateFlow.update is thread-safe. */
    private fun reportProgress(target: PhotoTarget, percent: Int) {
        _state.update { it.copy(upload = UploadProgress(target, percent.coerceIn(0, 100))) }
    }

    private fun fail(@StringRes res: Int) {
        _state.update { it.copy(saving = false, upload = null, message = res) }
    }
}
