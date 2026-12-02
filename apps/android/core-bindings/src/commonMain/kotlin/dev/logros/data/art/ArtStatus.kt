package dev.logros.data.art

/** Estado de la última fase de arte; se guarda en `SettingsStore` con la clave [SETTING_KEY]. */
enum class ArtStatus {
    OK,
    INVALID_KEY,
    ;

    companion object {
        const val SETTING_KEY = "sgdb.status"
    }
}
