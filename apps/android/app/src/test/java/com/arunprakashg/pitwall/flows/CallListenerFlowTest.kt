package com.arunprakashg.pitwall.flows

import android.Manifest
import android.content.Context
import android.telephony.TelephonyManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.data.Settings
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * A call reaching the cluster on its own, with no phone-state broadcast: the bike service listens to
 * the telephone directly, so a ringing phone still shows up on the cluster.
 */
@RunWith(AndroidJUnit4::class)
class CallListenerFlowTest {

    @get:Rule(order = 0) val phone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_PHONE_STATE)
    @get:Rule(order = 1) val freshApp = FreshApp()

    private val context: Context get() = freshApp.context

    private fun phone(state: Int) = shadowOf(context.getSystemService(TelephonyManager::class.java)).setCallState(state)

    @After fun stop() {
        phone(TelephonyManager.CALL_STATE_IDLE)
        Thread.sleep(300)
        Calls.unwatch(context)
    }

    @Test fun ringingPhoneReachesTheClusterThroughTheServicesListener() {
        Settings(context).callsOnCluster = true
        Cluster.clearLog()
        Calls.watch(context)

        phone(TelephonyManager.CALL_STATE_RINGING)
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end && Cluster.sent.value.none { it.text.contains("Call", ignoreCase = true) }) {
            Thread.sleep(100)
        }
        assertTrue("the caller frame was sent: ${Cluster.sent.value.map { it.text }}",
            Cluster.sent.value.any { it.text.contains("Call", ignoreCase = true) })

        // The cluster hears that the call is over 3 seconds after it ends. The next flow must not see that frame.
        phone(TelephonyManager.CALL_STATE_IDLE)
        val settled = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < settled && Cluster.sent.value.none { "call idle" in it.text }) Thread.sleep(100)
        assertTrue("the end of the call was sent", Cluster.sent.value.any { "call idle" in it.text })
    }

    @Test fun theListenerSendsNothingOnceEveryCallSwitchIsOff() {
        Settings(context).callsOnCluster = true
        Calls.watch(context)
        Settings(context).callsOnCluster = false
        Cluster.clearLog()

        phone(TelephonyManager.CALL_STATE_RINGING)
        phone(TelephonyManager.CALL_STATE_OFFHOOK)
        Thread.sleep(1_000)
        assertTrue(Cluster.sent.value.map { it.text }.toString(), Cluster.sent.value.isEmpty())
    }
}
