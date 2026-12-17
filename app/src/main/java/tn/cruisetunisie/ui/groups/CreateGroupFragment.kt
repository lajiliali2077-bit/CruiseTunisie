package tn.cruisetunisie.ui.groups

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import coil3.load
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.MediaFiles
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.core.toast
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.databinding.FragmentCreateGroupBinding
import tn.cruisetunisie.databinding.SheetPhotoSourceBinding
import java.io.IOException

/**
 * "Nouveau groupe" (SPEC §5.2): name, description, cover from the gallery or the camera,
 * public/private toggle, determinate progress while the cover uploads, then the group detail.
 */
class CreateGroupFragment : BaseFragment<FragmentCreateGroupBinding>(FragmentCreateGroupBinding::inflate) {

    private val viewModel: CreateGroupViewModel by viewModels { GroupsViewModelFactory(container) }

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        viewModel.onCaptureResult(success)
    }

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) viewModel.onCoverChosen(uri)
    }

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else showMessage(R.string.profile_camera_denied)
    }

    /** Last cover shown, so Coil is not asked to reload the same image on every state emission. */
    private var shownCover: Uri? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        shownCover = null
        with(binding) {
            createToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            coverButton.setOnClickListener { openPhotoSheet() }
            visibilityGroup.setOnCheckedStateChangeListener { _: ChipGroup, ids: List<Int> ->
                viewModel.setPublic(ids.firstOrNull() != R.id.chipPrivate)
            }
            nameInput.doAfterTextChanged { viewModel.clearErrors() }
            descriptionInput.doAfterTextChanged { viewModel.clearErrors() }
            submitButton.setOnClickListener {
                hideKeyboard()
                viewModel.create(nameInput.text?.toString().orEmpty(), descriptionInput.text?.toString().orEmpty())
            }
        }
        viewModel.state.collectWithLifecycle(::render)
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        viewModel.created.collectWithLifecycle { groupId ->
            requireContext().toast(R.string.group_create_done)
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.createGroupFragment) {
                nav.navigate(R.id.action_createGroup_to_groupDetail, bundleOf("groupId" to groupId))
            }
        }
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

    private fun render(state: CreateGroupUi): Unit = with(binding) {
        val cover = state.coverUri
        coverFrame.isVisible = cover != null
        coverEmptyText.isVisible = cover == null
        if (cover != null && cover != shownCover) coverPreview.load(cover)
        shownCover = cover
        coverButton.setText(if (cover == null) R.string.group_create_cover_add else R.string.group_create_cover_change)

        val checked = if (state.isPublic) R.id.chipPublic else R.id.chipPrivate
        if (visibilityGroup.checkedChipId != checked) visibilityGroup.check(checked)
        visibilityExplain.setText(
            if (state.isPublic) R.string.group_create_public_explain else R.string.group_create_private_explain,
        )

        nameLayout.error = state.nameError?.let { getString(it) }
        descriptionLayout.error = state.descriptionError?.let { getString(it) }

        val locked = state.saving || state.banned
        bannedText.isVisible = state.banned
        submitButton.isEnabled = !locked
        coverButton.isEnabled = !locked
        nameInput.isEnabled = !state.saving
        descriptionInput.isEnabled = !state.saving
        chipPublic.isEnabled = !locked
        chipPrivate.isEnabled = !locked
        submitButton.setText(if (state.saving) R.string.group_create_saving else R.string.group_create_submit)

        val percent = state.uploadPercent
        uploadGroup.isVisible = percent != null
        if (percent != null) {
            uploadLabel.text = getString(R.string.group_create_upload, percent)
            uploadProgress.setProgressCompat(percent, true)
        }
    }

    // --- Cover source ----------------------------------------------------------------------------

    private fun openPhotoSheet() {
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

    /** CAMERA is declared in the manifest, so TakePicture needs the runtime permission, explained first. */
    private fun onCameraChosen() {
        val granted = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCamera()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.profile_camera_rationale_title)
            .setMessage(R.string.group_create_camera_rationale)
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
