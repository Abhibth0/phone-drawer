package com.abhishek.phonedrawer.core.media

import android.content.Context
import android.media.audiofx.Equalizer
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class EqualizerState(
    /** False on devices whose audio chain offers no equalizer. */
    val available: Boolean = false,
    val enabled: Boolean = false,
    /** Centre frequencies in Hz. */
    val bands: List<Int> = emptyList(),
    /** Gains in millibels, one per band. */
    val levels: List<Int> = emptyList(),
    val range: IntRange = -1500..1500,
    val presets: List<String> = emptyList(),
)

@Singleton
class EqualizerController @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
    private var effect: Equalizer? = null
    private val _state = MutableStateFlow(EqualizerState())
    val state = _state.asStateFlow()

    fun attach(sessionId: Int) {
        if (sessionId == 0) return
        release()
        val eq = runCatching { Equalizer(0, sessionId) }.getOrNull() ?: return
        effect = eq
        val saved = prefs.getString("levels", null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        runCatching {
            if (saved?.size == eq.numberOfBands.toInt()) saved.forEachIndexed { i, v -> eq.setBandLevel(i.toShort(), v.toShort()) }
            eq.enabled = prefs.getBoolean("enabled", false)
        }
        publish()
    }

    private fun publish() {
        val eq = effect ?: return
        runCatching {
            val bands = (0 until eq.numberOfBands).map { it.toShort() }
            _state.value = EqualizerState(
                true, eq.enabled, bands.map { eq.getCenterFreq(it) / 1000 }, bands.map { eq.getBandLevel(it).toInt() },
                eq.bandLevelRange[0].toInt()..eq.bandLevelRange[1].toInt(), (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) },
            )
            prefs.edit { putBoolean("enabled", eq.enabled).putString("levels", _state.value.levels.joinToString(",")) }
        }
    }

    fun setEnabled(on: Boolean) {
        runCatching { effect?.enabled = on }
        publish()
    }

    fun setLevel(band: Int, level: Int) {
        runCatching { effect?.setBandLevel(band.toShort(), level.toShort()) }
        publish()
    }

    fun usePreset(index: Int) {
        runCatching { effect?.usePreset(index.toShort()) }
        publish()
    }

    fun release() {
        runCatching { effect?.release() }
        effect = null
        _state.value = EqualizerState()
    }
}
