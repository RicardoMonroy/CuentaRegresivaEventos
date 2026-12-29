package com.example.cuentaregresivaeventos.agenda

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Connection
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException

/** Descargas de metaltower.net; todas lanzan IOException si falla la red o el sitio. */
object MetalTower {

    /** Descarga la agenda y la guarda para mostrarla al instante la próxima vez. */
    suspend fun agenda(context: Context): List<Concert> = withContext(Dispatchers.IO) {
        val url = AgendaParser.BASE_URL + "agenda-conciertos/"
        val html = try {
            get(url).body()
        } catch (e: IOException) {
            // El sitio suele tardar o dar error 500 y responder bien al segundo intento
            delay(2_000)
            get(url).body()
        }
        AgendaParser.parseAgenda(html).also { if (it.isNotEmpty()) cacheFile(context).writeText(html) }
    }

    /** Última agenda descargada; vacía si no hay. */
    suspend fun cachedAgenda(context: Context): List<Concert> = withContext(Dispatchers.IO) {
        try {
            AgendaParser.parseAgenda(cacheFile(context).readText())
        } catch (e: IOException) {
            emptyList()
        }
    }

    private fun cacheFile(context: Context) = File(context.cacheDir, "agenda.html")

    suspend fun detail(concert: Concert): ConcertDetail = withContext(Dispatchers.IO) {
        AgendaParser.parseDetail(get(concert.url).body(), concert)
    }

    suspend fun downloadImage(url: String, target: File) = withContext(Dispatchers.IO) {
        target.writeBytes(get(url).bodyAsBytes())
    }

    private fun get(url: String): Connection.Response = Jsoup.connect(url)
        .userAgent("CuentaRegresivaEventos (app personal)")
        .timeout(45_000)
        .maxBodySize(15 * 1024 * 1024)
        .ignoreContentType(true)
        .execute()
}
