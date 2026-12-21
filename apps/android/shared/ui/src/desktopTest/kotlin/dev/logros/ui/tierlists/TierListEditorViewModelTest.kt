package dev.logros.ui.tierlists

import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.TierDraft
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TierListEditorViewModelTest {
    private val key = GameKey(Platform.STEAM, "1")

    private fun withEditor(block: suspend (TierListEditorViewModel) -> Unit) = openTestCore().use { core ->
        runTest {
            core.achievements.saveGameSummary(Game(key, "Ánima", null, null, null, null, null), null, null)
            val id = core.tierLists.create("Mis juegos", TierListSource(TierListSourceKind.MANUAL))
            val vm = TierListEditorViewModel(id, core.tierLists, backgroundScope)
            assertTrue(vm.add(key))
            vm.state.first { it.unranked.isNotEmpty() }
            block(vm)
        }
    }

    @Test fun moveBetweenTiers() = withEditor { vm ->
        val tiers = vm.state.value.tiers
        assertTrue(vm.move(key, tiers[0].id, 0))
        vm.state.first { it.tiers[0].games.isNotEmpty() }
        assertTrue(vm.move(key, tiers[1].id, 0))
        val result = vm.state.first { it.tiers[1].games.isNotEmpty() }
        assertTrue(result.tiers[0].games.isEmpty())
        assertEquals(key, result.tiers[1].games.single().game.key)
        assertEquals("Mis juegos", result.title)
        assertTrue(result.tiers[1].usesDarkText)
    }

    @Test fun moveToUnranked() = withEditor { vm ->
        assertTrue(vm.move(key, vm.state.value.tiers.first().id, 0))
        vm.state.first { it.unranked.isEmpty() }
        assertTrue(vm.move(key, null, 0))
        assertEquals(key, vm.state.first { it.unranked.isNotEmpty() }.unranked.single().game.key)
        assertTrue(vm.remove(key))
        vm.state.first { it.unranked.isEmpty() }
    }

    @Test fun unrankedFilterIgnoresCaseAndAccents() = withEditor { vm ->
        vm.setUnrankedFilter("otro")
        assertTrue(vm.state.value.unranked.isEmpty())
        assertEquals(1, assertNotNull(vm.state.value.view).unranked.size)
        vm.setUnrankedFilter(" aNIMa ")
        assertEquals(key, vm.state.value.unranked.single().game.key)
    }

    @Test fun saveTiersDeletingTierSendsGamesToUnranked() = withEditor { vm ->
        val tiers = vm.state.value.tiers
        assertTrue(vm.move(key, tiers.first().id, 0))
        vm.state.first { it.unranked.isEmpty() }
        assertTrue(vm.saveTiers(tiers.drop(1).map { TierDraft(it.id, it.name, it.color) }))
        val after = vm.state.first { it.tiers.size == tiers.size - 1 }
        assertEquals(key, after.unranked.single().game.key)
    }

    @Test fun deletedListIsDistinctFromLoading() = withEditor { vm ->
        assertTrue(vm.delete(vm.id))
        assertNull(vm.state.first { it.missing }.view)
    }
}
