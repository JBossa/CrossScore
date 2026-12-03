package dev.logros.ui.settings

/** Puerto para compartir el archivo de registro más reciente con otras apps del sistema. */
interface LogSharing {
    fun shareLatest()
}
