package dev.logros.ui.profile.parts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.glass
import dev.logros.ui.media.AnimatedBackground
import dev.logros.ui.media.LocalBackgroundVideoEnabled
import dev.logros.ui.media.VideoCache
import dev.logros.ui.profile.ProfileUi
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.frameOf
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor

const val PROFILE_HEADER_TAG = "profile-header"
const val PROFILE_HERO_VIDEO_TAG = "profile-hero-video"

private val CompactBannerWidth = 680.dp

/**
 * Cabecera panorámica del perfil: siempre en paleta oscura (como el destacado del Inicio y el detalle de juego) para
 * que el video de Steam o el avatar difuminado con tinte de plataforma mantengan contraste en modo claro y oscuro.
 */
@Composable
fun ProfileBanner(
    profile: ProfileUi,
    cache: VideoCache?,
    videoPlaying: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    val platformLine = stage.lineOf(profile.platform)
    val platformFrame = stage.frameOf(profile.platform)
    CompositionLocalProvider(LocalPalette provides stage, LocalContentColor provides stage.text) {
        BoxWithConstraints(
            modifier
                .fillMaxWidth()
                .heightIn(min = 148.dp)
                .clip(PanelShape)
                .background(stage.background)
                .border(1.dp, stage.border, PanelShape),
        ) {
            val compact = maxWidth < CompactBannerWidth
            BannerBackdrop(profile, platformFrame, platformLine, cache, videoPlaying)
            BannerScrim(stage.background)
            if (compact) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IdentityBlock(profile, platformLine, compact = true, modifier = Modifier.fillMaxWidth())
                    PrimaryMetricBlock(profile, platformLine, compact = true)
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IdentityBlock(profile, platformLine, compact = false, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(20.dp))
                    PrimaryMetricBlock(profile, platformLine, compact = false)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.BannerBackdrop(
    profile: ProfileUi,
    platformFrame: Color,
    platformLine: Color,
    cache: VideoCache?,
    videoPlaying: Boolean,
) {
    // Resplandor radial con el color de la plataforma (siempre presente como base o respaldo).
    Box(
        Modifier.matchParentSize().drawBehind {
            drawRect(
                Brush.radialGradient(
                    0f to platformFrame.copy(alpha = 0.72f),
                    0.55f to platformLine.copy(alpha = 0.24f),
                    1f to Color.Transparent,
                    center = Offset(size.width * 0.82f, size.height * 0.15f),
                    radius = size.width * 0.68f,
                ),
            )
        },
    )
    if (profile is ProfileUi.Steam && (profile.videoUrl != null || profile.imageUrl != null)) {
        CompositionLocalProvider(
            LocalBackgroundVideoEnabled provides (LocalBackgroundVideoEnabled.current && videoPlaying),
        ) {
            AnimatedBackground(
                videoUrl = profile.videoUrl,
                imageUrl = profile.imageUrl,
                cache = cache,
                modifier = Modifier.matchParentSize(),
                gradient = SolidColor(Color.Transparent),
            )
            if (profile.videoUrl != null && videoPlaying) {
                Box(Modifier.size(0.dp).testTag(PROFILE_HERO_VIDEO_TAG))
            }
        }
    } else if (profile.avatarUrl != null) {
        var failed by remember(profile.avatarUrl) { mutableStateOf(false) }
        if (!failed) {
            AsyncImage(
                model = profile.avatarUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize().blur(20.dp),
                contentScale = ContentScale.Crop,
                alpha = 0.42f,
                onError = { failed = true },
            )
            Box(Modifier.matchParentSize().background(platformFrame.copy(alpha = 0.28f)))
        }
    }
}

@Composable
private fun BoxScope.BannerScrim(bg: Color) {
    Box(
        Modifier.matchParentSize().drawBehind {
            drawRect(
                Brush.horizontalGradient(
                    0f to bg.copy(alpha = 0.92f),
                    0.45f to bg.copy(alpha = 0.74f),
                    0.85f to bg.copy(alpha = 0.48f),
                    1f to bg.copy(alpha = 0.62f),
                ),
            )
            drawRect(
                Brush.verticalGradient(
                    0f to bg.copy(alpha = 0.15f),
                    0.7f to bg.copy(alpha = 0.42f),
                    1f to bg.copy(alpha = 0.84f),
                ),
            )
        },
    )
}

@Composable
private fun IdentityBlock(
    profile: ProfileUi,
    platformLine: Color,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val t = Logros.type
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileAvatar(
            username = profile.username,
            avatarUrl = profile.avatarUrl,
            platform = profile.platform,
            ringColor = platformLine,
            size = if (compact) 68.dp else 84.dp,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(platformLine, CircleShape))
                Text(
                    platformLabel(profile.platform),
                    style = t.label,
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                profile.username,
                style = if (compact) t.title.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold) else t.display,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val pills = buildList {
                if (profile is ProfileUi.Steam && profile.badgesText != null) add(profile.badgesText)
                if (profile is ProfileUi.Ra) add(profile.beatenText)
            }
            if (pills.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pills.forEach { text -> Pill(text) }
                }
            }
        }
    }
}

