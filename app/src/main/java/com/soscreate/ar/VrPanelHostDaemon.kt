package com.soscreate.ar

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper

/**
 * Entry point launched by the phone's own ADB shell. This process runs as UID 2000
 * and hosts the trusted-display implementation already shipped inside AR Headset.
 */
object VrPanelHostDaemon {
    @JvmStatic
    fun main(args: Array<String>) {
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper()

        val systemContext = createSystemContext()
        val host = VrPanelHostService(systemContext)
        val extras = Bundle().apply {
            putBinder(VrBridgeProvider.EXTRA_BINDER, host.asBinder())
        }
        val authority = BuildConfig.APPLICATION_ID + ".vrbridge"
        val result = systemContext.contentResolver.call(
            Uri.parse("content://$authority"),
            VrBridgeProvider.METHOD_ATTACH,
            null,
            extras
        )
        check(result?.getBoolean(VrBridgeProvider.EXTRA_ATTACHED) == true) {
            "AR Headset did not accept the shell bridge Binder"
        }

        // Keep the Binder service process alive for the lifetime of the ADB shell bridge.
        Looper.loop()
    }

    private fun createSystemContext(): Context {
        val threadClass = Class.forName("android.app.ActivityThread")
        val thread = threadClass.getMethod("systemMain").invoke(null)
        return threadClass.getMethod("getSystemContext").invoke(thread) as Context
    }
}
