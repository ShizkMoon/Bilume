package app.bilume.feature.messages

import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessageSendAck
import app.bilume.core.model.Message
import app.bilume.core.model.MessageState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MessageRepositoryRetryTest {

    @Test
    fun `retry keeps failed message when session is already sending`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val endpoint = FakeMessageEndpoint()
        val repository = testMessageRepository(endpoint, dispatcher)
        val gate = CompletableDeferred<Unit>()
        var sendCount = 0
        var failOnce = true
        endpoint.sendHandler = { _, text ->
            sendCount++
            if (text == "失败的消息" && failOnce) {
                failOnce = false
                AppResult.Failure(testMessageEndpointError)
            } else {
                gate.await()
                AppResult.Success(MessageSendAck(msgId = "m-$sendCount", serverTimeSec = TEST_NOW_SEC))
            }
        }

        assertIs<AppResult.Failure>(repository.send("s1", "失败的消息", senderUid = 7L))
        val failed = repository.pendingMessages.value.single()
        assertEquals(MessageState.Failed, failed.state)

        var inFlightResult: AppResult<Message>? = null
        val inFlightJob = launch {
            inFlightResult = repository.send("s1", "进行中", senderUid = 7L)
        }
        runCurrent()
        assertTrue(inFlightResult == null)

        val rejected = repository.retry(failed.localId!!)
        assertIs<AppResult.Failure>(rejected)
        val retained = repository.pendingMessages.value.first { it.localId == failed.localId }
        assertEquals(MessageState.Failed, retained.state)
        assertEquals("失败的消息", retained.content)

        gate.complete(Unit)
        inFlightJob.join()

        val retried = repository.retry(failed.localId!!)
        assertIs<AppResult.Success<*>>(retried)
        assertTrue(repository.pendingMessages.value.none { it.localId == failed.localId })
    }
}
