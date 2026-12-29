package com.example.cuentaregresivaeventos.agenda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** HTML recortado de metaltower.net (diciembre de 2026), con los formatos reales que usa el sitio. */
class AgendaParserTest {

    private fun concert(start: String, end: String = start, title: String = "X") = Concert(
        title, "https://metaltower.net/conciertos/x/", LocalDate.parse(start), LocalDate.parse(end), null, null, null
    )

    @Test
    fun agenda_con_concierto_y_gira() {
        val concerts = AgendaParser.parseAgenda(
            """<ul><li class="list-group-item flex-fill"><div class="row">
            <div class="col-4 order-2"><time datetime="2027-03-18 00:00"><span>18</span></time><br>
            <b><a href="https://metaltower.net/conciertos/overkill-en-mexico-2027/">Overkill en México &#8211; 2027</a></b></div>
            <div class="col-4 order-3"> Circo Volador<br/>Ciudad de México, CDMX </div>
            <div class="col-4 order-1"><a href="/x"><img src="https://metaltower.net/overkill.jpeg"></a></div></div></li>
            <li class="list-group-item"><div class="col-8 order-2"><time datetime="2027-01-22 00:00"></time> -
            <time datetime="2027-01-27 00:00"></time><b><a href="/conciertos/avatar/">Avatar Mexico Tour 2027</a></b></div></li>
            <li class="list-group-item">Menú sin concierto</li></ul>"""
        )
        assertEquals(2, concerts.size)
        with(concerts[0]) {
            assertEquals("Overkill en México – 2027", title)
            assertEquals(LocalDate.of(2027, 3, 18), start)
            assertEquals(start, end)
            assertEquals("Circo Volador" to "CDMX", place to city)
            assertEquals("https://metaltower.net/overkill.jpeg", imageUrl)
        }
        with(concerts[1]) {
            assertEquals("https://metaltower.net/conciertos/avatar/", url)
            assertEquals(LocalDate.of(2027, 1, 27), end)
            assertNull(city)
        }
    }

    @Test
    fun detalle_con_lineup_precio_boletos_y_hora_del_show() {
        val detail = AgendaParser.parseDetail(
            """<head><meta property="og:image" content="https://metaltower.net/grande.jpeg"></head>
            <a href="https://metaltower.net/bandas/strike-master/" class="badge">Strike Master</a>
            <a href="https://metaltower.net/bandas/cemican/" class="badge">CEMICAN</a>
            <ul><li><b>Horarios:</b> TBA </li><li><i></i>&nbsp;<b>Precios:</b> ${'$'}900</li>
            <li><b><a href="https://arema.mx/e/21510">Comprar Boletos/Tickets</a></b></li></ul>
            <p>VENTA DE BOLETOS: INICIA VIERNES 4 DE SEPTIEMBRE (10:00 AM)</p><p>&nbsp;HORA: 20:30 hrs.</p>""",
            concert("2027-03-18")
        )
        assertEquals(listOf("Strike Master", "CEMICAN"), detail.lineup)
        assertEquals("$900", detail.price)
        assertEquals("https://arema.mx/e/21510", detail.ticketUrl)
        assertEquals(20 to 30, detail.hour to detail.minute)
        assertEquals("https://metaltower.net/grande.jpeg", detail.imageUrl)
        assertTrue(detail.stops.isEmpty())
    }

    @Test
    fun precio_por_anunciar_y_link_vacio_quedan_sin_dato() {
        val detail = AgendaParser.parseDetail(
            """<ul><li><b>Precios:</b> TBA</li><li><b><a href="">Comprar Boletos/Tickets</a></b></li></ul>""", concert("2027-01-22")
        )
        assertNull(detail.price)
        assertNull(detail.ticketUrl)
        assertNull(detail.hour)
    }

    @Test
    fun gira_con_foro_precio_y_boletos_por_fecha() {
        val stops = AgendaParser.parseDetail(
            """<ul><li>14/Ene/2027 - <strong>Monterrey</strong> @ Escenario GNP Seguros
            <ul><li>${'$'}806 - ${'$'}2628.75</li><li><a href="#">https://tm.mx/mty</a></li></ul></li>
            <li>16/Ene/2027 - <strong>CDMX</strong> @ Auditorio Nacional<br><a href="#">https://tm.mx/cdmx</a></li></ul>
            <p>Texto aparte</p><p>https://otro.mx</p>""",
            concert("2027-01-14", "2027-01-16")
        ).stops
        assertEquals(
            listOf(
                TourStop(LocalDate.of(2027, 1, 14), "Monterrey", "Escenario GNP Seguros", "$806 - $2628.75", "https://tm.mx/mty"),
                TourStop(LocalDate.of(2027, 1, 16), "CDMX", "Auditorio Nacional", null, "https://tm.mx/cdmx")
            ),
            stops
        )
    }

    @Test
    fun gira_con_los_otros_dos_formatos_de_fecha() {
        val long = AgendaParser.parseDetail(
            "<ul><li>19 DE MARZO, 2027 – QUERÉTARO, QRO. @ Foro Arpa</li></ul>", concert("2027-03-16", "2027-03-20")
        ).stops.single()
        assertEquals(TourStop(LocalDate.of(2027, 3, 19), "Querétaro", "Foro Arpa"), long)

        val short = AgendaParser.parseDetail(
            "<ul><li>2027/ENE/24 • San Luis Potosí, MX</li><li>Jan 24 • San Luis Potosí, MX</li></ul>", concert("2027-01-22", "2027-01-27")
        ).stops.single()
        assertEquals(TourStop(LocalDate.of(2027, 1, 24), "San Luis Potosí"), short)
    }

    @Test
    fun bandas_sin_acentos_puntuacion_ni_coincidencias_parciales() {
        assertTrue(BandMatcher.mentions("KKs Priest en CDMX – México 2026", "KK's Priest"))
        assertTrue(BandMatcher.mentions("TURILLI / LIONE RHAPSODY", "Rhapsody"))
        assertTrue(BandMatcher.mentions("Motorhead tributo", "Motörhead"))
        assertFalse(BandMatcher.mentions("Sodomizer en CDMX", "Sodom"))
        assertFalse(BandMatcher.mentions("Lo que sea", "!!!"))
    }

    @Test
    fun reconoce_un_concierto_ya_agregado() {
        val overkill = concert("2027-03-18", title = "Overkill en México 2027")
        val day = LocalDate.of(2027, 3, 18)
        assertTrue(BandMatcher.isAdded(overkill, "Overkill", null, day))
        assertTrue(BandMatcher.isAdded(overkill, "Over Kill", null, day))
        assertTrue(BandMatcher.isAdded(overkill, "Otro nombre", "Info: ${overkill.url}", day.plusDays(9)))
        assertFalse(BandMatcher.isAdded(overkill, "Overkill", null, day.plusDays(1)))
    }
}
