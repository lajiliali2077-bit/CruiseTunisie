package tn.cruisetunisie.ui.events.create

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import tn.cruisetunisie.R
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.databinding.ItemWaypointBinding
import java.util.Collections

/** French label of a stop kind. */
@StringRes
fun WaypointKind.labelRes(): Int = when (this) {
    WaypointKind.REPOS -> R.string.create_event_kind_repos
    WaypointKind.PHOTO -> R.string.create_event_kind_photo
    WaypointKind.MEET -> R.string.create_event_kind_meet
}

/**
 * Stops of a SORTIE in the wizard. Long press a row to drag it (ItemTouchHelper); the new order is reported
 * once, on drop, through [onReordered]. "Retirer" removes a stop through [onRemove].
 */
class WaypointAdapter(
    private val onRemove: (Int) -> Unit,
    private val onReordered: (List<Waypoint>) -> Unit,
) : RecyclerView.Adapter<WaypointAdapter.Holder>() {

    class Holder(val binding: ItemWaypointBinding) : RecyclerView.ViewHolder(binding.root)

    private val items = mutableListOf<Waypoint>()

    fun submit(list: List<Waypoint>) {
        if (list == items) return
        val oldSize = items.size
        items.clear()
        items.addAll(list)
        val common = minOf(oldSize, list.size)
        if (common > 0) notifyItemRangeChanged(0, common)
        if (list.size > oldSize) notifyItemRangeInserted(oldSize, list.size - oldSize)
        if (list.size < oldSize) notifyItemRangeRemoved(list.size, oldSize - list.size)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemWaypointBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val b = holder.binding
        val item = items[position]
        val res = b.root.resources
        b.waypointPosition.text = res.getString(R.string.create_event_stop_position, position + 1)
        b.waypointLabel.text = item.label
        b.waypointKind.setText(item.kind.labelRes())
        b.waypointRemove.contentDescription = res.getString(R.string.create_event_stop_remove_description, item.label)
        b.waypointRemove.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemove(pos)
        }
    }

    /** Enables drag-to-reorder (long press) on [recyclerView], which must use this adapter. */
    fun attachDragTo(recyclerView: RecyclerView) {
        val raised = MaterialColors.getColor(recyclerView, R.attr.colorSurfaceRaised)
        val surface = MaterialColors.getColor(recyclerView, com.google.android.material.R.attr.colorSurface)
        val callback = object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun onMove(
                rv: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                Collections.swap(items, from, to)
                notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) viewHolder?.itemView?.setBackgroundColor(raised)
            }

            override fun clearView(rv: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(rv, viewHolder)
                viewHolder.itemView.setBackgroundColor(surface)
                // Renumber after the drop, outside of the layout pass, then report the new order.
                rv.post { notifyItemRangeChanged(0, items.size) }
                onReordered(items.toList())
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(recyclerView)
    }
}
