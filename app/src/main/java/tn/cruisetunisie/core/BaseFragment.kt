package tn.cruisetunisie.core

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewbinding.ViewBinding
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.CruiseApp

/**
 * Base class for every screen: ViewBinding lifecycle, access to the [AppContainer],
 * lifecycle-aware Flow collection, Snackbar messages and edge-to-edge insets.
 */
abstract class BaseFragment<VB : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup?, Boolean) -> VB,
) : Fragment() {

    private var _binding: VB? = null

    /** Valid between onCreateView and onDestroyView only. */
    val binding: VB
        get() = checkNotNull(_binding) { "binding accessed outside of the view lifecycle" }

    val container: AppContainer
        get() = (requireActivity().application as CruiseApp).container

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyInsets(binding.root)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /** Collects this Flow while the view is at least STARTED. */
    fun <T> Flow<T>.collectWithLifecycle(action: suspend (T) -> Unit): Job =
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                collect { action(it) }
            }
        }

    fun showMessage(@StringRes res: Int) {
        val root = _binding?.root ?: return
        Snackbar.make(root, res, Snackbar.LENGTH_SHORT).show()
    }

    /** Pads the top of [root] with the status bar inset (edge-to-edge). Override to customize. */
    open fun applyInsets(root: View) {
        val initialTop = root.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.setPadding(v.paddingLeft, initialTop + bars.top, v.paddingRight, v.paddingBottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
