package tn.cruisetunisie.ui.forum.create

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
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
import coil3.video.VideoFrameDecoder
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.FORUM_TAGS
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.core.MediaFiles
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.core.toast
import tn.cruisetunisie.data.local.entities.MediaType
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.databinding.FragmentCreatePostBinding
import tn.cruisetunisie.databinding.SheetPostMediaBinding
import java.io.IOException

/**
 * "Nouveau post" (SPEC §5.6): text with a counter, tag chips merged with the #tags typed in the text, one photo or
 * video from the camera or the gallery, determinate upload progress, then the post detail.
 */
class CreatePostFragment : BaseFragment<FragmentCreatePostBinding>(FragmentCreatePostBinding::inflate) {

    private val viewModel: CreatePostViewModel by viewModels { CreatePostViewModel.Factory(container) }

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        viewModel.onCaptureResult(success)
    }

    private val captureVideo = registerForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
        viewModel.onCaptureResult(success)
    }

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) onPicked(uri)
    }

    /** Which capture to start once CAMERA is granted. */
    private var pendingCameraType: MediaType? = null

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val type = pendingCameraType
        pendingCameraType = null
        if (granted && type != null) launchCamera(type) else if (!granted) showMessage(R.string.profile_camera_denied)
    }

    /** Tag -> chip, rebuilt with the view. */
    private val tagChips = mutableMapOf<String, Chip>()

    /** Last media shown, so Coil is not asked to reload the same file on every state emission. */
    private var shownMedia: Uri? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        shownMedia = null
        with(binding) {
            createToolbar.setNavigationOnClickListener { leave() }
            textLayout.counterMaxLength = ForumLogic.TEXT_MAX
            textInput.doAfterTextChanged { viewModel.onTextChanged(it?.toString().orEmpty()) }
            buildTagChips()
            mediaButton.setOnClickListener { openMediaSheet() }
            removeMediaButton.setOnClickListener { viewModel.removeMedia() }
            publishButton.setOnClickListener {
                hideKeyboard()
                viewModel.publish()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = leave()
            },
        )

        viewModel.state.collectWithLifecycle(::render)
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        viewModel.created.collectWithLifecycle { postId ->
            requireContext().toast(R.string.post_create_done)
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.createPostFragment) {
                nav.navigate(CreatePostFragmentDirections.actionCreatePostFragmentToPostDetailFragment(postId))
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

    private fun buildTagChips() {
        val group = binding.tagGroup
        group.removeAllViews()
        tagChips.clear()
        FORUM_TAGS.forEach { tag ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                isCheckable = true
                text = getString(R.string.forum_tag_format, tag)
            }
            // Only user taps reach the ViewModel; render() updates isChecked with the listener detached.
            chip.setOnClickListener { viewModel.onTagToggled(tag, chip.isChecked) }
            tagChips[tag] = chip
            group.addView(chip)
        }
    }

    private fun render(state: CreatePostUi): Unit = with(binding) {
        tagChips.forEach { (tag, chip) ->
            val checked = tag in state.tags
            if (chip.isChecked != checked) chip.isChecked = checked
            chip.isEnabled = !state.publishing && !state.banned
        }

        val media = state.mediaUri
        mediaCard.isVisible = media != null
        mediaEmptyText.isVisible = media == null
        removeMediaButton.isVisible = media != null
        val video = state.mediaType == MediaType.VIDEO
        playBadge.isVisible = media != null && video
        videoLabel.isVisible = media != null && video
        if (media != null && media != shownMedia) {
            if (video) {
                mediaPreview.load(media) { decoderFactory(VideoFrameDecoder.Factory()) }
            } else {
                mediaPreview.load(media)
            }
        }
        if (media == null) mediaPreview.setImageDrawable(null)
        shownMedia = media
        mediaButton.setText(if (media == null) R.string.post_create_media_add else R.string.post_create_media_change)

        textLayout.error = state.textError?.let { getString(it, ForumLogic.TEXT_MAX) }

        bannedText.isVisible = state.banned
        val locked = state.publishing || state.banned
        textInput.isEnabled = !state.publishing
        mediaButton.isEnabled = !locked
        removeMediaButton.isEnabled = !locked
        publishButton.isEnabled = state.canPublish
        publishButton.setText(if (state.publishing) R.string.post_create_publishing else R.string.forum_publish)

        val percent = state.uploadPercent
        uploadGroup.isVisible = percent != null
        if (percent != null) {
            uploadLabel.text = getString(R.string.post_create_upload, percent)
            uploadProgress.setProgressCompat(percent, true)
        }
    }

    /** Back or close: confirm before throwing away a draft; never leave in the middle of an upload. */
    private fun leave() {
        if (viewModel.state.value.publishing) return
        if (!viewModel.hasDraft) {
            findNavController().navigateUp()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.post_create_discard_title)
            .setMessage(R.string.post_create_discard_message)
            .setNegativeButton(R.string.post_create_discard_keep, null)
            .setPositiveButton(R.string.post_create_discard_confirm) { _, _ -> findNavController().navigateUp() }
            .show()
    }

    // --- Media source ----------------------------------------------------------------------------

    private fun openMediaSheet() {
        if (!container.authRepo.canWrite()) {
            showMessage(R.string.error_banned)
            return
        }
        val dialog = BottomSheetDialog(requireContext())
        val sheet = SheetPostMediaBinding.inflate(layoutInflater)
        sheet.sheetTakePhoto.setOnClickListener {
            dialog.dismiss()
            onCameraChosen(MediaType.IMAGE)
        }
        sheet.sheetRecordVideo.setOnClickListener {
            dialog.dismiss()
            onCameraChosen(MediaType.VIDEO)
        }
        sheet.sheetGallery.setOnClickListener {
            dialog.dismiss()
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }
        dialog.setContentView(sheet.root)
        dialog.show()
    }

    /** The picker returns photos and videos: the MIME type tells which one it is. */
    private fun onPicked(uri: Uri) {
        val mime = requireContext().contentResolver.getType(uri).orEmpty()
        val type = when {
            mime.startsWith("video/") -> MediaType.VIDEO
            mime.startsWith("image/") -> MediaType.IMAGE
            else -> null
        }
        if (type == null) {
            showMessage(R.string.post_create_media_unsupported)
            return
        }
        viewModel.onMediaChosen(uri, type)
    }

    /** CAMERA is declared in the manifest, so TakePicture / CaptureVideo need the runtime permission, explained first. */
    private fun onCameraChosen(type: MediaType) {
        val granted = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCamera(type)
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.profile_camera_rationale_title)
            .setMessage(R.string.post_create_camera_rationale)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.profile_camera_rationale_continue) { _, _ ->
                pendingCameraType = type
                requestCamera.launch(Manifest.permission.CAMERA)
            }
            .show()
    }

    private fun launchCamera(type: MediaType) {
        val kind = if (type == MediaType.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE
        val uri = try {
            MediaFiles.newCaptureUri(requireContext(), kind)
        } catch (_: IOException) {
            showMessage(R.string.error_capture_failed)
            return
        } catch (_: IllegalArgumentException) {
            showMessage(R.string.error_capture_failed)
            return
        }
        viewModel.pendingCaptureUri = uri
        viewModel.pendingCaptureType = type
        try {
            if (type == MediaType.VIDEO) captureVideo.launch(uri) else takePicture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            viewModel.pendingCaptureUri = null
            viewModel.pendingCaptureType = null
            showMessage(R.string.profile_camera_unavailable)
        }
    }
}
