package com.madwad.steps

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Fit Journey, opened inside Mader Steps so it can read steps and feed the widget. */
class FitJourneyActivity : Activity() {

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var photoUri: Uri? = null
    private val handler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0B4F4A.toInt()
        window.navigationBarColor = 0xFFFFFFFF.toInt()
        StepService.createChannels(this)

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.databaseEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.setSupportMultipleWindows(false)
        web.addJavascriptInterface(Bridge(this), "MaderSteps")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.host == "madwad5446.github.io") return false
                return try { startActivity(Intent(Intent.ACTION_VIEW, u)); true } catch (e: Exception) { true }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                openChooser(params)
                return true
            }
        }
        setContentView(web)

        val saved = FitStore.url(this)
        if (saved == null) chooseSite() else web.loadUrl(saved)
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= 29 &&
            checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED &&
            !asked
        ) {
            asked = true
            requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), 9)
        }
        StepService.start(this)
        StepService.listen(this)
        if (::web.isInitialized) web.evaluateJavascript("window.fjResume && window.fjResume()", null)
    }

    override fun onPause() {
        StepService.stopListening(this)
        super.onPause()
    }

    private var asked = false

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        StepService.start(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.fjBack ? window.fjBack() : false)") { r ->
            if (r != "true") {
                if (web.canGoBack()) web.goBack() else moveTaskToBack(true)
            }
        }
    }

    // ---------- choose which Fit Journey to open ----------

    private fun chooseSite() {
        val labels = arrayOf(
            "Fit Journey\nmadwad5446.github.io/fitness",
            "Fit Journey (shared)\nmadwad5446.github.io/fit-journey"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Which Fit Journey is yours?")
            .setItems(labels) { _, which ->
                val u = if (which == 0) FitStore.MINE else FitStore.SHARED
                FitStore.setUrl(this, u)
                web.loadUrl(u)
            }
            .setCancelable(false)
            .show()
    }

    // ---------- photo and file picking (food photos, restoring backups) ----------

    private fun openChooser(params: WebChromeClient.FileChooserParams) {
        val wantsImage = params.acceptTypes.any { it.startsWith("image") }
        val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (wantsImage) "image/*" else "*/*"
        }
        val extras = mutableListOf<Intent>()
        photoUri = null
        if (wantsImage) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "fitjourney_${System.currentTimeMillis()}.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Fit Journey")
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    photoUri = uri
                    extras += Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                }
            } catch (e: Exception) {
            }
        }
        val chooser = Intent.createChooser(pick, if (wantsImage) "Take or choose a photo" else "Choose a file")
        if (extras.isNotEmpty()) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
        try {
            startActivityForResult(chooser, PICK)
        } catch (e: Exception) {
            fileCallback?.onReceiveValue(null)
            fileCallback = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK) return
        val cb = fileCallback ?: return
        fileCallback = null
        var result: Array<Uri>? = null
        if (resultCode == RESULT_OK) {
            val picked = data?.data
            result = when {
                picked != null -> arrayOf(picked)
                photoUri != null && hasData(photoUri!!) -> arrayOf(photoUri!!)
                else -> null
            }
        }
        if (result == null || result[0] != photoUri) photoUri?.let { runCatching { contentResolver.delete(it, null, null) } }
        cb.onReceiveValue(result)
    }

    private fun hasData(u: Uri): Boolean =
        runCatching { contentResolver.openInputStream(u)?.use { it.read() != -1 } ?: false }.getOrDefault(false)

    // ---------- the bridge Fit Journey calls as window.MaderSteps ----------

    inner class Bridge(private val c: Context) {
        @JavascriptInterface fun version(): Int = 3

        @JavascriptInterface fun getSteps(date: String): Int =
            runCatching { Store.steps(c, LocalDate.parse(date)) }.getOrDefault(0)

        /** Steps per day from..to (inclusive) as JSON {"2026-12-20": 5432, ...}; days with 0 are left out. */
        @JavascriptInterface fun getStepsRange(from: String, to: String): String {
            val out = JSONObject()
            runCatching {
                var d = LocalDate.parse(from)
                val end = LocalDate.parse(to)
                var n = 0
                while (!d.isAfter(end) && n < 1000) {
                    val s = Store.steps(c, d)
                    if (s > 0) out.put(d.toString(), s)
                    d = d.plusDays(1); n++
                }
            }
            return out.toString()
        }

        @JavascriptInterface fun getStepGoal(): Int = Store.goal(c)

        @JavascriptInterface fun setStepGoal(goal: Int) {
            if (goal < 500 || goal > 100000 || goal == Store.goal(c)) return
            Store.saveSettings(c, goal, Store.heightIn(c), Store.weightLb(c), Store.metric(c))
            refreshAll()
        }

        /** Height in inches and weight in pounds; 0 keeps the current value. */
        @JavascriptInterface fun setProfile(heightIn: Int, weightLb: Int) {
            val h = if (heightIn in 36..96) heightIn else Store.heightIn(c)
            val w = if (weightLb in 60..700) weightLb else Store.weightLb(c)
            if (h == Store.heightIn(c) && w == Store.weightLb(c)) return
            Store.saveSettings(c, Store.goal(c), h, w, Store.metric(c))
            refreshAll()
        }

        @JavascriptInterface fun pushSummary(json: String) {
            FitStore.setSummary(c, json)
            FitWidget.updateAll(c)
            runCatching { Reminders.clearDone(c, JSONObject(json)) }
        }

        /** {"on":true,"t1":"18:00","t2":"20:00"} */
        @JavascriptInterface fun setReminders(json: String) { Reminders.save(c, json) }

        @JavascriptInterface fun getReminders(): String = Reminders.settingsJson(c)

        /** Full notification setup: {"on":true,"list":[...]} */
        @JavascriptInterface fun setNotifications(json: String) { Reminders.saveAll(c, json) }

        @JavascriptInterface fun getNotifications(): String = Reminders.settingsJson(c)

        /** Sends one notification now so the user can see how it looks. */
        @JavascriptInterface fun testNotification(json: String) { Reminders.test(c, json) }

        @JavascriptInterface fun notificationsAllowed(): Boolean =
            c.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()

        @JavascriptInterface fun getWidgetConfig(): String = FitStore.config(c).toString()

        @JavascriptInterface fun setWidgetConfig(json: String) {
            FitStore.setConfig(c, json)
            FitWidget.updateAll(c)
        }

        @JavascriptInterface fun takePending(): String = FitStore.takePending(c)

        @JavascriptInterface fun keepScreenOn(on: Boolean) {
            runOnUiThread {
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        /** Saves a backup file to Downloads. Returns where it went, or "" if it failed. */
        @JavascriptInterface fun saveFile(name: String, text: String): String {
            return try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, "application/json")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return ""
                    c.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                    "Downloads/$name"
                } else {
                    val dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return ""
                    File(dir, name).writeText(text)
                    File(dir, name).absolutePath
                }
            } catch (e: Exception) {
                ""
            }
        }

        @JavascriptInterface fun toast(msg: String) {
            runOnUiThread { Toast.makeText(c, msg, Toast.LENGTH_SHORT).show() }
        }

        @JavascriptInterface fun openSteps() {
            runOnUiThread { startActivity(Intent(c, MainActivity::class.java)) }
        }

        @JavascriptInterface fun switchSite() {
            runOnUiThread { chooseSite() }
        }

        private fun refreshAll() {
            handler.post {
                StepService.refresh(c)
                StepsWidget.updateAll(c)
                FitWidget.updateAll(c)
            }
        }
    }

    companion object {
        const val PICK = 41
    }
}
