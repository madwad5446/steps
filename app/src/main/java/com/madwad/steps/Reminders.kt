package com.madwad.steps

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.util.Calendar

/**
 * Evening exercise reminders. Fit Journey tells the app whether today's exercise is done
 * (through its daily summary), so a reminder only goes out when it still isn't.
 * Default times: 6:00 pm and 8:00 pm, changeable in Fit Journey settings.
 */
object Reminders {
    const val CH = "exercise_reminders"
    private const val NOTE_ID = 7301
    private const val VIT_ID = 7302
    private const val ACTION = "com.madwad.steps.EXERCISE_REMINDER"

    private fun prefs(c: Context) = c.getSharedPreferences("fitjourney", Context.MODE_PRIVATE)

    fun on(c: Context) = prefs(c).getBoolean("remind_on", true)
    fun time1(c: Context) = prefs(c).getInt("remind_t1", 18 * 60)
    fun time2(c: Context) = prefs(c).getInt("remind_t2", 20 * 60)
    fun vitOn(c: Context) = prefs(c).getBoolean("remind_vit_on", true)
    fun time3(c: Context) = prefs(c).getInt("remind_t3", 18 * 60 + 30)

    /** json: {"on":true,"t1":"18:00","t2":"20:00","vit":true,"t3":"18:30"} */
    fun save(c: Context, json: String) {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return
        prefs(c).edit()
            .putBoolean("remind_on", j.optBoolean("on", true))
            .putInt("remind_t1", parse(j.optString("t1"), 18 * 60))
            .putInt("remind_t2", parse(j.optString("t2"), 20 * 60))
            .putBoolean("remind_vit_on", j.optBoolean("vit", true))
            .putInt("remind_t3", parse(j.optString("t3"), 18 * 60 + 30))
            .apply()
        schedule(c)
    }

    fun settingsJson(c: Context): String =
        JSONObject().put("on", on(c)).put("t1", fmt(time1(c))).put("t2", fmt(time2(c)))
            .put("vit", vitOn(c)).put("t3", fmt(time3(c))).toString()

    private fun parse(s: String, def: Int): Int {
        val p = s.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return def
        val m = p.getOrNull(1)?.toIntOrNull() ?: 0
        return if (h in 0..23 && m in 0..59) h * 60 + m else def
    }

    private fun fmt(min: Int) = String.format("%02d:%02d", min / 60, min % 60)

    fun createChannel(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(
            NotificationChannel(CH, "Exercise and vitamin reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Evening reminders for exercise and vitamins"
            }
        )
    }

    private fun pending(c: Context, slot: Int): PendingIntent = PendingIntent.getBroadcast(
        c, 60 + slot,
        Intent(c, ReminderReceiver::class.java).setAction(ACTION).putExtra("slot", slot),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Sets (or clears) the next 6 pm and 8 pm alarms. Safe to call often. */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        listOf(1 to time1(c), 2 to time2(c), 3 to time3(c)).forEach { (slot, minutes) ->
            val pi = pending(c, slot)
            am.cancel(pi)
            if (if (slot == 3) !vitOn(c) else !on(c)) return@forEach
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, minutes / 60)
                set(Calendar.MINUTE, minutes % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= System.currentTimeMillis() + 15_000) cal.add(Calendar.DAY_OF_YEAR, 1)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }
    }

    /** True when today's exercise still isn't done (or Fit Journey hasn't said otherwise today). */
    private fun exerciseOutstanding(c: Context): Pair<Boolean, String> {
        val s = FitStore.summary(c)
        if (s.optString("date") != Store.today().toString()) return true to ""
        val done = s.optBoolean("exDone", false) || s.optBoolean("fuckit", false) ||
            s.optBoolean("rest", false) || s.optBoolean("planRest", false)
        return !done to s.optString("plan", "")
    }

    fun fire(c: Context, slot: Int) {
        if (slot == 3) { fireVitamins(c); return }
        val (outstanding, plan) = exerciseOutstanding(c)
        if (!on(c) || !outstanding) return
        val m = c.getSystemService(NotificationManager::class.java)
        if (!m.areNotificationsEnabled()) return
        createChannel(c)
        val title: String
        val text: String
        if (slot == 1) {
            title = "Time to exercise 💪"
            text = if (plan.isNotBlank()) "You haven't exercised yet today. Today's plan: $plan. A walk counts too."
            else "You haven't exercised yet today. Get a workout or a walk in."
        } else {
            title = "Not much time left ⏰"
            text = "There's not much time left to exercise today, so you'd better get started now."
        }
        val n = Notification.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(FitWidget.openFit(c))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()
        m.notify(NOTE_ID, n)
    }

    private fun fireVitamins(c: Context) {
        if (!vitOn(c)) return
        val s = FitStore.summary(c)
        if (s.optString("date") == Store.today().toString() && s.optBoolean("supp", false)) return
        val m = c.getSystemService(NotificationManager::class.java)
        if (!m.areNotificationsEnabled()) return
        createChannel(c)
        val text = "Remember to take your vitamins today. Tap here and check them off once you do."
        val n = Notification.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Vitamin time 💊")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(FitWidget.openFit(c))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()
        m.notify(VIT_ID, n)
    }

    /** Called when supplements are checked off: clears the vitamin reminder if it is showing. */
    fun clearVitamins(c: Context) {
        c.getSystemService(NotificationManager::class.java)?.cancel(VIT_ID)
    }

    /** Called when Fit Journey reports exercise done: clears any reminder still showing. */
    fun clear(c: Context) {
        c.getSystemService(NotificationManager::class.java)?.cancel(NOTE_ID)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.fire(context, intent.getIntExtra("slot", 1))
        Reminders.schedule(context)
    }
}
