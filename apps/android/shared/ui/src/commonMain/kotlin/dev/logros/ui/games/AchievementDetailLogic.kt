package dev.logros.ui.games

import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameDetailData
import dev.logros.ui.sync.platformLabel
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

data class AchievementDetailSource(
    val clave: AchievementKey,
    val nombre: String,
    val juego: String,
    val icono: String? = null,
    val trofeo: Tier? = null,
    val puntos: Int? = null,
    val fecha: Instant? = null,
    val rareza: Double? = null,
)

internal data class AchievementDetailUi(
    val nombre: String,
    val descripcion: String,
    val icono: String?,
    val juego: String,
    val portada: String?,
    val plataforma: String,
    val rareza: String?,
    val trofeo: Tier?,
    val puntos: String?,
    val grupo: String?,
    val fecha: String?,
)

internal fun detalleDelLogro(origen: AchievementDetailSource, datos: GameDetailData?, zona: TimeZone): AchievementDetailUi {
    val logro = datos?.achievements?.firstOrNull { it.key == origen.clave }
    val fecha = datos?.unlocks?.get(origen.clave)?.unlockedAt ?: origen.fecha
    val grupo = datos?.groups?.firstOrNull { !it.isBase && it.groupId == logro?.groupId }
    val plataforma = origen.clave.game.platform
    val unidad = when (plataforma) {
        Platform.XBOX -> "G"
        Platform.RETROACHIEVEMENTS -> "pts"
        else -> null
    }
    return AchievementDetailUi(
        nombre = logro?.name ?: origen.nombre,
        descripcion = logro?.description?.takeUnless { it.isBlank() }
            ?: if (logro == null) "No se pudo cargar la descripción." else "Este logro no tiene descripción.",
        icono = logro?.iconUrl ?: origen.icono,
        juego = datos?.game?.title ?: origen.juego,
        portada = datos?.game?.coverUrl,
        plataforma = platformLabel(plataforma),
        rareza = (logro?.globalRarityPercent ?: origen.rareza)?.let(::rarityLabel),
        trofeo = logro?.tier ?: origen.trofeo,
        puntos = (logro?.points ?: origen.puntos)?.let { puntos -> unidad?.let { "${formatThousands(puntos)} $it" } },
        grupo = grupo?.name,
        fecha = fecha?.let { formatDate(it, zona) },
    )
}
