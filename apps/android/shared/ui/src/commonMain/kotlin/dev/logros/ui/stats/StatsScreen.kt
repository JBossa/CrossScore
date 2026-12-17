package dev.logros.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.PsnLevelMilestone
import dev.logros.core.metrics.RareUnlockHighlight
import dev.logros.core.metrics.StatsReport
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.AchievementDetailSource
import dev.logros.ui.games.parts.AchievementDetailHost
import dev.logros.ui.games.parts.AchievementDetailSelection
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.stats.parts.CategoryDistributionCard
import dev.logros.ui.stats.parts.CompletionBucketsCard
import dev.logros.ui.stats.parts.CumulativeLineChartCard
import dev.logros.ui.stats.parts.PlatformBreakdownCard
import dev.logros.ui.stats.parts.PlatformUnlocksCard
import dev.logros.ui.stats.parts.PsnTimelineCard
import dev.logros.ui.stats.parts.RanksDistributionCard
import dev.logros.ui.stats.parts.RarityDistributionCard
import dev.logros.ui.stats.parts.RecordsCard
import dev.logros.ui.stats.parts.ScreenTimeActivityCard
import dev.logros.ui.stats.parts.StatsHighlightsCard
import dev.logros.ui.stats.parts.TimeOfDayActivityCard
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.datetime.TimeZone

const val STATS_ROOT_TAG = "stats-root"
const val STATS_EMPTY_TEXT = "Aún no hay estadísticas registradas. Vincula una cuenta y sincroniza para ver tus analíticas."

fun statsFilterTag(platform: Platform?): String = "stats-filter-${platform?.name ?: "ALL"}"

val STATS_HINTS: List<Hint> = listOf(
    Hint(HintAction.SYNC, "Sincronizar"),
)

private val EdgeRoom = 14.dp
private val SectionGap = 16.dp
private val TwoColumnsMinWidth = 860.dp

/** Pantalla dedicada de Estadísticas: filtro general o por plataforma, actividad estilo Tiempo en pantalla y analíticas completas. */
@Composable
fun StatsScreen(
    vm: StatsViewModel,
    onOpenGame: (GameKey) -> Unit,
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    // Lee las emisiones en la pantalla para que la primera carga también recomponga BoxWithConstraints.
    val current = vm.report.collectAsState().value
    val selectedPlatform = vm.selectedPlatform.collectAsState().value
    val availablePlatforms = vm.availablePlatforms.collectAsState().value
    val firstChipFocus = remember { FocusRequester() }
    var logro by remember { mutableStateOf<AchievementDetailSelection?>(null) }
    InitialFocus(firstChipFocus)

    BoxWithConstraints(Modifier.fillMaxSize().testTag(STATS_ROOT_TAG)) {
        val wide = maxWidth - EdgeRoom * 2 >= TwoColumnsMinWidth
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(EdgeRoom),
            verticalArrangement = Arrangement.spacedBy(SectionGap),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Estadísticas", style = Logros.type.display, color = Logros.palette.text)
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    label = "General",
                    platform = null,
                    isSelected = selectedPlatform == null,
                    modifier = Modifier.focusRequester(firstChipFocus),
                    onClick = { vm.setPlatform(null) },
                )
                availablePlatforms.forEach { platform ->
                    FilterChip(
                        label = platformLabel(platform),
                        platform = platform,
                        isSelected = selectedPlatform == platform,
                        onClick = { vm.setPlatform(platform) },
                    )
                }
            }

            if (current == null) {
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    Text("Cargando estadísticas…", style = Logros.type.body, color = Logros.palette.textMuted)
                }
            } else if (current.highlights.totalGames == 0 && current.highlights.totalUnlocks == 0) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(STATS_EMPTY_TEXT, style = Logros.type.body, color = Logros.palette.textMuted)
                }
            } else {
                StatsReportBody(
                    report = current,
                    onOpenGame = onOpenGame,
                    onOpenAchievement = { raro, foco ->
                        if (logro == null) {
                            val origen = AchievementDetailSource(
                                raro.key, raro.achievementName, raro.gameTitle, raro.iconUrl,
                                fecha = raro.unlockedAt, rareza = raro.rarityPercent,
                            )
                            logro = AchievementDetailSelection(origen, foco)
                        }
                    },
                    zone = zone,
                    wide = wide,
                )
            }
        }
    }
    AchievementDetailHost(logro, vm.leerDetalle, { logro = null }, onOpenGame, zone)
}

