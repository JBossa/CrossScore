package dev.logros.bench

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.metrics.StatGameInput
import dev.logros.core.metrics.StatUnlockInput
import dev.logros.core.metrics.buildStatsReport
import dev.logros.core.model.GameKey
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.repo.UnlockStatRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.Properties
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.round
import kotlin.system.exitProcess
import kotlin.time.Instant

private const val DEFAULT_RUNS = 30
private const val DEFAULT_WARMUP = 5
private const val TOP_DETAIL_GAMES = 20
private const val RECENT_UNLOCKS_LIMIT = 50

private data class CliArgs(
    val db: File,
    val runs: Int,
    val warmup: Int,
    val out: File?,
)

private data class MetricSummary(
    val medianMs: Double,
    val p95Ms: Double,
)

@Volatile
private var blackhole: Long = 0L

fun main(args: Array<String>) {
    try {
        val parsed = parseArgs(args)
        val metrics = runBenchmarks(parsed.db, parsed.warmup, parsed.runs)
        val json = formatReportJson(metrics)
        if (parsed.out != null) {
            parsed.out.parentFile?.mkdirs()
            parsed.out.writeText("$json\n", Charsets.UTF_8)
        } else {
            println(json)
        }
        // Asegura cierre limpio de hilos de Dispatchers.Default al terminar.
        exitProcess(0)
    } catch (e: Throwable) {
        System.err.println("BenchMain: ${e.message ?: e::class.simpleName}")
        e.printStackTrace(System.err)
        exitProcess(1)
    }
}

private fun parseArgs(args: Array<String>): CliArgs {
    var dbPath: String? = null
    var runs = DEFAULT_RUNS
    var warmup = DEFAULT_WARMUP
    var outPath: String? = null

    var i = 0
    while (i < args.size) {
        when (val flag = args[i]) {
            "--db" -> {
                i += 1
                dbPath = args.getOrNull(i) ?: throw IllegalArgumentException("--db requiere una ruta")
            }
            "--runs" -> {
                i += 1
                val raw = args.getOrNull(i) ?: throw IllegalArgumentException("--runs requiere un entero")
                runs = raw.toIntOrNull()?.takeIf { it >= 1 }
                    ?: throw IllegalArgumentException("valor inválido para --runs: '$raw'")
            }
            "--warmup" -> {
                i += 1
                val raw = args.getOrNull(i) ?: throw IllegalArgumentException("--warmup requiere un entero")
                warmup = raw.toIntOrNull()?.takeIf { it >= 0 }
                    ?: throw IllegalArgumentException("valor inválido para --warmup: '$raw'")
            }
            "--out" -> {
                i += 1
                outPath = args.getOrNull(i) ?: throw IllegalArgumentException("--out requiere una ruta")
            }
            else -> throw IllegalArgumentException("argumento desconocido: '$flag'")
        }
        i += 1
    }

    val resolvedDb = dbPath?.let(::File)
        ?: throw IllegalArgumentException("Uso: BenchMain --db <ruta> [--runs 30] [--warmup 5] [--out <json>]")
    if (!resolvedDb.exists()) {
        throw IllegalArgumentException("la base de datos no existe: ${resolvedDb.absolutePath}")
    }
    return CliArgs(
        db = resolvedDb,
        runs = runs,
        warmup = warmup,
        out = outPath?.let(::File),
    )
}

private fun openVersionedDriver(file: File): SqlDriver {
    if (isLegacyUnversioned(file)) {
        listOf(file, File(file.path + "-journal"), File(file.path + "-wal"), File(file.path + "-shm"))
            .forEach { it.delete() }
    }
    return JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties(), LogrosDatabase.Schema)
}

private fun isLegacyUnversioned(file: File): Boolean {
    if (!file.exists()) return false
    val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
    try {
        val version = driver.longQuery("PRAGMA user_version")
        val tables = driver.longQuery("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'")
        return version == 0L && tables > 0L
    } finally {
        driver.close()
    }
}

