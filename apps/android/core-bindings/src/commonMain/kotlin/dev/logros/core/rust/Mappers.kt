package dev.logros.core.rust

import dev.logros.core.art.GameArt
import dev.logros.core.connector.ConnectorError
import dev.logros.core.ffi.Account as FfiAccount
import dev.logros.core.ffi.Achievement as FfiAchievement
import dev.logros.core.ffi.AchievementGroup as FfiAchievementGroup
import dev.logros.core.ffi.AchievementKey as FfiAchievementKey
import dev.logros.core.ffi.ArtRunProgress as FfiArtRunProgress
import dev.logros.core.ffi.CategorySlice as FfiCategorySlice
import dev.logros.core.ffi.CompletionBucket as FfiCompletionBucket
import dev.logros.core.ffi.CompletionBucketSlice as FfiCompletionBucketSlice
import dev.logros.core.ffi.CompletionRecord as FfiCompletionRecord
import dev.logros.core.ffi.ConnectorFailure as FfiConnectorFailure
import dev.logros.core.ffi.CumulativePoint as FfiCumulativePoint
import dev.logros.core.ffi.CumulativeUnlockPoint as FfiCumulativeUnlockPoint
import dev.logros.core.ffi.DatabaseStats as FfiDatabaseStats
import dev.logros.core.ffi.DayPeriod as FfiDayPeriod
import dev.logros.core.ffi.DayPeriodSlice as FfiDayPeriodSlice
import dev.logros.core.ffi.HourlyActivityPoint as FfiHourlyActivityPoint
import dev.logros.core.ffi.Game as FfiGame
import dev.logros.core.ffi.GameArt as FfiGameArt
import dev.logros.core.ffi.GameDetailData as FfiGameDetailData
import dev.logros.core.ffi.GameKey as FfiGameKey
import dev.logros.core.ffi.GameListEntry as FfiGameListEntry
import dev.logros.core.ffi.GameGroupProgress as FfiGameGroupProgress
import dev.logros.core.ffi.GameMetadata as FfiGameMetadata
import dev.logros.core.ffi.GameWithProgress as FfiGameWithProgress
import dev.logros.core.ffi.LinkResult as FfiLinkResult
import dev.logros.core.ffi.MonthlyActivityPoint as FfiMonthlyActivityPoint
import dev.logros.core.ffi.Platform as FfiPlatform
import dev.logros.core.ffi.PlatformRunProgress as FfiPlatformRunProgress
import dev.logros.core.ffi.PlatformSlice as FfiPlatformSlice
import dev.logros.core.ffi.PlatformSpecificBreakdown as FfiPlatformSpecificBreakdown
import dev.logros.core.ffi.PlatformSyncResult as FfiPlatformSyncResult
import dev.logros.core.ffi.ProfileSnapshot as FfiProfileSnapshot
import dev.logros.core.ffi.Progress as FfiProgress
import dev.logros.core.ffi.PsnLevel as FfiPsnLevel
import dev.logros.core.ffi.PsnLevelMilestone as FfiPsnLevelMilestone
import dev.logros.core.ffi.PsnLevelTimeline as FfiPsnLevelTimeline
import dev.logros.core.ffi.RaAwardKind as FfiRaAwardKind
import dev.logros.core.ffi.RaGameAward as FfiRaGameAward
import dev.logros.core.ffi.GroupRaAward as FfiGroupRaAward
import dev.logros.core.ffi.Rank as FfiRank
import dev.logros.core.ffi.RankSlice as FfiRankSlice
import dev.logros.core.ffi.RareUnlockHighlight as FfiRareUnlockHighlight
import dev.logros.core.ffi.Rarity as FfiRarity
import dev.logros.core.ffi.RarityBreakdown as FfiRarityBreakdown
import dev.logros.core.ffi.RaritySlice as FfiRaritySlice
import dev.logros.core.ffi.RecentUnlock as FfiRecentUnlock
import dev.logros.core.ffi.StatGameInput as FfiStatGameInput
import dev.logros.core.ffi.StatUnlockInput as FfiStatUnlockInput
import dev.logros.core.ffi.StatsHighlights as FfiStatsHighlights
import dev.logros.core.ffi.StatsReport as FfiStatsReport
import dev.logros.core.ffi.SyncError as FfiSyncError
import dev.logros.core.ffi.SyncErrorKind as FfiSyncErrorKind
import dev.logros.core.ffi.SyncInterval as FfiSyncInterval
import dev.logros.core.ffi.SyncPhase as FfiSyncPhase
import dev.logros.core.ffi.SyncProgress as FfiSyncProgress
import dev.logros.core.ffi.SyncRunSnapshot as FfiSyncRunSnapshot
import dev.logros.core.ffi.Tier as FfiTier
import dev.logros.core.ffi.TierDraft as FfiTierDraft
import dev.logros.core.ffi.TierListGame as FfiTierListGame
import dev.logros.core.ffi.TierListImport as FfiTierListImport
import dev.logros.core.ffi.TierListSource as FfiTierListSource
import dev.logros.core.ffi.TierListSourceKind as FfiTierListSourceKind
import dev.logros.core.ffi.TierListSummary as FfiTierListSummary
import dev.logros.core.ffi.TierListView as FfiTierListView
import dev.logros.core.ffi.TimeOfDayActivity as FfiTimeOfDayActivity
import dev.logros.core.ffi.Unlock as FfiUnlock
import dev.logros.core.ffi.UnlockStatRow as FfiUnlockStatRow
import dev.logros.core.ffi.UserPreferences as FfiUserPreferences
import dev.logros.core.ffi.XboxLinkStep as FfiXboxLinkStep
import dev.logros.core.ffi.YearMonth as FfiYearMonth
import dev.logros.core.metrics.CompletionBucket
import dev.logros.core.metrics.CompletionRecord
import dev.logros.core.metrics.CumulativePoint
import dev.logros.core.metrics.CumulativeUnlockPoint
import dev.logros.core.metrics.DayPeriod
import dev.logros.core.metrics.DistributionSlice
import dev.logros.core.metrics.HourlyActivityPoint
import dev.logros.core.metrics.MonthlyActivityPoint
import dev.logros.core.metrics.PlatformSpecificBreakdown
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.PsnLevel
import dev.logros.core.metrics.PsnLevelMilestone
import dev.logros.core.metrics.PsnLevelTimeline
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.RareUnlockHighlight
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.RarityBreakdown
import dev.logros.core.metrics.StatGameInput
import dev.logros.core.metrics.StatUnlockInput
import dev.logros.core.metrics.StatsHighlights
import dev.logros.core.metrics.StatsReport
import dev.logros.core.metrics.TimeOfDayActivity
import dev.logros.core.metrics.YearMonth
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.Unlock
import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep
import dev.logros.data.repo.DatabaseStats
import dev.logros.data.repo.GameDetailData
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.GameGroupProgress
import dev.logros.core.model.GameMetadata
import dev.logros.data.repo.GameWithProgress
import dev.logros.data.repo.ProfileSnapshot
import dev.logros.data.repo.RecentUnlock
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.repo.TierDraft
import dev.logros.data.repo.TierListGame
import dev.logros.data.repo.TierListImport
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import dev.logros.data.repo.TierListSummary
import dev.logros.data.repo.TierListTier
import dev.logros.data.repo.TierListView
import dev.logros.data.repo.UnlockStatRow
import dev.logros.data.settings.SyncInterval
import dev.logros.data.settings.UserPreferences
import dev.logros.data.sync.ArtRunProgress
import dev.logros.data.sync.PlatformRunProgress
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncPhase
import dev.logros.data.sync.SyncProgress
import dev.logros.data.sync.SyncRunSnapshot
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

