package tn.cruisetunisie.ui.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.ChatFormat
import tn.cruisetunisie.core.MediaFiles
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.databinding.FragmentGroupChatBinding
import tn.cruisetunisie.databinding.SheetPhotoSourceBinding
import tn.cruisetunisie.notif.NotificationRouter
import java.io.IOException

/**
 * "Chat" tab of a group (SPEC §5.2): real-time messages (Room fed by the Firestore snapshot listener),
 * text, photos (camera or gallery) and voice notes (MediaRecorder + Media3 playback).
 * Banned users and non-members can read but the composer is replaced by an explanation.
 */
class GroupChatFragment : BaseFragment<FragmentGroupChatBinding>(FragmentGroupChatBinding::inflate) {

    private val groupId: String by lazy { requireArguments().getString(ARG_GROUP_ID).orEmpty() }

    private val viewModel: ChatViewModel by viewModels { ChatViewModelFactory(container, groupId) }

    private var adapter: MessageAdapter? = null
    private var player: VoicePlayer? = null
    private var firstContent = true
    private var lastSeenMessageId: String? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = viewModel.pendingCaptureUri
        viewModel.pendingCaptureUri = null
        if (success && uri != null) viewModel.sendImage(uri)
    }

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) viewModel.sendImage(uri)
    }

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else showMessage(R.string.chat_camera_denied)
    }

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when {
            granted -> viewModel.startRecording()
            // Refused with "don't ask again" (or blocked by policy): only the system settings can help now.
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> showMicBlocked()
            else -> showMessage(R.string.chat_mic_denied)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        firstContent = true
        lastSeenMessageId = null

        val messageAdapter = MessageAdapter(onTogglePlay = { message -> player?.toggle(message) })
        val voicePlayer = VoicePlayer(
            requireContext(),
            onChange = { state -> adapter?.playback = state },
            onError = { showMessage(R.string.chat_audio_error) },
        )
        messageAdapter.durationLookup = { id -> player?.durationOf(id) }
        adapter = messageAdapter
        player = voicePlayer

        binding.chatList.layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        binding.chatList.adapter = messageAdapter
        (binding.chatList.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        binding.messageInput.doAfterTextChanged { updateComposerButtons() }
        binding.sendButton.setOnClickListener {
            val text = binding.messageInput.text?.toString().orEmpty()
            if (viewModel.sendText(text)) binding.messageInput.text = null
        }
        binding.attachButton.setOnClickListener { openPhotoSheet() }
        binding.micButton.setOnClickListener { onMicClicked() }
        binding.recordingCancel.setOnClickListener { viewModel.finishRecording(send = false) }
        binding.recordingSend.setOnClickListener { viewModel.finishRecording(send = true) }
        updateComposerButtons()

        viewModel.state.collectWithLifecycle { render(it) }
        viewModel.recording.collectWithLifecycle { renderRecording(it) }
        viewModel.events.collectWithLifecycle { showMessage(it) }
    }

    /**
     * Hosted under the group detail toolbar: no status bar padding here. The composer follows the keyboard
     * (adjustResize + edge-to-edge) or sits above the navigation bar (no bottom nav on the group screens).
     */
    override fun applyInsets(root: View) {
        val bottom = binding.chatBottom
        val initial = bottom.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            bottom.updatePadding(bottom = initial + maxOf(nav, ime))
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // No « nouveau message » notification for the chat that is on screen.
    override fun onResume() {
        super.onResume()
        NotificationRouter.visibleGroupId = groupId
    }

    override fun onPause() {
        if (NotificationRouter.visibleGroupId == groupId) NotificationRouter.visibleGroupId = null
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!requireActivity().isChangingConfigurations) {
            // The mic stops in the background on recent Android versions: drop the take rather than send silence.
            viewModel.finishRecording(send = false)
            player?.pause()
        }
    }

    override fun onDestroyView() {
        binding.chatList.adapter = null
        player?.release()
        player = null
        adapter = null
        super.onDestroyView()
    }

    // --- Rendering --------------------------------------------------------------------------------

    private fun render(state: ChatUiState) {
        val b = binding
        b.chatLoading.isVisible = state.loading
        b.chatEmpty.isVisible = !state.loading && state.items.isEmpty()
        b.chatEmptyTitle.setText(if (state.loadError) R.string.chat_load_error_title else R.string.chat_empty_title)
        b.chatEmptyBody.setText(if (state.loadError) R.string.chat_load_error_body else R.string.chat_empty_body)

        val list = b.chatList
        val lm = list.layoutManager as LinearLayoutManager
        val nearBottom = ChatFormat.isNearBottom(lm.findLastVisibleItemPosition(), adapter?.itemCount ?: 0)
        val newMessage = state.lastMessageId != null && state.lastMessageId != lastSeenMessageId
        val followNew = firstContent || (newMessage && (nearBottom || state.lastIsMine))
        if (state.items.isNotEmpty()) firstContent = false
        lastSeenMessageId = state.lastMessageId
        adapter?.submitList(state.items) {
            val count = adapter?.itemCount ?: 0
            if (followNew && count > 0) list.scrollToPosition(count - 1)
        }

        val lock = state.lock
        b.lockedText.isVisible = lock != null
        when (lock) {
            ChatFormat.ComposerLock.BANNED -> b.lockedText.setText(R.string.chat_locked_banned)
            ChatFormat.ComposerLock.NOT_MEMBER -> b.lockedText.setText(R.string.chat_locked_not_member)
            null -> Unit
        }
        val recording = viewModel.recording.value != null
        b.composer.isVisible = lock == null && !recording

        val upload = state.upload
        b.uploadGroup.isVisible = upload != null
        if (upload != null) {
            val labelRes = if (upload.kind == ChatFormat.Kind.AUDIO) R.string.chat_upload_audio else R.string.chat_upload_image
            b.uploadLabel.text = getString(labelRes, upload.percent)
            b.uploadProgress.setProgressCompat(upload.percent.coerceIn(0, 100), true)
        }
        b.attachButton.isEnabled = upload == null
        b.micButton.isEnabled = upload == null
    }

    private fun renderRecording(elapsedMs: Long?) {
        val b = binding
        val recording = elapsedMs != null
        b.recordingStrip.isVisible = recording
        b.composer.isVisible = !recording && viewModel.state.value.lock == null
        if (elapsedMs != null) b.recordingClock.text = ChatFormat.formatDuration(elapsedMs)
    }

    /** Send replaces the mic as soon as there is something to send. */
    private fun updateComposerButtons() {
        val canSend = ChatFormat.canSend(binding.messageInput.text?.toString().orEmpty())
        binding.sendButton.isEnabled = canSend
        binding.sendButton.isVisible = canSend
        binding.micButton.isVisible = !canSend
    }

    // --- Voice ------------------------------------------------------------------------------------

    private fun onMicClicked() {
        if (!container.authRepo.canWrite()) {
            showMessage(R.string.error_banned)
            return
        }
        val granted = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            player?.pause()
            viewModel.startRecording()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.chat_mic_rationale_title)
            .setMessage(R.string.chat_mic_rationale_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.chat_mic_rationale_continue) { _, _ ->
                requestMic.launch(Manifest.permission.RECORD_AUDIO)
            }
            .show()
    }

    private fun showMicBlocked() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.chat_mic_blocked_title)
            .setMessage(R.string.chat_mic_blocked_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.chat_mic_open_settings) { _, _ -> openAppSettings() }
            .show()
    }

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", requireContext().packageName, null),
        )
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showMessage(R.string.chat_mic_denied)
        }
    }

    // --- Photo ------------------------------------------------------------------------------------

    private fun openPhotoSheet() {
        if (!container.authRepo.canWrite()) {
            showMessage(R.string.error_banned)
            return
        }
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
            .setTitle(R.string.chat_camera_rationale_title)
            .setMessage(R.string.chat_camera_rationale_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.chat_camera_rationale_continue) { _, _ ->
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
            showMessage(R.string.chat_camera_unavailable)
        }
    }

    companion object {
        const val ARG_GROUP_ID = "groupId"

        fun newInstance(groupId: String): GroupChatFragment =
            GroupChatFragment().apply { arguments = bundleOf(ARG_GROUP_ID to groupId) }
    }
}
