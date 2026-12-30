package com.example.cuentaregresivaeventos.agenda

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Connection
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** [problems] explica qué fuentes fallaron; de esas se usa la última copia guardada. */
data class AgendaResult(val concerts: List<Concert>, val problems: List<String>, val canRetry: Boolean)

/** Junta las agendas de metaltower.net y mexapedia.mx. */
object Agenda {

    private class Source(val name: String, val url: String, val cacheName: String, val parse: (String) -> List<Concert>)

    private val METAL_TOWER =
        Source("Metal Tower", AgendaParser.BASE_URL + "agenda-conciertos/", "agenda.html", AgendaParser::parseAgenda)
    private val MEXAPEDIA = Source("Mexapedia", MexapediaParser.EVENTS_URL, "mexapedia.json", MexapediaParser::parse)

    private class Download(val concerts: List<Concert>, val problem: String? = null, val offline: Boolean = false)

    suspend fun load(context: Context): AgendaResult = coroutineScope {
        val (metalTower, mexapedia) = listOf(METAL_TOWER, MEXAPEDIA).map { async { download(context, it) } }.awaitAll()
        AgendaResult(
            concerts = upcoming(metalTower.concerts, mexapedia.concerts),
            problems = listOfNotNull(metalTower.problem, mexapedia.problem),
            canRetry = metalTower.offline || mexapedia.offline
        )
    }

    /** Última agenda descargada; vacía si no hay. */
    suspend fun cached(context: Context): List<Concert> = withContext(Dispatchers.IO) {
        upcoming(readCache(context, METAL_TOWER), readCache(context, MEXAPEDIA))
    }

    /** Lanza IOException si falla la red. Mexapedia ya trae todo en la agenda; Metal Tower lo tiene en otra página. */
    suspend fun detail(concert: Concert): ConcertDetail = concert.detail ?: withContext(Dispatchers.IO) {
        AgendaParser.parseDetail(get(concert.url).body(), concert)
    }

    suspend fun downloadImage(url: String, target: File) = withContext(Dispatchers.IO) {
        target.writeBytes(get(url).bodyAsBytes())
    }

    /** Une las dos agendas sin repetir: si un concierto está en ambas queda el de [main]. */
    fun merge(main: List<Concert>, extra: List<Concert>): List<Concert> {
        val rest = extra.toMutableList()
        val merged = main.map { concert ->
            val same = rest.filter { isSameShow(concert, it) }
            rest -= same.toSet()
            concert.copy(otherUrls = same.map { it.url })
        }
        return (merged + rest).sortedBy { it.start }
    }

    // [concert] puede ser una gira que abarca varias fechas de la otra agenda
    private fun isSameShow(concert: Concert, other: Concert): Boolean {
        val names = other.detail?.lineup.orEmpty() + other.title.split(Regex(" en ", RegexOption.IGNORE_CASE)).first()
        return other.start in concert.start..concert.end && names.any { BandMatcher.mentions(concert.title, it) }
    }

    private fun upcoming(main: List<Concert>, extra: List<Concert>): List<Concert> {
        val today = LocalDate.now()
        return merge(main, extra).filter { !it.end.isBefore(today) }
    }

    private suspend fun download(context: Context, source: Source): Download = withContext(Dispatchers.IO) {
        val text = try {
            try {
                get(source.url).body()
            } catch (e: IOException) {
                // Metal Tower suele tardar o dar error 500 y responder bien al segundo intento
                delay(2_000)
                get(source.url).body()
            }
        } catch (e: IOException) {
            Log.w("Agenda", "No se pudo abrir ${source.name}", e)
            return@withContext Download(readCache(context, source), "${source.name} no respondió.", offline = true)
        }
        val concerts = source.parse(text)
        if (concerts.isEmpty()) {
            // Ninguna de las dos agendas está vacía nunca: seguramente cambió el sitio
            Download(readCache(context, source), "${source.name} cambió su página y no pude leerla; hay que ajustar la app.")
        } else {
            File(context.cacheDir, source.cacheName).writeText(text)
            Download(concerts)
        }
    }

    private fun readCache(context: Context, source: Source): List<Concert> = try {
        source.parse(File(context.cacheDir, source.cacheName).readText())
    } catch (e: IOException) {
        emptyList()
    }

    private fun get(url: String): Connection.Response = Jsoup.connect(url)
        .userAgent("CuentaRegresivaEventos (app personal)")
        .timeout(45_000)
        .maxBodySize(15 * 1024 * 1024)
        .ignoreContentType(true)
        .execute()
}