// ---------------------------------------------------------------------------
// Instantes (Instant <-> epoch ms)
// ---------------------------------------------------------------------------

internal fun Instant.toFfiMs(): Long = toEpochMilliseconds()

internal fun Long.toInstant(): Instant = Instant.fromEpochMilliseconds(this)

// ---------------------------------------------------------------------------
// Modelo
// ---------------------------------------------------------------------------

internal fun Platform.toFfi(): FfiPlatform = when (this) {
    Platform.PSN -> FfiPlatform.PSN
    Platform.STEAM -> FfiPlatform.STEAM
    Platform.RETROACHIEVEMENTS -> FfiPlatform.RETRO_ACHIEVEMENTS
    Platform.XBOX -> FfiPlatform.XBOX
}

internal fun FfiPlatform.toDomain(): Platform = when (this) {
    FfiPlatform.PSN -> Platform.PSN
    FfiPlatform.STEAM -> Platform.STEAM
    FfiPlatform.RETRO_ACHIEVEMENTS -> Platform.RETROACHIEVEMENTS
    FfiPlatform.XBOX -> Platform.XBOX
}

internal fun Tier.toFfi(): FfiTier = when (this) {
    Tier.PLATINUM -> FfiTier.PLATINUM
    Tier.GOLD -> FfiTier.GOLD
    Tier.SILVER -> FfiTier.SILVER
    Tier.BRONZE -> FfiTier.BRONZE
}

