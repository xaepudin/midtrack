package com.xaepudin.midtrack.ui.apps

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.xaepudin.midtrack.MidtrackApp
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.data.AppDiscoverySnapshot
import com.xaepudin.midtrack.data.AppRowItem
import com.xaepudin.midtrack.data.AppSettings
import com.xaepudin.midtrack.databinding.FragmentAppsBinding
import com.xaepudin.midtrack.domain.ScopeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Apps tab:
 *  - 3-way scope switcher (All · Only these · Except)
 *  - Instant in-memory search over cached package discovery
 *  - Clean 2-line rows opening [AppRuleBottomSheet] for per-app overrides
 */
class AppsFragment : Fragment() {

    private var _binding: FragmentAppsBinding? = null
    private val binding get() = _binding!!

    private val app by lazy { MidtrackApp.from(requireContext()) }
    private val settings by lazy { app.settings }
    private val appsRepo by lazy { app.appsRepository }

    private lateinit var adapter: AppListAdapter
    private var snapshot: AppDiscoverySnapshot? = null
    private var lastShowAll: Boolean? = null
    private var frozenTopPackages: Set<String>? = null
    private var frozenScopeMode: ScopeMode? = null
    private var searchQuery: String = ""
    private var discoveryJob: Job? = null
    private var suppressScopeListener = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentAppsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = AppListAdapter(
            iconProvider = { pkg -> appsRepo.getIcon(pkg) },
            onRowToggled = ::handleToggle,
            onCustomizeRule = ::openRuleSheet,
        )
        binding.appList.adapter = adapter
        binding.appList.itemAnimator = null

