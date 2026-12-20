package com.madwad.steps

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Restarts counting after the phone reboots or the app updates. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        StepService.start(context)
    }
}

/** Home screen widget showing today's steps. */
class StepsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context))
    }

    companion object {
        fun views(c: Context): RemoteViews {
            val steps = Store.steps(c)
            val goal = Store.goal(c)
            val v = RemoteViews(c.packageName, R.layout.widget_steps)
            v.setTextViewText(R.id.w_label, if (steps >= goal) "TODAY  ✓ GOAL MET" else "TODAY")
            v.setTextViewText(R.id.w_steps, Store.fmt(steps))
            v.setTextViewText(R.id.w_goal, "/ ${Store.fmt(goal)}")
            v.setProgressBar(R.id.w_bar, goal.coerceAtLeast(1), steps.coerceAtMost(goal), false)
            val streak = Store.currentStreak(c)
            val streakText = if (streak > 0) "  ·  🔥 $streak" else ""
            v.setTextViewText(
                R.id.w_sub,
                "${Store.distanceText(c, steps)}  ·  ${Store.fmt(Store.calories(c, steps))} cal$streakText"
            )
            v.setOnClickPendingIntent(R.id.w_root, StepService.openApp(c))
            return v
        }

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, StepsWidget::class.java))
            if (ids.isNotEmpty()) m.updateAppWidget(ids, views(c))
        }
    }
}
