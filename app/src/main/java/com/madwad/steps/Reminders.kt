package com.madwad.steps

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Fit Journey notifications, set up by the user in Fit Journey settings.
 *
 * Stored as JSON with a master "on" switch and a "list" of notifications; each has
 * id, on, topic, title, msg, time (HH:MM) and days (seven true/false values, Sunday first).
 * Each topic only sends when that thing still isn't done today (except "always").
 * Topics: exercise, vitamins, water, steps, food, weighin, always.
 * Messages can include {plan} {steps} {stepsLeft} {water} {waterLeft}.
 */
object Reminders {
    const val CH = "exercise_reminders"
    private const val NOTE_BASE = 7400
    private const val MAX = 24
    private const val ACTION = "com.madwad.steps.FIT_REMINDER"
    private const val OLD_ACTION = "com.madwad.steps.EXERCISE_REMINDER"

    private fun prefs(c: Context) = c.getSharedPreferences("fitjourney", Context.MODE_PRIVATE)

    // ---------- settings ----------

    private fun item(id: String, on: Boolean, topic: String, title: String, msg: String, time: String): JSONObject {
        val days = JSONArray(); repeat(7) { days.put(true) }
        return JSONObject().put("id", id).put("on", on).put("topic", topic).put("title", title)
            .put("msg", msg).put("time", time).put("days", days)
    }

    /** Starting list, carrying over the older 6 pm / 8 pm / 6:30 pm settings if they were changed. */
    private fun defaults(c: Context): JSONObject {
        val p = prefs(c)
        val exOn = p.getBoolean("remind_on", true)
        val list = JSONArray()
            .put(item("ex1", exOn, "exercise", "Time to exercise 💪",
                "You haven't exercised yet today. Today's plan: {plan}. A walk counts too.", fmt(p.getInt("remind_t1", 18 * 60))))
            .put(item("vit1", p.getBoolean("remind_vit_on", true), "vitamins", "Vitamin time 💊",
                "Remember to take your vitamins today. Tap here and check them off once you do.", fmt(p.getInt("remind_t3", 18 * 60 + 30))))
            .put(item("ex2", exOn, "exercise", "Not much time left ⏰",
                "There's not much time left to exercise today, so you'd better get started now.", fmt(p.getInt("remind_t2", 20 * 60))))
        return JSONObject().put("on", true).put("list", list)
    }

    fun config(c: Context): JSONObject {
        val s = prefs(c).getString("notifs", null) ?: return defaults(c)
        return runCatching { JSONObject(s) }.getOrNull()?.takeIf { it.has("list") } ?: defaults(c)
    }

    fun settingsJson(c: Context): String = config(c).toString()

    /** Saves the full notification setup from Fit Journey and reschedules. */
    fun saveAll(c: Context, json: String) {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (!j.has("list")) return
        prefs(c).edit().putString("notifs", j.toString()).apply()
        schedule(c)
    }

    /** Older Fit Journey format {"on","t1","t2","vit","t3"}; only used until the new list has been saved. */
    fun save(c: Context, json: String) {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (j.has("list")) { saveAll(c, json); return }
        if (prefs(c).contains("notifs")) return
        prefs(c).edit()
            .putBoolean("remind_on", j.optBoolean("on", true))
            .putInt("remind_t1", parse(j.optString("t1"), 18 * 60))
            .putInt("remind_t2", parse(j.optString("t2"), 20 * 60))
            .putBoolean("remind_vit_on", j.optBoolean("vit", true))
            .putInt("remind_t3", parse(j.optString("t3"), 18 * 60 + 30))
            .apply()
        schedule(c)
    }

    private fun parse(s: String, def: Int): Int {
        val p = s.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return def
        val m = p.getOrNull(1)?.toIntOrNull() ?: 0
        return if (h in 0..23 && m in 0..59) h * 60 + m else def
    }

    private fun fmt(min: Int) = String.format("%02d:%02d", min / 60, min % 60)

