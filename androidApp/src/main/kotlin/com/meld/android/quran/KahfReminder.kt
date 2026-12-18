package com.meld.android.quran

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.meld.quran.Quran
import com.metrolist.android.MainActivity
import com.metrolist.android.R
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.android.playback.voiceSearchRequest
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.meld_kahf_notification_text
import com.metrolist.shared.generated.resources.meld_kahf_notification_title
import com.metrolist.shared.generated.resources.meld_reminders_channel
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.io.File
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Omar Music: on Friday, a reminder to listen to Surat Al-Kahf. A background check runs a few times a day; the first
 * one on a Friday between [FROM_HOUR] and [UNTIL_HOUR] shows the reminder, once that day. Tapping it plays a
 * downloaded recitation of the surah, or else finds one online.
 */
internal object KahfReminder {
    const val ACTION_PLAY = "com.meld.app.action.PLAY_KAHF"

    // The surah's Arabic name, searched for as it is when no recitation is downloaded.
    private const val KAHF_QUERY = "سورة الكهف"
    private const val WORK = "meldKahfReminder"
    private const val CHANNEL = "meld_reminders"
    private const val NOTIFICATION_ID = 0x4b61
    private const val FROM_HOUR = 8
    private const val UNTIL_HOUR = 20
    private const val CHECK_HOURS = 3L

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<KahfReminderWorker>(CHECK_HOURS, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    internal suspend fun check(context: Context) {
        val settings = Settings.shared
        if (!settings.meldKahfReminder) return
        val now = Calendar.getInstance()
        if (now.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY) return
        if (now.get(Calendar.HOUR_OF_DAY) !in FROM_HOUR until UNTIL_HOUR) return
        val today = "${now.get(Calendar.YEAR)}-${now.get(Calendar.DAY_OF_YEAR)}"
        if (settings.meldKahfReminderLast == today) return
        if (show(context)) settings.meldKahfReminderLast = today
    }

    private suspend fun show(context: Context): Boolean {
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(Res.string.meld_reminders_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val open =
            PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                Intent(context, MainActivity::class.java).setAction(ACTION_PLAY),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(Res.string.meld_kahf_notification_title))
                .setContentText(getString(Res.string.meld_kahf_notification_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        return try {
            notifications.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** Plays the downloaded recitation of Al-Kahf heard most recently, or the best one found online. */
    suspend fun play(
        database: MusicDatabase,
        playerConnection: PlayerConnection,
    ) {
        val song =
            withContext(Dispatchers.IO) {
                val dao = database.dao()
                val downloads =
                    dao
                        .cachedAudioByKind(KIND_DOWNLOAD)
                        .first()
                        .filter { File(it.filePath).let { file -> file.exists() && file.length() > 0L } }
                        .sortedByDescending { it.lastAccessedAt }
                val songs = dao.getSongsByIds(downloads.map { it.songId }).associateBy { it.id }
                downloads.firstNotNullOfOrNull { entry -> songs[entry.songId]?.toSongItem()?.takeIf(Quran::isAlKahf) }
            }
        if (song != null) {
            playerConnection.playQueue(listOf(song))
        } else {
            playerConnection.playFromSearch(voiceSearchRequest(KAHF_QUERY, null))
        }
    }
}

internal class KahfReminderWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        KahfReminder.check(applicationContext)
        return Result.success()
    }
}
