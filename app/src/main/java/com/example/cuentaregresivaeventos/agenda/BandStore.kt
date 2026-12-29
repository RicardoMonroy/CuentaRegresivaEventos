package com.example.cuentaregresivaeventos.agenda

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Una coincidencia ya avisada entre un concierto y una banda. */
data class BandMatch(val url: String, val band: String)

data class BandState(val bands: List<String>, val matches: Set<BandMatch>)

/** Bandas que sigue el usuario y conciertos que ya se le avisaron. */
class BandStore(context: Context) {

    private val prefs = context.getSharedPreferences("bandas", Context.MODE_PRIVATE)

    fun state() = BandState(
        bands = prefs.getStringSet(BANDS, emptySet()).orEmpty().sortedBy { it.lowercase() },
        matches = prefs.getStringSet(MATCHES, emptySet()).orEmpty()
            .map { BandMatch(it.substringBefore('\t'), it.substringAfter('\t')) }.toSet()
    )

    val changes: Flow<BandState> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(state()) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(state())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Devuelve false si el nombre está vacío o la banda ya estaba. */
    fun add(name: String): Boolean {
        val band = name.trim().replace(Regex("""\s+"""), " ")
        val key = BandMatcher.normalize(band)
        val bands = state().bands
        if (key.isEmpty() || bands.any { BandMatcher.normalize(it) == key }) return false
        prefs.edit { putStringSet(BANDS, (bands + band).toSet()) }
        return true
    }

    fun remove(band: String) = prefs.edit { putStringSet(BANDS, (state().bands - band).toSet()) }

    fun saveMatches(matches: Set<BandMatch>) =
        prefs.edit { putStringSet(MATCHES, matches.map { "${it.url}\t${it.band}" }.toSet()) }

    private companion object {
        const val BANDS = "bands"
        const val MATCHES = "matches"
    }
}
