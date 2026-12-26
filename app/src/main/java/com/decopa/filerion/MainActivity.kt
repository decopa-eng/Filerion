package com.decopa.filerion

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Button

/** Foundation preview: immutable sample data, not a real storage provider. */
class MainActivity : Activity() {
    private val backgroundColor = Color.rgb(11, 21, 37)
    private val surface = Color.rgb(21, 36, 58)
    private val foregroundColor = Color.rgb(239, 245, 255)
    private val muted = Color.rgb(167, 184, 207)
    private val accent = Color.rgb(118, 185, 255)
    private var folder = 0
    private var removeBackCallback: (() -> Unit)? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun panel() = GradientDrawable().apply {
        setColor(surface)
        cornerRadius = dp(14).toFloat()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = savedInstanceState?.getInt("sample_folder")?.takeIf { it in 0..3 } ?: 0
        render()
    }

    private fun goBack() {
        if (folder == 0) finish() else {
            folder = 0
            render()
        }
    }

    // Only Android 10–12L use this legacy callback; API 33+ uses the platform dispatcher.
    @SuppressLint("GestureBackNavigation")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < 33 && folder != 0) goBack()
        else super.onBackPressed()
    }

    private fun updateBackCallback() {
        removeBackCallback?.invoke()
        removeBackCallback = null
        if (Build.VERSION.SDK_INT >= 33 && folder != 0) {
            val dispatcher = onBackInvokedDispatcher
            val callback = android.window.OnBackInvokedCallback { goBack() }
            dispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback
            )
            removeBackCallback = { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
    }

    override fun onDestroy() {
        removeBackCallback?.invoke()
        removeBackCallback = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("sample_folder", folder)
        super.onSaveInstanceState(outState)
    }

    private fun render() {
        val scroll = ScrollView(this).apply { setBackgroundColor(backgroundColor); isFillViewport = true }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        scroll.addView(column)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        column.addView(text(getString(R.string.app_name), 32f, foregroundColor, true))
        column.addView(text(getString(R.string.tagline), 12f, accent, true))
        column.addView(text(getString(R.string.sample_notice), 14f, muted).apply {
            setPadding(0, dp(12), 0, dp(24))
        })
        val title = when (folder) {
            1 -> R.string.documents
            2 -> R.string.pictures
            3 -> R.string.downloads
            else -> R.string.folders
        }
        column.addView(text(getString(title), 23f, foregroundColor, true))
        if (folder != 0) {
            column.addView(Button(this).apply {
                text = getString(R.string.back)
                setOnClickListener { goBack() }
            })
        }
        fun row(label: Int, subtitle: Int, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = panel()
                setPadding(dp(16), dp(12), dp(16), dp(12))
                minimumHeight = dp(64)
                isClickable = true
                isFocusable = true
                contentDescription = getString(label) + ", " + getString(subtitle)
                setOnClickListener { action() }
                addView(text(getString(label), 18f, foregroundColor, true).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
                addView(text(getString(subtitle), 13f, muted).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            }
            column.addView(item, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        fun preview() {
            AlertDialog.Builder(this).setMessage(R.string.sample_file)
                .setPositiveButton(android.R.string.ok, null).show()
        }
        when (folder) {
            0 -> {
                row(R.string.documents, R.string.folder) { folder = 1; render() }
                row(R.string.pictures, R.string.folder) { folder = 2; render() }
                row(R.string.downloads, R.string.folder) { folder = 3; render() }
            }
            1 -> row(R.string.sample_document, R.string.file) { preview() }
            2 -> row(R.string.sample_picture, R.string.file) { preview() }
            else -> column.addView(text(getString(R.string.empty), 16f, muted))
        }
        column.addView(text(getString(R.string.development), 14f, muted).apply {
            setPadding(0, dp(24), 0, dp(16))
        })
        setContentView(scroll)
        scroll.requestApplyInsets()
        updateBackCallback()
    }
}
