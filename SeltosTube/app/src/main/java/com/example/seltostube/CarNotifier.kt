package com.example.seltostube

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.notification.CarAppExtender
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Short alerts shown on the car screen as Android Auto notifications.
 * Falls back to a car-screen toast if notifications are turned off for the app.
 */
object CarNotifier {
    private const val CHANNEL = "car_alerts"
    private const val ID = 1
    private const val SHOW_FOR_MS = 6000L

    @SuppressLint("MissingPermission")   // checked in canNotify()
    fun show(carContext: CarContext, title: String, text: String) {
        val nm = NotificationManagerCompat.from(carContext)
        if (!canNotify(carContext, nm)) {
            CarToast.makeText(carContext, "$title. $text", CarToast.LENGTH_LONG).show()
            return
        }
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName("Car screen alerts")
                .build()
        )
        val notification = NotificationCompat.Builder(carContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText(text)
            .setTimeoutAfter(SHOW_FOR_MS)
            .extend(
                CarAppExtender.Builder()
                    .setContentTitle(title)
                    .setContentText(text)
                    .setImportance(NotificationManagerCompat.IMPORTANCE_HIGH)
                    .build()
            )
            .build()
        nm.notify(ID, notification)
    }

    private fun canNotify(carContext: CarContext, nm: NotificationManagerCompat): Boolean {
        if (!nm.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(carContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
}
