package dev.logros.ui.tierlists

import dev.logros.core.log.AppLog
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.TierListRepository
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import dev.logros.data.repo.TierListSummary
import dev.logros.data.repo.TierListView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TierListsViewModelTest {
    @Test fun logsUnexpectedCausesButNotValidationOrCancellation() = openTestCore().use { core ->
        runTest {
            val repo = object : TierListRepository by core.tierLists {
                override fun observeLists() =
                    flowOf(Result.failure<List<TierListSummary>>(IllegalStateException("fallo de lectura")))
                override suspend fun export(id: Long): String = error("fallo de exportación")
                override suspend fun delete(id: Long): Unit = throw CancellationException()
            }
            val errors = mutableListOf<String>()
            val previous = AppLog.mirror
            AppLog.mirror = { level, origin, message ->
                if (origin == "tierlists" && level == "ERROR") errors += message
            }
            try {
                val vm = TierListsViewModel(repo, backgroundScope)
                val initial = vm.state.first { it.message != null }
                assertEquals("No se pudieron cargar las tier lists.", initial.message)
                assertNull(vm.export(1))
                assertEquals("No se pudo completar la operación con la tier list.", vm.state.value.message)
                assertNull(vm.import("{}"))
                assertFailsWith<CancellationException> { vm.delete(1) }
                assertEquals(2, errors.size)
                assertTrue("IllegalStateException: fallo de lectura" in errors[0])
                assertTrue("IllegalStateException: fallo de exportación" in errors[1])
            } finally {
                AppLog.mirror = previous
            }
        }
    }

    @Test fun galleryAndEditorKeepObservingAfterReadFailure() = openTestCore().use { core ->
        runTest {
            val failure = IllegalStateException("fallo de lectura")
            val lists = MutableStateFlow(Result.failure<List<TierListSummary>>(failure))
            val list = MutableStateFlow(Result.failure<TierListView?>(failure))
            val repo = object : TierListRepository by core.tierLists {
                override fun observeLists() = lists
                override fun observeList(id: Long) = list
            }
            val gallery = TierListsViewModel(repo, backgroundScope)
            val editor = TierListEditorViewModel(1L, repo, backgroundScope)
            testScheduler.runCurrent()
            assertEquals("No se pudieron cargar las tier lists.", gallery.state.value.message)
            assertEquals("No se pudo cargar la tier list.", editor.state.value.message)
            assertTrue(!editor.state.value.missing)

            val source = TierListSource(TierListSourceKind.MANUAL)
            lists.value = Result.success(listOf(TierListSummary(1L, "Lista", source, 0, 0, emptyList())))
            list.value = Result.success(TierListView(1L, "Lista", source, emptyList(), emptyList()))
            testScheduler.runCurrent()
            assertEquals("Lista", gallery.state.value.items.single().name)
            assertEquals("Lista", editor.state.value.title)
            assertNull(gallery.state.value.message)
            assertNull(editor.state.value.message)
        }
    }

    @Test fun createdListAppearsFirst() = openTestCore().use { core ->
        runTest {
            val vm = TierListsViewModel(core.tierLists, backgroundScope)
            val source = TierListSource(TierListSourceKind.PLAYED)
            vm.create("Antes", source)
            val id = vm.create("Después", source)
            val gallery = vm.state.first { it.items.size == 2 }
            assertEquals(id, gallery.items.first().id)
            assertEquals("Después", gallery.items.first().name)
        }
    }

    @Test fun validationKeepsTheListAndAllowsCorrection() = openTestCore().use { core ->
        runTest {
            val vm = TierListsViewModel(core.tierLists, backgroundScope)
            val source = TierListSource(TierListSourceKind.MANUAL)
            val id = assertNotNull(vm.create("Antes", source))
            vm.state.first { it.items.isNotEmpty() }
            assertTrue(!vm.update(id, "x".repeat(81), source))
            assertEquals("El nombre de la lista debe tener entre 1 y 80 caracteres.", vm.state.value.message)
            assertEquals("Antes", vm.state.value.items.single().name)
            assertTrue(vm.update(id, "  Ahora  ", source))
            vm.state.first { it.items.singleOrNull()?.name == "Ahora" }
            assertNull(vm.state.value.message)
            assertTrue(vm.delete(id))
            vm.state.first { it.isEmpty }
        }
    }

    @Test fun importReportsGamesMissingOnTheOtherDevice() = openTestCore().use { core ->
        runTest {
            val key = GameKey(Platform.STEAM, "620")
            core.achievements.saveGameSummary(Game(key, "Portal 2", null, null, null, null, 20), null, null)
            val vm = TierListsViewModel(core.tierLists, backgroundScope)
            val id = assertNotNull(vm.create("Lista", TierListSource(TierListSourceKind.MANUAL)))
            core.tierLists.add(id, key)
            val json = assertNotNull(vm.export(id))
            core.achievements.clearPlatform(Platform.STEAM)
            assertEquals(1, vm.import(json)?.skipped)
            assertEquals(TierListTexts.skippedMessage(1), vm.state.value.message)
            vm.state.first { it.items.size == 2 }
        }
    }

    @Test fun importInvalidFileReportsSpanishMessage() = openTestCore().use { core ->
        runTest {
            val vm = TierListsViewModel(core.tierLists, backgroundScope)
            assertNull(vm.import("{}"))
            assertEquals("El archivo no es una tier list válida.", vm.state.value.message)
            assertTrue(vm.state.value.isEmpty)
        }
    }
}
