package com.xaepudin.midtrack

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import com.google.android.material.color.DynamicColors
import com.xaepudin.midtrack.databinding.ActivityMainBinding
import com.xaepudin.midtrack.system.ServiceController
import com.xaepudin.midtrack.ui.apps.AppsFragment
import com.xaepudin.midtrack.ui.jump.JumpFragment
import com.xaepudin.midtrack.ui.settings.SettingsFragment

/**
 * Single-activity host with 3-tab bottom navigation:
 *   - Jump (hero waveform control + live Now Playing)
 *   - Apps (scope + per-app rule bottom sheets)
 *   - Settings (guardrails, behavior, appearance, permissions)
 *
 * Kept in the root package `com.xaepudin.midtrack` so launcher shortcuts stay intact.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var activeTabId: Int = R.id.nav_jump

    override fun onCreate(savedInstanceState: Bundle?) {
        val app = MidtrackApp.from(this)
        if (app.settings.current.dynamicColors) {
            DynamicColors.applyToActivityIfAvailable(this)
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainer) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.updatePadding(top = top)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updatePadding(bottom = bottom)
            insets
        }

        // First launch: open the guided setup once; backing out is always allowed.
        val snap = app.settings.current
        if (savedInstanceState == null && !snap.setupCompleted && !snap.setupOffered) {
            app.settings.setSetupOffered(true)
            startActivity(Intent(this, SetupActivity::class.java))
        }

        activeTabId = savedInstanceState?.getInt(KEY_ACTIVE_TAB, R.id.nav_jump) ?: R.id.nav_jump
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.fragmentContainer, JumpFragment(), TAG_JUMP)
                .commit()
        }

        binding.bottomNav.selectedItemId = activeTabId
        binding.bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
    }

    override fun onResume() {
        super.onResume()
        ServiceController.startServiceIfReady(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_ACTIVE_TAB, activeTabId)
    }

    fun navigateToTab(tabId: Int) {
        if (binding.bottomNav.selectedItemId != tabId) {
            binding.bottomNav.selectedItemId = tabId
        } else {
            showTab(tabId)
        }
    }

    private fun showTab(tabId: Int) {
        val tag = tagForTab(tabId)
        val fm = supportFragmentManager
        val target = fm.findFragmentByTag(tag) ?: createFragmentForTab(tabId)
        val tx = fm.beginTransaction()
        for (existing in fm.fragments) {
            if (existing != target && !existing.isHidden) {
                tx.hide(existing)
            }
        }
        if (target.isAdded) {
            tx.show(target)
        } else {
            tx.add(R.id.fragmentContainer, target, tag)
        }
        tx.commit()
        activeTabId = tabId
    }

    private fun tagForTab(tabId: Int): String = when (tabId) {
        R.id.nav_apps -> TAG_APPS
        R.id.nav_settings -> TAG_SETTINGS
        else -> TAG_JUMP
    }

    private fun createFragmentForTab(tabId: Int): Fragment = when (tabId) {
        R.id.nav_apps -> AppsFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> JumpFragment()
    }

    companion object {
        private const val KEY_ACTIVE_TAB = "active_tab"
        private const val TAG_JUMP = "tab_jump"
        private const val TAG_APPS = "tab_apps"
        private const val TAG_SETTINGS = "tab_settings"
    }
}
