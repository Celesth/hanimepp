package moe.hanimepp

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** A website release stored locally so date checks never require a network call. */
data class UpcomingRelease(
    val key: String,
    val url: String,
    val title: String,
    val posterUrl: String,
    val releaseDate: String,
    val seriesTitle: String = "",
    val notify: Boolean = false,
    val notified: Boolean = false,
) {
    val localDate: LocalDate?
        get() = try {
            if (releaseDate.isBlank()) null else LocalDate.parse(releaseDate)
        } catch (_: DateTimeParseException) {
            null
        }
}

/**
 * Persists upcoming release dates and reminder choices. The release date is
 * stored alongside each entry; notification checks compare that stored date
 * with the device's local date and make no network request.
 */
class UpcomingStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("hanimepp_upcoming", Context.MODE_PRIVATE)

    fun load(): List<UpcomingRelease> {
        val raw = preferences.getString(KEY_RELEASES, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val key = item.optString("key", "")
                    val releaseDate = item.optString("releaseDate", "")
                    if (key.isBlank() || releaseDate.isBlank()) continue
                    add(
                        UpcomingRelease(
                            key = key,
                            url = item.optString("url", ""),
                            title = item.optString("title", ""),
                            posterUrl = item.optString("posterUrl", ""),
                            releaseDate = releaseDate,
                            seriesTitle = item.optString("seriesTitle", ""),
                            notify = item.optBoolean("notify", false),
                            notified = item.optBoolean("notified", false),
                        )
                    )
                }
            }.sortedWith(compareBy<UpcomingRelease> { it.releaseDate }.thenBy { it.title })
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Merges the latest Upcoming section cards while keeping reminder choices. */
    fun syncFromCards(cards: List<MediaCard>): List<UpcomingRelease> {
        val existing = load().associateBy { it.key }.toMutableMap()
        val merged = linkedMapOf<String, UpcomingRelease>()
        for (card in cards) {
            if (card.releaseDate.isBlank()) continue
            val key = card.upcomingKey()
            val previous = existing.remove(key)
            merged[key] = UpcomingRelease(
                key = key,
                url = card.url,
                title = card.title,
                posterUrl = card.posterUrl,
                releaseDate = card.releaseDate,
                seriesTitle = card.seriesTitle,
                notify = previous?.notify ?: false,
                notified = previous?.notified ?: false,
            )
        }
        // Keep reminder-enabled entries that may temporarily drop off the feed
        // until they have been delivered or the user turns them off.
        for (previous in existing.values) {
            if (previous.notify && !previous.notified) {
                merged.putIfAbsent(previous.key, previous)
            }
        }
        val result = merged.values.sortedWith(
            compareBy<UpcomingRelease> { it.releaseDate }.thenBy { it.title }
        )
        save(result)
        return result
    }

    fun setNotify(card: MediaCard, enabled: Boolean): List<UpcomingRelease> {
        val key = card.upcomingKey()
        val releases = load().toMutableList()
        val index = releases.indexOfFirst { it.key == key }
        val updated = if (index >= 0) {
            releases[index].copy(
                title = card.title.ifBlank { releases[index].title },
                posterUrl = card.posterUrl.ifBlank { releases[index].posterUrl },
                seriesTitle = card.seriesTitle.ifBlank { releases[index].seriesTitle },
                releaseDate = card.releaseDate.ifBlank { releases[index].releaseDate },
                notify = enabled,
                notified = if (enabled) false else releases[index].notified,
            )
        } else {
            UpcomingRelease(
                key = key,
                url = card.url,
                title = card.title,
                posterUrl = card.posterUrl,
                releaseDate = card.releaseDate,
                seriesTitle = card.seriesTitle,
                notify = enabled,
                notified = false,
            )
        }
        if (index >= 0) {
            releases[index] = updated
        } else {
            releases.add(updated)
        }
        val result = releases.sortedWith(
            compareBy<UpcomingRelease> { it.releaseDate }.thenBy { it.title }
        )
        save(result)
        return result
    }

    fun markNotified(key: String) {
        val releases = load().map { release ->
            if (release.key == key) release.copy(notified = true) else release
        }
        save(releases)
    }

    fun pendingNotificationsDue(today: LocalDate = LocalDate.now()): List<UpcomingRelease> =
        load().filter { release ->
            val date = release.localDate
            release.notify && !release.notified && date != null && !today.isBefore(date)
        }

    private fun save(releases: List<UpcomingRelease>) {
        val array = JSONArray()
        for (release in releases) {
            array.put(
                JSONObject()
                    .put("key", release.key)
                    .put("url", release.url)
                    .put("title", release.title)
                    .put("posterUrl", release.posterUrl)
                    .put("releaseDate", release.releaseDate)
                    .put("seriesTitle", release.seriesTitle)
                    .put("notify", release.notify)
                    .put("notified", release.notified)
            )
        }
        preferences.edit().putString(KEY_RELEASES, array.toString()).apply()
    }

    companion object {
        private const val KEY_RELEASES = "releases"
    }
}

