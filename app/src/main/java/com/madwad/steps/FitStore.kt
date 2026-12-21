package com.madwad.steps

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Data shared between Fit Journey (inside the app) and the Fit Journey widget. */
object FitStore {
    const val MINE = "https://madwad5446.github.io/fitness/"
    const val SHARED = "https://madwad5446.github.io/fit-journey/"

    private fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences("fitjourney", Context.MODE_PRIVATE)

    // ---- which Fit Journey site to open ----
    fun url(c: Context): String? = prefs(c).getString("url", null)
    fun setUrl(c: Context, u: String?) { prefs(c).edit().putString("url", u).apply() }

    // ---- today's summary sent by Fit Journey ----
    fun summary(c: Context): JSONObject =
        runCatching { JSONObject(prefs(c).getString("summary", "{}") ?: "{}") }.getOrDefault(JSONObject())

    fun setSummary(c: Context, json: String) {
        if (runCatching { JSONObject(json) }.isSuccess) prefs(c).edit().putString("summary", json).apply()
    }

    // ---- which widget sections are shown ----
    val DEFAULTS = linkedMapOf(
        "steps" to true, "cal" to true, "pro" to false, "water" to true,
        "supp" to true, "ex" to true, "buttons" to true
    )

    fun config(c: Context): JSONObject {
        val saved = runCatching { JSONObject(prefs(c).getString("widget", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val out = JSONObject()
        DEFAULTS.forEach { (k, v) -> out.put(k, if (saved.has(k)) saved.optBoolean(k, v) else v) }
        return out
    }

    fun setConfig(c: Context, json: String) {
        if (runCatching { JSONObject(json) }.isSuccess) prefs(c).edit().putString("widget", json).apply()
    }

    // ---- taps on the widget waiting for Fit Journey to pick them up ----
    @Synchronized
    fun addPending(c: Context, action: JSONObject) {
        val arr = runCatching { JSONArray(prefs(c).getString("pending", "[]")) }.getOrDefault(JSONArray())
        arr.put(action)
        prefs(c).edit().putString("pending", arr.toString()).apply()
    }

    @Synchronized
    fun takePending(c: Context): String {
        val s = prefs(c).getString("pending", "[]") ?: "[]"
        prefs(c).edit().putString("pending", "[]").apply()
        return s
    }
}