    fun createChannel(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, "Fit Journey reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders you set up in Fit Journey settings"
            }
        )
    }

    // ---------- scheduling ----------

    private fun pending(c: Context, idx: Int): PendingIntent = PendingIntent.getBroadcast(
        c, 100 + idx,
        Intent(c, ReminderReceiver::class.java).setAction(ACTION).putExtra("idx", idx),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun oldPending(c: Context, slot: Int): PendingIntent = PendingIntent.getBroadcast(
        c, 60 + slot,
        Intent(c, ReminderReceiver::class.java).setAction(OLD_ACTION).putExtra("slot", slot),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun days(n: JSONObject): BooleanArray {
        val a = n.optJSONArray("days") ?: return BooleanArray(7) { true }
        return BooleanArray(7) { a.optBoolean(it, true) }
    }

    /** Next time this notification should go off, honoring its days, or null if it has no days. */
    private fun nextTime(n: JSONObject): Long? {
        val minutes = parse(n.optString("time"), 12 * 60)
        val d = days(n)
        val now = System.currentTimeMillis()
        for (plusDays in 0..7) {
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, plusDays)
                set(Calendar.HOUR_OF_DAY, minutes / 60)
                set(Calendar.MINUTE, minutes % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= now + 15_000) continue
            if (d[cal.get(Calendar.DAY_OF_WEEK) - 1]) return cal.timeInMillis
        }
        return null
    }

    /** Sets the next alarm for every notification that is on. Safe to call often. */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        for (slot in 1..3) am.cancel(oldPending(c, slot))
        val cfg = config(c)
        val list = cfg.optJSONArray("list") ?: JSONArray()
        for (idx in 0 until MAX) {
            val pi = pending(c, idx)
            am.cancel(pi)
            val n = list.optJSONObject(idx) ?: continue
            if (!cfg.optBoolean("on", true) || !n.optBoolean("on", true)) continue
            val at = nextTime(n) ?: continue
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    // ---------- sending ----------

    private fun todaySummary(c: Context): JSONObject? {
        val s = FitStore.summary(c)
        return if (s.optString("date") == Store.today().toString()) s else null
    }

    /** True when the thing this topic reminds about still isn't done today. */
    private fun needed(c: Context, topic: String): Boolean {
        if (topic == "steps") return Store.steps(c) < Store.goal(c)
        if (topic == "always") return true
        val s = todaySummary(c) ?: return true
        return when (topic) {
            "exercise" -> !(s.optBoolean("exDone") || s.optBoolean("fuckit") || s.optBoolean("rest") || s.optBoolean("planRest"))
            "vitamins" -> !s.optBoolean("supp")
            "water" -> s.optDouble("water", 0.0) < s.optDouble("waterGoal", 64.0)
            "food" -> s.optDouble("eaten", 0.0) <= 0.0
            "weighin" -> !s.optBoolean("weighed")
            else -> true
        }
    }

    private fun fill(c: Context, text: String): String {
        val s = todaySummary(c) ?: JSONObject()
        val steps = Store.steps(c)
        val left = (Store.goal(c) - steps).coerceAtLeast(0)
        val water = s.optDouble("water", 0.0).toInt()
        val waterLeft = (s.optDouble("waterGoal", 64.0).toInt() - water).coerceAtLeast(0)
        val plan = s.optString("plan", "").ifBlank { "a workout or a walk" }
        return text.replace("{plan}", plan)
            .replace("{steps}", Store.fmt(steps)).replace("{stepsLeft}", Store.fmt(left))
            .replace("{water}", "$water oz").replace("{waterLeft}", "$waterLeft oz")
    }

    /** Alarm went off for notification idx: send it if it is still needed. */
    fun fire(c: Context, idx: Int, done: () -> Unit = {}) {
        val cfg = config(c)
        val n = cfg.optJSONArray("list")?.optJSONObject(idx)
        if (n == null || !cfg.optBoolean("on", true) || !n.optBoolean("on", true)) { done(); return }
        val topic = n.optString("topic", "always")
        val go = { if (needed(c, topic)) post(c, NOTE_BASE + idx, n); done() }
        // get a fresh step count before deciding on a steps reminder
        if (topic == "steps") StepService.sample(c) { go() } else go()
    }

    /** Sends a notification right away, so the user can see what it looks like. */
    fun test(c: Context, json: String) {
        val n = runCatching { JSONObject(json) }.getOrNull() ?: return
        post(c, NOTE_BASE + MAX, n)
    }

    private fun post(c: Context, id: Int, n: JSONObject) {
        val m = c.getSystemService(NotificationManager::class.java)
        if (!m.areNotificationsEnabled()) return
        createChannel(c)
        val title = fill(c, n.optString("title").ifBlank { "Fit Journey" })
        val text = fill(c, n.optString("msg"))
        val note = Notification.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(FitWidget.openFit(c))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()
        m.notify(id, note)
    }

    // ---------- clearing once done ----------

    private fun clearTopic(c: Context, topic: String) {
        val m = c.getSystemService(NotificationManager::class.java) ?: return
        val list = config(c).optJSONArray("list") ?: return
        for (i in 0 until minOf(list.length(), MAX)) {
            if (list.optJSONObject(i)?.optString("topic") == topic) m.cancel(NOTE_BASE + i)
        }
    }

    /** Exercise done: clears exercise reminders still showing. */
    fun clear(c: Context) = clearTopic(c, "exercise")

    /** Supplements checked off: clears vitamin reminders still showing. */
    fun clearVitamins(c: Context) = clearTopic(c, "vitamins")

    /** Fit Journey sent a new summary: clear any reminder whose thing is now done. */
    fun clearDone(c: Context, s: JSONObject) {
        if (s.optString("date") != Store.today().toString()) return
        for (topic in listOf("exercise", "vitamins", "water", "food", "weighin")) {
            if (!needed(c, topic)) clearTopic(c, topic)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!intent.hasExtra("idx")) { Reminders.schedule(context); return }
        val pr = goAsync()
        Reminders.fire(context, intent.getIntExtra("idx", 0)) {
            Reminders.schedule(context)
            pr.finish()
        }
    }
}
