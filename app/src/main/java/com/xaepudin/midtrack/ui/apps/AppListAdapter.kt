package com.xaepudin.midtrack.ui.apps

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.data.AppRowItem
import com.xaepudin.midtrack.databinding.ItemAppBinding
import com.xaepudin.midtrack.domain.ScopeMode

/** Clean DiffUtil-backed adapter for the Apps tab. */
class AppListAdapter(
    private val iconProvider: (String) -> Drawable?,
    private val onRowToggled: (AppRowItem, Boolean) -> Unit,
    private val onCustomizeRule: (AppRowItem) -> Unit,
) : ListAdapter<AppRowItem, AppListAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val b = holder.b
        val ctx = b.root.context

        val icon = iconProvider(item.pkg)
        if (icon != null) b.appIcon.setImageDrawable(icon) else b.appIcon.setImageResource(R.drawable.ic_brand)
        b.playingDot.visibility = if (item.isPlaying) View.VISIBLE else View.GONE
        b.appName.text = item.label

        // Human-readable status line (no raw package names unless disambiguating duplicates).
        val parts = ArrayList<String>(4)
        if (item.isPlaying) parts += ctx.getString(R.string.apps_state_playing)
        parts += if (item.hasCustomRule) {
            ctx.getString(R.string.apps_state_custom, item.ruleBadge)
        } else {
            ctx.getString(R.string.apps_state_default, item.ruleBadge)
        }
        if (item.scopeMode == ScopeMode.EXCLUDED && item.isToggled) {
            parts += ctx.getString(R.string.apps_state_excluded)
        } else if (item.scopeMode == ScopeMode.SELECTED && !item.isToggled) {
            parts += ctx.getString(R.string.apps_state_not_selected)
        }
        if (item.duplicateLabel) parts += item.pkg
        b.appStatus.text = parts.joinToString(" · ")

        // Highlight the tune pill in warm amber container when a custom rule is active.
        val ruleBg = MaterialColors.getColor(
            b.appRuleBtn,
            if (item.hasCustomRule) {
                com.google.android.material.R.attr.colorTertiaryContainer
            } else {
                com.google.android.material.R.attr.colorSurfaceContainerHigh
            },
        )
        val ruleTint = MaterialColors.getColor(
            b.appRuleBtn,
            if (item.hasCustomRule) {
                com.google.android.material.R.attr.colorOnTertiaryContainer
            } else {
                com.google.android.material.R.attr.colorOnSurfaceVariant
            },
        )
        b.appRuleBtn.backgroundTintList = ColorStateList.valueOf(ruleBg)
        b.appRuleBtn.iconTint = ColorStateList.valueOf(ruleTint)
        b.appRuleBtn.contentDescription = ctx.getString(R.string.rule_for_app, item.label)
        b.appRuleBtn.setOnClickListener { onCustomizeRule(item) }

        val showSwitch = item.scopeMode != ScopeMode.ALL
        if (showSwitch) {
            b.appSwitch.visibility = View.VISIBLE
            b.appSwitch.setOnCheckedChangeListener(null)
            b.appSwitch.isChecked = item.isToggled
            b.appRowCard.setOnClickListener {
                onRowToggled(item, !item.isToggled)
            }
        } else {
            b.appSwitch.setOnCheckedChangeListener(null)
            b.appSwitch.visibility = View.GONE
            b.appRowCard.setOnClickListener {
                onCustomizeRule(item)
            }
        }
    }

    class VH(val b: ItemAppBinding) : RecyclerView.ViewHolder(b.root)

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<AppRowItem>() {
            override fun areItemsTheSame(oldItem: AppRowItem, newItem: AppRowItem): Boolean =
                oldItem.pkg == newItem.pkg

            override fun areContentsTheSame(oldItem: AppRowItem, newItem: AppRowItem): Boolean =
                oldItem == newItem
        }
    }
}
