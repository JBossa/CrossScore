package dev.logros.ui.link

import dev.logros.data.link.LinkResult
import dev.logros.ui.testing.FakeAccountService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RaLinkViewModelTest {
    @Test
    fun delegatesToAccountServiceAndCallsOnLinkedOnOk() = runTest {
        val service = FakeAccountService(onLinkRa = { _, _ -> LinkResult.Ok })
        var linked = 0
        val vm = RaLinkViewModel(service) { linked++ }

        val result = vm.link("  user ", " key\n")

        assertEquals(LinkResult.Ok, result)
        assertEquals(listOf("  user " to " key\n"), service.raCalls)
        assertEquals(1, linked)
    }

    @Test
    fun errorResultDoesNotCallOnLinked() = runTest {
        val error = LinkResult.Error("Usuario o clave de RetroAchievements inválidos")
        val service = FakeAccountService(onLinkRa = { _, _ -> error })
        var linked = 0
        val vm = RaLinkViewModel(service) { linked++ }

        val result = vm.link("user", "bad")

        assertEquals(error, result)
        assertEquals(listOf("user" to "bad"), service.raCalls)
        assertEquals(0, linked)
    }

    @Test
    fun cancellationPropagatesAndSkipsOnLinked() = runTest {
        val entered = CompletableDeferred<Unit>()
        val service = FakeAccountService(onLinkRa = { _, _ ->
            entered.complete(Unit)
            awaitCancellation()
        })
        var linked = 0
        val vm = RaLinkViewModel(service) { linked++ }

        val job = launch(start = CoroutineStart.UNDISPATCHED) { vm.link("user", "key") }
        entered.await()
        runCurrent()
        assertTrue(job.isActive)
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(0, linked)
    }

    @Test
    fun onLinkedSyncSurvivesCallerCancellation() = runTest {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gate = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        var marked = false
        val handler = onLinkedHandler(appScope, { gate.await(); done.complete(Unit) }) { marked = true }
        val callerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        callerScope.launch { handler() }.join()
        callerScope.cancel() // la pantalla de vincular sale de composición
        gate.complete(Unit)
        withTimeout(5000) { done.await() }
        assertEquals(true, marked)
        appScope.cancel()
    }
}
