package com.spacebachao.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings

/**
 * Android 12+ "Media management" special access. When the user turns it on, Android no longer shows the
 * "Allow Storage Compressor to modify / delete these files?" popup before each batch.
 */
object MediaAccess {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 31

    fun granted(ctx: Context): Boolean =
        supported && runCatching { MediaStore.canManageMedia(ctx) }.getOrDefault(false)

    /** Opens the Settings page with the switch for this app. */
    fun open(ctx: Context): Boolean {
        if (!supported) return false
        val intent = Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent) }.isSuccess
    }
}
