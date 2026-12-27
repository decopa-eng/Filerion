package com.decopa.filerion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Explicit OS permission boundary for direct LAN sockets on target SDK 37.
 * The standard APK remains offline. No automatic request or connection. */
internal object LocalNetworkAccess {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    const val REQUEST = 7202

    fun candidate(context: Context): Boolean =
        context.packageName == "com.decopa.filerion.connecttest" &&
            context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED

    fun granted(context: Context): Boolean =
        candidate(context) && (Build.VERSION.SDK_INT < 37 ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED)

    fun needsRequest(context: Context): Boolean =
        candidate(context) && Build.VERSION.SDK_INT >= 37 && !granted(context)
}
