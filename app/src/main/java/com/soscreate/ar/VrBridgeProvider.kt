package com.soscreate.ar

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process

/**
 * Receives the shell-UID bridge Binder from the in-app ADB bootstrap.
 * Only Android's ADB shell user (UID 2000) may attach a bridge.
 */
class VrBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_ATTACH) return super.call(method, arg, extras)
        if (Binder.getCallingUid() != Process.SHELL_UID) {
            throw SecurityException("Only the Android ADB shell may attach the VR bridge")
        }
        val candidate = extras?.getBinder(EXTRA_BINDER)
            ?: throw IllegalArgumentException("Missing bridge Binder")
        if (!candidate.isBinderAlive) {
            throw IllegalStateException("The supplied VR bridge Binder is already dead")
        }

        synchronized(lock) {
            hostBinder?.let { old ->
                runCatching { old.unlinkToDeath(deathRecipient, 0) }
            }
            hostBinder = candidate
            runCatching { candidate.linkToDeath(deathRecipient, 0) }
        }
        return Bundle().apply { putBoolean(EXTRA_ATTACHED, true) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val METHOD_ATTACH = "attach_shell_bridge"
        const val EXTRA_BINDER = "ar_vr_bridge_binder"
        const val EXTRA_ATTACHED = "ar_vr_bridge_attached"

        private val lock = Any()
        @Volatile private var hostBinder: IBinder? = null
        private val deathRecipient = IBinder.DeathRecipient {
            synchronized(lock) { hostBinder = null }
        }

        fun currentBinder(): IBinder? =
            hostBinder?.takeIf { it.isBinderAlive }
    }
}