internal fun FfiTier.toDomain(): Tier = when (this) {
    FfiTier.PLATINUM -> Tier.PLATINUM
    FfiTier.GOLD -> Tier.GOLD
    FfiTier.SILVER -> Tier.SILVER
    FfiTier.BRONZE -> Tier.BRONZE
}

internal fun RaAwardKind.toFfi(): FfiRaAwardKind = when (this) {
    RaAwardKind.BEATEN_SOFTCORE -> FfiRaAwardKind.BEATEN_SOFTCORE
    RaAwardKind.BEATEN_HARDCORE -> FfiRaAwardKind.BEATEN_HARDCORE
    RaAwardKind.COMPLETED -> FfiRaAwardKind.COMPLETED
    RaAwardKind.MASTERED -> FfiRaAwardKind.MASTERED
}

internal fun FfiRaAwardKind.toDomain(): RaAwardKind = when (this) {
    FfiRaAwardKind.BEATEN_SOFTCORE -> RaAwardKind.BEATEN_SOFTCORE
    FfiRaAwardKind.BEATEN_HARDCORE -> RaAwardKind.BEATEN_HARDCORE
    FfiRaAwardKind.COMPLETED -> RaAwardKind.COMPLETED
    FfiRaAwardKind.MASTERED -> RaAwardKind.MASTERED
}

internal fun GameKey.toFfi(): FfiGameKey = FfiGameKey(
    platform = platform.toFfi(),
    externalId = externalId,
)

internal fun FfiGameKey.toDomain(): GameKey = GameKey(
    platform = platform.toDomain(),
    externalId = externalId,
)

internal fun AchievementKey.toFfi(): FfiAchievementKey = FfiAchievementKey(
    game = game.toFfi(),
    externalId = externalId,
)

internal fun FfiAchievementKey.toDomain(): AchievementKey = AchievementKey(
    game = game.toDomain(),
    externalId = externalId,
)

internal fun Account.toFfi(): FfiAccount = FfiAccount(
    platform = platform.toFfi(),
    externalId = externalId,
    username = username,
    avatarUrl = avatarUrl,
    nativeStats = nativeStats,
)

private const val LEGACY_PSN_AVATAR_PREFIX = "http://psn-rsc.prod.dl.playstation.net/"

internal fun FfiAccount.toDomain(): Account = Account(
    platform = platform.toDomain(),
    externalId = externalId,
    username = username,
    avatarUrl = avatarUrl?.let { url ->
        // El CDN de PlayStation también sirve estos avatares por HTTPS, incluido el de cuentas ya guardadas.
        if (platform == FfiPlatform.PSN && url.startsWith(LEGACY_PSN_AVATAR_PREFIX, ignoreCase = true)) {
            "https:${url.substringAfter(':')}"
        } else {
            url
        }
    },
    nativeStats = nativeStats,
)

internal fun Game.toFfi(): FfiGame = FfiGame(
    key = key.toFfi(),
    title = title,
    coverUrl = coverUrl,
    iconUrl = iconUrl,
    subPlatform = subPlatform,
    lastPlayedAtMs = lastPlayedAt?.toFfiMs(),
    playtimeMinutes = playtimeMinutes,
)

internal fun FfiGame.toDomain(): Game = Game(
    key = key.toDomain(),
    title = title,
    coverUrl = coverUrl,
    iconUrl = iconUrl,
    subPlatform = subPlatform,
    lastPlayedAt = lastPlayedAtMs?.toInstant(),
    playtimeMinutes = playtimeMinutes,
)

internal fun AchievementGroup.toFfi(): FfiAchievementGroup = FfiAchievementGroup(
    game = game.toFfi(),
    groupId = groupId,
    name = name,
    isBase = isBase,
)

internal fun FfiAchievementGroup.toDomain(): AchievementGroup = AchievementGroup(
    game = game.toDomain(),
    groupId = groupId,
    name = name,
    isBase = isBase,
)

internal fun Achievement.toFfi(): FfiAchievement = FfiAchievement(
    key = key.toFfi(),
    groupId = groupId,
    name = name,
    description = description,
    iconUrl = iconUrl,
    tier = tier?.toFfi(),
    points = points,
    globalRarityPercent = globalRarityPercent,
    hidden = hidden,
    displayOrder = displayOrder,
)

