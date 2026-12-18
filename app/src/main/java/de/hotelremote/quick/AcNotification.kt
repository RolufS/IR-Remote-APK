package de.hotelremote.quick

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.hotelremote.R
import de.hotelremote.data.SavedRemote
import de.hotelremote.data.acTempText
import de.hotelremote.sleeptimer.AndroidSleepTimerNotifier
import de.hotelremote.ui.AcRules
import de.hotelremote.ui.AcView
import de.hotelremote.ui.ac.fanName
import de.hotelremote.ui.ac.modeName
import de.hotelremote.ui.ac.swingName

/**
 * Klimaanlage auf dem Sperrbildschirm: eigene dauerhafte, stille Benachrichtigung neben der des Fernsehers
 * ([QuickNotification]) mit Temperatur, Ein/Aus, −/+ und Lüfter, aufgezogen auch Modus und Swing. Sie gehört zum zuletzt
 * benutzten Raum und erscheint nur, wenn dieser eine Klimaanlage hat. Die Tasten senden per Broadcast ohne Entsperren.
 */
class AcNotification(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun update(remote: SavedRemote?, prefs: QuickPrefs) {
        val view = if (prefs.lockAc && AndroidSleepTimerNotifier.canPostNotifications(context)) remote?.let(::viewOf) else null
        if (view == null) manager.cancel(ID) else show(remote!!, view)
    }

    /** null ohne Klimaanlage oder mit unlesbaren Kommandos. */
    private fun viewOf(remote: SavedRemote): AcView? {
        val ac = remote.ac ?: return null
        return runCatching { AcRules.view(ac.decodeCodes(), ac) }.getOrNull()?.takeIf { it.modes.isNotEmpty() }
    }

    @SuppressLint("MissingPermission") // geprüft mit canPostNotifications()
    private fun show(remote: SavedRemote, view: AcView) {
        ensureQuickChannel(context)
        val n = NotificationCompat.Builder(context, QuickNotification.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ac)
            .setContentTitle(context.getString(R.string.wiz_device_ac))
            .setSubText(remote.title)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(RemoteViews(context.packageName, R.layout.notification_ac).apply { bind(remote.id, view, big = false) })
            .setCustomBigContentView(RemoteViews(context.packageName, R.layout.notification_ac_big).apply { bind(remote.id, view, big = true) })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent(context))
            .build()
        try {
            manager.notify(ID, n)
        } catch (e: SecurityException) {
            // Erlaubnis gerade entzogen: keine Steuerung auf dem Sperrbildschirm.
        }
    }

    private fun RemoteViews.bind(roomId: String, v: AcView, big: Boolean) {
        val mode = name(v.state.mode, ::modeName)
        val fan = name(v.state.fan, ::fanName)
        setTextViewText(R.id.ac_temp, acTempText(v.state.temp, v.fahrenheit))
        setTextViewText(R.id.ac_status, if (v.state.power) mode else context.getString(R.string.ac_power_off))
        setInt(R.id.ac_cooler, "setImageAlpha", if (v.canCooler) 255 else DIMMED)
        setInt(R.id.ac_warmer, "setImageAlpha", if (v.canWarmer) 255 else DIMMED)
        setContentDescription(R.id.ac_fan, "${context.getString(R.string.ac_fan)}: $fan")
        if (big) {
            setImageViewResource(R.id.ac_mode_icon, modeDrawable(v.state.mode))
            setContentDescription(R.id.ac_mode, "${context.getString(R.string.ac_mode)}: $mode")
            setTextViewText(R.id.ac_mode_label, mode)
            setTextViewText(R.id.ac_fan_label, fan)
            val swing = v.state.swing?.takeIf { v.swings.isNotEmpty() }?.let { name(it, ::swingName) }
            setViewVisibility(R.id.ac_swing, if (swing != null) View.VISIBLE else View.GONE)
            if (swing != null) {
                setTextViewText(R.id.ac_swing_label, swing)
                setContentDescription(R.id.ac_swing, "${context.getString(R.string.ac_swing)}: $swing")
            }
        }
        for ((id, key) in AC_KEYS) {
            if (key in BIG_ONLY && !big) continue
            setOnClickPendingIntent(id, AcControlReceiver.pendingIntent(context, roomId, key))
        }
    }

    private fun name(raw: String, res: (String) -> Int?): String = res(raw)?.let(context::getString) ?: raw

    companion object {
        /** 1 und 2 Sleep-Timer, 3 Schnellsteuerung, 4 Klima-Automatik. */
        const val ID = 5
        private const val DIMMED = 90
    }
}

/** Tasten, die nur die aufgezogene Ansicht hat. */
internal val BIG_ONLY = setOf(AcKey.MODE, AcKey.SWING)

/** Ansicht und Taste in notification_ac.xml und notification_ac_big.xml ([BIG_ONLY] nur dort). */
internal val AC_KEYS: List<Pair<Int, AcKey>> = listOf(
    R.id.ac_power to AcKey.POWER,
    R.id.ac_cooler to AcKey.COOLER,
    R.id.ac_warmer to AcKey.WARMER,
    R.id.ac_mode to AcKey.MODE,
    R.id.ac_fan to AcKey.FAN,
    R.id.ac_swing to AcKey.SWING,
)

/** Wie `modeIcon` der App, als Drawable für RemoteViews. */
@DrawableRes
internal fun modeDrawable(raw: String): Int = when (raw.trim().lowercase()) {
    "cool" -> R.drawable.ic_stat_ac
    "heat" -> R.drawable.ic_ac_heat
    "dry" -> R.drawable.ic_ac_dry
    "fan_only", "fan" -> R.drawable.ic_ac_fan
    "auto" -> R.drawable.ic_ac_auto
    "heat_cool" -> R.drawable.ic_ac_heat_cool
    else -> R.drawable.ic_ac_mode
}