/** Schedules local release-day alarms and delivers notifications with no network. */
object ReleaseScheduler {
    const val CHANNEL_ID = "release_reminders"
    private const val ACTION_RELEASE_DUE = "moe.hanimepp.action.RELEASE_DUE"
    private const val EXTRA_KEY = "release_key"

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID) == null
        ) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Release reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifies you on the local date an upcoming release is scheduled."
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun schedule(context: Context, release: UpcomingRelease) {
        val date = release.localDate ?: return
        if (!release.notify || release.notified) {
            cancel(context, release.key)
            return
        }
        val today = LocalDate.now()
        if (date.isBefore(today)) {
            cancel(context, release.key)
            return
        }
        val targetAt = date.atTime(9, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val triggerAt = if (targetAt > System.currentTimeMillis()) {
            targetAt
        } else {
            System.currentTimeMillis() + 1_500L
        }
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = alarmPendingIntent(context, release.key, create = true)!!
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                pendingIntent,
            )
            DebugLog.log("ReleaseScheduler", "Scheduled ${release.key} for ${release.releaseDate}")
        } catch (error: SecurityException) {
            DebugLog.log("ReleaseScheduler", "Could not schedule reminder: ${error.message}")
        }
    }

    fun cancel(context: Context, key: String) {
        val pendingIntent = alarmPendingIntent(context, key, create = false) ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    fun rescheduleAll(context: Context, releases: List<UpcomingRelease> = UpcomingStore(context).load()) {
        val today = LocalDate.now()
        for (release in releases) {
            val date = release.localDate
            if (release.notify && !release.notified && date != null && !date.isBefore(today)) {
                schedule(context, release)
            } else {
                cancel(context, release.key)
            }
        }
    }

    /**
     * Compares stored release dates with the local date. Safe to call on every
     * app resume and from alarms/boot; it never touches the network.
     */
    @SuppressLint("MissingPermission")
    fun checkDue(context: Context) {
        ensureChannel(context)
        val store = UpcomingStore(context)
        val due = store.pendingNotificationsDue()
        if (due.isEmpty()) return
        if (!hasNotificationPermission(context)) {
            DebugLog.log("ReleaseScheduler", "Notification permission missing; ${due.size} reminder(s) waiting")
            return
        }
        val manager = NotificationManagerCompat.from(context)
        for (release in due) {
            val todayText = LocalDate.now().toString()
            val title = if (release.releaseDate == todayText) {
                "Released today: ${release.title}"
            } else {
                "Now available: ${release.title}"
            }
            val body = buildList {
                if (release.seriesTitle.isNotBlank()) add(release.seriesTitle)
                add("Release date: ${release.releaseDate}")
            }.joinToString(" · ")
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                release.key.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(openPendingIntent)
                .setAutoCancel(true)
                .build()
            try {
                manager.notify(release.key.hashCode(), notification)
                store.markNotified(release.key)
                cancel(context, release.key)
                DebugLog.log("ReleaseScheduler", "Notified for ${release.key}")
            } catch (error: SecurityException) {
                DebugLog.log("ReleaseScheduler", "Could not post notification: ${error.message}")
            }
        }
    }

    private fun alarmPendingIntent(context: Context, key: String, create: Boolean): PendingIntent? {
        val intent = Intent(context, ReleaseNotificationReceiver::class.java).apply {
            action = ACTION_RELEASE_DUE
            putExtra(EXTRA_KEY, key)
        }
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, key.hashCode(), intent, flags)
    }
}

class ReleaseNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ReleaseScheduler.checkDue(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ReleaseScheduler.checkDue(context)
        ReleaseScheduler.rescheduleAll(context)
    }
}
