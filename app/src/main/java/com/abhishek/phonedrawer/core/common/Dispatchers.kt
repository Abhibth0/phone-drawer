package com.abhishek.phonedrawer.core.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier

/** Injected so tests can swap in a test dispatcher. */
data class AppDispatchers(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val default: CoroutineDispatcher = Dispatchers.Default,
    val main: CoroutineDispatcher = Dispatchers.Main,
)

/** Scope that outlives screens; used for writes that must finish after a ViewModel is cleared. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppScope

fun appScope(dispatchers: AppDispatchers) = CoroutineScope(SupervisorJob() + dispatchers.default)
