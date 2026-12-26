package com.madwad.steps

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/**
 * Listens to the phone's hardware step counter in the background and keeps
 * the notification and home screen widget up to date.
 */
class StepService : Service(), SensorEventListener {

    private var sm: SensorManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastNotify = 0L
    private var lastWidget = 0L
    private var pending = false
    private var shownDay: LocalDate = LocalDate.now()

    private val midnight = object : Runnable {
        override fun run() {
            refresh(true)
            handler.postDelayed(this, msUntilMidnight())
        }
    }

    private val flush = Runnable {
        pending = false
        refresh(true)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        Reminders.createChannel(this)
        Reminders.schedule(this)
        try {
            val n = buildNotification(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            } else {
                startForeground(ID, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return
        }
        val manager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sm = manager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor != null) {
            manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        handler.postDelayed(midnight, msUntilMidnight())
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) {
            try {
                val n = buildNotification(this)
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
                } else {
                    startForeground(ID, n)
                }
            } catch (e: Exception) {
            }
        }
        if (intent?.action == ACTION_REFRESH) refresh(true)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        sm?.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = event.values[0]
        val last = Store.lastCounter(this)
        val delta = when {
            last < 0f -> 0                       // first reading ever
            value < last -> value.roundToInt()   // phone restarted, counter reset to 0
            else -> (value - last).roundToInt()
        }
        val total = Store.addSteps(this, delta, value)
        checkGoal(total)
        refresh(false)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun checkGoal(total: Int) {
        val d = Store.today()
        if (total >= Store.goal(this) && !Store.celebrated(this, d)) {
            Store.setCelebrated(this, d)
            val n = Notification.Builder(this, CH_GOAL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Goal reached!")
                .setContentText("You hit ${Store.fmt(Store.goal(this))} steps today. Streak: ${Store.currentStreak(this)} day(s).")
                .setContentIntent(openApp(this))
                .setAutoCancel(true)
                .build()
            nm(this).notify(GOAL_ID, n)
        }
    }

    /** Updates the notification and widget, at most every few seconds unless forced. */
    private fun refresh(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val today = LocalDate.now()
        val newDay = today != shownDay
        shownDay = today
        if (force || newDay || now - lastNotify >= 3000) {
            nm(this).notify(ID, buildNotification(this))
            lastNotify = now
        }
        if (force || newDay || now - lastWidget >= 15000) {
            StepsWidget.updateAll(this)
            FitWidget.updateAll(this)
            lastWidget = now
        } else if (!pending) {
            pending = true
            handler.postDelayed(flush, 15000)
        }
    }

    private fun msUntilMidnight(): Long {
        val now = LocalDateTime.now()
        val next = now.toLocalDate().plusDays(1).atStartOfDay()
        return Duration.between(now, next).toMillis() + 2000
    }

    companion object {
        const val ID = 1
        const val GOAL_ID = 2
        const val CH = "steps"
        const val CH_GOAL = "goal"
        const val ACTION_REFRESH = "com.madwad.steps.REFRESH"

        @Volatile var running = false

        fun hasSensor(c: Context): Boolean =
            (c.getSystemService(Context.SENSOR_SERVICE) as SensorManager)
                .getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

        fun hasPermission(c: Context): Boolean =
            Build.VERSION.SDK_INT < 29 ||
                c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

        /** Starts counting if the phone allows it. Safe to call any time. */
        fun start(c: Context) {
            if (!hasSensor(c) || !hasPermission(c)) return
            try {
                c.startForegroundService(Intent(c, StepService::class.java))
            } catch (e: Exception) {
                // Android blocks starting from the background in some cases; the app will start it next time it opens.
            }
        }

        fun refresh(c: Context) {
            if (!running) { start(c); return }
            try {
                c.startService(Intent(c, StepService::class.java).setAction(ACTION_REFRESH))
            } catch (e: Exception) {
            }
        }

        private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        fun createChannels(c: Context) {
            val m = nm(c)
            m.createNotificationChannel(
                NotificationChannel(CH, "Step counter", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Live step count"
                    setShowBadge(false)
                }
            )
            m.createNotificationChannel(
                NotificationChannel(CH_GOAL, "Goal reached", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A note when you hit your daily step goal"
                }
            )
        }

        fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
            c, 0,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        fun buildNotification(c: Context): Notification {
            val steps = Store.steps(c)
            val goal = Store.goal(c)
            val pct = if (goal > 0) (steps * 100 / goal) else 0
            return Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("${Store.fmt(steps)} steps  ·  $pct%")
                .setContentText("${Store.distanceText(c, steps)}  ·  ${Store.fmt(Store.calories(c, steps))} cal  ·  goal ${Store.fmt(goal)}")
                .setProgress(goal, steps.coerceAtMost(goal), false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(openApp(c))
                .build()
        }
    }
}