/** Cuerpo de gráficas y analíticas de [StatsScreen]. */
@Composable
fun StatsReportBody(
    report: StatsReport,
    onOpenGame: (GameKey) -> Unit,
    onOpenAchievement: (RareUnlockHighlight, FocusRequester) -> Unit,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    wide: Boolean = true,
    milestoneModifier: (PsnLevelMilestone) -> Modifier = { Modifier },
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
        StatsHighlightsCard(report.highlights, global = report.filter == null)

        if (wide) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SectionGap)) {
                ScreenTimeActivityCard(report.monthlyActivity, Modifier.weight(1.15f), report.filter)
                CumulativeLineChartCard(
                    points = report.cumulativeProgression,
                    undatedUnlocks = report.highlights.undatedUnlocks,
                    modifier = Modifier.weight(1f),
                    timeline = report.cumulativeTimeline,
                    zone = zone,
                )
            }
            TimeOfDayActivityCard(
                timeOfDay = report.timeOfDay,
                undatedUnlocks = report.highlights.undatedUnlocks,
                platform = report.filter,
                wide = true,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SectionGap)) {
                RarityDistributionCard(report.rarity, Modifier.weight(1f))
                CompletionBucketsCard(report.completionBuckets, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SectionGap)) {
                RanksDistributionCard(report.ranks, Modifier.weight(1f))
                val catTitle = if (report.filter == null) "Juegos por plataforma" else "Juegos por consola / subplataforma"
                CategoryDistributionCard(catTitle, report.gamesByCategory, isPlatformKeys = report.filter == null, Modifier.weight(1f))
            }
        } else {
            ScreenTimeActivityCard(report.monthlyActivity, platform = report.filter)
            CumulativeLineChartCard(
                points = report.cumulativeProgression,
                undatedUnlocks = report.highlights.undatedUnlocks,
                timeline = report.cumulativeTimeline,
                zone = zone,
            )
            TimeOfDayActivityCard(
                timeOfDay = report.timeOfDay,
                undatedUnlocks = report.highlights.undatedUnlocks,
                platform = report.filter,
                wide = false,
            )
            RarityDistributionCard(report.rarity)
            CompletionBucketsCard(report.completionBuckets)
            RanksDistributionCard(report.ranks)
            val catTitle = if (report.filter == null) "Juegos por plataforma" else "Juegos por consola / subplataforma"
            CategoryDistributionCard(catTitle, report.gamesByCategory, isPlatformKeys = report.filter == null)
        }

        if (report.filter == null && report.unlocksByPlatform.size > 1) {
            PlatformUnlocksCard(report.unlocksByPlatform)
        }

        PlatformBreakdownCard(
            filter = report.filter,
            breakdown = report.platformBreakdown,
            raBeatenGames = report.highlights.raBeatenGames,
        )

        report.psnLevelTimeline?.let { timeline ->
            PsnTimelineCard(timeline = timeline, zone = zone, onOpenGame = onOpenGame, milestoneModifier = milestoneModifier)
        }

        RecordsCard(report.highlights, onOpenGame = onOpenGame, onOpenAchievement = onOpenAchievement)
    }
}

@Composable
private fun FilterChip(
    label: String,
    platform: Platform?,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Pill(
        text = label,
        modifier = modifier
            .testTag(statsFilterTag(platform))
            .bringIntoViewWithHalo()
            .focusGlow(PillShape, grow = false)
            .clickable(interactionSource = null, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { selected = isSelected },
        emphasis = if (isSelected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
        leading = platform?.let { p -> { PlatformTag(p, size = 16.dp) } },
    )
}
