package com.example.cuentaregresivaeventos.agenda

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Lee la lista de eventos que usa la página mexapedia.mx/Events. No es una API documentada: puede cambiar. */
object MexapediaParser {

    // Solo los campos del concierto: la lista completa incluye correos y teléfonos de promotores
    private const val FIELDS = "id,title,date,end_date,venue,city,state,bands,poster_url,poster_vertical_url," +
        "ticket_url,day_price,presale_price,status,is_hidden,is_sample"

    // shortcut: solo los 200 eventos más lejanos, paginar si algún día hay más de 200 por venir
    const val EVENTS_URL =
        "https://base44.app/api/apps/68e8a3129eb0889653f4f258/entities/Event?sort=-date&limit=200&fields=$FIELDS"

    private val ZONE = ZoneId.of("America/Mexico_City")

    /** Vacía si la respuesta no tiene el formato esperado. */
    fun parse(json: String): List<Concert> = try {
        val events = JSONArray(json)
        (0 until events.length()).mapNotNull { index -> events.optJSONObject(index)?.let(::concert) }
    } catch (e: JSONException) {
        emptyList()
    }

    private fun concert(event: JSONObject): Concert? {
        if (event.optBoolean("is_hidden") || event.optBoolean("is_sample") || event.text("status") != "approved") return null
        val id = event.text("id") ?: return null
        val title = event.text("title") ?: return null
        val start = event.time("date") ?: return null
        val end = event.time("end_date")?.toLocalDate() ?: start.toLocalDate()
        val image = event.text("poster_vertical_url") ?: event.text("poster_url")
        val bands = event.optJSONArray("bands") ?: JSONArray()
        return Concert(
            title = title,
            url = "https://mexapedia.mx/evento/$id",
            start = start.toLocalDate(),
            end = maxOf(start.toLocalDate(), end),
            place = event.text("venue"),
            city = (event.text("city") ?: event.text("state"))?.let(AgendaParser::cityName),
            imageUrl = image,
            detail = ConcertDetail(
                lineup = (0 until bands.length()).map { bands.optString(it).trim() }.filter { it.isNotEmpty() },
                price = event.price("day_price") ?: event.price("presale_price")?.let { "$it (preventa)" },
                ticketUrl = event.text("ticket_url")?.takeIf { it.startsWith("http") },
                hour = start.hour,
                minute = start.minute,
                imageUrl = image,
                stops = emptyList()
            )
        )
    }

    // optString devuelve "null" cuando el campo viene como null
    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().ifEmpty { null }

    private fun JSONObject.time(key: String): ZonedDateTime? =
        text(key)?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZONE) }.getOrNull() }

    // Usan -1 o 0 cuando no hay precio
    private fun JSONObject.price(key: String): String? =
        optDouble(key).takeIf { it > 0 }?.let { "$" + it.toBigDecimal().stripTrailingZeros().toPlainString() }
}
