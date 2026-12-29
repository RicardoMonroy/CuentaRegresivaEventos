package com.example.cuentaregresivaeventos.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cuentaregresivaeventos.agenda.BandStore
import com.example.cuentaregresivaeventos.agenda.Concert
import com.example.cuentaregresivaeventos.agenda.ConcertCheckWorker
import com.example.cuentaregresivaeventos.agenda.ConcertDetail
import com.example.cuentaregresivaeventos.agenda.MetalTower
import com.example.cuentaregresivaeventos.agenda.TourStop
import com.example.cuentaregresivaeventos.flyer.FlyerData
import com.example.cuentaregresivaeventos.flyer.FlyerTextParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.time.LocalDate

sealed interface AgendaState {
    data object Loading : AgendaState
    data class Error(val message: String) : AgendaState
    /** [notice] dice si se está actualizando o si lo mostrado es la última copia guardada. */
    data class Ready(val concerts: List<Concert>, val notice: String? = null) : AgendaState
}

/** Concierto elegido con su página ya leída; `detail` es null si no se pudo abrir. */
data class PickedConcert(val concert: Concert, val detail: ConcertDetail?, val image: String?)

class AgendaViewModel(application: Application) : AndroidViewModel(application) {

    private val store = BandStore(application)

    val bandState = store.changes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), store.state())

    private val _agenda = MutableStateFlow<AgendaState>(AgendaState.Loading)
    val agenda: StateFlow<AgendaState> = _agenda

    init {
        load()
    }

    fun load() {
        _agenda.value = AgendaState.Loading
        viewModelScope.launch {
            val cached = upcoming(MetalTower.cachedAgenda(getApplication()))
            if (cached.isNotEmpty()) _agenda.value = AgendaState.Ready(cached, "Actualizando…")
            val problem = try {
                val concerts = MetalTower.agenda(getApplication())
                if (concerts.isNotEmpty()) {
                    _agenda.value = AgendaState.Ready(upcoming(concerts))
                    return@launch
                }
                "Metal Tower cambió su página y no pude leerla; hay que ajustar la app."
            } catch (e: IOException) {
                Log.w(TAG, "No se pudo abrir la agenda", e)
                "Metal Tower no respondió. Revisa tu conexión o intenta más tarde."
            }
            _agenda.value = if (cached.isEmpty()) AgendaState.Error(problem)
            else AgendaState.Ready(cached, "$problem Ves la última agenda guardada.")
        }
    }

    private fun upcoming(concerts: List<Concert>): List<Concert> {
        val today = LocalDate.now()
        return concerts.filter { !it.end.isBefore(today) }.sortedBy { it.start }
    }

    fun addBand(name: String): Boolean = store.add(name).also { if (it) ConcertCheckWorker.checkSoon(getApplication()) }

    fun removeBand(band: String) = store.remove(band)

    /** Lee la página del concierto y baja su flyer; si algo falla sigue con lo que trae la agenda. */
    suspend fun pick(concert: Concert): PickedConcert {
        val detail = try {
            MetalTower.detail(concert)
        } catch (e: IOException) {
            Log.w(TAG, "No se pudo abrir ${concert.url}", e)
            null
        }
        val image = (detail?.imageUrl ?: concert.imageUrl)?.let { url ->
            // Temporal: al guardar el evento la imagen se copia al almacenamiento de la app
            val file = File(getApplication<Application>().cacheDir, "flyer_${concert.url.hashCode()}")
            try {
                MetalTower.downloadImage(url, file)
                Uri.fromFile(file).toString()
            } catch (e: IOException) {
                Log.w(TAG, "No se pudo bajar el flyer", e)
                null
            }
        }
        return PickedConcert(concert, detail, image)
    }

    private companion object {
        const val TAG = "AgendaViewModel"
    }
}

/** Datos para el editor; en una gira, [stop] es la fecha elegida. */
fun PickedConcert.toEventData(stop: TourStop?): FlyerData {
    // Gira sin fechas por ciudad: se deja vacía para que el editor la pida en vez de guardar una equivocada
    val date = stop?.date ?: concert.start.takeIf { concert.place != null || concert.start == concert.end }
    val price = stop?.price ?: detail?.price
    val tickets = stop?.ticketUrl ?: detail?.ticketUrl
    return FlyerData(
        // Con una sola banda basta su nombre; un festival conserva el título de la publicación
        title = detail?.lineup?.singleOrNull()?.let(FlyerTextParser::prettify) ?: concert.title,
        year = date?.year,
        month = date?.monthValue,
        day = date?.dayOfMonth,
        hour = detail?.hour,
        minute = detail?.minute,
        place = stop?.place ?: concert.place,
        city = stop?.city ?: concert.city,
        notes = listOfNotNull(
            price?.let { "Precio: $it" },
            tickets?.let { "Boletos: $it" },
            "Info: ${concert.url}"
        ).joinToString("\n")
    )
}
