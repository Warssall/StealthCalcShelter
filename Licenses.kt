/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 */

package es.arena.stealthcalc

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.MenuItem
import android.widget.ScrollView
import android.widget.TextView

/**
 * Displays open-source notices using native Android views (ScrollView + TextView)
 * instead of WebView, eliminating the Chromium attack surface and app_webview cache directories.
 */
class Licenses : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)

        val padPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            16f,
            resources.displayMetrics
        ).toInt()

        val licenseBody = try {
            assets.open(LICENSE_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            "Apache License, Version 2.0"
        }

        val textView = TextView(this).apply {
            text = licenseBody
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#212121"))
            setPadding(padPx, padPx, padPx, padPx)
            setTextIsSelectable(true)
        }

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(textView)
        }

        setContentView(scrollView)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        private const val LICENSE_ASSET = "licenses.txt"
    }
}
