package dev.logros.core.rust

import dev.logros.core.ffi.DataTopic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * Convierte avisos [DataTopic] de Rust en flujos reactivos respaldados por consultas síncronas.
 *
 * Cada tema tiene un contador en [MutableStateFlow]: combinar contadores de estado evita perder
 * cambios ocurridos mientras una consulta está corriendo en [Dispatchers.IO].
 */
internal class LiveQueries {
    private val versions: Map<DataTopic, MutableStateFlow<Long>> =
        DataTopic.entries.associateWith { MutableStateFlow(0L) }

    /** Incrementa los contadores de los temas modificados sin bloquear al hilo de avisos. */
    fun notifyChanged(topics: List<DataTopic>) {
        for (topic in topics) {
            versions.getValue(topic).update { it + 1L }
        }
    }

    fun <T> observe(vararg topics: DataTopic, query: () -> T): Flow<T> {
        require(topics.isNotEmpty()) { "observe requiere al menos un DataTopic" }
        val flows = topics.distinct().map { versions.getValue(it) }
        val raw: Flow<T> = if (flows.size == 1) {
            flows[0].map { runCoreBlocking(query) }
        } else {
            combine(flows) { runCoreBlocking(query) }
        }
        return raw.distinctUntilChanged().flowOn(Dispatchers.IO)
    }
}