internal fun FfiAchievement.toDomain(): Achievement = Achievement(
    key = key.toDomain(),
    groupId = groupId,
    name = name,
    description = description,
    iconUrl = iconUrl,
    tier = tier?.toDomain(),
    points = points,
    globalRarityPercent = globalRarityPercent,
    hidden = hidden,
    displayOrder = displayOrder,
)

internal fun Unlock.toFfi(): FfiUnlock = FfiUnlock(
    achievement = achievement.toFfi(),
    unlockedAtMs = unlockedAt.toFfiMs(),
    hardcoreAtMs = hardcoreAt?.toFfiMs(),
)

internal fun FfiUnlock.toDomain(): Unlock = Unlock(
    achievement = achievement.toDomain(),
    unlockedAt = unlockedAtMs.toInstant(),
    hardcoreAt = hardcoreAtMs?.toInstant(),
)

internal fun RaGameAward.toFfi(): FfiRaGameAward = FfiRaGameAward(
    kind = kind.toFfi(),
    atMs = at.toFfiMs(),
)

internal fun FfiRaGameAward.toDomain(): RaGameAward = RaGameAward(
    kind = kind.toDomain(),
    at = atMs.toInstant(),
)

internal fun Progress.toFfi(): FfiProgress = FfiProgress(
    earned = earned,
    total = total,
)

internal fun FfiProgress.toDomain(): Progress = Progress(
    earned = earned,
    total = total,
)

internal fun GameArt.toFfi(): FfiGameArt = FfiGameArt(
    sgdbId = sgdbId,
    heroUrl = heroUrl,
    logoUrl = logoUrl,
    portraitUrl = portraitUrl,
    portraitThumbUrl = portraitThumbUrl,
)

internal fun FfiGameArt.toDomain(): GameArt = GameArt(
    sgdbId = sgdbId,
    heroUrl = heroUrl,
    logoUrl = logoUrl,
    portraitUrl = portraitUrl,
    portraitThumbUrl = portraitThumbUrl,
)

// ---------------------------------------------------------------------------
// Repositorio, ajustes y preferencias
// ---------------------------------------------------------------------------

internal fun SyncErrorKind.toFfi(): FfiSyncErrorKind = when (this) {
    SyncErrorKind.UNAUTHORIZED -> FfiSyncErrorKind.UNAUTHORIZED
    SyncErrorKind.NETWORK -> FfiSyncErrorKind.NETWORK
    SyncErrorKind.RATE_LIMITED -> FfiSyncErrorKind.RATE_LIMITED
    SyncErrorKind.UNEXPECTED -> FfiSyncErrorKind.UNEXPECTED
}

internal fun FfiSyncErrorKind.toDomain(): SyncErrorKind = when (this) {
    FfiSyncErrorKind.UNAUTHORIZED -> SyncErrorKind.UNAUTHORIZED
    FfiSyncErrorKind.NETWORK -> SyncErrorKind.NETWORK
    FfiSyncErrorKind.RATE_LIMITED -> SyncErrorKind.RATE_LIMITED
    FfiSyncErrorKind.UNEXPECTED -> SyncErrorKind.UNEXPECTED
}

internal fun SyncError.toFfi(): FfiSyncError = FfiSyncError(
    kind = kind.toFfi(),
    message = message,
    atMs = at.toFfiMs(),
)

internal fun FfiSyncError.toDomain(): SyncError = SyncError(
    kind = kind.toDomain(),
    message = message,
    at = atMs.toInstant(),
)

internal fun FfiGameWithProgress.toDomain(): GameWithProgress = GameWithProgress(
    game = game.toDomain(),
    base = base.toDomain(),
    platinumEarned = platinumEarned,
    raAward = raAward?.toDomain(),
    lastActivityAt = lastActivityAtMs?.toInstant(),
)

internal fun FfiGameListEntry.toDomain(): GameListEntry = GameListEntry(
    game = game.toDomain(),
    hasDetail = hasDetail,
    base = base.toDomain(),
    dlc = dlc.toDomain(),
    dlcGroups = dlcGroups,
    earnedByTier = earnedByTier.associate { it.tier.toDomain() to it.count },
    points = points?.toDomain(),
    platinumAt = platinumAtMs?.toInstant(),
    firstUnlockAt = firstUnlockAtMs?.toInstant(),
    lastBaseUnlockAt = lastBaseUnlockAtMs?.toInstant(),
    lastUnlockAt = lastUnlockAtMs?.toInstant(),
    raAward = raAward?.toDomain(),
    lastActivityAt = lastActivityAtMs?.toInstant(),
    rareEarned = rareEarned,
    meanRarity = meanRarity,
    subsetRaAwards = subsetRaAwards.map { it.toDomain() },
)

