package dev.logros.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ModelTest {

    @Test
    fun gameKeyEquality() {
        assertEquals(
            GameKey(Platform.RETROACHIEVEMENTS, "1"),
            GameKey(Platform.RETROACHIEVEMENTS, "1"),
        )
    }

    @Test
    fun achievementKeyWithDifferentGameIsNotEqual() {
        val gameA = GameKey(Platform.RETROACHIEVEMENTS, "1")
        val gameB = GameKey(Platform.RETROACHIEVEMENTS, "2")
        assertNotEquals(
            AchievementKey(gameA, "99"),
            AchievementKey(gameB, "99"),
        )
    }
}
