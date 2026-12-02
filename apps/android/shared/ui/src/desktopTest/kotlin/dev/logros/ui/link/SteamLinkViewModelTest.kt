package dev.logros.ui.link

import dev.logros.data.link.LinkResult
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
class SteamLinkViewModelTest {
    @Test
    fun delegatesToAccountServiceAndCallsOnLinkedOnOk() = runTest {
        val service = FakeAccountService(onLinkSteam = { _, _ -> LinkResult.Ok })
        var linked = 0
        val vm = SteamLinkViewModel(service) { linked++ }

        val result = vm.link(" perfil ", " key\n")

        assertEquals(LinkResult.Ok, result)
        assertEquals(listOf(" perfil " to " key\n"), service.steamCalls)
        assertEquals(1, linked)
    }

    @Test
    fun errorResultDoesNotCallOnLinked() = runTest {
        val error = LinkResult.Error("Los detalles de juego de tu perfil de Steam son privados")
        val service = FakeAccountService(onLinkSteam = { _, _ -> error })
        var linked = 0
        val vm = SteamLinkViewModel(service) { linked++ }

        val result = vm.link("perfil", "key")

        assertEquals(error, result)
        assertEquals(listOf("perfil" to "key"), service.steamCalls)
        assertEquals(0, linked)
    }

    @Test
    fun cancellationPropagatesAndSkipsOnLinked() = runTest {
        val entered = CompletableDeferred<Unit>()
        val service = FakeAccountService(onLinkSteam = { _, _ ->
            entered.complete(Unit)
            awaitCancellation()
        })
        var linked = 0
        val vm = SteamLinkViewModel(service) { linked++ }

        val job = launch(start = CoroutineStart.UNDISPATCHED) { vm.link("perfil", "key") }
        entered.await()
        runCurrent()
        assertTrue(job.isActive)
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(0, linked)
    }
}