private fun SqlDriver.longQuery(sql: String): Long =
    executeQuery(null, sql, { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0).value ?: 0L

private fun roundMs(ms: Double): Double = round(ms * 10_000.0) / 10_000.0

private fun summarize(samples: List<Double>): MetricSummary {
    if (samples.isEmpty()) return MetricSummary(0.0, 0.0)
    val sorted = samples.sorted()
    val n = sorted.size
    val median = if (n % 2 == 1) {
        sorted[n / 2]
    } else {
        (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
    }
    val p95Rank = min(n - 1, maxOf(0, ceil(0.95 * n).toInt() - 1))
    val p95 = sorted[p95Rank]
    return MetricSummary(roundMs(median), roundMs(p95))
}

private inline fun measure(warmup: Int, runs: Int, crossinline op: () -> Long): MetricSummary {
    repeat(warmup) {
        blackhole += op()
    }
    val samples = ArrayList<Double>(runs)
    repeat(runs) {
        val start = System.nanoTime()
        val value = op()
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
        blackhole += value
        samples.add(elapsedMs)
    }
    return summarize(samples)
}

private fun measureOpenMigrate(sourceDb: File, warmup: Int, runs: Int): MetricSummary {
    val tempDir = Files.createTempDirectory("logros-kt-open-").toFile()
    try {
        val total = warmup + runs
        val samples = ArrayList<Double>(runs)
        for (idx in 0 until total) {
            val copy = File(tempDir, "open_$idx.db")
            Files.copy(sourceDb.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)

            val start = System.nanoTime()
            val driver = openVersionedDriver(copy)
            val db = LogrosDatabase(driver)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0

            blackhole += db.hashCode().toLong()
            driver.close()
            copy.delete()

            if (idx >= warmup) {
                samples.add(elapsedMs)
            }
        }
        return summarize(samples)
    } finally {
        tempDir.deleteRecursively()
    }
}

private fun selectTopGames(entries: List<GameListEntry>, limit: Int): List<GameKey> =
    entries
        .sortedWith(
            compareByDescending<GameListEntry> { it.base.total + it.dlc.total }
                .thenBy { it.game.key.platform.name }
                .thenBy { it.game.key.externalId },
        )
        .take(limit)
        .map { it.game.key }

private fun toStatGameInput(e: GameListEntry): StatGameInput = StatGameInput(
    key = e.game.key,
    title = e.game.title,
    subPlatform = e.game.subPlatform,
    base = e.base,
    dlc = e.dlc,
    platinumAt = e.platinumAt,
    firstUnlockAt = e.firstUnlockAt,
    lastBaseUnlockAt = e.lastBaseUnlockAt,
    raAward = e.raAward,
    coverUrl = e.game.coverUrl,
)

private fun toStatUnlockInput(r: UnlockStatRow): StatUnlockInput = StatUnlockInput(
    key = r.key,
    gameTitle = r.gameTitle,
    achievementName = r.achievementName,
    tier = r.tier,
    points = r.points,
    globalRarityPercent = r.globalRarityPercent,
    unlockedAt = r.unlockedAt,
    hardcoreAt = r.hardcoreAt,
    iconUrl = r.iconUrl,
)

private fun runBenchmarks(sourceDb: File, warmup: Int, runs: Int): Map<String, MetricSummary> {
    val metrics = linkedMapOf<String, MetricSummary>()

    // 1. open_migrate: copia a carpeta temporal en cada iteración.
    metrics["open_migrate"] = measureOpenMigrate(sourceDb, warmup, runs)

    val workDir = Files.createTempDirectory("logros-kt-work-").toFile()
    val workDb = File(workDir, "work.db")
    Files.copy(sourceDb.toPath(), workDb.toPath(), StandardCopyOption.REPLACE_EXISTING)
    val driver = openVersionedDriver(workDb)
    try {
        val db = LogrosDatabase(driver)
        val repo = SqlAchievementRepository(db)

        // 2. game_list
        metrics["game_list"] = measure(warmup, runs) {
            runBlocking { repo.observeGameList().first().size.toLong() }
        }

        // Preparación determinista de los 20 juegos con más logros y entradas para stats_report.
        val allGames = runBlocking { repo.observeGameList().first() }
        val top20 = selectTopGames(allGames, TOP_DETAIL_GAMES)
        val allUnlocks = runBlocking { repo.observeUnlockStats(null).first() }
        val statGames = allGames.map(::toStatGameInput)
        val statUnlocks = allUnlocks.map(::toStatUnlockInput)
        val now = Instant.fromEpochMilliseconds(System.currentTimeMillis())

        // 3. game_detail_top20 (suma de las 20 llamadas).
        metrics["game_detail_top20"] = measure(warmup, runs) {
            runBlocking {
                var totalAchs = 0L
                for (key in top20) {
                    val detail = repo.observeGameDetail(key).first()
                    if (detail != null) {
                        totalAchs += detail.achievements.size.toLong()
                    }
                }
                totalAchs
            }
        }

        // 4. recent_unlocks_50
        metrics["recent_unlocks_50"] = measure(warmup, runs) {
            runBlocking { repo.observeRecentUnlocks(RECENT_UNLOCKS_LIMIT).first().size.toLong() }
        }

        // 5. stats_report (cálculo puro sobre los datos ya cargados).
        metrics["stats_report"] = measure(warmup, runs) {
            val report = buildStatsReport(null, statGames, statUnlocks, now, TimeZone.UTC)
            report.highlights.totalUnlocks.toLong()
        }

        // 6. unlock_stats
        metrics["unlock_stats"] = measure(warmup, runs) {
            runBlocking { repo.observeUnlockStats(null).first().size.toLong() }
        }

        // 7. database_stats
        metrics["database_stats"] = measure(warmup, runs) {
            runBlocking { repo.observeDatabaseStats().first().achievementsTotal.toLong() }
        }
    } finally {
        driver.close()
        workDir.deleteRecursively()
    }

    // Orden alfabético como BTreeMap en Rust para mantener la misma salida JSON.
    return metrics.toSortedMap()
}

private fun formatReportJson(metrics: Map<String, MetricSummary>): String {
    val entries = metrics.entries.joinToString(",\n") { (name, summary) ->
        val med = String.format(Locale.US, "%.4f", summary.medianMs)
        val p95 = String.format(Locale.US, "%.4f", summary.p95Ms)
        """    "$name": {
      "median_ms": $med,
      "p95_ms": $p95
    }"""
    }
    return """{
  "impl": "kotlin",
  "metrics": {
$entries
  }
}"""
}
