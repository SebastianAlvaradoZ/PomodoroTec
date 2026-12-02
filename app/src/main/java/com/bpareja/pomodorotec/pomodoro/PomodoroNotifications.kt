package com.bpareja.pomodorotec.pomodoro

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    fun showTimer(
        context: Context,
        phase: Phase,
        remainingMs: Long,
        totalMs: Long,
        isRunning: Boolean
    ) {
        val isFocus = phase == Phase.FOCUS
        val phaseName = if (isFocus) "Concentración" else "Descanso"
        val progress = if (totalMs > 0) (((totalMs - remainingMs) * 100) / totalMs).toInt() else 0

        val builder = NotificationCompat.Builder(context, CHANNEL_TIMER)
            .setSmallIcon(phaseIcon(phase))
            .setSubText(if (isFocus) "Pomodoro" else "Pausa activa")
            .setProgress(100, progress, false)
            .setColor(phaseColor(phase))
            .setOnlyAlertOnce(true)    // las actualizaciones no vuelven a sonar
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // visible en pantalla de bloqueo
            .setContentIntent(openAppIntent(context))

        if (isRunning) {
            builder
                .setContentTitle(if (isFocus) "🎯 Concentración en curso" else "☕ Descanso en curso")
                .setContentText(if (isFocus) "Mantén el enfoque, vas muy bien" else "Despéjate: estira, respira y toma agua")
                // Cuenta regresiva en vivo dibujada por el sistema
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(System.currentTimeMillis() + remainingMs)
                .setShowWhen(true)
                .setOngoing(true) // no se puede descartar deslizando mientras corre
                .addAction(R.drawable.baseline_pause_circle_24, "Pausar", actionIntent(context, "PAUSE_TIMER", 1))
        } else {
            builder
                .setContentTitle("⏸ $phaseName en pausa")
                .setContentText("Quedan ${PomodoroViewModel.formatTime(remainingMs)}. Reanuda cuando estés listo.")
                .setShowWhen(false)
                .setOngoing(false) // en pausa el usuario puede descartarla
                .addAction(R.drawable.ic_resume, "Reanudar", actionIntent(context, "RESUME_TIMER", 2))
        }

        // Android muestra como máximo 3 botones: [Pausar | Reanudar], Terminar y Saltar descanso
        builder.addAction(R.drawable.ic_stop, "Terminar", actionIntent(context, "END_TIMER", 4))
        if (!isFocus) {
            builder.addAction(R.drawable.ic_skip, "Saltar descanso", actionIntent(context, "SKIP_BREAK", 3))
        }

        notify(context, TIMER_NOTIFICATION_ID, builder)
    }

    /** Quita todas las notificaciones del pomodoro (al terminar o reiniciar). */
    fun cancelAll(context: Context) {
        NotificationManagerCompat.from(context).apply {
            cancel(TIMER_NOTIFICATION_ID)
            cancel(ALERT_NOTIFICATION_ID)
        }
    }

    // ------------------ ALERTA DE FASE COMPLETADA ------------------

    /**
     * Aviso con sonido y vibración (canal de alertas) cuando termina una fase.
     * Felicita al usuario, le dice qué sigue y lleva la cuenta de pomodoros.
     */
    fun showPhaseFinished(context: Context, finishedPhase: Phase, completedPomodoros: Int) {
        val title: String
        val message: String
        val image: Int
        val nextPhase: Phase

        if (finishedPhase == Phase.FOCUS) {
            nextPhase = Phase.BREAK
            image = R.drawable.break_image
            if (completedPomodoros % 4 == 0) {
                title = "🏆 ¡$completedPomodoros pomodoros completados!"
                message = "Excelente racha. Aprovecha el descanso para alejarte de la pantalla."
            } else {
                title = "✅ ¡Pomodoro #$completedPomodoros completado!"
                message = "Buen trabajo. Tómate ${describeDuration(PomodoroViewModel.BREAK_TIME_MS)} de descanso."
            }
        } else {
            nextPhase = Phase.FOCUS
            image = R.drawable.focus_image
            title = "💪 ¡Se acabó el descanso!"
            message = "Hora de volver a concentrarte. Llevas $completedPomodoros " +
                    (if (completedPomodoros == 1) "pomodoro" else "pomodoros") + " en esta sesión."
        }

        val picture = BitmapFactory.decodeResource(context.resources, image)

        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(phaseIcon(nextPhase))
            .setContentTitle(title)
            .setContentText(message)
            .setLargeIcon(picture) // miniatura cuando está contraída
            .setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(picture)
                    .bigLargeIcon(null as Bitmap?) // al expandir solo se ve la imagen grande
                    .setSummaryText(message)
            )
            .setColor(phaseColor(nextPhase))
            .setPriority(NotificationCompat.PRIORITY_HIGH) // para Android 7 o menor
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)

        notify(context, ALERT_NOTIFICATION_ID, builder)
    }

    // ------------------------- UTILIDADES -------------------------

    private fun phaseIcon(phase: Phase) =
        if (phase == Phase.FOCUS) R.drawable.baseline_center_focus_strong_24
        else R.drawable.baseline_free_breakfast_24

    /** 300000 ms -> "5 minutos", 10000 ms -> "10 segundos" (modo prueba). */
    private fun describeDuration(millis: Long): String {
        val seconds = millis / 1000
        return if (seconds >= 60) "${seconds / 60} minutos" else "$seconds segundos"
    }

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
