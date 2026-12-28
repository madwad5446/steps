package com.madwad.steps

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.roundToInt

/**
 * No always-on notification. The phone's step counter chip keeps a running total
 * on its own, so the app only needs to read it now and then:
 *  - every ~15 minutes in the background (this job),
 *  - live while the app is open,
 *  - when the phone restarts or the app updates.
 */
class StepService : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        sample(this) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 4201
        private const val OLD_ID = 1
        const val GOAL_ID = 2
        private const val OLD_CH = "steps"
        const val CH_GOAL = "goal"

        private val main = Handler(Looper.getMainLooper())
        private var live: SensorEventListener? = null
        private var lastWidget = 0L

        fun hasSensor(c: Context): Boolean = sensor(c) != null

        fun hasPermission(c: Context): Boolean =
            Build.VERSION.SDK_INT < 29 ||
                c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

        private fun sm(c: Context) = c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        private fun sensor(c: Context): Sensor? = sm(c).getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

        /** Sets up background checks and reads the counter now. Safe to call any time. */
        fun start(c: Context) {
            nm(c).cancel(OLD_ID) // clear the old always-on notification if it is still showing
            Reminders.createChannel(c)
            Reminders.schedule(c)
            if (!hasSensor(c) || !hasPermission(c)) return
            schedule(c)
            sample(c) {}
        }

        /** Re-reads the counter and redraws the widgets (after settings change, etc.). */
        fun refresh(c: Context) {
            updateWidgets(c)
            if (hasSensor(c) && hasPermission(c)) sample(c) {}
        }

        private fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(c, StepService::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
            try { js.schedule(job) } catch (e: Exception) { }
        }

        /** Turns a raw counter reading into steps for today. */
        private fun record(c: Context, value: Float) {
            val last = Store.lastCounter(c)
            val delta = when {
                last < 0f -> 0                       // first reading ever
                value < last -> value.roundToInt()   // phone restarted, counter reset to 0
                else -> (value - last).roundToInt()
            }
            val total = Store.addSteps(c, delta, value)
            checkGoal(c, total)
        }

        /** Reads the counter once, then stops listening. */
        fun sample(c: Context, done: () -> Unit) {
            val app = c.applicationContext
            val s = sensor(app)
            if (s == null || !hasPermission(app)) { updateWidgets(app); done(); return }
            val manager = sm(app)
            var finished = false
            lateinit var listener: SensorEventListener
            val finish = Runnable {
                if (!finished) {
                    finished = true
                    manager.unregisterListener(listener)
                    updateWidgets(app)
                    done()
                }
            }
            listener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    if (finished) return
                    record(app, e.values[0])
                    main.removeCallbacks(finish)
                    finish.run()
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (manager.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL, main)) {
                manager.flush(listener)
                main.postDelayed(finish, 5000) // phone sitting still may send nothing; nothing missed then
            } else {
                finish.run()
            }
        }

        /** Live counting while the app is on screen. */
        fun listen(c: Context) {
            val app = c.applicationContext
            val s = sensor(app) ?: return
            if (live != null || !hasPermission(app)) return
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    record(app, e.values[0])
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastWidget > 15000) updateWidgets(app)
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (sm(app).registerListener(l, s, SensorManager.SENSOR_DELAY_UI, main)) live = l
        }

        fun stopListening(c: Context) {
            live?.let { sm(c.applicationContext).unregisterListener(it) }
            live = null
            updateWidgets(c.applicationContext)
        }

        private fun updateWidgets(c: Context) {
            lastWidget = SystemClock.elapsedRealtime()
            StepsWidget.updateAll(c)
            FitWidget.updateAll(c)
        }

        private fun checkGoal(c: Context, total: Int) {
            val d = Store.today()
            if (total >= Store.goal(c) && !Store.celebrated(c, d)) {
                Store.setCelebrated(c, d)
                val n = Notification.Builder(c, CH_GOAL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Goal reached!")
                    .setContentText("You hit ${Store.fmt(Store.goal(c))} steps today. Streak: ${Store.currentStreak(c)} day(s).")
                    .setContentIntent(openApp(c))
                    .setAutoCancel(true)
                    .build()
                try { nm(c).notify(GOAL_ID, n) } catch (e: Exception) { }
            }
        }

        private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        fun createChannels(c: Context) {
            val m = nm(c)
            m.cancel(OLD_ID)
            m.deleteNotificationChannel(OLD_CH)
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
    }
}
