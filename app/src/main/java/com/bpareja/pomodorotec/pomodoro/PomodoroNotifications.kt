package com.bpareja.pomodorotec.pomodoro

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bpareja.pomodorotec.MainActivity
import com.bpareja.pomodorotec.PomodoroReceiver
import com.bpareja.pomodorotec.R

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

    // ------------------ NOTIFICACIÓN DEL TEMPORIZADOR ------------------

    /**
     * Notificación persistente que acompaña al usuario mientras corre el pomodoro.
     * El sistema dibuja la cuenta regresiva por sí mismo (cronómetro en modo countdown)
     * y la barra de progreso se actualiza en cada tick del CountDownTimer.
     */
    fun showTimer(context: Context, phase: Phase, remainingMs: Long, totalMs: Long) {
        val isFocus = phase == Phase.FOCUS
        val progress = if (totalMs > 0) (((totalMs - remainingMs) * 100) / totalMs).toInt() else 0

        val builder = NotificationCompat.Builder(context, CHANNEL_TIMER)
            .setSmallIcon(phaseIcon(phase))
            .setContentTitle(if (isFocus) "🎯 Concentración en curso" else "☕ Descanso en curso")
            .setContentText(if (isFocus) "Mantén el enfoque, vas muy bien" else "Despéjate: estira, respira y toma agua")
            .setSubText(if (isFocus) "Pomodoro" else "Pausa activa")
            // Cuenta regresiva en vivo dibujada por el sistema
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(System.currentTimeMillis() + remainingMs)
            .setShowWhen(true)
            .setProgress(100, progress, false)
            .setColor(phaseColor(phase))
            .setOngoing(true)          // no se puede descartar deslizando mientras corre
            .setOnlyAlertOnce(true)    // las actualizaciones no vuelven a sonar
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // visible en pantalla de bloqueo
            .setContentIntent(openAppIntent(context))
            .addAction(R.drawable.baseline_pause_circle_24, "Pausar", actionIntent(context, "PAUSE_TIMER", 1))
            .addAction(R.drawable.ic_resume, "Reanudar", actionIntent(context, "RESUME_TIMER", 2))
            .addAction(R.drawable.ic_stop, "Terminar", actionIntent(context, "END_TIMER", 4))

        if (!isFocus) {
            builder.addAction(R.drawable.ic_skip, "Saltar descanso", actionIntent(context, "SKIP_BREAK", 3))
        }

        notify(context, TIMER_NOTIFICATION_ID, builder)
    }

    // ------------------------- UTILIDADES -------------------------

    private fun phaseIcon(phase: Phase) =
        if (phase == Phase.FOCUS) R.drawable.baseline_center_focus_strong_24
        else R.drawable.baseline_free_breakfast_24

    private fun phaseColor(phase: Phase) =
        if (phase == Phase.FOCUS) Color.rgb(178, 34, 34) else Color.rgb(46, 139, 87)

    /** Al tocar la notificación se vuelve a la app sin crear otra actividad. */
    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        return PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /** Cada botón envía un broadcast a PomodoroReceiver con su acción. */
    private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, PomodoroReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    /** Publica la notificación solo si el usuario concedió el permiso. */
    private fun notify(context: Context, id: Int, builder: NotificationCompat.Builder) {
        if (ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            NotificationManagerCompat.from(context).notify(id, builder.build())
        }
    }
}
