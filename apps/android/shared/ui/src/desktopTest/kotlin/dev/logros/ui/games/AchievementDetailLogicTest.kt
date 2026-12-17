package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.data.repo.GameDetailData
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class AchievementDetailLogicTest {
    @Test
    fun distingueLosLogrosPorClaveYDescribeElLogroOculto() {
        val juego = GameKey(Platform.PSN, "astro")
        val clave = AchievementKey(juego, "correcto")
        val logro = Achievement(clave, "dlc", "Tesoro", "Encuentra las piezas\ny vuelve al inicio.", "icono", Tier.GOLD, null, 2.5, true, 1)
        val otro = logro.copy(key = AchievementKey(juego, "otro"), description = "Otro")
        val datos = GameDetailData(
            Game(juego, "Astro", "portada", null, null, null, null), null, null, true,
            listOf(AchievementGroup(juego, "dlc", "Expansión", false)), listOf(otro, logro),
            mapOf(clave to Unlock(clave, UNKNOWN_UNLOCK_TIME, null)),
        )
        val origen = AchievementDetailSource(clave, "Tesoro", "Astro")

        val modelo = detalleDelLogro(origen, datos, TimeZone.UTC)

        assertEquals(logro.description, modelo.descripcion)
        assertEquals("2,5% · Ultra raro", modelo.rareza)
        assertEquals("Fecha desconocida", modelo.fecha)
        assertEquals("Expansión", modelo.grupo)
        assertNull(modelo.portada)
        assertEquals("portada", modelo.portadaAlternativa)
        assertEquals("arte", detalleDelLogro(origen, datos, TimeZone.UTC, GameArt(null, null, null, "arte")).portada)
        assertEquals("icono", modelo.icono)
        assertEquals(Tier.GOLD, modelo.trofeo)
        for (descripcion in listOf("", "  ")) {
            val sinDescripcion = datos.copy(achievements = listOf(otro, logro.copy(description = descripcion)))
            assertEquals("Este logro no tiene descripción.", detalleDelLogro(origen, sinDescripcion, TimeZone.UTC).descripcion)
        }
    }

    @Test
    fun conservaLosDatosDeLaFilaSiNoHayDetalle() {
        val clave = AchievementKey(GameKey(Platform.XBOX, "halo"), "p1")
        val origen = AchievementDetailSource(clave, "Logro", "Halo", puntos = 50, fecha = Instant.parse("2023-11-14T22:13:20Z"))
        val modelo = detalleDelLogro(origen, null, TimeZone.UTC)

        assertEquals("No se pudo cargar la descripción.", modelo.descripcion)
        assertEquals("50 G", modelo.puntos)
        assertEquals("14/11/2023 · 10:13 p. m.", modelo.fecha)
        assertNull(modelo.rareza)
        assertNull(modelo.grupo)
    }
}
