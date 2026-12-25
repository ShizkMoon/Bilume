package app.bilume

import app.bilume.core.auth.AuthState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StartupAuthCoordinatorTest {
    @Test
    fun `slow remote verification does not block bootstrap ready and completes once`() = runTest {
        val navGate = CompletableDeferred<Unit>()
        val local = AuthState.LoggedIn(mid = 7L, uname = "本地用户")
        val remote = AuthState.LoggedIn(mid = 7L, uname = "远端用户")
        val published = mutableListOf<AuthState>()
        val remoteResults = mutableListOf<AuthState>()
        var verifyCalls = 0

        val startup = StartupAuthCoordinator(
            scope = this,
            loadLocal = { local },
            verifyRemote = {
                verifyCalls += 1
                navGate.await()
                remote
            },
            publish = { state -> published += state },
            onRemoteVerified = { state -> remoteResults += state },
        )
        val bootstrap = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                BootstrapStep("authRepository") {},
                BootstrapStep("authLocal", dependsOn = setOf("authRepository")) {
                    startup.restoreLocal()
                },
                BootstrapStep("authRemote", dependsOn = setOf("authLocal")) {
                    startup.startRemoteVerification()
                },
            ),
        )

        bootstrap.start()
        advanceUntilIdle()
        startup.startRemoteVerification()

        assertTrue(bootstrap.ready.value)
        assertEquals(listOf<AuthState>(local), published)
        assertTrue(remoteResults.isEmpty())
        assertEquals(1, verifyCalls)

        navGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf<AuthState>(local, remote), published)
        assertEquals(listOf<AuthState>(remote), remoteResults)
        assertEquals(1, verifyCalls)
    }

    @Test
    fun `remote verification failure keeps local state`() = runTest {
        val local = AuthState.Guest
        val published = mutableListOf<AuthState>()
        val startup = StartupAuthCoordinator(
            scope = this,
            loadLocal = { local },
            verifyRemote = { throw IllegalStateException("远端校验失败") },
            publish = { state -> published += state },
        )

        startup.restoreLocal()
        startup.startRemoteVerification()
        advanceUntilIdle()

        assertEquals(listOf<AuthState>(local), published)
    }
}
