package tn.cruisetunisie.core

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding

/**
 * One reusable RecyclerView adapter for all simple lists (DiffUtil via ListAdapter).
 * Items should be data classes: content comparison uses equals().
 */
class GenericListAdapter<T : Any, VB : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup, Boolean) -> VB,
    sameItem: (T, T) -> Boolean,
    private val bind: (VB, T, Int) -> Unit,
    private val onClick: ((T) -> Unit)? = null,
) : ListAdapter<T, GenericListAdapter.Holder<VB>>(diffCallback(sameItem)) {

    class Holder<VB : ViewBinding>(val binding: VB) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder<VB> =
        Holder(inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder<VB>, position: Int) {
        val item = getItem(position)
        bind(holder.binding, item, position)
        val click = onClick
        if (click != null) {
            holder.binding.root.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) click(getItem(pos))
            }
        } else {
            holder.binding.root.setOnClickListener(null)
            holder.binding.root.isClickable = false
        }
    }

    private companion object {
        fun <T : Any> diffCallback(sameItem: (T, T) -> Boolean) = object : DiffUtil.ItemCallback<T>() {
            override fun areItemsTheSame(oldItem: T, newItem: T): Boolean = sameItem(oldItem, newItem)
            override fun areContentsTheSame(oldItem: T, newItem: T): Boolean = contentsEqual(oldItem, newItem)
        }

        fun <T : Any> contentsEqual(a: T, b: T): Boolean = a == b
    }
}
