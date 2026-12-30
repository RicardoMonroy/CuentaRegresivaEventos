package com.example.cuentaregresivaeventos.agenda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Eventos con los formatos reales de mexapedia.mx (diciembre de 2026). */
class MexapediaParserTest {

    private fun event(fields: String) = """{"id":"a1","status":"approved","is_hidden":false,"is_sample":false,$fields}"""

    private fun metalTower(title: String, start: String, end: String = start) = Concert(
        title, "https://metaltower.net/x/", LocalDate.parse(start), LocalDate.parse(end), null, null, null
    )

    @Test
    fun evento_completo_con_hora_local() {
        val concert = MexapediaParser.parse(
            "[" + event(
                """"title":"Reborn in Chaos","date":"2027-01-17T03:00:00.000Z","end_date":null,"venue":"Bunker 57, Av. Benito Juárez",
                "city":"San Luis Potosí","state":"San Luis Potosí","bands":["S7N","BEFORE SHE DIES"],"poster_url":"https://x/h.jpg",
                "poster_vertical_url":"https://x/v.jpg","ticket_url":null,"day_price":250.0,"presale_price":200.0"""
            ) + "]"
        ).single()
        assertEquals("https://mexapedia.mx/evento/a1", concert.url)
        assertEquals(LocalDate.of(2027, 1, 16), concert.start)
        assertEquals(concert.start, concert.end)
        assertEquals("San Luis Potosí", concert.city)
        assertEquals("https://x/v.jpg", concert.imageUrl)
        with(concert.detail!!) {
            assertEquals(21 to 0, hour to minute)
            assertEquals("$250", price)
            assertNull(ticketUrl)
        }
        assertTrue(BandMatcher.plays(concert, "Before She Dies"))
        assertFalse(BandMatcher.plays(concert, "Chaos A.D."))
    }

    @Test
    fun ciudad_vacia_precio_negativo_y_festival_de_varios_dias() {
        val (soen, fest) = MexapediaParser.parse(
            "[" + event(""""title":"SOEN","date":"2027-05-13T02:00:00.000Z","city":"","state":"Ciudad de México","presale_price":-1.0""") + "," +
                event(""""title":"Fest","date":"2027-09-11T14:00:00-06:00","end_date":"2027-09-12T23:00:00-06:00","presale_price":99.5""") + "]"
        )
        assertEquals("CDMX", soen.city)
        assertNull(soen.detail!!.price)
        assertEquals(LocalDate.of(2027, 9, 12), fest.end)
        assertEquals("$99.5 (preventa)", fest.detail!!.price)
    }

    @Test
    fun descarta_ocultos_incompletos_y_respuestas_raras() {
        val hidden = """{"id":"b","status":"approved","is_hidden":true,"title":"X","date":"2027-01-01T20:00:00-06:00"}"""
        val pending = """{"id":"c","status":"pending","title":"X","date":"2027-01-01T20:00:00-06:00"}"""
        assertTrue(MexapediaParser.parse("[$hidden,$pending,${event(""""title":"Sin fecha"""")}]").isEmpty())
        assertTrue(MexapediaParser.parse("<html>Error</html>").isEmpty())
        assertTrue(MexapediaParser.parse("""{"message":"no"}""").isEmpty())
    }

    @Test
    fun une_las_agendas_sin_repetir() {
        val tour = metalTower("Apocalyptica en México, Monterrey y CDMX 2027", "2027-01-14", "2027-01-16")
        val soen = metalTower("Soen Tour 2027", "2027-05-12")
        fun mexapedia(id: String, title: String, date: String, bands: String) = MexapediaParser.parse(
            """[{"id":"$id","status":"approved","title":"$title","date":"${date}T20:00:00-06:00","bands":[$bands]}]"""
        ).single()

        val merged = Agenda.merge(
            listOf(tour, soen),
            listOf(
                mexapedia("1", "Apocalyptica en Monterrey", "2027-01-14", "\"Apocalyptica\""),
                mexapedia("2", "Apocalyptica en CDMX", "2027-01-16", "\"Apocalyptica\""),
                mexapedia("3", "SOEN EN EL TEATRO METROPÓLITAN", "2027-05-12", ""),
                mexapedia("4", "Reborn in Chaos", "2027-01-15", "\"S7N\""),
                mexapedia("5", "Apocalyptica en Puebla", "2027-01-20", "\"Apocalyptica\"")
            )
        )
        assertEquals(listOf(tour.title, "Reborn in Chaos", "Apocalyptica en Puebla", soen.title), merged.map { it.title })
        assertEquals(listOf("https://mexapedia.mx/evento/1", "https://mexapedia.mx/evento/2"), merged.first().otherUrls)
        // Agregado desde Mexapedia antes de que saliera en Metal Tower
        assertTrue(BandMatcher.isAdded(merged.first(), "Otro", "Info: https://mexapedia.mx/evento/2", LocalDate.of(2027, 3, 1)))
    }
}
