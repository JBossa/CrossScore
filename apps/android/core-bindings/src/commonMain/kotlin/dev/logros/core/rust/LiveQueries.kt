package dev.logros.core.rust

import dev.logros.core.ffi.DataTopic
import kotlinx.coroutines.CancellationException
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

    fun <T> observe(vararg topics: DataTopic, query: () -> T): Flow<T> =
        observeChanges(*topics) { runCoreBlocking(query) }

    /** Cada fallo de lectura es un resultado. El siguiente aviso vuelve a ejecutar la consulta. */
    fun <T> observeResults(vararg topics: DataTopic, query: () -> T): Flow<Result<T>> =
        observeChanges(*topics) {
            try {
                Result.success(runCoreBlocking(query))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun <T> observeChanges(vararg topics: DataTopic, query: () -> T): Flow<T> {
        require(topics.isNotEmpty()) { "observe requiere al menos un DataTopic" }
        val flows = topics.distinct().map { versions.getValue(it) }
        val raw: Flow<T> = if (flows.size == 1) {
            flows[0].map { query() }
        } else {
            combine(flows) { query() }
        }
        return raw.distinctUntilChanged().flowOn(Dispatchers.IO)
    }
}
