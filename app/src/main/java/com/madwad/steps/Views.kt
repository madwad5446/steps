package com.madwad.steps

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.min

object Pal {
    const val BG = 0xFF0B141C.toInt()
    const val CARD = 0xFF15212C.toInt()
    const val TRACK = 0xFF223241.toInt()
    const val TEAL = 0xFF2DD4BF.toInt()
    const val GREEN = 0xFF22C55E.toInt()
    const val GOLD = 0xFFFACC15.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFF8FA3B5.toInt()
    const val FAINT = 0xFF4A5C6C.toInt()
}

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun View.dp(v: Float): Float = context.dp(v)

/** Big circular progress ring with today's steps in the middle. */
class RingView(c: Context) : View(c) {
    var steps = 0
    var goal = 6000

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Pal.TRACK; strokeCap = Paint.Cap.ROUND
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.TEXT; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.MUTED; textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val size = min(w, dp(270f).toInt())
        setMeasuredDimension(w, size)
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val stroke = size * 0.075f
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        val cx = width / 2f
        val cy = height / 2f
        val r = size / 2f - stroke
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 0f, 360f, false, track)

        val frac = if (goal > 0) steps.toFloat() / goal else 0f
        arc.color = if (frac >= 1f) Pal.GOLD else Pal.TEAL
        val sweep = 360f * frac.coerceAtMost(1f)
        if (sweep > 0f) canvas.drawArc(rect, -90f, sweep.coerceAtLeast(1f), false, arc)
        if (frac > 1f) {
            // Second lap in green for steps beyond the goal
            arc.color = Pal.GREEN
            canvas.drawArc(rect, -90f, 360f * (frac - 1f).coerceAtMost(1f), false, arc)
        }

        big.textSize = size * 0.19f
        small.textSize = size * 0.058f
        canvas.drawText(Store.fmt(steps), cx, cy + big.textSize * 0.25f, big)
        canvas.drawText("of ${Store.fmt(goal)} steps", cx, cy + big.textSize * 0.25f + small.textSize * 1.8f, small)
        val pct = if (goal > 0) (steps * 100L / goal).toInt() else 0
        small.color = if (pct >= 100) Pal.GOLD else Pal.MUTED
        canvas.drawText(if (pct >= 100) "★ $pct%" else "$pct%", cx, cy - big.textSize * 0.75f, small)
        small.color = Pal.MUTED
    }
}

/** Bar chart of the last 7 days with a dashed goal line. */
class WeekView(c: Context) : View(c) {
    var days: List<LocalDate> = emptyList()
    var stepsOf: (LocalDate) -> Int = { 0 }
    var goalOf: (LocalDate) -> Int = { 6000 }
    var goal = 6000

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Pal.GOLD; alpha = 170
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.MUTED; textAlign = Paint.Align.CENTER }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.TEXT; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(170f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (days.isEmpty()) return
        label.textSize = dp(12f)
        value.textSize = dp(10.5f)
        line.strokeWidth = dp(1.5f)
        line.pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)

        val top = dp(18f)
        val bottom = height - dp(22f)
        val chartH = bottom - top
        val max = maxOf(goal * 1.15f, days.maxOf { stepsOf(it) }.toFloat(), 1f)
        val slot = width.toFloat() / days.size
        val bw = slot * 0.55f
        val today = LocalDate.now()

        for ((i, d) in days.withIndex()) {
            val s = stepsOf(d)
            val cx = slot * i + slot / 2f
            val h = chartH * (s / max)
            bar.color = when {
                s >= goalOf(d) -> Pal.GREEN
                d == today -> Pal.TEAL
                else -> Pal.FAINT
            }
            rect.set(cx - bw / 2f, bottom - h.coerceAtLeast(dp(3f)), cx + bw / 2f, bottom)
            canvas.drawRoundRect(rect, dp(5f), dp(5f), bar)
            if (s > 0) canvas.drawText(short(s), cx, rect.top - dp(4f), value)
            label.color = if (d == today) Pal.TEXT else Pal.MUTED
            canvas.drawText(
                d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US).take(2),
                cx, height - dp(5f), label
            )
        }
        val gy = bottom - chartH * (goal / max)
        canvas.drawLine(0f, gy, width.toFloat(), gy, line)
    }

    private fun short(n: Int): String =
        if (n >= 1000) String.format(Locale.US, "%.1fk", n / 1000f) else n.toString()
}

/** Month grid: green = goal met, teal shading = partial, outline = today. */
class CalendarView(c: Context) : View(c) {
    var month: YearMonth = YearMonth.now()
    var selected: LocalDate? = null
    var stepsOf: (LocalDate) -> Int = { 0 }
    var goalOf: (LocalDate) -> Int = { 6000 }
    var onPick: (LocalDate) -> Unit = {}

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.MUTED; textAlign = Paint.Align.CENTER }

    private fun firstCol(): Int = month.atDay(1).dayOfWeek.value % 7 // Sunday = 0
    private fun rows(): Int = (firstCol() + month.lengthOfMonth() + 6) / 7
    private fun cell(): Float = width / 7f
    private fun headH(): Float = dp(24f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (headH() + (w / 7f) * rows()).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cs = cell()
        head.textSize = dp(12f)
        num.textSize = dp(13f)
        ring.strokeWidth = dp(1.8f)
        val names = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
        for ((i, d) in names.withIndex()) {
            canvas.drawText(d.getDisplayName(TextStyle.NARROW, Locale.US), cs * i + cs / 2f, dp(16f), head)
        }
        val today = LocalDate.now()
        val r = cs * 0.40f
        for (day in 1..month.lengthOfMonth()) {
            val date = month.atDay(day)
            val idx = firstCol() + day - 1
            val cx = cs * (idx % 7) + cs / 2f
            val cy = headH() + cs * (idx / 7) + cs / 2f
            val s = stepsOf(date)
            val g = goalOf(date).coerceAtLeast(1)
            val future = date.isAfter(today)
            num.color = Pal.TEXT
            when {
                future -> num.color = Pal.FAINT
                s >= g -> { fill.color = Pal.GREEN; canvas.drawCircle(cx, cy, r, fill); num.color = 0xFF06210F.toInt() }
                s > 0 -> {
                    fill.color = Pal.TEAL
                    fill.alpha = (40 + 150 * s / g).coerceIn(40, 190)
                    canvas.drawCircle(cx, cy, r, fill)
                    fill.alpha = 255
                }
                else -> { fill.color = Pal.CARD; canvas.drawCircle(cx, cy, r, fill); num.color = Pal.MUTED }
            }
            if (date == selected) { ring.color = Pal.GOLD; canvas.drawCircle(cx, cy, r + dp(2.5f), ring) }
            else if (date == today) { ring.color = Pal.TEXT; canvas.drawCircle(cx, cy, r + dp(2.5f), ring) }
            canvas.drawText(day.toString(), cx, cy + num.textSize * 0.35f, num)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) return true
        if (e.action == MotionEvent.ACTION_UP) {
            val cs = cell()
            val col = (e.x / cs).toInt()
            val row = ((e.y - headH()) / cs).toInt()
            if (e.y < headH() || col !in 0..6 || row < 0 || row >= rows()) return true
            val day = row * 7 + col - firstCol() + 1
            if (day in 1..month.lengthOfMonth()) {
                val d = month.atDay(day)
                if (!d.isAfter(LocalDate.now())) {
                    selected = d
                    onPick(d)
                    invalidate()
                }
            }
            return true
        }
        return super.onTouchEvent(e)
    }
}
