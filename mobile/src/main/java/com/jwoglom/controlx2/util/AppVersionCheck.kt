package com.jwoglom.controlx2.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.pump.About
import com.jwoglom.controlx2.pump.Shade
import com.jwoglom.controlx2.pump.buildCard
import com.jwoglom.controlx2.pump.cards.MessageLook
import com.jwoglom.controlx2.pump.cards.ShortWords
import com.jwoglom.controlx2.pump.setMessage
import org.json.JSONObject
import timber.log.Timber

/** Where this fork publishes its releases. */
const val ReleasesUrl = "https://github.com/CosmicElectron/ControlX2-Neo-UI/releases"
private const val LatestReleaseUrl = "https://api.github.com/repos/CosmicElectron/ControlX2-Neo-UI/releases/latest"

/** What GitHub said about newer versions of this fork. */
sealed interface UpdateAnswer {
    data class Newer(val name: String, val page: String) : UpdateAnswer
    data object UpToDate : UpdateAnswer
    data object NoAnswer : UpdateAnswer
}

/** The releases are counted, and the count ends their name: "1.0.0-20261223-r7" is the seventh. */
internal fun releaseNumber(version: String): Int? = Regex("""-r(\d{1,6})$""").find(version.trim())?.groupValues?.get(1)?.toInt()

internal fun readRelease(release: JSONObject, installed: String): UpdateAnswer {
    val tag = release.optString("tag_name")
    val offered = releaseNumber(tag) ?: return UpdateAnswer.UpToDate
    val mine = releaseNumber(installed) ?: 0
    if (offered <= mine) return UpdateAnswer.UpToDate
    // Only a page of this fork is ever opened, whatever the answer says.
    val page = release.optString("html_url").takeIf { it.startsWith("$ReleasesUrl/") } ?: ReleasesUrl
    return UpdateAnswer.Newer(release.optString("name").ifBlank { tag }, page)
}

/** Asks GitHub for the newest release of this fork. The request says nothing about the phone, its owner or the pump. */
fun checkForUpdate(context: Context, onAnswer: (UpdateAnswer) -> Unit) {
    val request = object : JsonObjectRequest(
        Request.Method.GET, LatestReleaseUrl, null,
        { onAnswer(readRelease(it, AppVersionInfo(context).version)) },
        { error ->
            // 404: nothing has been released yet
            val nothingThere = error.networkResponse?.statusCode == 404
            Timber.i("update check: %s", error.networkResponse?.statusCode ?: error)
            onAnswer(if (nothingThere) UpdateAnswer.UpToDate else UpdateAnswer.NoAnswer)
        },
    ) {
        // Without this Android would add the model of the phone and its software.
        override fun getHeaders() = mapOf("User-Agent" to "ControlX2", "Accept" to "application/vnd.github+json")
    }
    VolleyQueue.getInstance(context).add(request)
}

/** Runs shortly after the service has started, if the user allows it, and speaks up only when there is something new. */
fun AppVersionCheck(context: Context) = checkForUpdate(context) { answer ->
    Timber.i("update check: %s", answer)
    if (answer is UpdateAnswer.Newer) notifyForUpdate(context, answer)
}

private fun notifyForUpdate(context: Context, update: UpdateAnswer.Newer) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel("ControlX2 App Updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
        description = "Tells you when there is a newer version of this app"
        setShowBadge(false)
    }
    manager.createNotificationChannel(channel)
    val open = PendingIntent.getActivity(
        context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(update.page)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    Shade.show(context, 100, updateNotification(context, channel.id, update, open))
}

internal fun updateNotification(context: Context, channel: String, update: UpdateAnswer.Newer, open: PendingIntent): Notification {
    val title = "A newer ControlX2 is out"
    val text = "${update.name}. Tap to see what is new."
    return NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.pump_notif_1d)
        .setColor(ContextCompat.getColor(context, R.color.accent))
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setMessage(context, MessageLook.UPDATE, title, text, ShortWords(title, update.name))
        .setContentIntent(open)
        .setAutoCancel(true)
        .buildCard(context, About.UPDATE)
}
