package app.bilume

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.bilume.core.designsystem.BilumeSkeletonPulseProvider
import app.bilume.core.navigation.DownloadsRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.offline.DownloadNotifications
import app.bilume.core.player.PlaybackNotificationPermissionPolicy
import app.bilume.core.player.media3.PlaybackNotificationPermissionRequests
import app.bilume.navigation.DeepLinkEntry
import app.bilume.theme.LaunchAppearance
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var deepLink by mutableStateOf<DeepLinkEntry>(DeepLinkEntry.None)

    // Starts at 0 so composition applies the launch deep link only through the initial stack.
    private var deepLinkEventId by mutableLongStateOf(0L)

    private var playbackNotificationRationale by mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        val container = (application as BilumeApplication).container
        val launchThemeState = container.initialThemeState
        val launchDark = LaunchAppearance.isDark(this, launchThemeState)
        val launchTheme = if (launchDark) R.style.Theme_Bilume_Dark else R.style.Theme_Bilume_Light
        setTheme(launchTheme)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setSplashScreenTheme(launchTheme)
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(
            ColorDrawable(LaunchAppearance.resolveBackgroundColor(this, launchThemeState)),
        )
        deepLink = parseLaunchEntry(intent)
        observePlaybackNotificationPermissionRequests()
        setContent {
            BilumeSkeletonPulseProvider {
                BilumeApp(
                    container = container,
                    deepLink = deepLink,
                    deepLinkEventId = deepLinkEventId,
                    playbackNotificationRationale = playbackNotificationRationale,
                    onConfirmPlaybackNotification = ::confirmPlaybackNotificationRationale,
                    onDismissPlaybackNotification = ::dismissPlaybackNotificationRationale,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLink = parseLaunchEntry(intent)
        deepLinkEventId += 1L
    }

    private fun observePlaybackNotificationPermissionRequests() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                PlaybackNotificationPermissionRequests.requests.collect {
                    requestPlaybackNotificationPermissionIfNeeded()
                }
            }
        }
    }

    private fun requestPlaybackNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val preferences = getSharedPreferences(NOTIFICATION_PREFERENCES, MODE_PRIVATE)
        val requestedBefore = preferences.getBoolean(KEY_NOTIFICATION_REQUESTED, false) ||
            preferences.getBoolean(KEY_NOTIFICATION_EXPLAINED, false)
        if (!PlaybackNotificationPermissionPolicy.shouldRequest(
                sdkInt = Build.VERSION.SDK_INT,
                hasPermission = granted,
                hasRequestedBefore = requestedBefore,
            )
        ) {
            return
        }
        playbackNotificationRationale = true
    }

    private fun confirmPlaybackNotificationRationale() {
        if (!playbackNotificationRationale) return
        playbackNotificationRationale = false
        val preferences = getSharedPreferences(NOTIFICATION_PREFERENCES, MODE_PRIVATE)
        preferences.edit()
            .putBoolean(KEY_NOTIFICATION_EXPLAINED, true)
            .putBoolean(KEY_NOTIFICATION_REQUESTED, true)
            .apply()
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun dismissPlaybackNotificationRationale() {
        if (!playbackNotificationRationale) return
        playbackNotificationRationale = false
        getSharedPreferences(NOTIFICATION_PREFERENCES, MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIFICATION_EXPLAINED, true)
            .apply()
    }

    private companion object {
        const val NOTIFICATION_PREFERENCES: String = "bilume_playback_permissions"
        const val KEY_NOTIFICATION_REQUESTED: String = "post_notifications_requested"
        const val KEY_NOTIFICATION_EXPLAINED: String = "post_notifications_explained"
    }
}

internal fun parseLaunchEntry(intent: Intent?): DeepLinkEntry {
    val parsed = DeepLinkEntry.parse(intent?.dataString)
    if (parsed != DeepLinkEntry.None) return parsed
    if (intent?.getBooleanExtra(DownloadNotifications.EXTRA_OPEN_DOWNLOADS, false) == true) {
        return DeepLinkEntry.Route(
            listOf(NavigationDestination.DEFAULT.route, DownloadsRoute),
        )
    }
    return DeepLinkEntry.None
}
