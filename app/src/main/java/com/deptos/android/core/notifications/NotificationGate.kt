package com.deptos.android.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object NotificationPolicy {
    const val ANDROID_13 = 33

    fun canNotify(sdkInt: Int, permissionGranted: Boolean, notificationsEnabled: Boolean): Boolean =
        if (sdkInt >= ANDROID_13) permissionGranted && notificationsEnabled else notificationsEnabled
}

object NotificationGate {
    const val CHANNEL_ID = "deptos_alerts"
    const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Recordatorios de Deptos",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Vencimientos de contratos y documentos, y conflictos de sincronización."
        }
        manager.createNotificationChannel(channel)
    }

    fun isPermissionGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= NotificationPolicy.ANDROID_13) {
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun canPost(context: Context): Boolean {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return NotificationPolicy.canNotify(Build.VERSION.SDK_INT, isPermissionGranted(context), enabled)
    }

    /** Devuelve `false` sin lanzar excepción si no hay permiso o el sistema rechaza el posteo. */
    fun notify(context: Context, id: Int, title: String, body: String): Boolean {
        if (!canPost(context)) return false
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