internal fun FfiGameDetailData.toDomain(): GameDetailData = GameDetailData(
    game = game.toDomain(),
    accountName = accountName,
    raAward = raAward?.toDomain(),
    hasDetail = hasDetail,
    groups = groups.map { it.toDomain() },
    achievements = achievements.map { it.toDomain() },
    unlocks = unlocks.associate {
        val unlock = it.toDomain()
        unlock.achievement to unlock
    },
    summary = summary?.toDomain(),
    groupAwards = groupAwards.associate { it.groupId to it.award.toDomain() },
)

internal fun FfiGameGroupProgress.toDomain() =
    GameGroupProgress(groupId, name, isBase, progress.toDomain(), raAward?.toDomain())

internal fun Map<String, RaGameAward>.toFfiGroupAwards(): List<FfiGroupRaAward> =
    entries.sortedBy { it.key }.map { (groupId, award) -> FfiGroupRaAward(groupId, award.toFfi()) }

internal fun FfiGameMetadata.toDomain() = GameMetadata(
    igdbId, summary, releaseDate, developers, publishers, genres, screenshots, coverUrl, heroUrl,
)

internal fun GameMetadata.toFfi() = FfiGameMetadata(
    igdbId, summary, releaseDate, developers, publishers, genres, screenshots, coverUrl, heroUrl,
)

internal fun FfiRecentUnlock.toDomain(): RecentUnlock = RecentUnlock(
    game = game.toDomain(),
    gameTitle = gameTitle,
    name = name,
    iconUrl = iconUrl,
    tier = tier?.toDomain(),
    points = points,
    at = atMs.toInstant(),
    key = key.toDomain(),
)

internal fun FfiDatabaseStats.toDomain(): DatabaseStats = DatabaseStats(
    accounts = accounts,
    gamesTotal = gamesTotal,
    gamesWithDetail = gamesWithDetail,
    gamesWithArt = gamesWithArt,
    achievementsTotal = achievementsTotal,
    unlocksTotal = unlocksTotal,
    unlocksUndated = unlocksUndated,
)

internal fun FfiUnlockStatRow.toDomain(): UnlockStatRow = UnlockStatRow(
    key = key.toDomain(),
    gameTitle = gameTitle,
    achievementName = achievementName,
    tier = tier?.toDomain(),
    points = points,
    globalRarityPercent = globalRarityPercent,
    unlockedAt = unlockedAtMs.toInstant(),
    hardcoreAt = hardcoreAtMs?.toInstant(),
    iconUrl = iconUrl,
)

internal fun ProfileSnapshot.toFfi(): FfiProfileSnapshot = FfiProfileSnapshot(
    platform = platform.toFfi(),
    atMs = at.toFfiMs(),
    gamesCount = gamesCount,
    completedCount = completedCount,
    unlocksCount = unlocksCount,
    meanCompletion = meanCompletion,
    nativeLevel = nativeLevel,
    nativePoints = nativePoints,
)

internal fun FfiProfileSnapshot.toDomain(): ProfileSnapshot = ProfileSnapshot(
    platform = platform.toDomain(),
    at = atMs.toInstant(),
    gamesCount = gamesCount,
    completedCount = completedCount,
    unlocksCount = unlocksCount,
    meanCompletion = meanCompletion,
    nativeLevel = nativeLevel,
    nativePoints = nativePoints,
)

internal fun SyncInterval.toFfi(): FfiSyncInterval = when (this) {
    SyncInterval.MINUTES_30 -> FfiSyncInterval.MINUTES30
    SyncInterval.HOURS_1 -> FfiSyncInterval.HOURS1
    SyncInterval.HOURS_2 -> FfiSyncInterval.HOURS2
    SyncInterval.HOURS_6 -> FfiSyncInterval.HOURS6
    SyncInterval.HOURS_12 -> FfiSyncInterval.HOURS12
    SyncInterval.MANUAL -> FfiSyncInterval.MANUAL
}

internal fun FfiSyncInterval.toDomain(): SyncInterval = when (this) {
    FfiSyncInterval.MINUTES30 -> SyncInterval.MINUTES_30
    FfiSyncInterval.HOURS1 -> SyncInterval.HOURS_1
    FfiSyncInterval.HOURS2 -> SyncInterval.HOURS_2
    FfiSyncInterval.HOURS6 -> SyncInterval.HOURS_6
    FfiSyncInterval.HOURS12 -> SyncInterval.HOURS_12
    FfiSyncInterval.MANUAL -> SyncInterval.MANUAL
}

