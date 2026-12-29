package com.arunprakashg.pitwall.store

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/** This install as Google Play sees it. A build that didn't come from Play has no updates to offer and nothing to rate. */
object Play {
    /** Tests stand in for these two. */
    @Volatile var installer: (Context) -> String? = {
        runCatching { it.packageManager.getInstallSourceInfo(it.packageName).installingPackageName }.getOrNull()
    }
    @Volatile var installedAt: (Context) -> Long = { info(it).firstInstallTime }

    fun installedThis(context: Context) = installer(context) == "com.android.vending"

    fun version(context: Context): String = runCatching { info(context).versionName }.getOrNull() ?: "?"
    fun versionCode(context: Context): Long = info(context).longVersionCode

    private fun info(context: Context) =
        if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0)

    /** Twistgrip's page in Google Play, where the watch app installs from too. */
    fun openPage(context: Context) {
        val id = context.packageName.removeSuffix(".debug")
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))
        runCatching { context.startActivity(market) }.recoverCatching { context.startActivity(web) }
    }
}
