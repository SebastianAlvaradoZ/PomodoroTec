package com.bpareja.pomodorotec.pomodoro

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.CountDownTimer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.bpareja.pomodorotec.utils.DataSyncManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName

enum class Phase {
    FOCUS, BREAK
}

class PomodoroViewModel(application: Application) : AndroidViewModel(application) {
    init {
        instance = this
    }
    // Singleton para acceder al ViewModel desde el BroadcastReceiver
    companion object {
        internal var instance: PomodoroViewModel? = null

        // Modo prueba: true = tiempos cortos para grabar/demostrar
        private const val TEST_MODE = true
        val FOCUS_TIME_MS: Long = if (TEST_MODE) 15_000L else 25 * 60 * 1000L
        val BREAK_TIME_MS: Long = if (TEST_MODE) 10_000L else 5 * 60 * 1000L

        fun formatTime(millis: Long): String {
            val totalSeconds = millis / 1000
            return String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60)
        }

        fun skipBreak() {
            instance?.startFocusSession()  // Saltar el descanso y comenzar sesión de concentración
        }
    }

    private val context = getApplication<Application>().applicationContext

    // Estados observables (LiveData)
    private val _timeLeft = MutableLiveData(formatTime(FOCUS_TIME_MS)) // Tiempo mostrado en UI
    val timeLeft: LiveData<String> = _timeLeft

    private val _isRunning = MutableLiveData(false) // Estado del timer
    val isRunning: LiveData<Boolean> = _isRunning

    private val _currentPhase = MutableLiveData(Phase.FOCUS)// Fase actual
    val currentPhase: LiveData<Phase> = _currentPhase

    private val _isSkipBreakButtonVisible = MutableLiveData(false)// Visibilidad botón saltar
    val isSkipBreakButtonVisible: LiveData<Boolean> = _isSkipBreakButtonVisible

    private val _progress = MutableLiveData(0f) // Progreso (0-1)
    val progress: LiveData<Float> = _progress

    private val _completedPomodoros = MutableLiveData(0) // Pomodoros completados en la sesión
    val completedPomodoros: LiveData<Int> = _completedPomodoros

    // Variables de control del timer
    private var countDownTimer: CountDownTimer? = null

    private var totalTimeInMillis: Long = FOCUS_TIME_MS // Tiempo total de la fase actual
    private var timeRemainingInMillis: Long = FOCUS_TIME_MS // Tiempo inicial para FOCUS

    // ----------- FUNCIONES PRINCIPALES ------------

    fun startFocusSession() {
        countDownTimer?.cancel()
        _currentPhase.value = Phase.FOCUS
        timeRemainingInMillis = FOCUS_TIME_MS
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = formatTime(FOCUS_TIME_MS)
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = false
        startTimer()
    }

    private fun startBreakSession() {
        _currentPhase.value = Phase.BREAK
        timeRemainingInMillis = BREAK_TIME_MS
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = formatTime(BREAK_TIME_MS)
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = true
        startTimer()
    }

    fun startTimer() {
        countDownTimer?.cancel()
        _isRunning.value = true

        countDownTimer = object : CountDownTimer(timeRemainingInMillis, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                timeRemainingInMillis = millisUntilFinished
                val minutes = (millisUntilFinished / 1000) / 60
                val seconds = (millisUntilFinished / 1000) % 60
                _timeLeft.value = String.format("%02d:%02d", minutes, seconds)
                val progress = 1f - (millisUntilFinished.toFloat() / totalTimeInMillis.toFloat())
                _progress.value = progress

                // ----------- GUARDAR DATOS PARA EL WIDGET -------------
                updateWidgetData()

                // ----------- ACTUALIZAR NOTIFICACIÓN EN CURSO -------------
                updateTimerNotification()
            }
            override fun onFinish() {
                _isRunning.value = false
                _progress.value = 1f
                when (_currentPhase.value) {
                    Phase.FOCUS -> {
                        val completed = (_completedPomodoros.value ?: 0) + 1
                        _completedPomodoros.value = completed
                        PomodoroNotifications.showPhaseFinished(context, Phase.FOCUS, completed)
                        startBreakSession()
                    }
                    Phase.BREAK -> {
                        PomodoroNotifications.showPhaseFinished(
                            context, Phase.BREAK, _completedPomodoros.value ?: 0
                        )
                        startFocusSession()
                    }
                    null -> {}
                }
            }
        }.start()
        updateTimerNotification()
    }

    fun updateDurations(sessionDuration: Int, breakDuration: Int) {
        DataSyncManager.sendPomodoroData(
            context = getApplication(),
            sessionDuration = sessionDuration,
            breakDuration = breakDuration
        )
    }

    fun updateTimerData() {
        DataSyncManager.sendPomodoroData(
            context = getApplication(),
            sessionDuration = 25,
            breakDuration = 5
        )
    }

    fun pauseTimer() {
        countDownTimer?.cancel()
        _isRunning.value = false
        updateTimerNotification() // muestra el estado "en pausa" con el botón Reanudar
    }

    fun resetTimer() {
        countDownTimer?.cancel()
        _isRunning.value = false
        _currentPhase.value = Phase.FOCUS
        timeRemainingInMillis = FOCUS_TIME_MS
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = formatTime(FOCUS_TIME_MS)
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = false
        _completedPomodoros.value = 0
        PomodoroNotifications.cancelAll(context) // al terminar no deben quedar notificaciones
        updateWidgetData()
    }

    // ----------- NOTIFICACIÓN DEL TEMPORIZADOR -----------

    private fun updateTimerNotification() {
        PomodoroNotifications.showTimer(
            context,
            _currentPhase.value ?: Phase.FOCUS,
            timeRemainingInMillis,
            totalTimeInMillis,
            _isRunning.value == true
        )
    }

    // -------------- ACTUALIZACIÓN DE WIDGET -----------------

    private fun updateWidgetData() {
        // Guarda datos en SharedPreferences
        val prefs = context.getSharedPreferences("pomodoro_prefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString("phase", _currentPhase.value?.let { if (it == Phase.FOCUS) "Concentración" else "Descanso" } ?: "Concentración")
            putString("timeLeft", _timeLeft.value ?: formatTime(FOCUS_TIME_MS))
            putInt("progress", ((1f - (timeRemainingInMillis.toFloat() / totalTimeInMillis.toFloat())) * 100).toInt())
            apply()
        }
        // Fuerza actualización de widget
        val intent = Intent(context, com.bpareja.pomodorotec.PomodoroWidgetProvider::class.java)
        intent.action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
        val ids = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, com.bpareja.pomodorotec.PomodoroWidgetProvider::class.java))
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        context.sendBroadcast(intent)
    }
}
