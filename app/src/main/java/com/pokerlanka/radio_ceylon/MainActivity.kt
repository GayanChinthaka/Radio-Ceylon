package com.pokerlanka.radio_ceylon

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pokerlanka.radio_ceylon.data.repository.ThemeMode
import com.pokerlanka.radio_ceylon.ui.screens.AboutScreen
import com.pokerlanka.radio_ceylon.ui.screens.AlarmScreen
import com.pokerlanka.radio_ceylon.ui.screens.EditChannelsScreen
import com.pokerlanka.radio_ceylon.ui.screens.HomeScreen
import com.pokerlanka.radio_ceylon.ui.screens.RemoteControlScreen
import com.pokerlanka.radio_ceylon.ui.screens.SettingsScreen
import com.pokerlanka.radio_ceylon.ui.screens.settings.AndroidAutoScreen
import com.pokerlanka.radio_ceylon.ui.screens.settings.AppearanceScreen
import com.pokerlanka.radio_ceylon.ui.screens.settings.AudioScreen
import com.pokerlanka.radio_ceylon.ui.screens.settings.StatsScreen
import com.pokerlanka.radio_ceylon.ui.screens.settings.UpdateScreen
import com.pokerlanka.radio_ceylon.ui.theme.RadioCeylonTheme
import com.pokerlanka.radio_ceylon.ui.viewmodel.RadioViewModel

sealed class Screen {
    data object Home : Screen()
    data object EditChannels : Screen()
    data object Alarm : Screen()
    data object RemoteControl : Screen()
    data object Settings : Screen()
    data object SettingsAppearance : Screen()
    data object SettingsAudio : Screen()
    data object SettingsStats : Screen()
    data object SettingsAndroidAuto : Screen()
    data object SettingsUpdater : Screen()
    data object About : Screen()
}

class MainActivity : ComponentActivity() {

    companion object {
        const val ACTION_UPDATES = "com.pokerlanka.radio_ceylon.ACTION_UPDATES"
    }

    private val viewModel: RadioViewModel by viewModels()

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    /**
     * Bumped every time an ACTION_UPDATES intent arrives. Held as state rather than read once,
     * because the activity is singleTop — tapping the update notification while the app is
     * already open goes through onNewIntent, not onCreate.
     */
    private var openUpdatesRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        askNotificationPermission()

        if (intent?.action == ACTION_UPDATES) openUpdatesRequest++

        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            val themeAccent by viewModel.themeAccent.collectAsState()
            val dynamicAccentColor by viewModel.dynamicAccentColor.collectAsState()

            val systemInDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemInDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            // The extracted logo colour has to be clamped differently for each theme, and only
            // Compose can resolve "System" against the OS — so push the answer down.
            LaunchedEffect(darkTheme) { viewModel.onDarkThemeChanged(darkTheme) }

            RadioCeylonTheme(
                themeMode = themeMode,
                themeAccent = themeAccent,
                dynamicAccentColor = dynamicAccentColor
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RadioAppNavigation(viewModel, openUpdatesRequest)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_UPDATES) openUpdatesRequest++
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
fun RadioAppNavigation(viewModel: RadioViewModel, openUpdatesRequest: Int = 0) {
    // A real stack, so Settings → Appearance → back lands on Settings rather than Home.
    val backStack = remember { mutableStateListOf<Screen>(Screen.Home) }

    fun push(screen: Screen) = backStack.add(screen)
    fun pop() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    BackHandler(enabled = backStack.size > 1) { pop() }

    // Tapping the "update available" notification should land on the Updater, whether the app was
    // cold-started or already open.
    LaunchedEffect(openUpdatesRequest) {
        if (openUpdatesRequest > 0 && backStack.last() != Screen.SettingsUpdater) {
            backStack.clear()
            backStack.add(Screen.Home)
            backStack.add(Screen.Settings)
            backStack.add(Screen.SettingsUpdater)
        }
    }

    // A pairing can silently drop while the screen is off; re-check whenever we come back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onAppResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AnimatedContent(
        targetState = backStack.last(),
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "screen_nav"
    ) { screen ->
        when (screen) {
            is Screen.Home -> HomeScreen(
                viewModel = viewModel,
                onNavigateToAlarm = { push(Screen.Alarm) },
                onNavigateToRemoteControl = { push(Screen.RemoteControl) },
                onNavigateToSettings = { push(Screen.Settings) },
                onNavigateToAbout = { push(Screen.About) }
            )
            is Screen.EditChannels -> EditChannelsScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.Alarm -> AlarmScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.RemoteControl -> RemoteControlScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.Settings -> SettingsScreen(
                onNavigateBack = { pop() },
                onNavigateToAppearance = { push(Screen.SettingsAppearance) },
                onNavigateToAudio = { push(Screen.SettingsAudio) },
                onNavigateToEditChannels = { push(Screen.EditChannels) },
                onNavigateToStats = { push(Screen.SettingsStats) },
                onNavigateToAndroidAuto = { push(Screen.SettingsAndroidAuto) },
                onNavigateToUpdater = { push(Screen.SettingsUpdater) },
                onNavigateToAbout = { push(Screen.About) }
            )
            is Screen.SettingsAppearance -> AppearanceScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.SettingsAudio -> AudioScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.SettingsStats -> StatsScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.SettingsAndroidAuto -> AndroidAutoScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.SettingsUpdater -> UpdateScreen(
                viewModel = viewModel,
                onNavigateBack = { pop() }
            )
            is Screen.About -> AboutScreen(
                onNavigateBack = { pop() },
                onNavigateToUpdater = { push(Screen.SettingsUpdater) }
            )
        }
    }
}
