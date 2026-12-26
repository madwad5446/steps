package com.madwad.steps

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.util.Locale

/**
 * Fit Journey "Today" widget. Shows steps live from the step counter and the rest
 * (calories, protein, water, supplements, exercise) from the last time Fit Journey saved.
 * Resizable: short widgets get a one-line strip; taller ones get rows with progress bars.
 */
class FitWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context, manager.getAppWidgetOptions(it))) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        manager.updateAppWidget(id, views(context, options))
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_WATER -> {
                val s = today(context)
                s.put("water", s.optInt("water", 0) + 8)
                FitStore.setSummary(context, s.toString())
                FitStore.addPending(context, JSONObject().put("t", "water").put("d", Store.today().toString()).put("v", 8))
                updateAll(context)
            }
            ACTION_SUPP -> {
                val s = today(context)
                val now = !s.optBoolean("supp", false)
                s.put("supp", now)
                FitStore.setSummary(context, s.toString())
                FitStore.addPending(context, JSONObject().put("t", "supp").put("d", Store.today().toString()).put("v", now))
                if (now) Reminders.clearVitamins(context)
                updateAll(context)
            }
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        const val ACTION_WATER = "com.madwad.steps.FIT_WATER"
        const val ACTION_SUPP = "com.madwad.steps.FIT_SUPP"
        private val KEYS = listOf("steps", "cal", "pro", "water", "supp", "ex")

        /** Today's summary; if Fit Journey last saved on an earlier day, keep the goals and zero the rest. */
        fun today(c: Context): JSONObject {
            val s = FitStore.summary(c)
            val d = Store.today().toString()
            if (s.optString("date") == d) return s
            val fresh = JSONObject()
            listOf("budget", "proteinGoal", "waterGoal", "calGoal").forEach { if (s.has(it)) fresh.put(it, s.opt(it)) }
            fresh.put("date", d)
            fresh.put("left", s.optInt("calGoal", s.optInt("budget", 0)))
            fresh.put("budget", s.optInt("calGoal", s.optInt("budget", 0)))
            fresh.put("exTitle", "Open Fit Journey for today's plan")
            return fresh
        }

        private fun fmt(n: Int) = String.format(Locale.US, "%,d", n)
        private fun pct(v: Int, goal: Int) = if (goal <= 0) 0 else (v * 100 / goal).coerceIn(0, 100)

        private class Item(val title: String, val sub: String, val pct: Int, val short: String, val shortSub: String)

        private fun items(c: Context): Map<String, Item> {
            val s = today(c)
            val steps = Store.steps(c)
            val sg = Store.goal(c)
            val eaten = s.optInt("eaten", 0)
            val budget = s.optInt("budget", 0)
            val left = s.optInt("left", budget - eaten)
            val pro = s.optInt("protein", 0)
            val pg = s.optInt("proteinGoal", 0)
            val water = s.optInt("water", 0)
            val wg = s.optInt("waterGoal", 64)
            val supp = s.optBoolean("supp", false)
            val exDone = s.optBoolean("exDone", false)
            val exCal = s.optInt("exCal", 0)
            val exTitle = s.optString("exTitle", "Workout")
            val exPct = if (exDone) 100 else s.optInt("exPct", 0)
            val k = if (steps >= 10000) String.format(Locale.US, "%.1fk", steps / 1000.0) else fmt(steps)
            return mapOf(
                "steps" to Item("👟 ${fmt(steps)} steps", if (steps >= sg) "✓ goal ${fmt(sg)}" else "of ${fmt(sg)}", pct(steps, sg), "👟 $k", if (steps >= sg) "✓ goal" else "of ${fmt(sg)}"),
                "cal" to Item(
                    "🍽 ${fmt(eaten)} cal eaten",
                    if (left >= 0) "${fmt(left)} left" else "${fmt(-left)} over",
                    pct(eaten, budget),
                    "🍽 ${fmt(left.coerceAtLeast(-9999))}",
                    if (left >= 0) "cal left" else "cal over"
                ),
                "pro" to Item("🥩 $pro g protein", "of $pg g", pct(pro, pg), "🥩 ${pro}g", "of ${pg}g"),
                "water" to Item("💧 $water oz water", if (water >= wg) "✓ goal $wg oz" else "of $wg oz", pct(water, wg), "💧 $water", "of $wg oz"),
                "supp" to Item("💊 Supplements", if (supp) "✓ taken" else "not yet", if (supp) 100 else 0, if (supp) "💊 ✓" else "💊 —", if (supp) "taken" else "not yet"),
                "ex" to Item(
                    "💪 $exTitle",
                    if (exDone) "✓ ${fmt(exCal)} cal" else if (exCal > 0) "${fmt(exCal)} cal" else "not done",
                    exPct,
                    if (exDone) "💪 ✓" else "💪 —",
                    if (exDone) "${fmt(exCal)} cal" else "to do"
                )
            )
        }

        fun views(c: Context, opts: Bundle?): RemoteViews {
            val cfg = FitStore.config(c)
            val on = KEYS.filter { cfg.optBoolean(it, true) }.ifEmpty { listOf("steps") }
            val w = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) ?: 250
            val h = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180) ?: 180
            val data = items(c)
            val open = openFit(c)

            // Short widget: one line of compact cells
            if (h < 100) {
                val v = RemoteViews(c.packageName, R.layout.widget_fit_strip)
                val fit = (w / 58).coerceAtLeast(1)
                val shown = on.take(fit)
                KEYS.forEach { k ->
                    val id = cellId(k)
                    if (k in shown) {
                        val item = data[k]!!
                        v.setViewVisibility(id, View.VISIBLE)
                        v.setTextViewText(cvId(k), item.short)
                        v.setTextViewText(csId(k), item.shortSub)
                        v.setOnClickPendingIntent(id, if (k == "water") broadcast(c, ACTION_WATER, 1) else if (k == "supp") broadcast(c, ACTION_SUPP, 2) else open)
                    } else v.setViewVisibility(id, View.GONE)
                }
                v.setOnClickPendingIntent(R.id.f_root, open)
                return v
            }

            // Taller widget: rows, with bars when there is room
            val v = RemoteViews(c.packageName, R.layout.widget_fit)
            val buttons = cfg.optBoolean("buttons", true) && (cfg.optBoolean("water", true) || cfg.optBoolean("supp", true))
            val titleH = if (h >= 130) 18 else 0
            val btnH = if (buttons && h >= 150) 44 else 0
            val avail = h - 20 - titleH - btnH
            val withBars = on.size * 36 <= avail
            val rowH = if (withBars) 36 else 22
            val fitRows = (avail / rowH).coerceAtLeast(1)
            val shown = on.take(fitRows)
            v.setViewVisibility(R.id.f_title, if (titleH > 0) View.VISIBLE else View.GONE)
            KEYS.forEach { k ->
                val row = rowId(k)
                if (k in shown) {
                    val item = data[k]!!
                    v.setViewVisibility(row, View.VISIBLE)
                    v.setTextViewText(titleId(k), item.title)
                    v.setTextViewText(subId(k), item.sub)
                    barId(k)?.let { b ->
                        v.setViewVisibility(b, if (withBars) View.VISIBLE else View.GONE)
                        v.setProgressBar(b, 100, item.pct, false)
                    }
                    v.setOnClickPendingIntent(row, open)
                } else v.setViewVisibility(row, View.GONE)
            }
            if (btnH > 0) {
                v.setViewVisibility(R.id.f_btns, View.VISIBLE)
                val s = today(c)
                v.setViewVisibility(R.id.b_water, if (cfg.optBoolean("water", true)) View.VISIBLE else View.GONE)
                v.setViewVisibility(R.id.b_supp, if (cfg.optBoolean("supp", true)) View.VISIBLE else View.GONE)
                val taken = s.optBoolean("supp", false)
                v.setTextViewText(R.id.b_supp, if (taken) "💊 ✓ Taken" else "💊 Take")
                v.setInt(R.id.b_supp, "setBackgroundResource", if (taken) R.drawable.fit_btn_supp_on else R.drawable.fit_btn_supp)
                v.setOnClickPendingIntent(R.id.b_water, broadcast(c, ACTION_WATER, 1))
                v.setOnClickPendingIntent(R.id.b_supp, broadcast(c, ACTION_SUPP, 2))
            } else v.setViewVisibility(R.id.f_btns, View.GONE)
            v.setOnClickPendingIntent(R.id.f_root, open)
            return v
        }

        private fun rowId(k: String) = when (k) {
            "steps" -> R.id.r_steps; "cal" -> R.id.r_cal; "pro" -> R.id.r_pro
            "water" -> R.id.r_water; "supp" -> R.id.r_supp; else -> R.id.r_ex
        }
        private fun titleId(k: String) = when (k) {
            "steps" -> R.id.t_steps; "cal" -> R.id.t_cal; "pro" -> R.id.t_pro
            "water" -> R.id.t_water; "supp" -> R.id.t_supp; else -> R.id.t_ex
        }
        private fun subId(k: String) = when (k) {
            "steps" -> R.id.s_steps; "cal" -> R.id.s_cal; "pro" -> R.id.s_pro
            "water" -> R.id.s_water; "supp" -> R.id.s_supp; else -> R.id.s_ex
        }
        private fun barId(k: String): Int? = when (k) {
            "steps" -> R.id.p_steps; "cal" -> R.id.p_cal; "pro" -> R.id.p_pro
            "water" -> R.id.p_water; "ex" -> R.id.p_ex; else -> null
        }
        private fun cellId(k: String) = when (k) {
            "steps" -> R.id.c_steps; "cal" -> R.id.c_cal; "pro" -> R.id.c_pro
            "water" -> R.id.c_water; "supp" -> R.id.c_supp; else -> R.id.c_ex
        }
        private fun cvId(k: String) = when (k) {
            "steps" -> R.id.cv_steps; "cal" -> R.id.cv_cal; "pro" -> R.id.cv_pro
            "water" -> R.id.cv_water; "supp" -> R.id.cv_supp; else -> R.id.cv_ex
        }
        private fun csId(k: String) = when (k) {
            "steps" -> R.id.cs_steps; "cal" -> R.id.cs_cal; "pro" -> R.id.cs_pro
            "water" -> R.id.cs_water; "supp" -> R.id.cs_supp; else -> R.id.cs_ex
        }

        fun openFit(c: Context): PendingIntent = PendingIntent.getActivity(
            c, 30,
            Intent(c, FitJourneyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        private fun broadcast(c: Context, action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            c, code,
            Intent(c, FitWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, FitWidget::class.java))
            ids.forEach { m.updateAppWidget(it, views(c, m.getAppWidgetOptions(it))) }
        }
    }
}
