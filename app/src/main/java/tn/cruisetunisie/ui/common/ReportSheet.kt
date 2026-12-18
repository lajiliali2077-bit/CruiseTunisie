package tn.cruisetunisie.ui.common

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch
import tn.cruisetunisie.CruiseApp
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.databinding.SheetReportBinding

/**
 * « Signaler » bottom sheet (SPEC §5.6): one reason from a radio list, plus an optional free text when
 * « Autre » is chosen. Sends a report through ForumRepo; the admin handles it in the report queue (SPEC §5.7).
 * Usage: `ReportSheet.newInstance("post", postId).show(childFragmentManager, "report")`.
 */
class ReportSheet : BottomSheetDialogFragment() {

    private var _binding: SheetReportBinding? = null
    private val binding get() = checkNotNull(_binding)

    private val container get() = (requireActivity().application as CruiseApp).container

    private val targetType: String get() = requireArguments().getString(ARG_TYPE).orEmpty()
    private val targetId: String get() = requireArguments().getString(ARG_ID).orEmpty()

    private var sending = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetReportBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            reportTitle.setText(titleFor(targetType))
            reasonGroup.setOnCheckedChangeListener { _, checkedId ->
                otherLayout.isVisible = checkedId == R.id.reasonOther
                renderSendEnabled()
            }
            otherInput.doAfterTextChanged { renderSendEnabled() }
            cancelButton.setOnClickListener { dismiss() }
            sendButton.setOnClickListener { send() }
            otherLayout.isVisible = reasonGroup.checkedRadioButtonId == R.id.reasonOther
        }
        renderSendEnabled()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun renderSendEnabled() {
        val b = _binding ?: return
        // The free text of « Autre » is optional: a chosen reason is enough.
        b.sendButton.isEnabled = !sending && b.reasonGroup.checkedRadioButtonId != View.NO_ID
    }

    /** French label of the chosen reason, stored as is in reports/{id}.reason (read by the admin). */
    private fun selectedReason(): String? {
        val b = _binding ?: return null
        val base = when (b.reasonGroup.checkedRadioButtonId) {
            R.id.reasonInappropriate -> getString(R.string.report_reason_inappropriate)
            R.id.reasonSpam -> getString(R.string.report_reason_spam)
            R.id.reasonDangerous -> getString(R.string.report_reason_dangerous)
            R.id.reasonHarassment -> getString(R.string.report_reason_harassment)
            R.id.reasonOther -> getString(R.string.report_reason_other)
            else -> return null
        }
        val extra = b.otherInput.text?.toString()?.trim().orEmpty().take(REASON_EXTRA_MAX)
        return if (extra.isEmpty()) base else getString(R.string.report_reason_with_detail, base, extra)
    }

    private fun send() {
        if (sending) return
        val reason = selectedReason() ?: return
        if (!container.authRepo.canWrite()) {
            Toast.makeText(requireContext(), R.string.error_banned, Toast.LENGTH_SHORT).show()
            dismiss()
            return
        }
        sending = true
        binding.sendProgress.isVisible = true
        renderSendEnabled()
        val appContext = requireContext().applicationContext
        val repo = container.forumRepo
        viewLifecycleOwner.lifecycleScope.launch {
            val result = repo.report(targetType, targetId, reason)
            sending = false
            when (result) {
                is Result.Success -> {
                    Toast.makeText(appContext, R.string.report_sent, Toast.LENGTH_LONG).show()
                    dismissAllowingStateLoss()
                }
                is Result.Failure -> {
                    _binding?.sendProgress?.isVisible = false
                    renderSendEnabled()
                    Toast.makeText(appContext, result.messageRes, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun titleFor(type: String): Int = when (type) {
        TYPE_COMMENT -> R.string.report_title_comment
        TYPE_USER -> R.string.report_title_user
        TYPE_EVENT -> R.string.report_title_event
        else -> R.string.report_title_post
    }

    companion object {
        const val TYPE_POST = "post"
        const val TYPE_COMMENT = "comment"
        const val TYPE_USER = "user"
        const val TYPE_EVENT = "event"

        private const val ARG_TYPE = "targetType"
        private const val ARG_ID = "targetId"
        private const val REASON_EXTRA_MAX = 300

        fun newInstance(targetType: String, targetId: String): ReportSheet = ReportSheet().apply {
            arguments = bundleOf(ARG_TYPE to targetType, ARG_ID to targetId)
        }
    }
}
