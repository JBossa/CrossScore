package dev.logros.ui.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Ámbito de corrutinas de toda la app, independiente de cualquier pantalla. */
class AppScope : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.Default)