internal fun FfiUserPreferences.toDomain(): UserPreferences = UserPreferences(
    syncInterval = syncInterval.toDomain(),
    primaryPlatform = primaryPlatform?.toDomain(),
    steamShowcaseGameIds = steamShowcaseGameIds,
)

// ---------------------------------------------------------------------------
// Sincronización y vinculación
// ---------------------------------------------------------------------------

internal fun FfiSyncPhase.toDomain(): SyncPhase = when (this) {
    FfiSyncPhase.PENDING -> SyncPhase.PENDING
    FfiSyncPhase.PROFILE -> SyncPhase.PROFILE
    FfiSyncPhase.GAMES -> SyncPhase.GAMES
    FfiSyncPhase.DETAILS -> SyncPhase.DETAILS
    FfiSyncPhase.DONE -> SyncPhase.DONE
    FfiSyncPhase.FAILED -> SyncPhase.FAILED
    FfiSyncPhase.STOPPED -> SyncPhase.STOPPED
}

internal fun FfiConnectorFailure.toDomain(): ConnectorError = when (this) {
    is FfiConnectorFailure.Unauthorized -> ConnectorError.Unauthorized(message)
    is FfiConnectorFailure.RateLimited -> ConnectorError.RateLimited(
        retryAfterSeconds?.coerceAtMost(Long.MAX_VALUE.toULong())?.toLong(),
    )
    FfiConnectorFailure.Network -> ConnectorError.Network()
    FfiConnectorFailure.Unexpected -> ConnectorError.Unexpected("Error inesperado")
}

internal fun FfiSyncProgress.toDomain(): SyncProgress = SyncProgress(
    platform = platform?.toDomain(),
    done = done,
    total = total,
)

internal fun FfiPlatformRunProgress.toDomain(): PlatformRunProgress = PlatformRunProgress(
    platform = platform.toDomain(),
    phase = phase.toDomain(),
    done = done,
    total = total,
    gamesUpdated = gamesUpdated,
    skipped = skipped,
    error = error?.toDomain(),
)

internal fun FfiArtRunProgress.toDomain(): ArtRunProgress = ArtRunProgress(
    active = active,
    done = done,
    total = total,
)

internal fun FfiSyncRunSnapshot.toDomain(): SyncRunSnapshot = SyncRunSnapshot(
    running = running,
    activePlatform = activePlatform?.toDomain(),
    platforms = platforms.associate { it.platform.toDomain() to it.toDomain() },
    art = art.toDomain(),
)

internal fun FfiPlatformSyncResult.toDomain(): PlatformSyncResult = when (this) {
    is FfiPlatformSyncResult.Ok -> PlatformSyncResult.Ok(gamesUpdated = gamesUpdated, skipped = skipped)
    is FfiPlatformSyncResult.Failed -> PlatformSyncResult.Failed(error.toDomain())
    FfiPlatformSyncResult.Stopped -> PlatformSyncResult.Stopped
}

internal fun FfiLinkResult.toDomain(): LinkResult = when (this) {
    FfiLinkResult.Ok -> LinkResult.Ok
    is FfiLinkResult.Error -> LinkResult.Error(message)
}

internal fun FfiXboxLinkStep.toDomain(): XboxLinkStep = when (this) {
    is FfiXboxLinkStep.ShowCode -> XboxLinkStep.ShowCode(
        userCode = userCode,
        uri = uri,
        prefilledUri = prefilledUri,
    )
    is FfiXboxLinkStep.Error -> XboxLinkStep.Error(message)
}

// ---------------------------------------------------------------------------
// Métricas y estadísticas
// ---------------------------------------------------------------------------

internal fun FfiRank.toDomain(): Rank = when (this) {
    FfiRank.S -> Rank.S
    FfiRank.A -> Rank.A
    FfiRank.B -> Rank.B
    FfiRank.C -> Rank.C
    FfiRank.D -> Rank.D
    FfiRank.E -> Rank.E
    FfiRank.F -> Rank.F
}

internal fun FfiRarity.toDomain(): Rarity = when (this) {
    FfiRarity.ULTRA_RARE -> Rarity.ULTRA_RARE
    FfiRarity.VERY_RARE -> Rarity.VERY_RARE
    FfiRarity.RARE -> Rarity.RARE
    FfiRarity.UNCOMMON -> Rarity.UNCOMMON
    FfiRarity.COMMON -> Rarity.COMMON
}

