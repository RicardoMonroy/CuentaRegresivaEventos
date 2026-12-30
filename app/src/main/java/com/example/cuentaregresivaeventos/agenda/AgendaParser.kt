package com.example.cuentaregresivaeventos.agenda

import com.example.cuentaregresivaeventos.flyer.FlyerTextParser
import com.example.cuentaregresivaeventos.flyer.OcrLine
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.TextNode
import java.text.Normalizer
import java.time.LocalDate

/** Un concierto de la agenda. Las giras no traen lugar ni ciudad: vienen en [ConcertDetail.stops]. */
data class Concert(
    val title: String,
    val url: String,
    val start: LocalDate,
    val end: LocalDate,
    val place: String?,
    val city: String?,
    val imageUrl: String?,
    /** Ya leído si la agenda lo incluye; si no, hay que abrir la página del concierto. */
    val detail: ConcertDetail? = null,
    /** El mismo concierto en la otra agenda. */
    val otherUrls: List<String> = emptyList()
) {
    val urls get() = otherUrls + url
}

/** Una fecha de una gira. */
data class TourStop(
    val date: LocalDate,
    val city: String,
    val place: String? = null,
    val price: String? = null,
    val ticketUrl: String? = null
)

data class ConcertDetail(
    val lineup: List<String>,
    val price: String?,
    val ticketUrl: String?,
    val hour: Int?,
    val minute: Int?,
    val imageUrl: String?,
    val stops: List<TourStop>
)

/** Lee el HTML de la agenda de metaltower.net. */
object AgendaParser {

    private val MONTHS = listOf("ENE", "FEB", "MAR", "ABR", "MAY", "JUN", "JUL", "AGO", "SEP", "OCT", "NOV", "DIC")

    // "2027/ENE/22 • Guadalajara, MX"
    private val STOP_YEAR_FIRST = Regex("""^(\d{4})/(\p{L}{3})\p{L}*/(\d{1,2})\s*[•–—:-]\s*(.+)$""")
    // "14/Ene/2027 - Monterrey @ Escenario GNP" y "17 DE MARZO, 2027 – MONTERREY, N.L. @ Café Iguana"
    private val STOP_DAY_FIRST =
        Regex("""^(\d{1,2})(?:/|\s+DE\s+)(\p{L}{3})\p{L}*(?:/|,?\s+(?:DEL?\s+)?)(\d{4})\s*[•–—:-]\s*(.+)$""", RegexOption.IGNORE_CASE)
    // Solo líneas que hablan del show: la hora de la preventa también aparece en el texto
    private val TIME_LINE = Regex("""^\W*(HORA|HORARIOS?|SHOW|INICIO|CONCIERTO)\b""", RegexOption.IGNORE_CASE)

    fun parseAgenda(html: String): List<Concert> = Jsoup.parse(html, BASE_URL).select("li.list-group-item").mapNotNull { item ->
        val link = item.selectFirst("b > a[href]") ?: return@mapNotNull null
        val dates = item.select("time[datetime]").mapNotNull { time ->
            runCatching { LocalDate.parse(time.attr("datetime").take(10)) }.getOrNull()
        }
        val start = dates.firstOrNull() ?: return@mapNotNull null
        val venue = item.selectFirst(".order-3")?.wholeText().orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        Concert(
            title = link.text(),
            url = link.absUrl("href"),
            start = start,
            end = dates.last(),
            place = venue.firstOrNull(),
            city = venue.getOrNull(1)?.let(::cityName),
            imageUrl = item.selectFirst("img[src]")?.absUrl("src")?.ifEmpty { null }
        )
    }

    fun parseDetail(html: String, concert: Concert): ConcertDetail {
        val doc = Jsoup.parse(html, concert.url)
        val lines = textLines(doc)
        val time = FlyerTextParser.parse(lines.filter { TIME_LINE.containsMatchIn(it) }.map { OcrLine(it, 0) }, concert.start)
        return ConcertDetail(
            lineup = doc.select("a.badge[href*=/bandas/]").map { it.text().trim() }.filter { it.isNotEmpty() }.distinct(),
            price = lines.firstOrNull { it.startsWith("Precios:") }?.substringAfter(':')?.let(::known),
            ticketUrl = doc.select("a[href]").firstOrNull { it.text().startsWith("Comprar Boletos") }?.absUrl("href")
                ?.takeIf { it.startsWith("http") && it != concert.url },
            hour = time.hour,
            minute = time.minute,
            imageUrl = doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.ifEmpty { null } ?: concert.imageUrl,
            stops = parseStops(lines, concert)
        )
    }

