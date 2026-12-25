package app.bilume

import app.bilume.core.auth.AuthState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AuthStateBridgeTest {
    @Test
    fun `bridge starts unknown and mirrors attached repository states`() = runTest {
        val source = MutableStateFlow<AuthState>(AuthState.Unknown)
        val scope = testBridgeScope()
        try {
            val bridge = AuthStateBridge(scope)

            assertEquals(AuthState.Unknown, bridge.authState.value)
            assertFalse(bridge.isLoggedIn.value)

            bridge.attach(source)
            assertEquals(AuthState.Unknown, bridge.authState.value)
            assertFalse(bridge.isLoggedIn.value)

            val loggedIn = AuthState.LoggedIn(mid = 7L, uname = "tester")
            source.value = loggedIn
            assertEquals(loggedIn, bridge.authState.value)
            assertTrue(bridge.isLoggedIn.value)

            source.value = AuthState.Guest
            assertEquals(AuthState.Guest, bridge.authState.value)
            assertFalse(bridge.isLoggedIn.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `attaching a populated source publishes its current state`() = runTest {
        val source = MutableStateFlow<AuthState>(AuthState.LoggedIn(mid = 1L, uname = "one"))
        val scope = testBridgeScope()
        try {
            val bridge = AuthStateBridge(scope)

            bridge.attach(source)

            assertEquals(source.value, bridge.authState.value)
            assertTrue(bridge.isLoggedIn.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `only the first attached source is mirrored`() = runTest {
        val first = MutableStateFlow<AuthState>(AuthState.Guest)
        val second = MutableStateFlow<AuthState>(AuthState.LoggedIn(mid = 2L, uname = "two"))
        val scope = testBridgeScope()
        try {
            val bridge = AuthStateBridge(scope)

            bridge.attach(first)
            bridge.attach(second)
            second.value = AuthState.Unknown

            assertEquals(AuthState.Guest, bridge.authState.value)
            assertFalse(bridge.isLoggedIn.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `refreshing counts as logged in and publish updates synchronously`() = runTest {
        val source = MutableStateFlow<AuthState>(AuthState.Guest)
        val scope = testBridgeScope()
        try {
            val bridge = AuthStateBridge(scope)
            bridge.attach(source)

            source.value = AuthState.Refreshing
            assertEquals(AuthState.Refreshing, bridge.authState.value)
            assertTrue(bridge.isLoggedIn.value)

            val local = AuthState.LoggedIn(mid = 9L, uname = "local")
            bridge.publish(local)
            assertEquals(local, bridge.authState.value)
            assertTrue(bridge.isLoggedIn.value)

            bridge.publish(AuthState.Guest)
            assertEquals(AuthState.Guest, bridge.authState.value)
            assertFalse(bridge.isLoggedIn.value)
        } finally {
            scope.cancel()
        }
    }

    private fun TestScope.testBridgeScope(): CoroutineScope =
        CoroutineScope(UnconfinedTestDispatcher(testScheduler) + SupervisorJob())
}
