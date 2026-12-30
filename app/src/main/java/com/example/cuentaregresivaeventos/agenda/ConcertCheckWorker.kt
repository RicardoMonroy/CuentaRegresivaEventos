package com.example.cuentaregresivaeventos.agenda

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.cuentaregresivaeventos.MainActivity
import com.example.cuentaregresivaeventos.R
import com.example.cuentaregresivaeventos.data.EventDatabase
import com.example.cuentaregresivaeventos.util.DateFormatter
import kotlinx.coroutines.delay
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Revisa la agenda y avisa de conciertos nuevos de las bandas guardadas. */
class ConcertCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val store = BandStore(applicationContext)
        val (bands, known) = store.state()
        if (bands.isEmpty()) return Result.success()

        val (concerts, problems, canRetry) = Agenda.load(applicationContext)
        if (canRetry && runAttemptCount < 3) return Result.retry()
        // Se avisa y se sigue: la otra agenda pudo cargar bien
        if (problems.isNotEmpty()) notify("No pude revisar toda la agenda", problems)

        val found = concerts.associateWith { concert -> bandsIn(concert, bands) }
        val urls = concerts.flatMap { it.urls }.toSet()
        val matches = found.flatMap { (concert, names) -> names.flatMap { concert.matches(it) } }.toSet()
        // Se olvidan los conciertos que ya salieron de la agenda; si una falló no se sabe cuáles son
        store.saveMatches(known.filter { problems.isNotEmpty() || it.url in urls }.toSet() + matches)

        val events = EventDatabase.getInstance(applicationContext).eventDao().getAllEventsList()
        val news = found.filter { (concert, names) ->
            names.any { band -> concert.matches(band).none { it in known } } && events.none {
                val date = Instant.ofEpochMilli(it.dateTimeMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                BandMatcher.isAdded(concert, it.title, it.description, date)
            }
        }.keys.sortedBy { it.start }
        if (news.isNotEmpty()) {
            val title = if (news.size == 1) "Concierto nuevo de tus bandas" else "${news.size} conciertos nuevos de tus bandas"
            notify(title, news.map { "${it.title} · ${dateText(it)}" })
        }
        return Result.success()
    }

    // Una por link: así no se avisa otra vez cuando el concierto aparece en la segunda agenda
    private fun Concert.matches(band: String) = urls.map { BandMatch(it, band) }

    private suspend fun bandsIn(concert: Concert, bands: List<String>): List<String> {
        val playing = bands.filter { BandMatcher.plays(concert, it) }
        if (playing.isNotEmpty() || concert.detail != null) return playing
        // Teloneros y festivales solo aparecen en la página del concierto; pausa para no cargar el sitio
        delay(1_000)
        val lineup = try {
            Agenda.detail(concert).lineup
        } catch (e: IOException) {
            return emptyList() // se vuelve a revisar la próxima semana
        }
        return bands.filter { band -> lineup.any { BandMatcher.mentions(it, band) } }
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled ya cubre el permiso
    private fun notify(title: String, lines: List<String>) {
        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Conciertos de tus bandas", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val openAgenda = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_AGENDA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(openAgenda)
            .setAutoCancel(true)
            .build()
        // Id distinto por aviso para no borrar uno anterior sin leer
        manager.notify((System.currentTimeMillis() / 1000).toInt(), notification)
    }

    companion object {
        private const val CHANNEL = "conciertos"
        private val ONLINE = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun scheduleWeekly(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "revision_semanal",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ConcertCheckWorker>(7, TimeUnit.DAYS).setConstraints(ONLINE).build()
            )
        }

        /** Tras agregar bandas; espera un minuto y reinicia la cuenta para revisar una sola vez si se agregan varias. */
        fun checkSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "revision_bandas",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ConcertCheckWorker>()
                    .setInitialDelay(1, TimeUnit.MINUTES).setConstraints(ONLINE).build()
            )
        }

        fun dateText(concert: Concert): String {
            val start = DateFormatter.formatDayMonth(concert.start)
            return if (concert.start == concert.end) start else "$start al ${DateFormatter.formatDayMonth(concert.end)}"
        }
    }
}