    private fun parseStops(lines: List<String>, concert: Concert): List<TourStop> {
        val stops = mutableListOf<TourStop>()
        // El precio y el link de cada fecha vienen justo debajo; cualquier otro texto cierra esa fecha
        var open = false
        for (line in lines) {
            val stop = parseStop(line)
            when {
                stop != null -> {
                    stops += stop
                    open = true
                }
                !open -> Unit
                line.startsWith("$") && stops.last().price == null -> stops += stops.removeAt(stops.lastIndex).copy(price = line)
                line.startsWith("http") && stops.last().ticketUrl == null ->
                    stops += stops.removeAt(stops.lastIndex).copy(ticketUrl = line)
                else -> open = false
            }
        }
        return stops.filter { it.date in concert.start..concert.end }.distinctBy { it.date to it.city }
    }

    private fun parseStop(line: String): TourStop? {
        val (year, month, day, rest) = STOP_YEAR_FIRST.find(line)?.destructured?.let { (y, m, d, r) -> listOf(y, m, d, r) }
            ?: STOP_DAY_FIRST.find(line)?.destructured?.let { (d, m, y, r) -> listOf(y, m, d, r) }
            ?: return null
        val date = runCatching { LocalDate.of(year.toInt(), MONTHS.indexOf(month.uppercase()) + 1, day.toInt()) }.getOrNull()
            ?: return null
        return TourStop(
            date = date,
            city = cityName(rest.substringBefore('@')),
            place = rest.substringAfter('@', "").trim().ifEmpty { null }
        )
    }

    // Un renglón por bloque, también en listas anidadas
    private fun textLines(doc: Document): List<String> {
        doc.select("p, li, div, h1, h2, h3, h4").forEach { it.before(TextNode("\n")).append("\n") }
        return doc.body().wholeText().replace('\u00A0', ' ').lines()
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotEmpty() }
    }

    // "Ciudad de México, CDMX" -> "CDMX"; "MONTERREY, N.L." -> "Monterrey"
    internal fun cityName(text: String): String =
        if (listOf("CDMX", "Ciudad de México").any { text.contains(it, ignoreCase = true) }) "CDMX" else FlyerTextParser.prettify(text.substringBefore(','))

    private fun known(text: String): String? = text.trim().takeUnless { it.isEmpty() || it.equals("TBA", ignoreCase = true) }

    const val BASE_URL = "https://metaltower.net/"
}

/** Compara nombres de bandas sin importar acentos, mayúsculas ni puntuación. */
object BandMatcher {

    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("""[\p{Mn}'’`´]"""), "").uppercase()
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /** Palabras completas: "Sodom" no aparece en "Sodomizer". */
    fun mentions(text: String, band: String): Boolean {
        val name = normalize(band)
        return name.isNotEmpty() && " ${normalize(text)} ".contains(" $name ")
    }

    /** ¿Toca [band]? Busca en el título y, si ya se leyó, en el cartel. */
    fun plays(concert: Concert, band: String): Boolean =
        mentions(concert.title, band) || concert.detail?.lineup.orEmpty().any { mentions(it, band) }

    /** ¿Ya está entre los eventos? Por el link guardado en las notas o por misma banda y fecha. */
    fun isAdded(concert: Concert, eventTitle: String, eventNotes: String?, eventDate: LocalDate): Boolean =
        concert.urls.any { eventNotes?.contains(it) == true } ||
            (eventDate in concert.start..concert.end && compact(eventTitle).let { it.length >= 3 && it in compact(concert.title) })

    // Con la fecha ya coincidiendo basta una comparación laxa: "Over Kill" es "Overkill"
    private fun compact(text: String) = normalize(text).replace(" ", "")
}