@Composable
private fun ProfileAvatar(
    username: String,
    avatarUrl: String?,
    platform: Platform,
    ringColor: Color,
    size: Dp,
) {
    val p = Logros.palette
    var failed by remember(avatarUrl) { mutableStateOf(false) }
    val tagSize = if (size >= 80.dp) 26.dp else 22.dp
    Box(Modifier.size(size)) {
        val circle = Modifier
            .fillMaxSize()
            .border(2.5.dp, ringColor, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(p.surfaceRaised)
        if (avatarUrl != null && !failed) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = null,
                modifier = circle,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
            )
        } else {
            Box(circle, contentAlignment = Alignment.Center) {
                Text(
                    username.trim().take(1).uppercase().ifEmpty { "?" },
                    style = Logros.type.display.copy(fontSize = if (size >= 80.dp) 28.sp else 22.sp),
                    color = p.text,
                )
            }
        }
        PlatformTag(platform, Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 2.dp), size = tagSize)
    }
}

@Composable
private fun PrimaryMetricBlock(profile: ProfileUi, platformLine: Color, compact: Boolean) {
    val p = Logros.palette
    val t = Logros.type
    val primary = profile.primaryStat ?: return
    val align = if (compact) Alignment.Start else Alignment.End
    when (profile) {
        is ProfileUi.Steam -> {
            Row(
                Modifier.glass(PillShape).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(if (compact) 46.dp else 54.dp)
                        .background(p.surfaceRaised.copy(alpha = 0.85f), CircleShape)
                        .border(BorderStroke(3.dp, platformLine), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        primary.value,
                        style = t.number.copy(fontSize = if (compact) 20.sp else 24.sp),
                        color = p.text,
                        maxLines = 1,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(primary.label, style = t.label, color = p.textMuted, maxLines = 1)
                    profile.xpText?.let {
                        Text(it, style = t.body.copy(fontSize = 13.sp), color = p.text, maxLines = 1)
                    }
                }
            }
        }
        is ProfileUi.Psn -> {
            Column(
                Modifier
                    .widthIn(min = if (compact) 200.dp else 220.dp, max = 280.dp)
                    .glass()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(if (compact) 44.dp else 50.dp)
                            .background(p.surfaceRaised.copy(alpha = 0.85f), CircleShape)
                            .border(BorderStroke(3.dp, platformLine), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            primary.value,
                            style = t.number.copy(fontSize = if (compact) 18.sp else 21.sp),
                            color = p.text,
                            maxLines = 1,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(primary.label, style = t.label, color = p.textMuted, maxLines = 1)
                        profile.progressText?.let {
                            Text(it, style = t.body.copy(fontSize = 13.sp), color = p.text, maxLines = 1)
                        }
                    }
                }
                profile.levelProgress?.let { prog ->
                    ProgressBar(
                        fraction = prog / 100f,
                        modifier = Modifier.fillMaxWidth(),
                        color = platformLine,
                        height = 5.dp,
                        trackColor = p.track,
                    )
                }
            }
        }
        is ProfileUi.Ra, is ProfileUi.Xbox -> {
            Column(
                Modifier.glass().padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = align,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    primary.value,
                    style = t.display.copy(fontSize = if (compact) 26.sp else 32.sp, lineHeight = 36.sp),
                    color = p.text,
                    maxLines = 1,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(platformLine, CircleShape))
                    Text(primary.label, style = t.label, color = p.textMuted, maxLines = 1)
                }
            }
        }
    }
}
