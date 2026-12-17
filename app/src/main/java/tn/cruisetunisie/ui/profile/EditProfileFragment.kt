package tn.cruisetunisie.ui.profile

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import coil3.load
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.MediaFiles
import tn.cruisetunisie.core.ValidationError
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.core.toast
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.databinding.FragmentEditProfileBinding
import tn.cruisetunisie.databinding.SheetPhotoSourceBinding
import tn.cruisetunisie.ui.common.toMessageRes
import java.io.IOException

/**
 * Edit my profile (SPEC §5.5): avatar (camera or gallery), name, bio, car and car photo.
 * Uploads show a determinate LinearProgressIndicator with the percentage.
 */
class EditProfileFragment : BaseFragment<FragmentEditProfileBinding>(FragmentEditProfileBinding::inflate) {

    private val viewModel: EditProfileViewModel by viewModels { ProfileViewModelFactory(container) }

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        viewModel.onCaptureResult(success)
    }

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) viewModel.onPhotoChosen(viewModel.photoTarget, uri)
    }

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else showMessage(R.string.profile_camera_denied)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.editToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.changeAvatarButton.setOnClickListener { openPhotoSheet(PhotoTarget.AVATAR) }
        binding.carPhotoButton.setOnClickListener { openPhotoSheet(PhotoTarget.CAR) }
        binding.saveButton.setOnClickListener {
            hideKeyboard()
            viewModel.save(readInput())
        }
        listOf(
            binding.displayNameInput, binding.bioInput, binding.carBrandInput,
            binding.carModelInput, binding.carYearInput, binding.carColorInput,
        ).forEach { field -> field.doAfterTextChanged { viewModel.clearFieldErrors() } }

        viewModel.state.collectWithLifecycle { render(it) }
    }

    /** Status bar on top, navigation bar or keyboard at the bottom (no bottom nav on this screen). */
    override fun applyInsets(root: View) {
        val top = root.paddingTop
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(v.paddingLeft, top + bars.top, v.paddingRight, bottom + maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun render(state: EditProfileUiState) {
        val user = state.user
        binding.editLoading.isVisible = user == null
        binding.editScroll.isVisible = user != null
        if (user == null) return

        if (!viewModel.prefilled) {
            viewModel.prefilled = true
            val input = ProfileFormValidation.fromUser(user)
            binding.displayNameInput.setText(input.displayName)
            binding.bioInput.setText(input.bio)
            binding.carBrandInput.setText(input.carBrand)
            binding.carModelInput.setText(input.carModel)
            binding.carYearInput.setText(input.carYear)
            binding.carColorInput.setText(input.carColor)
        }

        bindAvatar(
            binding.avatarImage,
            binding.avatarInitials,
            state.avatarUri ?: user.avatarUrl,
            binding.displayNameInput.text?.toString().orEmpty().ifBlank { user.displayName },
        )

        val carPhoto: Any? = state.carPhotoUri ?: user.carPhotoUrl?.takeIf { it.isNotBlank() }
        binding.carPhotoFrame.isVisible = carPhoto != null
        if (carPhoto != null) binding.carPhotoImage.load(carPhoto)
        binding.carPhotoButton.setText(
            if (carPhoto == null) R.string.profile_edit_car_photo_add else R.string.profile_edit_car_photo_change,
        )

        showError(binding.displayNameLayout, state.errors.displayName)
        showError(binding.bioLayout, state.errors.bio)
        showError(binding.carBrandLayout, state.errors.carBrand)
        showError(binding.carModelLayout, state.errors.carModel)
        showError(binding.carYearLayout, state.errors.carYear)
        showError(binding.carColorLayout, state.errors.carColor)

        val locked = state.banned || state.saving
        binding.bannedText.isVisible = state.banned
        binding.saveButton.isEnabled = !locked
        binding.changeAvatarButton.isEnabled = !locked
        binding.carPhotoButton.isEnabled = !locked
        binding.saveButton.setText(if (state.saving) R.string.profile_edit_saving else R.string.profile_edit_save)

        val upload = state.upload
        binding.uploadGroup.isVisible = upload != null
        if (upload != null) {
            val labelRes = when (upload.target) {
                PhotoTarget.AVATAR -> R.string.profile_edit_upload_avatar
                PhotoTarget.CAR -> R.string.profile_edit_upload_car
            }
            binding.uploadLabel.text = getString(labelRes, upload.percent)
            binding.uploadProgress.setProgressCompat(upload.percent, true)
        }

        state.message?.let { res ->
            viewModel.onMessageShown()
            if (state.saved) {
                requireContext().toast(res)
            } else {
                showMessage(res)
            }
        }
        if (state.saved) {
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.editProfileFragment) nav.navigateUp()
        }
    }

    private fun showError(layout: TextInputLayout, error: ValidationError?) {
        layout.error = error?.let { getString(it.toMessageRes()) }
    }

    private fun readInput() = ProfileInput(
        displayName = binding.displayNameInput.text?.toString().orEmpty(),
        bio = binding.bioInput.text?.toString().orEmpty(),
        carBrand = binding.carBrandInput.text?.toString().orEmpty(),
        carModel = binding.carModelInput.text?.toString().orEmpty(),
        carYear = binding.carYearInput.text?.toString().orEmpty(),
        carColor = binding.carColorInput.text?.toString().orEmpty(),
    )

    // --- Photo source ----------------------------------------------------------------------------

    private fun openPhotoSheet(target: PhotoTarget) {
        if (viewModel.state.value.banned) {
            showMessage(R.string.error_banned)
            return
        }
        viewModel.photoTarget = target
        val dialog = BottomSheetDialog(requireContext())
        val sheet = SheetPhotoSourceBinding.inflate(layoutInflater)
        sheet.sheetCamera.setOnClickListener {
            dialog.dismiss()
            onCameraChosen()
        }
        sheet.sheetGallery.setOnClickListener {
            dialog.dismiss()
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        dialog.setContentView(sheet.root)
        dialog.show()
    }

    /** CAMERA is declared in the manifest, so TakePicture needs the runtime permission first. */
    private fun onCameraChosen() {
        val granted = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCamera()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.profile_camera_rationale_title)
            .setMessage(R.string.profile_camera_rationale_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.profile_camera_rationale_continue) { _, _ ->
                requestCamera.launch(Manifest.permission.CAMERA)
            }
            .show()
    }

    private fun launchCamera() {
        val uri = try {
            MediaFiles.newCaptureUri(requireContext(), MediaKind.IMAGE)
        } catch (_: IOException) {
            showMessage(R.string.error_capture_failed)
            return
        } catch (_: IllegalArgumentException) {
            showMessage(R.string.error_capture_failed)
            return
        }
        viewModel.pendingCaptureUri = uri
        try {
            takePicture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            viewModel.pendingCaptureUri = null
            showMessage(R.string.profile_camera_unavailable)
        }
    }
}
