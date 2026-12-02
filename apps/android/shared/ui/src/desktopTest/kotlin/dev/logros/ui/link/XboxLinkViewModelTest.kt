package dev.logros.ui.link

import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep
import dev.logros.ui.testing.FakeAccountService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class XboxLinkViewModelTest {
    @Test
    fun startDelegatesShowCodeAndErrorWithoutCallingOnLinked() = runTest {
        val showCode = XboxLinkStep.ShowCode(
            userCode = "ABCD1234",
            uri = "https://www.microsoft.com/link",
            prefilledUri = "https://www.microsoft.com/link?otc=ABCD1234",
        )
        val service = FakeAccountService(onStartXboxLink = { showCode })
        var linked = 0
        val vm = XboxLinkViewModel(service) { linked++ }

        assertEquals(showCode, vm.start())
        val error = XboxLinkStep.Error(NETWORK_ERROR_MESSAGE)
        service.onStartXboxLink = { error }
        assertEquals(error, vm.start())

        assertEquals(2, service.xboxStartCalls)
        assertEquals(0, linked)
    }

    @Test
    fun finishDelegatesAndCallsOnLinkedOnlyOnOk() = runTest {
        val service = FakeAccountService(onFinishXboxLink = { LinkResult.Ok })
        var linked = 0
        val vm = XboxLinkViewModel(service) { linked++ }

        assertEquals(LinkResult.Ok, vm.finish())
        assertEquals(1, service.xboxFinishCalls)
        assertEquals(1, linked)

        val error = LinkResult.Error("El código caducó. Inténtalo de nuevo.")
        service.onFinishXboxLink = { error }
        assertEquals(error, vm.finish())
        assertEquals(2, service.xboxFinishCalls)
        assertEquals(1, linked)
    }

    @Test
    fun cancellationPropagatesInStartAndFinish() = runTest {
        val startEntered = CompletableDeferred<Unit>()
        val finishEntered = CompletableDeferred<Unit>()
        val service = FakeAccountService(
            onStartXboxLink = {
                startEntered.complete(Unit)
                awaitCancellation()
            },
            onFinishXboxLink = {
                finishEntered.complete(Unit)
                awaitCancellation()
            },
        )
        var linked = 0
        val vm = XboxLinkViewModel(service) { linked++ }

        val startJob = launch(start = CoroutineStart.UNDISPATCHED) { vm.start() }
        startEntered.await()
        runCurrent()
        assertTrue(startJob.isActive)
        startJob.cancel()
        startJob.join()
        assertTrue(startJob.isCancelled)

        val finishJob = launch(start = CoroutineStart.UNDISPATCHED) { vm.finish() }
        finishEntered.await()
        runCurrent()
        assertTrue(finishJob.isActive)
        finishJob.cancel()
        finishJob.join()
        assertTrue(finishJob.isCancelled)

        assertEquals(0, linked)
    }
}
