package com.madwad.steps

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var ring: RingView
    private lateinit var distVal: TextView
    private lateinit var calVal: TextView
    private lateinit var streakVal: TextView
    private lateinit var bestText: TextView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var bannerBtn: Button
    private lateinit var week: WeekView
    private lateinit var cal: CalendarView
    private lateinit var monthTitle: TextView
    private lateinit var monthSummary: TextView
    private lateinit var dayDetail: TextView

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Pal.BG
        window.navigationBarColor = Pal.BG
        StepService.createChannels(this)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        askPermissions()
        StepService.start(this)
        StepService.listen(this)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        StepService.stopListening(this)
        super.onPause()
    }

    // ---------- permissions ----------

    private fun askPermissions() {
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 29 &&
            checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.ACTIVITY_RECOGNITION
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty() && !askedThisSession) {
            askedThisSession = true
            requestPermissions(need.toTypedArray(), 7)
        }
    }

    private var askedThisSession = false

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        StepService.start(this)
        StepService.listen(this)
        refresh()
    }

    private fun ignoringBattery(): Boolean =
        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun updateBanner() {
        when {
            !StepService.hasSensor(this) -> showBanner(
                "This phone has no step counter sensor, so steps can't be counted.", null, null
            )
            !StepService.hasPermission(this) -> showBanner(
                "Mader Steps needs the \"Physical activity\" permission to count your steps.", "Open settings"
            ) {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
            !ignoringBattery() && !Store.batteryAsked(this) -> showBanner(
                "For the widget to stay current while the app is closed, let Mader Steps run without battery limits.",
                "Allow"
            ) {
                Store.setBatteryAsked(this)
                try {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
            else -> banner.visibility = View.GONE
        }
    }

    private fun showBanner(text: String, btn: String?, action: (() -> Unit)?) {
        banner.visibility = View.VISIBLE
        bannerText.text = text
        if (btn == null || action == null) {
            bannerBtn.visibility = View.GONE
        } else {
            bannerBtn.visibility = View.VISIBLE
            bannerBtn.text = btn
            bannerBtn.setOnClickListener { action() }
        }
    }

    // ---------- data -> screen ----------

    private fun refresh() {
        val steps = Store.steps(this)
        val goal = Store.goal(this)
        ring.steps = steps
        ring.goal = goal
        ring.invalidate()
        distVal.text = Store.distanceText(this, steps)
        calVal.text = Store.fmt(Store.calories(this, steps))
        val streak = Store.currentStreak(this)
        streakVal.text = if (streak > 0) "🔥 $streak" else "0"
        val best = Store.bestStreak(this)
        bestText.text = "Best streak: $best day${if (best == 1) "" else "s"}"

        val today = LocalDate.now()
        week.days = (6 downTo 0).map { today.minusDays(it.toLong()) }
        week.goal = goal
        week.invalidate()
        cal.invalidate()
        updateMonthSummary()
        cal.selected?.let { showDay(it) }
        updateBanner()
    }

    private fun updateMonthSummary() {
        val m = cal.month
        monthTitle.text = "${m.month.getDisplayName(TextStyle.FULL, Locale.US)} ${m.year}"
        val today = LocalDate.now()
        var total = 0
        var met = 0
        var counted = 0
        for (d in 1..m.lengthOfMonth()) {
            val date = m.atDay(d)
            if (date.isAfter(today)) break
            counted++
            val s = Store.steps(this, date)
            total += s
            if (s >= Store.goalFor(this, date)) met++
        }
        val avg = if (counted > 0) total / counted else 0
        monthSummary.text = "${Store.fmt(total)} steps  ·  goal met $met of $counted days  ·  avg ${Store.fmt(avg)}/day"
    }

    private fun showDay(d: LocalDate) {
        val s = Store.steps(this, d)
        val g = Store.goalFor(this, d)
        val label = d.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
        val mark = if (s >= g) "  ✓ goal met" else "  ·  ${Store.fmt((g - s).coerceAtLeast(0))} short"
        dayDetail.text = "$label:  ${Store.fmt(s)} steps  ·  ${Store.distanceText(this, s)}  ·  " +
            "${Store.fmt(Store.calories(this, s))} cal$mark"
        dayDetail.visibility = View.VISIBLE
    }

    // ---------- layout ----------

    private fun build(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18f), px(16f), px(18f), px(28f))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("Mader Steps", 24f, Pal.TEXT, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val gear = text("⚙", 26f, Pal.MUTED).apply {
            setPadding(px(10f), px(4f), px(4f), px(4f))
            setOnClickListener { openSettings() }
        }
        val fit = text("🏋", 24f, Pal.TEAL).apply {
            setPadding(px(10f), px(4f), px(6f), px(4f))
            contentDescription = "Open Fit Journey"
            setOnClickListener { startActivity(Intent(this@MainActivity, FitJourneyActivity::class.java)) }
        }
        header.addView(fit)
        header.addView(gear)
        root.addView(header)
        root.addView(text(
            LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)), 13f, Pal.MUTED
        ))

        // Banner
        banner = card().apply { visibility = View.GONE }
        bannerText = text("", 14f, Pal.TEXT)
        bannerBtn = Button(this).apply {
            isAllCaps = false
            setTextColor(Pal.BG)
            background = rounded(Pal.TEAL, 10f)
        }
        banner.addView(bannerText)
        banner.addView(bannerBtn, LinearLayout.LayoutParams(WRAP_CONTENT, px(40f)).apply { topMargin = px(10f) })
        root.addView(banner, topMargin(14f))

        // Ring
        ring = RingView(this)
        root.addView(ring, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(18f) })

        // Stat tiles
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        distVal = tile(tiles, "Distance")
        calVal = tile(tiles, "Calories")
        streakVal = tile(tiles, "Streak")
        root.addView(tiles, topMargin(18f))
        bestText = text("", 13f, Pal.MUTED).apply { gravity = Gravity.END }
        root.addView(bestText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6f) })

        // Week chart
        val weekCard = card()
        weekCard.addView(text("Last 7 days", 15f, Pal.TEXT, bold = true))
        week = WeekView(this).apply {
            stepsOf = { Store.steps(this@MainActivity, it) }
            goalOf = { Store.goalFor(this@MainActivity, it) }
        }
        weekCard.addView(week, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(10f) })
        root.addView(weekCard, topMargin(16f))

        // Calendar
        val calCard = card()
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prev = text("‹", 28f, Pal.TEXT).apply { setPadding(px(4f), 0, px(16f), 0) }
        val next = text("›", 28f, Pal.TEXT).apply { setPadding(px(16f), 0, px(4f), 0) }
        monthTitle = text("", 15f, Pal.TEXT, bold = true).apply { gravity = Gravity.CENTER }
        nav.addView(prev)
        nav.addView(monthTitle, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        nav.addView(next)
        calCard.addView(nav)
        cal = CalendarView(this).apply {
            stepsOf = { Store.steps(this@MainActivity, it) }
            goalOf = { Store.goalFor(this@MainActivity, it) }
            onPick = { showDay(it) }
        }
        prev.setOnClickListener { changeMonth(-1L) }
        next.setOnClickListener { changeMonth(1L) }
        calCard.addView(cal, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8f) })
        dayDetail = text("", 13f, Pal.GOLD).apply { visibility = View.GONE }
        calCard.addView(dayDetail, topMargin(8f))
        monthSummary = text("", 12.5f, Pal.MUTED)
        calCard.addView(monthSummary, topMargin(8f))
        val legend = text("● goal met    ● partial    ○ today    tap a day for details", 11.5f, Pal.FAINT)
        calCard.addView(legend, topMargin(6f))
        root.addView(calCard, topMargin(16f))

        return ScrollView(this).apply {
            setBackgroundColor(Pal.BG)
            isFillViewport = true
            addView(root)
        }
    }

    private fun changeMonth(by: Long) {
        val m = cal.month.plusMonths(by)
        if (m.isAfter(YearMonth.now())) return
        cal.month = m
        cal.selected = null
        dayDetail.visibility = View.GONE
        cal.requestLayout()
        cal.invalidate()
        updateMonthSummary()
    }

    private fun tile(parent: LinearLayout, label: String): TextView {
        val t = card().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(8f), px(12f), px(8f), px(12f)) }
        val v = text("", 18f, Pal.TEXT, bold = true).apply { gravity = Gravity.CENTER }
        t.addView(v)
        t.addView(text(label, 12f, Pal.MUTED).apply { gravity = Gravity.CENTER })
        val lp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        if (parent.childCount > 0) lp.leftMargin = px(10f)
        parent.addView(t, lp)
        return v
    }

    // ---------- settings ----------

    private fun openSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22f), px(8f), px(22f), 0)
        }
        fun field(label: String, value: Int): EditText {
            box.addView(text(label, 13f, Pal.MUTED), topMargin(10f))
            val e = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(value.toString())
                setTextColor(Pal.TEXT)
                setSelectAllOnFocus(true)
            }
            box.addView(e)
            return e
        }
        val goal = field("Daily step goal", Store.goal(this))
        val h = Store.heightIn(this)
        val ft = field("Height (feet)", h / 12)
        val inch = field("Height (inches)", h % 12)
        val wt = field("Weight (lb)", Store.weightLb(this))
        val km = Switch(this).apply {
            text = "Show distance in kilometers"
            setTextColor(Pal.TEXT)
            isChecked = Store.metric(this@MainActivity)
        }
        box.addView(km, topMargin(14f))
        box.addView(text("Distance and calories are estimated from your height and weight.", 12f, Pal.FAINT), topMargin(10f))
        box.addView(text("Fit Journey: " + (FitStore.url(this)?.removePrefix("https://")?.trimEnd('/') ?: "not chosen yet"), 13f, Pal.MUTED), topMargin(14f))
        box.addView(Button(this).apply {
            text = "Change Fit Journey link"
            setOnClickListener {
                FitStore.setUrl(this@MainActivity, null)
                startActivity(Intent(this@MainActivity, FitJourneyActivity::class.java))
            }
        })

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Settings")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                val g = goal.text.toString().toIntOrNull()?.coerceIn(500, 100000) ?: Store.goal(this)
                val f = ft.text.toString().toIntOrNull() ?: (h / 12)
                val i = inch.text.toString().toIntOrNull() ?: (h % 12)
                val height = (f * 12 + i).coerceIn(36, 96)
                val w = wt.text.toString().toIntOrNull()?.coerceIn(60, 700) ?: Store.weightLb(this)
                Store.saveSettings(this, g, height, w, km.isChecked)
                StepService.refresh(this)
                StepsWidget.updateAll(this)
                FitWidget.updateAll(this)
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- helpers ----------

    private fun px(v: Float): Int = dp(v).toInt()

    private fun topMargin(v: Float) =
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(v) }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Pal.CARD, 16f)
        setPadding(px(16f), px(14f), px(16f), px(14f))
    }
}
