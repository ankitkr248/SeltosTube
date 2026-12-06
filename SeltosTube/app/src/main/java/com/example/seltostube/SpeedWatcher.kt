package com.example.seltostube

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.content.ContextCompat

/**
 * Watches the car's speed and reports whether the car is moving.
 *
 * Moving = faster than [MOVING_SPEED_MS]. After the car stops, it must stay stopped for
 * [STOPPED_DELAY_MS] before it counts as stopped again, so the picture doesn't flicker
 * in slow traffic.
 *
 * If the car or Android Auto can't report speed (old head unit, permission refused),
 * the lock stays off and a message says so on the car screen.
 */
class SpeedWatcher(
    private val carContext: CarContext,
    private val onMovingChanged: (Boolean) -> Unit,
) {
    companion object {
        const val PERMISSION = "com.google.android.gms.permission.CAR_SPEED"
        private const val MOVING_SPEED_MS = 0.5f      // about 2 km/h
        private const val STOPPED_DELAY_MS = 3000L
    }

    var isMoving = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private val markStopped = Runnable { setMoving(false) }

    private val listener = OnCarDataAvailableListener<Speed> { speed ->
        val value = speed.rawSpeedMetersPerSecond
            .takeIf { it.status == CarValue.STATUS_SUCCESS }?.value
            ?: speed.displaySpeedMetersPerSecond
                .takeIf { it.status == CarValue.STATUS_SUCCESS }?.value
            ?: return@OnCarDataAvailableListener
        onSpeed(kotlin.math.abs(value))
    }

    fun start() {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_3) {
            warn("This car can't report speed. Parked lock is off - watch only when parked.")
            return
        }
        if (ContextCompat.checkSelfPermission(carContext, PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            listen()
        } else {
            // Shows a permission prompt on the phone.
            carContext.requestPermissions(listOf(PERMISSION)) { granted, _ ->
                if (PERMISSION in granted) listen()
                else warn("Speed permission refused. Parked lock is off - watch only when parked.")
            }
        }
    }

    fun stop() {
        handler.removeCallbacks(markStopped)
        if (!listening) return
        listening = false
        try {
            carContext.getCarService(CarHardwareManager::class.java)
                .carInfo.removeSpeedListener(listener)
        } catch (_: Exception) {
        }
    }

    private fun listen() {
        try {
            carContext.getCarService(CarHardwareManager::class.java).carInfo
                .addSpeedListener(ContextCompat.getMainExecutor(carContext), listener)
            listening = true
        } catch (e: Exception) {
            warn("Couldn't read car speed. Parked lock is off - watch only when parked.")
        }
    }

    private fun onSpeed(metersPerSecond: Float) {
        if (metersPerSecond > MOVING_SPEED_MS) {
            handler.removeCallbacks(markStopped)
            setMoving(true)
        } else if (isMoving) {
            handler.removeCallbacks(markStopped)
            handler.postDelayed(markStopped, STOPPED_DELAY_MS)
        }
    }

    private fun setMoving(moving: Boolean) {
        if (moving == isMoving) return
        isMoving = moving
        onMovingChanged(moving)
    }

    private fun warn(text: String) {
        CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()
    }
}
