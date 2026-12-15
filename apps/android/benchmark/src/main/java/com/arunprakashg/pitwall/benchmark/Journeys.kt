package com.arunprakashg.pitwall.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

const val PACKAGE = "com.arunprakashg.twistgrip"
private const val WAIT_MS = 10_000L

/** First launch skips the permission prompts so every run starts on the garage. */
fun MacrobenchmarkScope.grantPermissions() {
    for (p in listOf("BLUETOOTH_CONNECT", "POST_NOTIFICATIONS", "ACCESS_FINE_LOCATION")) {
        device.executeShellCommand("pm grant $PACKAGE android.permission.$p")
    }
}

fun MacrobenchmarkScope.waitForGarage() {
    check(device.wait(Until.hasObject(By.res("garage")), WAIT_MS)) { "Garage never showed" }
}

/** Garage → demo bike on → cockpit with live numbers → back to the garage. */
fun MacrobenchmarkScope.demoRideJourney() {
    waitForGarage()
    // The Garage offers the demo only while it is off, below the last ride; once on, its banner stops it.
    if (!device.hasObject(By.res("demo-toggle"))) device.findObject(By.res("garage")).scroll(Direction.DOWN, 1f)
    device.findObject(By.res("demo-toggle"))?.click()
    device.findObject(By.res("garage")).scroll(Direction.UP, 1f)
    device.findObject(By.res("ride-status")).click()
    check(device.wait(Until.hasObject(By.res("cockpit")), WAIT_MS)) { "Cockpit never showed" }
    device.waitForIdle()
    Thread.sleep(2_000)   // let the rev bar and speed run through a few frames
    device.pressBack()
    waitForGarage()
}
