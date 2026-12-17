package dev.logros.ui.stats

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.CumulativePoint
import dev.logros.core.metrics.DayPeriod
import dev.logros.core.metrics.DistributionSlice
import dev.logros.core.metrics.HourlyActivityPoint
import dev.logros.core.metrics.MonthlyActivityPoint
import dev.logros.core.metrics.PsnLevel
import dev.logros.core.metrics.PsnLevelMilestone
import dev.logros.core.metrics.PsnLevelTimeline
import dev.logros.core.metrics.TimeOfDayActivity
import dev.logros.core.metrics.YearMonth
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.stats.parts.ActivityRange
import dev.logros.ui.stats.parts.CUMULATIVE_CHART_TAG
import dev.logros.ui.stats.parts.CumulativeLineChartCard
import dev.logros.ui.stats.parts.PsnTimelineCard
import dev.logros.ui.stats.parts.ScreenTimeActivityCard
import dev.logros.ui.stats.parts.TimeOfDayActivityCard
import dev.logros.ui.stats.parts.statsHourBarTag
import dev.logros.ui.stats.parts.statsRangeTag
import dev.logros.ui.theme.LogrosTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class StatsChartsTest {
    @Test
    fun cumulativeChartSupportsTouchKeysAndAccessibilityActions() = runComposeUiTest {
        setContent {
            LogrosTheme {
                CumulativeLineChartCard(
                    listOf(CumulativePoint(YearMonth(2026, 1), 4), CumulativePoint(YearMonth(2026, 3), 12)),
                    undatedUnlocks = 2,
                    modifier = Modifier.width(300.dp),
                )
            }
        }
        val chart = onNodeWithTag(CUMULATIVE_CHART_TAG)
        val first = "Enero 2026 · 4 acumulados · 4,0 logros/mes"
        val last = "Marzo 2026 · 12 acumulados · 4,0 logros/mes"
        chart.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, last))
        chart.performTouchInput { click(Offset(width * 0.25f, height * 0.5f)) }
        chart.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, first))
        val next = chart.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        runOnIdle { next.action() }
        chart.requestFocus().performKeyInput { pressKey(Key.DirectionLeft) }
        chart.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, first))
        onNodeWithText("2 logros sin fecha quedan fuera de la gráfica.").assertIsDisplayed()
    }

    @Test
    fun allMonthsStayReachableOnACompactScreen() = runComposeUiTest {
        val months = List(18) {
            MonthlyActivityPoint(YearMonth(2025 + it / 12, it % 12 + 1), it + 1, 0)
        }
        setContent {
            LogrosTheme { ScreenTimeActivityCard(months, Modifier.width(300.dp)) }
        }
        onNodeWithTag(statsRangeTag(ActivityRange.ALL)).performClick().assertIsSelected()
        onNodeWithContentDescription("Enero 2025: 1 logro").performScrollTo().performClick().assertIsSelected()
        onNodeWithText("Enero 2025: 1 logro").assertIsDisplayed()
    }

    @Test
    fun psnMaximumLevelAndMilestoneGameLink() = runComposeUiTest {
        val game = GameKey(Platform.PSN, "astro")
        val level = PsnLevel(999, 0.0)
        val milestone = PsnLevelMilestone(
            999, Instant.parse("2026-12-07T15:00:00Z"), AchievementKey(game, "last"), "Último trofeo", "Astro Bot",
        )
        val timeline = PsnLevelTimeline(listOf(milestone), level, level, 0)
        var opened: GameKey? = null
        setContent {
            LogrosTheme {
                PsnTimelineCard(timeline, TimeZone.UTC, Modifier.width(300.dp), onOpenGame = { opened = it })
            }
        }
        onNodeWithText("Nivel máximo").assertIsDisplayed()
        onNodeWithText("100%").assertIsDisplayed()
        onNodeWithText("Astro Bot · 7/12/2026 · 3:00 p. m.").assertIsDisplayed()
        onNodeWithText("Último trofeo").performClick()
        assertEquals(game, opened)
    }

    @Test
    fun timeOfDayCardShowsPeakMetricsAndSelectsHourBar() = runComposeUiTest {
        val hours = List(24) { h ->
            HourlyActivityPoint(
                hour = h,
                unlocks = when (h) {
                    10 -> 1
                    22 -> 3
                    else -> 0
                },
            )
        }
        val periods = listOf(
            DistributionSlice(DayPeriod.EARLY_MORNING, 0, 0.0),
            DistributionSlice(DayPeriod.MORNING, 1, 0.25),
            DistributionSlice(DayPeriod.AFTERNOON, 0, 0.0),
            DistributionSlice(DayPeriod.NIGHT, 3, 0.75),
        )
        val activity = TimeOfDayActivity(
            hours = hours,
            periods = periods,
            peakHour = HourlyActivityPoint(22, 3),
            peakPeriod = DistributionSlice(DayPeriod.NIGHT, 3, 0.75),
        )
        setContent {
            LogrosTheme {
                TimeOfDayActivityCard(
                    timeOfDay = activity,
                    undatedUnlocks = 2,
                    wide = true,
                    modifier = Modifier.width(860.dp),
                )
            }
        }
        onNodeWithText("Actividad por hora del día").assertIsDisplayed()
        onNodeWithText("2 logros sin fecha quedan fuera del cálculo por hora.").assertIsDisplayed()
        onNodeWithText("10:00 p. m. – 11:00 p. m. (3 · 75%)").assertIsDisplayed()
        onNodeWithText("Noche · 6:00 p. m. – 12:00 a. m. (75%)").assertIsDisplayed()
        onNodeWithTag(statsHourBarTag(10)).performClick().assertIsSelected()
        onNodeWithText("10:00 a. m. – 11:00 a. m.: 1 logro (25,0%)").assertIsDisplayed()
    }
}
