package com.madwad.steps

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** All saved data: per-day step totals, the goal for each day, and settings. */
object Store {
    private fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences("steps", Context.MODE_PRIVATE)

    fun today(): LocalDate = LocalDate.now()

    // ---- steps ----
    fun steps(c: Context, d: LocalDate = today()): Int = prefs(c).getInt("s_$d", 0)

    fun goalFor(c: Context, d: LocalDate): Int = prefs(c).getInt("g_$d", goal(c))

    fun lastCounter(c: Context): Float = prefs(c).getFloat("last", -1f)

    /** Adds steps to today and remembers the raw sensor value. Returns today's new total. */
    fun addSteps(c: Context, delta: Int, counter: Float): Int {
        val d = today()
        val p = prefs(c)
        val total = p.getInt("s_$d", 0) + delta.coerceAtLeast(0)
        p.edit()
            .putInt("s_$d", total)
            .putInt("g_$d", goal(c))
            .putFloat("last", counter)
            .apply()
        return total
    }

    fun celebrated(c: Context, d: LocalDate): Boolean = prefs(c).getBoolean("c_$d", false)
    fun setCelebrated(c: Context, d: LocalDate) { prefs(c).edit().putBoolean("c_$d", true).apply() }

    // ---- settings ----
    fun goal(c: Context): Int = prefs(c).getInt("goal", 6000)
    fun heightIn(c: Context): Int = prefs(c).getInt("height", 73)
    fun weightLb(c: Context): Int = prefs(c).getInt("weight", 215)
    fun metric(c: Context): Boolean = prefs(c).getBoolean("metric", false)

    fun saveSettings(c: Context, goal: Int, heightIn: Int, weightLb: Int, metric: Boolean) {
        prefs(c).edit()
            .putInt("goal", goal)
            .putInt("g_${today()}", goal)
            .putInt("height", heightIn)
            .putInt("weight", weightLb)
            .putBoolean("metric", metric)
            .apply()
    }

    fun batteryAsked(c: Context): Boolean = prefs(c).getBoolean("battery_asked", false)
    fun setBatteryAsked(c: Context) { prefs(c).edit().putBoolean("battery_asked", true).apply() }

    // ---- math ----
    /** Walking stride is about 41.5% of height. */
    fun miles(c: Context, steps: Int): Double = steps * heightIn(c) * 0.415 / 63360.0

    /** Walking burns roughly 0.57 calories per pound of body weight per mile. */
    fun calories(c: Context, steps: Int): Int = (miles(c, steps) * weightLb(c) * 0.57).roundToInt()

    fun distanceText(c: Context, steps: Int): String {
        val mi = miles(c, steps)
        return if (metric(c)) String.format(Locale.US, "%.2f km", mi * 1.609344)
        else String.format(Locale.US, "%.2f mi", mi)
    }

    fun fmt(n: Int): String = String.format(Locale.US, "%,d", n)

    // ---- streaks ----
    fun met(c: Context, d: LocalDate): Boolean = steps(c, d) >= goalFor(c, d)

    /** Days in a row the goal was hit, counting today only once it is hit. */
    fun currentStreak(c: Context): Int {
        var d = today()
        if (!met(c, d)) d = d.minusDays(1)
        var n = 0
        while (met(c, d) && n < 5000) { n++; d = d.minusDays(1) }
        return n
    }

    fun bestStreak(c: Context): Int {
        val days = prefs(c).all.keys
            .filter { it.startsWith("s_") }
            .mapNotNull { runCatching { LocalDate.parse(it.substring(2)) }.getOrNull() }
            .filter { met(c, it) }
            .sorted()
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in days) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            if (run > best) best = run
            prev = d
        }
        return best
    }
}
