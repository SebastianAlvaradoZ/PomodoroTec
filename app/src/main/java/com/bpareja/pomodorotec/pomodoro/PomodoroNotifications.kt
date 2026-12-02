package com.bpareja.pomodorotec.pomodoro

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color

/**
 * Centraliza la configuración de las notificaciones del Pomodoro.
 *
 * Se usan dos canales para que el usuario pueda configurarlos por separado
 * desde los ajustes del sistema:
 *  - Temporizador: notificación silenciosa con la cuenta regresiva y los controles.
 *  - Alertas: aviso con sonido y vibración cuando termina una fase.
 */
object PomodoroNotifications {

    const val CHANNEL_TIMER = "pomodoro_timer"
    const val CHANNEL_ALERTS = "pomodoro_alerts"
    private const val OLD_CHANNEL_ID = "pomodoro_channel"

    const val TIMER_NOTIFICATION_ID = 1
    const val ALERT_NOTIFICATION_ID = 2

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)

        val timerChannel = NotificationChannel(
            CHANNEL_TIMER,
            "Temporizador en curso",
            NotificationManager.IMPORTANCE_LOW // sin sonido ni ventana emergente
        ).apply {
            description = "Muestra la cuenta regresiva y los controles del pomodoro"
            setShowBadge(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "Cambios de fase",
            NotificationManager.IMPORTANCE_HIGH // sonido + aviso emergente
        ).apply {
            description = "Avisa cuando termina una sesión de concentración o de descanso"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 200, 300)
            enableLights(true)
            lightColor = Color.RED
        }

        manager.createNotificationChannels(listOf(timerChannel, alertsChannel))
        // El canal único del proyecto base ya no se usa
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
    }
}
