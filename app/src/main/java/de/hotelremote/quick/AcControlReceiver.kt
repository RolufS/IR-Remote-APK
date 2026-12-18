package de.hotelremote.quick

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Tasten der Klima-Benachrichtigung (nicht exportiert, nur über eigene PendingIntents). Sendet direkt im Receiver: ein
 * Klima-Telegramm dauert höchstens einige hundert Millisekunden. Schnelle Drücke stellt Android nacheinander zu.
 */
class AcControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PRESS) return
        val roomId = intent.getStringExtra(EXTRA_ROOM) ?: return
        val key = AcKey.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KEY) } ?: return
        val result = AcControls.press(context, roomId, key)
        QuickControls.refreshAc(context)
        if (result != null) reportQuickResult(context, result)
    }

    companion object {
        const val ACTION_PRESS = "de.hotelremote.action.AC_PRESS"
        private const val EXTRA_ROOM = "ac_room"
        private const val EXTRA_KEY = "ac_key"

        /** Der Raum steht im Intent: gesendet wird an die Klimaanlage, die die Benachrichtigung gerade zeigt. */
        fun intent(context: Context, roomId: String, key: AcKey): Intent =
            Intent(context, AcControlReceiver::class.java)
                .setAction(ACTION_PRESS)
                .setData(Uri.parse("hotelremote://ac/${key.name}"))
                .putExtra(EXTRA_ROOM, roomId)
                .putExtra(EXTRA_KEY, key.name)

        fun pendingIntent(context: Context, roomId: String, key: AcKey): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            intent(context, roomId, key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