        binding.scopeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressScopeListener) return@addOnButtonCheckedListener
            val mode = when (checkedId) {
                R.id.rbScopeSelected -> ScopeMode.SELECTED
                R.id.rbScopeExcluded -> ScopeMode.EXCLUDED
                else -> ScopeMode.ALL
            }
            if (settings.current.scopeMode != mode) {
                settings.setScopeMode(mode)
            }
        }

        binding.chipShowAll.setOnCheckedChangeListener { _, checked ->
            if (settings.current.showAllApps != checked) {
                settings.setShowAllApps(checked)
            }
        }

        binding.chipClearScope.setOnClickListener {
            when (settings.current.scopeMode) {
                ScopeMode.SELECTED -> settings.clearSelectedApps()
                ScopeMode.EXCLUDED -> settings.clearExcludedApps()
                ScopeMode.ALL -> Unit
            }
        }

        binding.inputSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString().orEmpty()
                renderList(settings.current)
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settings.state.collect { s ->
                    renderChrome(s)
                    if (snapshot == null || lastShowAll != s.showAllApps) {
                        lastShowAll = s.showAllApps
                        triggerDiscovery(s)
                    } else {
                        renderList(s)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh active playing sessions on return without clearing cached package queries.
        triggerDiscovery(settings.current)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            // Re-sort freshly selected/excluded apps to the top on next visit to the tab.
            frozenTopPackages = null
            renderList(settings.current)
        }
    }

    override fun onDestroyView() {
        discoveryJob?.cancel()
        _binding = null
        super.onDestroyView()
    }

    private fun triggerDiscovery(s: AppSettings) {
        discoveryJob?.cancel()
        if (snapshot == null) {
            binding.loading.visibility = View.VISIBLE
        }
        discoveryJob = viewLifecycleOwner.lifecycleScope.launch {
            val loaded = appsRepo.discover(s)
            snapshot = loaded
            if (_binding != null) {
                binding.loading.visibility = View.GONE
                renderList(settings.current)
            }
        }
    }

    private fun renderChrome(s: AppSettings) {
        val targetBtn = when (s.scopeMode) {
            ScopeMode.ALL -> R.id.rbScopeAll
            ScopeMode.SELECTED -> R.id.rbScopeSelected
            ScopeMode.EXCLUDED -> R.id.rbScopeExcluded
        }
        if (binding.scopeGroup.checkedButtonId != targetBtn) {
            suppressScopeListener = true
            binding.scopeGroup.check(targetBtn)
            suppressScopeListener = false
        }

        val ctx = requireContext()
        val needsSelectionWarning = s.scopeMode == ScopeMode.SELECTED && s.selectedApps.isEmpty()
        binding.scopeSummary.text = when (s.scopeMode) {
            ScopeMode.ALL -> getString(R.string.apps_summary_all)
            ScopeMode.SELECTED -> when (val n = s.selectedApps.size) {
                0 -> getString(R.string.apps_summary_selected_none)
                1 -> getString(R.string.apps_summary_selected_one)
                else -> getString(R.string.apps_summary_selected_many, n)
            }
            ScopeMode.EXCLUDED -> when (val n = s.excludedApps.size) {
                0 -> getString(R.string.apps_summary_excluded_none)
                1 -> getString(R.string.apps_summary_excluded_one)
                else -> getString(R.string.apps_summary_excluded_many, n)
            }
        }
        binding.scopeSummary.setTextColor(
            if (needsSelectionWarning) {
                ctx.getColor(R.color.status_warning)
            } else {
                MaterialColors.getColor(
                    binding.scopeSummary,
                    com.google.android.material.R.attr.colorOnSurfaceVariant,
                )
            },
        )

        // Update prominent live scope badge
        binding.scopeBadgeText.text = when (s.scopeMode) {
            ScopeMode.ALL -> getString(R.string.scope_badge_all)
            ScopeMode.SELECTED -> if (s.selectedApps.isEmpty()) {
                getString(R.string.scope_badge_selected_none)
            } else {
                getString(R.string.scope_badge_selected_count, s.selectedApps.size)
            }
            ScopeMode.EXCLUDED -> if (s.excludedApps.isEmpty()) {
                getString(R.string.scope_badge_excluded_none)
            } else {
                getString(R.string.scope_badge_excluded_count, s.excludedApps.size)
            }
        }
        val badgeBg = if (needsSelectionWarning) {
            ctx.getColor(R.color.status_warning_container)
        } else {
            MaterialColors.getColor(
                binding.scopeBadgeCard,
                com.google.android.material.R.attr.colorPrimaryContainer,
            )
        }
        val badgeFg = if (needsSelectionWarning) {
            ctx.getColor(R.color.status_warning)
        } else {
            MaterialColors.getColor(
                binding.scopeBadgeText,
                com.google.android.material.R.attr.colorOnPrimaryContainer,
            )
        }
        binding.scopeBadgeCard.setCardBackgroundColor(badgeBg)
        binding.scopeBadgeText.setTextColor(badgeFg)

        if (binding.chipShowAll.isChecked != s.showAllApps) {
            binding.chipShowAll.isChecked = s.showAllApps
        }

        val clearCount = when (s.scopeMode) {
            ScopeMode.SELECTED -> s.selectedApps.size
            ScopeMode.EXCLUDED -> s.excludedApps.size
            ScopeMode.ALL -> 0
        }
        if (clearCount > 0) {
            binding.chipClearScope.visibility = View.VISIBLE
            binding.chipClearScope.text = getString(R.string.apps_clear_selection, clearCount)
        } else {
            binding.chipClearScope.visibility = View.GONE
        }
    }

    private fun renderList(s: AppSettings) {
        val snap = snapshot ?: return
        if (frozenTopPackages == null || frozenScopeMode != s.scopeMode) {
            frozenScopeMode = s.scopeMode
            frozenTopPackages = when (s.scopeMode) {
                ScopeMode.SELECTED -> s.selectedApps
                ScopeMode.EXCLUDED -> s.excludedApps
                ScopeMode.ALL -> emptySet()
            }
        }
        val rows = appsRepo.buildRows(snap, s, searchQuery, frozenTopPackages)
        adapter.submitList(rows)
        if (rows.isEmpty()) {
            binding.emptyText.visibility = View.VISIBLE
            binding.emptyText.setText(
                if (searchQuery.isBlank()) R.string.apps_empty else R.string.apps_empty_search,
            )
        } else {
            binding.emptyText.visibility = View.GONE
        }
    }

    private fun handleToggle(item: AppRowItem, checked: Boolean) {
        when (item.scopeMode) {
            ScopeMode.SELECTED -> settings.setAppSelected(item.pkg, checked)
            ScopeMode.EXCLUDED -> settings.setAppExcluded(item.pkg, checked)
            ScopeMode.ALL -> openRuleSheet(item)
        }
    }

    private fun openRuleSheet(item: AppRowItem) {
        AppRuleBottomSheet.newInstance(item.pkg, item.label)
            .show(childFragmentManager, AppRuleBottomSheet.TAG)
    }
}
