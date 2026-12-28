package com.arunprakashg.pitwall.alerts

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.ChainCare
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.surfaces.DeepLink

/** The chain reminder's two buttons. They work without opening the app, from the phone or the watch. */
class ChainActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        Bikes.follow(app)   // the app may have just been started for this, with nothing read yet
        when (intent.action) {
            ACTION_LUBED -> ChainCare.lubedNow(app)
            ACTION_AGAIN -> ChainCare.remindAgain(app)
        }
    }

    companion object {
        const val ACTION_LUBED = "com.arunprakashg.pitwall.CHAIN_LUBED"
        const val ACTION_AGAIN = "com.arunprakashg.pitwall.CHAIN_AGAIN"

        internal fun addTo(n: NotificationCompat.Builder, context: Context) {
            n.setContentIntent(DeepLink.pending(context, DeepLink.HEALTH))
                .addAction(0, "Lubed it", broadcast(context, ACTION_LUBED))
                .addAction(0, "Remind me in ${Units.distText(ChainCare.AGAIN_KM)}", broadcast(context, ACTION_AGAIN))
        }

        private fun broadcast(context: Context, what: String): PendingIntent = PendingIntent.getBroadcast(
            context, what.hashCode(), Intent(context, ChainActions::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