internal fun FfiCompletionBucket.toDomain(): CompletionBucket = when (this) {
    FfiCompletionBucket.ZERO -> CompletionBucket.ZERO
    FfiCompletionBucket.LOW -> CompletionBucket.LOW
    FfiCompletionBucket.MID_LOW -> CompletionBucket.MID_LOW
    FfiCompletionBucket.MID_HIGH -> CompletionBucket.MID_HIGH
    FfiCompletionBucket.NEAR_FULL -> CompletionBucket.NEAR_FULL
    FfiCompletionBucket.COMPLETE -> CompletionBucket.COMPLETE
}

internal fun StatGameInput.toFfi(): FfiStatGameInput = FfiStatGameInput(
    key = key.toFfi(),
    title = title,
    subPlatform = subPlatform,
    base = base.toFfi(),
    dlc = dlc.toFfi(),
    platinumAtMs = platinumAt?.toFfiMs(),
    firstUnlockAtMs = firstUnlockAt?.toFfiMs(),
    lastBaseUnlockAtMs = lastBaseUnlockAt?.toFfiMs(),
    raAward = raAward?.toFfi(),
    subsetRaAwards = subsetRaAwards.map { it.toFfi() },
    coverUrl = coverUrl,
)

internal fun StatUnlockInput.toFfi(): FfiStatUnlockInput = FfiStatUnlockInput(
    key = key.toFfi(),
    gameTitle = gameTitle,
    achievementName = achievementName,
    tier = tier?.toFfi(),
    points = points,
    globalRarityPercent = globalRarityPercent,
    unlockedAtMs = unlockedAt.toFfiMs(),
    hardcoreAtMs = hardcoreAt?.toFfiMs(),
    iconUrl = iconUrl,
)

internal fun FfiYearMonth.toDomain(): YearMonth = YearMonth(
    year = year,
    month = month.toInt(),
)

internal fun FfiCategorySlice.toDomain(): DistributionSlice<String> =
    DistributionSlice(key = key, count = count, fraction = fraction)

internal fun FfiPlatformSlice.toDomain(): DistributionSlice<Platform> =
    DistributionSlice(key = key.toDomain(), count = count, fraction = fraction)

internal fun FfiRaritySlice.toDomain(): DistributionSlice<Rarity> =
    DistributionSlice(key = key.toDomain(), count = count, fraction = fraction)

internal fun FfiCompletionBucketSlice.toDomain(): DistributionSlice<CompletionBucket> =
    DistributionSlice(key = key.toDomain(), count = count, fraction = fraction)

internal fun FfiRankSlice.toDomain(): DistributionSlice<Rank> =
    DistributionSlice(key = key.toDomain(), count = count, fraction = fraction)

internal fun FfiRarityBreakdown.toDomain(): RarityBreakdown = RarityBreakdown(
    slices = slices.map { it.toDomain() },
    unknownCount = unknownCount,
)

internal fun FfiMonthlyActivityPoint.toDomain(): MonthlyActivityPoint = MonthlyActivityPoint(
    month = month.toDomain(),
    unlocks = unlocks,
    completions = completions,
)

internal fun FfiCumulativePoint.toDomain(): CumulativePoint = CumulativePoint(
    month = month.toDomain(),
    totalUnlocks = totalUnlocks,
)

internal fun FfiCumulativeUnlockPoint.toDomain(): CumulativeUnlockPoint = CumulativeUnlockPoint(
    at = atMs.toInstant(),
    totalUnlocks = totalUnlocks,
)

internal fun FfiDayPeriod.toDomain(): DayPeriod = when (this) {
    FfiDayPeriod.EARLY_MORNING -> DayPeriod.EARLY_MORNING
    FfiDayPeriod.MORNING -> DayPeriod.MORNING
    FfiDayPeriod.AFTERNOON -> DayPeriod.AFTERNOON
    FfiDayPeriod.NIGHT -> DayPeriod.NIGHT
}

internal fun FfiDayPeriodSlice.toDomain(): DistributionSlice<DayPeriod> =
    DistributionSlice(key = key.toDomain(), count = count, fraction = fraction)

internal fun FfiHourlyActivityPoint.toDomain(): HourlyActivityPoint = HourlyActivityPoint(
    hour = hour.toInt(),
    unlocks = unlocks,
)

internal fun FfiTimeOfDayActivity.toDomain(): TimeOfDayActivity = TimeOfDayActivity(
    hours = hours.map { it.toDomain() },
    periods = periods.map { it.toDomain() },
    peakHour = peakHour?.toDomain(),
    peakPeriod = peakPeriod?.toDomain(),
)

internal fun FfiPsnLevel.toDomain(): PsnLevel = PsnLevel(
    level = level,
    progressPercent = progressPercent,
)

