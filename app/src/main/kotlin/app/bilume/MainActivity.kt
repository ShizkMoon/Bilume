package app.bilume

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bilume.core.designsystem.BilumeSkeletonPulseProvider
import app.bilume.navigation.DeepLinkEntry

class MainActivity : ComponentActivity() {
    private var deepLink by mutableStateOf<DeepLinkEntry>(DeepLinkEntry.None)

    // Starts at 0 so composition applies the launch deep link only through the initial stack.
    private var deepLinkEventId by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        deepLink = DeepLinkEntry.parse(intent?.dataString)
        val container = (application as BilumeApplication).container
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
}
