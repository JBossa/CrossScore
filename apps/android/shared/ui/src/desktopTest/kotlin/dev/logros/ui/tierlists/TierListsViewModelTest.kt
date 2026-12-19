package dev.logros.ui.tierlists

import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TierListsViewModelTest {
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
            assertEquals("el nombre debe tener entre 1 y 80 caracteres", vm.state.value.message)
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
