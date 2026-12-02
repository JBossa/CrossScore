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
class PsnLinkViewModelTest {
    @Test
    fun linkWithNpssoDelegatesAndCallsOnLinkedOnlyOnOk() = runTest {
        val service = FakeAccountService()
        var linked = 0
        val vm = PsnLinkViewModel(service) { linked++ }

        service.onLinkPsnWithNpsso = { LinkResult.Ok }
        assertEquals(LinkResult.Ok, vm.linkWithNpsso("{\"npsso\":\"MI-NPSSO\"}"))
        assertEquals(listOf("{\"npsso\":\"MI-NPSSO\"}"), service.psnNpssoCalls)
        assertEquals(1, linked)

        val error = LinkResult.Error("El código NPSSO no es válido")
        service.onLinkPsnWithNpsso = { error }
        assertEquals(error, vm.linkWithNpsso("MALO"))
        assertEquals(listOf("{\"npsso\":\"MI-NPSSO\"}", "MALO"), service.psnNpssoCalls)
        assertEquals(1, linked)
    }

    @Test
    fun linkWithCodeDelegatesAndCallsOnLinkedOnlyOnOk() = runTest {
        val service = FakeAccountService()
        var linked = 0
        val vm = PsnLinkViewModel(service) { linked++ }

        service.onLinkPsnWithCode = { LinkResult.Ok }
        assertEquals(LinkResult.Ok, vm.linkWithCode("CODE-WEB"))
        assertEquals(listOf("CODE-WEB"), service.psnCodeCalls)
        assertEquals(1, linked)

        val error = LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
        service.onLinkPsnWithCode = { error }
        assertEquals(error, vm.linkWithCode("BAD-CODE"))
        assertEquals(listOf("CODE-WEB", "BAD-CODE"), service.psnCodeCalls)
        assertEquals(1, linked)
    }

    @Test
    fun cancellationPropagatesForNpssoAndCode() = runTest {
        val npssoEntered = CompletableDeferred<Unit>()
        val codeEntered = CompletableDeferred<Unit>()
        val service = FakeAccountService(
            onLinkPsnWithNpsso = {
                npssoEntered.complete(Unit)
                awaitCancellation()
            },
            onLinkPsnWithCode = {
                codeEntered.complete(Unit)
                awaitCancellation()
            },
        )
        var linked = 0
        val vm = PsnLinkViewModel(service) { linked++ }

        val jobNpsso = launch(start = CoroutineStart.UNDISPATCHED) { vm.linkWithNpsso("NPSSO") }
        npssoEntered.await()
        runCurrent()
        assertTrue(jobNpsso.isActive)
        jobNpsso.cancel()
        jobNpsso.join()
        assertTrue(jobNpsso.isCancelled)

        val jobCode = launch(start = CoroutineStart.UNDISPATCHED) { vm.linkWithCode("CODE") }
        codeEntered.await()
        runCurrent()
        assertTrue(jobCode.isActive)
        jobCode.cancel()
        jobCode.join()
        assertTrue(jobCode.isCancelled)

        assertEquals(0, linked)
    }
}