internal fun FfiPsnLevelMilestone.toDomain(): PsnLevelMilestone = PsnLevelMilestone(
    level = level,
    at = atMs.toInstant(),
    trophyKey = trophyKey.toDomain(),
    trophyName = trophyName,
    gameTitle = gameTitle,
)

internal fun FfiPsnLevelTimeline.toDomain(): PsnLevelTimeline = PsnLevelTimeline(
    milestones = milestones.map { it.toDomain() },
    currentFromDated = currentFromDated.toDomain(),
    currentFromAll = currentFromAll.toDomain(),
    undatedTrophies = undatedTrophies,
)

internal fun FfiCompletionRecord.toDomain(): CompletionRecord = CompletionRecord(
    game = game.toDomain(),
    title = title,
    duration = durationMs.milliseconds,
    coverUrl = coverUrl,
)

internal fun FfiRareUnlockHighlight.toDomain(): RareUnlockHighlight = RareUnlockHighlight(
    key = key.toDomain(),
    achievementName = achievementName,
    gameTitle = gameTitle,
    rarityPercent = rarityPercent,
    unlockedAt = unlockedAtMs.toInstant(),
    iconUrl = iconUrl,
)

internal fun FfiStatsHighlights.toDomain(): StatsHighlights = StatsHighlights(
    totalGames = totalGames,
    startedGames = startedGames,
    completedGames = completedGames,
    platinumOrFullGames = platinumOrFullGames,
    raBeatenGames = raBeatenGames,
    totalUnlocks = totalUnlocks,
    datedUnlocks = datedUnlocks,
    undatedUnlocks = undatedUnlocks,
    meanCompletion = meanCompletion,
    bestMonth = bestMonth?.toDomain(),
    longestStreakDays = longestStreakDays,
    fastestCompletion = fastestCompletion?.toDomain(),
    slowestCompletion = slowestCompletion?.toDomain(),
    rarestUnlocks = rarestUnlocks.map { it.toDomain() },
)

internal fun FfiPlatformSpecificBreakdown.toDomain(): PlatformSpecificBreakdown = PlatformSpecificBreakdown(
    psnTrophies = psnTrophies.associate { it.tier.toDomain() to it.count },
    psnPoints = psnPoints,
    raHardcoreUnlocks = raHardcoreUnlocks,
    raSoftcoreOnlyUnlocks = raSoftcoreOnlyUnlocks,
    raHardcorePoints = raHardcorePoints,
    raSoftcorePoints = raSoftcorePoints,
    raAwards = raAwards.associate { it.kind.toDomain() to it.count },
    xboxGamerscoreEarned = xboxGamerscoreEarned,
)

internal fun FfiStatsReport.toDomain(): StatsReport = StatsReport(
    filter = filter?.toDomain(),
    highlights = highlights.toDomain(),
    gamesByCategory = gamesByCategory.map { it.toDomain() },
    unlocksByPlatform = unlocksByPlatform.map { it.toDomain() },
    rarity = rarity.toDomain(),
    completionBuckets = completionBuckets.map { it.toDomain() },
    ranks = ranks.map { it.toDomain() },
    monthlyActivity = monthlyActivity.map { it.toDomain() },
    cumulativeProgression = cumulativeProgression.map { it.toDomain() },
    psnLevelTimeline = psnLevelTimeline?.toDomain(),
    platformBreakdown = platformBreakdown.toDomain(),
    cumulativeTimeline = cumulativeTimeline.map { it.toDomain() },
    timeOfDay = timeOfDay.toDomain(),
)

internal fun TierListSource.toFfi() = FfiTierListSource(FfiTierListSourceKind.valueOf(kind.name), platform?.toFfi())

private fun FfiTierListSource.toDomain() = TierListSource(TierListSourceKind.valueOf(kind.name), platform?.toDomain())

internal fun TierDraft.toFfi() = FfiTierDraft(id, name, color)

internal fun FfiTierListSummary.toDomain() = TierListSummary(
    id, name, source.toDomain(), ranked.toInt(), total.toInt(), preview.map { it.toDomain() },
)

private fun FfiTierListGame.toDomain() = TierListGame(game.toDomain(), completed)

internal fun FfiTierListView.toDomain() = TierListView(
    id, name, source.toDomain(),
    tiers.map { tier -> TierListTier(tier.id, tier.name, tier.color, tier.games.map { it.toDomain() }) },
    unranked.map { it.toDomain() },
)

internal fun FfiTierListImport.toDomain() = TierListImport(listId, skipped.toInt())
