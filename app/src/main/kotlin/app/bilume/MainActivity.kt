package app.bilume

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
import app.bilume.core.player.PlaybackNotificationPermissionPolicy
import app.bilume.core.player.media3.PlaybackNotificationPermissionRequests
import app.bilume.navigation.DeepLinkEntry
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var deepLink by mutableStateOf<DeepLinkEntry>(DeepLinkEntry.None)

    // Starts at 0 so composition applies the launch deep link only through the initial stack.
    private var deepLinkEventId by mutableLongStateOf(0L)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        deepLink = DeepLinkEntry.parse(intent?.dataString)
        val container = (application as BilumeApplication).container
        observePlaybackNotificationPermissionRequests()
        setContent {
            BilumeSkeletonPulseProvider {
                BilumeApp(
                    container = container,
                    deepLink = deepLink,
                    deepLinkEventId = deepLinkEventId,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLink = DeepLinkEntry.parse(intent.dataString)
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
        val requestedBefore = preferences.getBoolean(KEY_NOTIFICATION_REQUESTED, false)
        if (!PlaybackNotificationPermissionPolicy.shouldRequest(
                sdkInt = Build.VERSION.SDK_INT,
                hasPermission = granted,
                hasRequestedBefore = requestedBefore,
            )
        ) {
            return
        }
        preferences.edit()
            .putBoolean(KEY_NOTIFICATION_REQUESTED, true)
            .apply()
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private companion object {
        const val NOTIFICATION_PREFERENCES: String = "bilume_playback_permissions"
        const val KEY_NOTIFICATION_REQUESTED: String = "post_notifications_requested"
    }
}
