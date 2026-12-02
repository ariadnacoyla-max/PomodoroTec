package com.bpareja.pomodorotec.pomodoro

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.Color
import android.media.RingtoneManager
import android.os.CountDownTimer
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.bpareja.pomodorotec.MainActivity
import com.bpareja.pomodorotec.PomodoroReceiver
import com.bpareja.pomodorotec.R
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
        fun skipBreak() {
            instance?.startFocusSession()  // Saltar el descanso y comenzar sesión de concentración
        }
    }

    private val context = getApplication<Application>().applicationContext

    // Estados observables (LiveData)
    private val _timeLeft = MutableLiveData("00:10") // Tiempo mostrado en UI
    val timeLeft: LiveData<String> = _timeLeft

    private val _isRunning = MutableLiveData(false) // Estado del timer
    val isRunning: LiveData<Boolean> = _isRunning

    private val _currentPhase = MutableLiveData(Phase.FOCUS)// Fase actual
    val currentPhase: LiveData<Phase> = _currentPhase

    private val _isSkipBreakButtonVisible = MutableLiveData(false)// Visibilidad botón saltar
    val isSkipBreakButtonVisible: LiveData<Boolean> = _isSkipBreakButtonVisible

    private val _progress = MutableLiveData(0f) // Progreso (0-1)
    val progress: LiveData<Float> = _progress

    // Variables de control del timer
    private var countDownTimer: CountDownTimer? = null

    private var totalTimeInMillis: Long = 10 * 1000L // Tiempo total (10 segundos)
    private var timeRemainingInMillis: Long =10 * 1000L  // Tiempo inicial para FOCUS

    // ----------- FUNCIONES PRINCIPALES ------------

    fun startFocusSession() {
        countDownTimer?.cancel()
        _currentPhase.value = Phase.FOCUS
        timeRemainingInMillis = 10 * 1000L
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = "00:10"
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = false
        showNotification("Inicio de Concentración", "La sesión de concentración ha comenzado.")
        startTimer()
    }

    private fun startBreakSession() {
        _currentPhase.value = Phase.BREAK
        timeRemainingInMillis = 5 * 1000L
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = "00:05"
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = true
        showNotification("Inicio de Descanso", "La sesión de descanso ha comenzado.")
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
            }
            override fun onFinish() {
                _isRunning.value = false
                _progress.value = 1f
                when (_currentPhase.value) {
                    Phase.FOCUS -> startBreakSession()
                    Phase.BREAK -> startFocusSession()
                    null -> {}
                }
            }
        }.start()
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
        // Actualizar notificación si quieres aquí
    }

    fun resetTimer() {
        countDownTimer?.cancel()
        _isRunning.value = false
        _currentPhase.value = Phase.FOCUS
        timeRemainingInMillis = 10 * 1000L
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = "00:10"
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = false
        // Actualizar widget aquí también si quieres
        updateWidgetData()
    }

    // -------------- ACTUALIZACIÓN DE WIDGET -----------------

    private fun updateWidgetData() {
        // Guarda datos en SharedPreferences
        val prefs = context.getSharedPreferences("pomodoro_prefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString("phase", _currentPhase.value?.let { if (it == Phase.FOCUS) "Concentración" else "Descanso" } ?: "Concentración")
            putString("timeLeft", _timeLeft.value ?: "00:10")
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

    // ----------------- NOTIFICACIÓN AVANZADA ------------------------

    // Ilustración propia para la notificación, sin recursos externos.
    private fun createNotificationArtwork(isFocus: Boolean, duration: String): Bitmap {
        val bitmap = Bitmap.createBitmap(720, 360, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val startColor = Color.parseColor(if (isFocus) "#4C1D95" else "#065F46")
        val endColor = Color.parseColor(if (isFocus) "#8B5CF6" else "#14B8A6")
        paint.shader = LinearGradient(0f, 0f, 720f, 360f,
            startColor, endColor, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 720f, 360f, paint)
        paint.shader = null

        paint.color = Color.argb(20, 255, 255, 255)
        canvas.drawCircle(680f, 0f, 170f, paint)
        canvas.drawCircle(36f, 360f, 120f, paint)
        paint.color = Color.argb(46, 255, 255, 255)
        canvas.drawRoundRect(44f, 40f, 250f, 86f, 23f, 23f, paint)

        fun drawText(text: String, x: Float, y: Float, size: Float,
                     bold: Boolean = false, color: Int = Color.WHITE) {
            paint.style = Paint.Style.FILL
            paint.color = color
            paint.textSize = size
            paint.typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            canvas.drawText(text, x, y, paint)
        }
        drawText(if (isFocus) "MODO FOCUS" else "MODO PAUSA", 66f, 70f, 22f, true)
        drawText(if (isFocus) "¡A concentrarse!" else "¡Buen trabajo!", 44f, 140f, 42f, true)
        drawText(duration, 44f, 232f, 78f, true)
        drawText(if (isFocus) "Una meta a la vez." else "Respira y recarga energías.",
            44f, 290f, 23f, false, Color.parseColor(if (isFocus) "#EDE9FE" else "#D1FAE5"))

        drawPhaseSymbol(canvas, 562f, 182f, isFocus)
        return bitmap
    }

    // Icono gráfico independiente para la vista contraída.
    private fun createPhaseIcon(isFocus: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.parseColor(if (isFocus) "#6D28D9" else "#047857")
        canvas.drawRoundRect(0f, 0f, 192f, 192f, 36f, 36f, paint)
        drawPhaseSymbol(canvas, 96f, 96f, isFocus)
        return bitmap
    }

    private fun drawPhaseSymbol(canvas: Canvas, cx: Float, cy: Float, isFocus: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.argb(42, 255, 255, 255)
        canvas.drawCircle(cx, cy, 86f, paint)
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 7f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        if (isFocus) {
            canvas.drawCircle(cx, cy, 64f, paint)
            canvas.drawCircle(cx, cy, 40f, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, 14f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = Color.parseColor("#FDE68A")
            paint.strokeWidth = 9f
            canvas.drawLine(cx, cy, cx + 64f, cy - 64f, paint)
            canvas.drawLine(cx + 64f, cy - 64f, cx + 38f, cy - 60f, paint)
            canvas.drawLine(cx + 64f, cy - 64f, cx + 60f, cy - 38f, paint)
        } else {
            val cup = Path().apply {
                moveTo(cx - 60f, cy - 16f)
                lineTo(cx + 38f, cy - 16f)
                lineTo(cx + 38f, cy + 24f)
                quadTo(cx + 38f, cy + 60f, cx - 11f, cy + 60f)
                quadTo(cx - 60f, cy + 60f, cx - 60f, cy + 24f)
                close()
                moveTo(cx + 38f, cy - 12f)
                lineTo(cx + 52f, cy - 12f)
                quadTo(cx + 78f, cy - 12f, cx + 70f, cy + 14f)
                quadTo(cx + 64f, cy + 30f, cx + 38f, cy + 30f)
                moveTo(cx - 74f, cy + 74f)
                lineTo(cx + 56f, cy + 74f)
            }
            canvas.drawPath(cup, paint)
            for (x in listOf(-36f, -8f, 20f)) {
                val steam = Path().apply {
                    moveTo(cx + x, cy - 30f)
                    quadTo(cx + x - 12f, cy - 46f, cx + x, cy - 62f)
                }
                canvas.drawPath(steam, paint)
            }
        }
    }

    private fun showNotification(title: String, message: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_IMMUTABLE
        )

        val customTitle = when (_currentPhase.value) {
            Phase.FOCUS -> "🎯 ¡Activa tu concentración!"
            Phase.BREAK -> "🌿 ¡Buen trabajo!"
            else -> title
        }
        val formattedTime = _timeLeft.value?.let { if (it != "00:00") it else "Finalizado" } ?: "00:10"
        val customMessage = when (_currentPhase.value) {
            Phase.FOCUS -> "Es momento de avanzar hacia tus metas."
            Phase.BREAK -> "Es momento de recuperar energías."
            else -> message
        }
        val isFocus = _currentPhase.value == Phase.FOCUS
        val bigImage = createNotificationArtwork(isFocus, formattedTime)
        val style = NotificationCompat.BigPictureStyle()
            .bigPicture(bigImage)
            .setSummaryText(customMessage)

        val notificationColor = if (_currentPhase.value == Phase.FOCUS) Color.rgb(124, 77, 255) else Color.rgb(0, 137, 123)

        val vibrationPattern = if (_currentPhase.value == Phase.FOCUS)
            longArrayOf(0, 100, 100, 100)
        else
            longArrayOf(0, 500, 500)

        // Intents para acciones
        val pauseIntent = Intent(context, PomodoroReceiver::class.java).apply { action = "PAUSE_TIMER" }
        val pausePendingIntent = PendingIntent.getBroadcast(
            context, 1, pauseIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val resumeIntent = Intent(context, PomodoroReceiver::class.java).apply { action = "RESUME_TIMER" }
        val resumePendingIntent = PendingIntent.getBroadcast(
            context, 2, resumeIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val skipIntent = Intent(context, PomodoroReceiver::class.java).apply { action = "SKIP_BREAK" }
        val skipPendingIntent = PendingIntent.getBroadcast(
            context, 3, skipIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(context, PomodoroReceiver::class.java).apply { action = "END_TIMER" }
        val endPendingIntent = PendingIntent.getBroadcast(
            context, 4, endIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, MainActivity.CHANNEL_ID)
            .setSmallIcon(
                if (_currentPhase.value == Phase.FOCUS) R.drawable.baseline_center_focus_strong_24
                else R.drawable.baseline_free_breakfast_24
            )
            .setLargeIcon(createPhaseIcon(isFocus))
            .setContentTitle(customTitle)
            .setContentText(customMessage)
            .setSubText(if (_currentPhase.value == Phase.FOCUS) "Modo concentración" else "Pausa saludable")
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setColor(notificationColor)
            .setLights(notificationColor, 1000, 1000)
            .setVibrate(vibrationPattern)
            .setSound(
                RingtoneManager.getDefaultUri(
                    if (_currentPhase.value == Phase.FOCUS) RingtoneManager.TYPE_RINGTONE
                    else RingtoneManager.TYPE_NOTIFICATION
                )
            )
        // Priorizar el acceso a saltar el descanso en esta fase.
        if (_currentPhase.value == Phase.BREAK) {
            builder.addAction(R.drawable.ic_skip, "Saltar pausa", skipPendingIntent)
        }
        builder
            .addAction(R.drawable.baseline_pause_circle_24, "Pausar", pausePendingIntent)
            .addAction(R.drawable.ic_resume, "Continuar", resumePendingIntent)
            .addAction(R.drawable.ic_stop, "Finalizar", endPendingIntent)

        with(NotificationManagerCompat.from(context)) {
            if (ActivityCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                notify(MainActivity.NOTIFICATION_ID, builder.build())
            }
        }
    }
}
