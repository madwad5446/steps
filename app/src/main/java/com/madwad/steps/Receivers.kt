package com.madwad.steps

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import java.util.Locale

/** Restarts counting after the phone reboots or the app updates. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        StepService.start(context)
    }
}

/** Home screen widget showing today's steps. */
class StepsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context, manager.getAppWidgetOptions(it))) }
    }

    /** Called when the widget is resized on the home screen. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        manager.updateAppWidget(id, views(context, options))
    }

    companion object {
        /**
         * Picks a layout for the widget's current size:
         * small (about 1x1 or 2x1): steps and a bar; medium: the original bar layout;
         * large (2x2 and up): a progress ring with distance, calories and streak.
         */
        fun views(c: Context, opts: Bundle?): RemoteViews {
            val w = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)?.takeIf { it > 0 } ?: 250
            val h = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)?.takeIf { it > 0 } ?: 110
            val steps = Store.steps(c)
            val goal = Store.goal(c)
            val met = steps >= goal
            val streak = Store.currentStreak(c)
            val streakText = if (streak > 0) "  ·  🔥 $streak" else ""
            val sub = "${Store.distanceText(c, steps)}  ·  ${Store.fmt(Store.calories(c, steps))} cal$streakText"

            val v: RemoteViews
            when {
                w < 150 || h < 50 -> {
                    v = RemoteViews(c.packageName, R.layout.widget_steps_small)
                    val big = if (steps >= 10000 && w < 110) String.format(Locale.US, "%.1fk", steps / 1000.0) else Store.fmt(steps)
                    v.setTextViewText(R.id.w_steps, big)
                    v.setTextViewTextSize(R.id.w_steps, TypedValue.COMPLEX_UNIT_SP, if (w < 90 || h < 60) 17f else 22f)
                    v.setTextViewText(R.id.w_goal, if (met) "✓ goal" else "of ${Store.fmt(goal)}")
                    v.setViewVisibility(R.id.w_goal, if (h < 70) View.GONE else View.VISIBLE)
                    v.setProgressBar(R.id.w_bar, goal.coerceAtLeast(1), steps.coerceAtMost(goal), false)
                }
                h >= 150 && w >= 150 -> {
                    v = RemoteViews(c.packageName, R.layout.widget_steps_large)
                    v.setTextViewText(R.id.w_label, if (met) "TODAY  ✓ GOAL MET" else "TODAY")
                    val ringDp = minOf(w - 24, h - 80).coerceIn(80, 320)
                    v.setImageViewBitmap(R.id.w_ring, ring(c, steps, goal, ringDp))
                    v.setTextViewText(R.id.w_sub, sub)
                    v.setTextViewTextSize(R.id.w_sub, TypedValue.COMPLEX_UNIT_SP, if (w >= 250) 14f else 12f)
                }
                h < 110 -> {
                    // One row high: "TODAY" moves up beside the number so nothing gets cut off
                    v = RemoteViews(c.packageName, R.layout.widget_steps_short)
                    v.setTextViewText(R.id.w_label, if (met) "✓ TODAY" else "TODAY")
                    v.setTextViewText(R.id.w_steps, Store.fmt(steps))
                    v.setTextViewTextSize(R.id.w_steps, TypedValue.COMPLEX_UNIT_SP, if (h < 70) 20f else 24f)
                    v.setTextViewText(R.id.w_goal, "/ ${Store.fmt(goal)}")
                    v.setProgressBar(R.id.w_bar, goal.coerceAtLeast(1), steps.coerceAtMost(goal), false)
                    v.setTextViewText(R.id.w_sub, sub)
                    v.setViewVisibility(R.id.w_sub, if (h < 64) View.GONE else View.VISIBLE)
                }
                else -> {
                    v = RemoteViews(c.packageName, R.layout.widget_steps)
                    v.setTextViewText(R.id.w_label, if (met) "TODAY  ✓ GOAL MET" else "TODAY")
                    v.setTextViewText(R.id.w_steps, Store.fmt(steps))
                    // Bigger numbers as the widget gets taller or wider
                    val size = when {
                        h >= 140 && w >= 250 -> 40f
                        h >= 125 || w >= 300 -> 34f
                        else -> 28f
                    }
                    v.setTextViewTextSize(R.id.w_steps, TypedValue.COMPLEX_UNIT_SP, size)
                    v.setTextViewText(R.id.w_goal, "/ ${Store.fmt(goal)}")
                    v.setProgressBar(R.id.w_bar, goal.coerceAtLeast(1), steps.coerceAtMost(goal), false)
                    v.setTextViewText(R.id.w_sub, sub)
                }
            }
            v.setOnClickPendingIntent(R.id.w_root, StepService.openApp(c))
            return v
        }

        /** Draws the progress ring as a picture for the large widget. */
        private fun ring(c: Context, steps: Int, goal: Int, sizeDp: Int): Bitmap {
            val px = (sizeDp * c.resources.displayMetrics.density).toInt().coerceIn(120, 400)
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp)
            val size = px.toFloat()
            val stroke = size * 0.085f
            val r = size / 2f - stroke
            val cx = size / 2f
            val rect = RectF(cx - r, cx - r, cx + r, cx + r)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND; color = Pal.TRACK
            }
            cv.drawArc(rect, 0f, 360f, false, paint)
            val frac = if (goal > 0) steps.toFloat() / goal else 0f
            paint.color = if (frac >= 1f) Pal.GOLD else Pal.TEAL
            val sweep = 360f * frac.coerceAtMost(1f)
            if (sweep > 0f) cv.drawArc(rect, -90f, sweep.coerceAtLeast(1f), false, paint)
            if (frac > 1f) {
                paint.color = Pal.GREEN
                cv.drawArc(rect, -90f, 360f * (frac - 1f).coerceAtMost(1f), false, paint)
            }
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Pal.TEXT; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
                textSize = size * 0.2f
            }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Pal.MUTED; textAlign = Paint.Align.CENTER; textSize = size * 0.075f
            }
            cv.drawText(Store.fmt(steps), cx, cx + big.textSize * 0.3f, big)
            cv.drawText("of ${Store.fmt(goal)}", cx, cx + big.textSize * 0.3f + small.textSize * 1.7f, small)
            val pct = if (goal > 0) (steps * 100L / goal).toInt() else 0
            small.color = if (pct >= 100) Pal.GOLD else Pal.MUTED
            cv.drawText(if (pct >= 100) "★ $pct%" else "$pct%", cx, cx - big.textSize * 0.75f, small)
            return bmp
        }

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, StepsWidget::class.java))
            ids.forEach { m.updateAppWidget(it, views(c, m.getAppWidgetOptions(it))) }
        }
    }
}
