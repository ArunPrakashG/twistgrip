package com.arunprakashg.pitwall.flows

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.PhoneStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.CellSignalStrengthLteBuilder
import org.robolectric.shadows.SignalStrengthBuilder

/** The phone's battery and signal icons on the cluster follow the phone. */
@RunWith(AndroidJUnit4::class)
class PhoneStatusFlowTest {

    @get:Rule val freshApp = FreshApp()

    private val context: Context get() = freshApp.context

    /** Signal bars and battery step, as the next keep-alive carries them. */
    private fun told(): Pair<Int, Int> {
        shadowOf(Looper.getMainLooper()).idle()
        return Cluster.statusFrame()[2].toInt().let { (it shr 4) to (it and 0x0F) }
    }

    @Suppress("DEPRECATION")
    private fun battery(pct: Int) = context.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, pct).putExtra(BatteryManager.EXTRA_SCALE, 100),
    )

    private fun signal(rsrp: Int?) = shadowOf(context.getSystemService(TelephonyManager::class.java)).setSignalStrength(
        SignalStrengthBuilder.newBuilder().apply {
            if (rsrp != null) setCellSignalStrengths(listOf(CellSignalStrengthLteBuilder.newBuilder().setRsrp(rsrp).build()))
        }.build(),
    )

    @After fun stop() = PhoneStatus.unwatch(context)

    @Test fun theBikeIsToldThePhonesBatteryAndSignal() {
        battery(73)
        PhoneStatus.watch(context)
        assertEquals("known from the start", 4, told().second)
        for ((pct, step) in listOf(100 to 5, 80 to 5, 79 to 4, 59 to 3, 39 to 2, 19 to 1, 9 to 0)) {
            battery(pct)
            assertEquals("$pct%", step, told().second)
        }
        signal(-80)
        assertEquals("a strong signal", 4, told().first)
        signal(null)
        assertEquals("flight mode", 0 to 0, told())
        PhoneStatus.unwatch(context)
        battery(100)
        assertEquals("nothing is heard once the service stops", 0, told().second)
    }
}
