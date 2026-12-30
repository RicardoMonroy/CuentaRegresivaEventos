package com.example.cuentaregresivaeventos.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cuentaregresivaeventos.agenda.BandMatch
import com.example.cuentaregresivaeventos.agenda.BandMatcher
import com.example.cuentaregresivaeventos.agenda.Concert
import com.example.cuentaregresivaeventos.agenda.ConcertCheckWorker
import com.example.cuentaregresivaeventos.agenda.TourStop
import com.example.cuentaregresivaeventos.flyer.FlyerData
import com.example.cuentaregresivaeventos.ui.AgendaState
import com.example.cuentaregresivaeventos.ui.AgendaViewModel
import com.example.cuentaregresivaeventos.ui.EventUi
import com.example.cuentaregresivaeventos.ui.PickedConcert
import com.example.cuentaregresivaeventos.ui.toEventData
import com.example.cuentaregresivaeventos.util.DateFormatter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Agenda de Metal Tower y Mexapedia: bandas que sigo arriba, sus conciertos y después el resto. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaScreen(
    events: List<EventUi>,
    onBack: () -> Unit,
    onAdd: (FlyerData, String?) -> Unit,
    viewModel: AgendaViewModel = viewModel()
) {
    val bandState by viewModel.bandState.collectAsStateWithLifecycle()
    val agenda by viewModel.agenda.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var openingUrl by remember { mutableStateOf<String?>(null) }
    var choosingStop by remember { mutableStateOf<PickedConcert?>(null) }

    fun add(concert: Concert) {
        openingUrl = concert.url
        scope.launch {
            val picked = viewModel.pick(concert)
            openingUrl = null
            val stops = picked.detail?.stops.orEmpty()
            if (stops.size > 1) choosingStop = picked else onAdd(picked.toEventData(stops.firstOrNull()), picked.image)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Conciertos") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { BandsSection(bandState.bands, onAddBand = viewModel::addBand, onRemoveBand = viewModel::removeBand) }
            when (val state = agenda) {
                AgendaState.Loading -> item {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                is AgendaState.Error -> item {
                    Column(Modifier.padding(vertical = 24.dp)) {
                        Text(state.message, style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = viewModel::load) { Text("Reintentar") }
                    }
                }
                is AgendaState.Ready -> {
                    state.notice?.let {
                        item {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // `matches` suma teloneros y festivales de Metal Tower que halló la revisión semanal
                    val (mine, others) = state.concerts.partition { concert ->
                        bandState.bands.any {
                            BandMatcher.plays(concert, it) || BandMatch(concert.url, it) in bandState.matches
                        }
                    }
                    val row: @Composable (Concert) -> Unit = { concert ->
                        ConcertRow(concert, isAdded(concert, events), concert.url == openingUrl, openingUrl == null) { add(concert) }
                    }
                    if (bandState.bands.isNotEmpty()) {
                        item { SectionTitle("De tus bandas") }
                        if (mine.isEmpty()) item {
                            Text(
                                "Por ahora no hay. Reviso cada semana y te aviso.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        concertRows(mine, row)
                    }
                    item { SectionTitle("Toda la agenda") }
                    concertRows(others, row)
                    item {
                        Text(
                            "Fuentes: metaltower.net y mexapedia.mx. Toca un concierto para ver la publicación original.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    choosingStop?.let { picked ->
        StopDialog(
            stops = picked.detail?.stops.orEmpty(),
            onDismiss = { choosingStop = null },
            onChoose = { stop ->
                choosingStop = null
                onAdd(picked.toEventData(stop), picked.image)
            }
        )
    }
}

private fun LazyListScope.concertRows(concerts: List<Concert>, row: @Composable (Concert) -> Unit) =
    items(concerts, key = { it.url }) { row(it) }

private fun isAdded(concert: Concert, events: List<EventUi>) = events.any {
    val date = Instant.ofEpochMilli(it.dateTimeMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    BandMatcher.isAdded(concert, it.title, it.description, date)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandsSection(bands: List<String>, onAddBand: (String) -> Boolean, onRemoveBand: (String) -> Unit) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var repeated by rememberSaveable { mutableStateOf(false) }
    var canNotify by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = it }

    fun add() {
        if (name.isBlank()) return
        repeated = !onAddBand(name)
        if (repeated) return
        name = ""
        if (!canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Mis bandas", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                repeated = false
            },
            label = { Text("Nombre de la banda") },
            singleLine = true,
            isError = repeated,
            supportingText = if (repeated) ({ Text("Esa banda ya está o el nombre no es válido") }) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            trailingIcon = { IconButton(onClick = ::add) { Icon(Icons.Default.Add, contentDescription = "Agregar banda") } },
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            bands.forEach { band ->
                InputChip(
                    selected = false,
                    onClick = { onRemoveBand(band) },
                    label = { Text(band) },
                    trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Quitar", modifier = Modifier.size(18.dp)) }
                )
            }
        }
        if (bands.isNotEmpty() && !canNotify) {
            Text(
                "Las notificaciones están desactivadas: no podré avisarte. Actívalas en Ajustes > Apps > Cuenta Regresiva.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun ConcertRow(concert: Concert, added: Boolean, opening: Boolean, enabled: Boolean, onAdd: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    Card(onClick = { uriHandler.openUri(concert.url) }, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            FlyerImage(concert.imageUrl, concert.title, Modifier.size(72.dp, 92.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(concert.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(ConcertCheckWorker.dateText(concert), style = MaterialTheme.typography.bodyMedium)
                Text(
                    // Ciudad primero: el foro a veces trae la dirección y se corta
                    listOfNotNull(concert.city, concert.place).joinToString(" · ").ifEmpty { "Varias ciudades" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                when {
                    opening -> CircularProgressIndicator(Modifier.size(28.dp))
                    added -> Text(
                        "Ya está en tus eventos",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    else -> FilledTonalButton(onClick = onAdd, enabled = enabled) { Text("Voy a ir") }
                }
            }
        }
    }
}

@Composable
private fun StopDialog(stops: List<TourStop>, onDismiss: () -> Unit, onChoose: (TourStop) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿A qué fecha vas?") },
        text = {
            LazyColumn {
                items(stops) { stop ->
                    ListItem(
                        headlineContent = { Text(stop.city) },
                        supportingContent = {
                            Text(listOfNotNull(DateFormatter.formatDayMonth(stop.date), stop.place, stop.price).joinToString(" · "))
                        },
                        modifier = Modifier.clickable { onChoose(stop) }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
