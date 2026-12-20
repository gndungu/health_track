package com.healthtrack.app

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.IdRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.SessionState
import com.healthtrack.app.databinding.ActivityMainBinding
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.ui.common.AddSheet
import com.healthtrack.app.ui.common.EntryOpener
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(session: SessionManager) : ViewModel() {
    val state = session.state

    /** What the person tracks, for the + Add button. */
    val features = session.observeCurrentFeatures()
        .stateIn(viewModelScope, SharingStarted.Eagerly, Feature.ALL)
}

/**
 * Single activity. Moves between the login flow (auth_graph) and the main app
 * (main_graph) whenever the session changes:
 *  - logged out          → login
 *  - logged in / guest   → main app
 * Logging out, or an expired session, returns to login automatically.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity(), EntryOpener {

    private val vm: MainViewModel by viewModels()
    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController

    /** The previous session state, to tell "just became a guest" apart from "already a guest". */
    private var lastState: SessionState? = null

    private var onTabScreen = false
    private var keyboardOpen = false
    private var currentDestination = 0

    private val tabIds = setOf(
        R.id.todayFragment, R.id.dashboardFragment, R.id.historyFragment, R.id.trendsFragment, R.id.settingsFragment,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Draw edge-to-edge, but keep content clear of the status bar, navigation bar and keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            keyboardOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            updateBottomNav()
            WindowInsetsCompat.CONSUMED
        }

        navController = (supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment).navController
        setUpBottomNav()
        binding.fabAdd.setOnClickListener {
            val on = vm.features.value
            when {
                // Tracking only one thing: go straight to its entry screen.
                on.size == 1 -> openEntry(AddSheet.entryFor(on.first()))
                supportFragmentManager.findFragmentByTag(AddSheet.TAG) == null ->
                    AddSheet.newInstance(on).show(supportFragmentManager, AddSheet.TAG)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { state ->
                    when (state) {
                        SessionState.Loading -> Unit // splash screen is showing
                        SessionState.LoggedOut -> enterGraph(R.id.auth_graph)
                        is SessionState.LoggedIn -> enterGraph(R.id.main_graph)
                        is SessionState.Guest -> {
                            // Just tapped "Continue without an account" → open the app.
                            val justStartedGuest = lastState is SessionState.LoggedOut
                            // Otherwise leave guests where they are: they may have opened the
                            // login/register screens on purpose to back up their data.
                            if (justStartedGuest || (!isIn(R.id.main_graph) && !isIn(R.id.auth_graph))) {
                                enterGraph(R.id.main_graph)
                            }
                        }
                    }
                    lastState = state
                }
            }
        }
    }

    /** True if the current screen is inside [graphId]. */
    private fun isIn(@IdRes graphId: Int) =
        navController.currentDestination?.hierarchy?.any { it.id == graphId } == true

    /** Navigates to [graphId] and clears everything behind it, unless we're already inside it. */
    private fun enterGraph(@IdRes graphId: Int) {
        if (isIn(graphId)) return
        navController.navigate(graphId, null, navOptions {
            popUpTo(R.id.root_graph) { inclusive = true }
        })
    }

    private fun setUpBottomNav() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            if (navController.currentDestination?.id != item.itemId) {
                navController.navigate(item.itemId, null, navOptions {
                    // Today is the root of the main app; other tabs sit on top of it.
                    popUpTo(R.id.todayFragment) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                })
            }
            true
        }
        binding.bottomNav.setOnItemReselectedListener { /* already there */ }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            onTabScreen = destination.id in tabIds
            currentDestination = destination.id
            if (onTabScreen) binding.bottomNav.menu.findItem(destination.id)?.isChecked = true
            updateBottomNav()
        }
    }

    private fun updateBottomNav() {
        // Hidden on entry screens and while the keyboard is open.
        binding.bottomNav.isVisible = onTabScreen && !keyboardOpen
        // + Add sits on every main tab except Settings.
        binding.fabAdd.isVisible = onTabScreen && !keyboardOpen && currentDestination != R.id.settingsFragment
    }

    /** Called by the + Add sheet and the Today tiles. */
    override fun openEntry(@IdRes destination: Int) {
        if (isIn(R.id.main_graph)) navController.navigate(destination)
    }
}
