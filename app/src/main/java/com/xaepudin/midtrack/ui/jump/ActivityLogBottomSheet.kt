package com.xaepudin.midtrack.ui.jump

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.xaepudin.midtrack.MidtrackApp
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.databinding.ItemJumpEventBinding
import com.xaepudin.midtrack.databinding.SheetActivityLogBinding
import com.xaepudin.midtrack.domain.JumpEvent
import com.xaepudin.midtrack.domain.SeekLogic
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Displays the live in-memory buffer of recent jumps, manual restarts, and
 * plain-English skip reasons so users never have to guess why a track wasn't seeked.
 */
class ActivityLogBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetActivityLogBinding? = null
    private val binding get() = _binding!!

    private val sessionStore by lazy { MidtrackApp.from(requireContext()).sessionStore }
    private val adapter = EventsAdapter()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetActivityLogBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.eventsList.adapter = adapter
        binding.btnClearEvents.setOnClickListener { sessionStore.clearEvents() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                sessionStore.events.collect { list ->
                    val empty = list.isEmpty()
                    binding.eventsEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.eventsList.visibility = if (empty) View.GONE else View.VISIBLE
                    binding.btnClearEvents.visibility = if (empty) View.GONE else View.VISIBLE
                    adapter.submitList(list)
                }
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private class EventsAdapter : ListAdapter<JumpEvent, EventsAdapter.VH>(DIFF) {

        private val timeFormat = SimpleDateFormat("HH:mm", Locale.US)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemJumpEventBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = getItem(position)
            val ctx = holder.b.root.context
            holder.b.eventTitle.text = item.trackTitle
            holder.b.eventTime.text = timeFormat.format(Date(item.timestampMs))

            val (iconRes, iconColor, summary) = when {
                item.isRestart -> Triple(
                    R.drawable.ic_restart,
                    ctx.getColor(R.color.ss_primary),
                    ctx.getString(R.string.event_restarted),
                )
                item.wasSkipped -> Triple(
                    R.drawable.ic_warning,
                    ctx.getColor(R.color.status_warning),
                    ctx.getString(R.string.event_skipped, item.skipReason.orEmpty()),
                )
                else -> {
                    val targetText = SeekLogic.formatMs(item.targetMs ?: 0L)
                    Triple(
                        R.drawable.ic_check,
                        ctx.getColor(R.color.status_on),
                        ctx.getString(
                            if (item.isManual) R.string.event_jumped_manual else R.string.event_jumped,
                            targetText,
                        ),
                    )
                }
            }
            holder.b.eventIcon.setImageResource(iconRes)
            holder.b.eventIcon.setColorFilter(iconColor)
            holder.b.eventDetail.text = ctx.getString(R.string.event_detail_format, summary, item.appLabel)
        }

        class VH(val b: ItemJumpEventBinding) : RecyclerView.ViewHolder(b.root)

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<JumpEvent>() {
                override fun areItemsTheSame(oldItem: JumpEvent, newItem: JumpEvent): Boolean =
                    oldItem.timestampMs == newItem.timestampMs && oldItem.trackTitle == newItem.trackTitle

                override fun areContentsTheSame(oldItem: JumpEvent, newItem: JumpEvent): Boolean =
                    oldItem == newItem
            }
        }
    }

    companion object {
        const val TAG = "ActivityLogBottomSheet"
    }
}
