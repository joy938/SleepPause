package com.joy.sleeppause

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var tvTimer: TextView
    private lateinit var tvSub: TextView
    private lateinit var cbFade: CheckBox
    private lateinit var runningRow: LinearLayout
    private lateinit var presetsBox: LinearLayout

    private val tickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 401)
        }
        syncUi()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(SleepService.BROADCAST_TICK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(tickReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(tickReceiver, filter)
        }
        syncUi()
    }

    override fun onPause() {
        try {
            unregisterReceiver(tickReceiver)
        } catch (_: Exception) {
        }
        super.onPause()
    }

    private fun startMinutes(mins: Int) {
        val i = Intent(this, SleepService::class.java).apply {
            action = SleepService.ACTION_START
            putExtra(SleepService.EXTRA_MINUTES, mins)
            putExtra(SleepService.EXTRA_FADE, cbFade.isChecked)
        }
        startForegroundService(i)
    }

    private fun showCustomDialog() {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "কত মিনিট? (যেমন: 20)"
        }
        AlertDialog.Builder(this)
            .setTitle("কাস্টম স্লিপ টাইমার")
            .setView(et)
            .setPositiveButton("শুরু করুন") { _, _ ->
                val m = et.text.toString().toIntOrNull()
                if (m != null && m in 1..360) {
                    startMinutes(m)
                } else {
                    Toast.makeText(this, "১ থেকে ৩৬০ মিনিটের মধ্যে দিন", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun syncUi() {
        if (SleepService.isRunning) {
            val sec = SleepService.remainingSec
            val m = sec / 60
            val s = sec % 60
            tvTimer.text = String.format(Locale.US, "%02d:%02d", m, s)
            tvTimer.setTextColor(Color.parseColor("#38BDF8"))
            tvSub.text = "টাইমার চলছে — স্ক্রিন বন্ধ রাখলেও কাজ করবে"
            runningRow.visibility = View.VISIBLE
            presetsBox.visibility = View.GONE
            cbFade.isEnabled = false
        } else {
            tvTimer.text = "00:00"
            tvTimer.setTextColor(Color.parseColor("#F8FAFC"))
            tvSub.text = if (SleepService.finishedRecently) {
                "✓ সময় শেষ — প্লেব্যাক বন্ধ করা হয়েছে"
            } else {
                "ঘুমানোর আগে একটি সময় বেছে নিন"
            }
            runningRow.visibility = View.GONE
            presetsBox.visibility = View.VISIBLE
            cbFade.isEnabled = true
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(dp(20), dp(34), dp(20), dp(20))
        }

        root.addView(makeText("🌙 SleepPause", 24f, "#F8FAFC", bold = true))
        root.addView(makeText("গান বা ভিডিও চলতে থাকলে নির্দিষ্ট সময় পর অটো-পজ", 13f, "#94A3B8"))

        // Countdown Card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundBg("#1E293B", 20, "#334155")
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }
        tvTimer = TextView(this).apply {
            text = "00:00"
            textSize = 48f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
        }
        tvSub = makeText("ঘুমানোর আগে একটি সময় বেছে নিন", 13f, "#94A3B8").apply {
            gravity = Gravity.CENTER
        }
        card.addView(tvTimer)
        card.addView(tvSub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        cbFade = CheckBox(this).apply {
            text = "শেষ ১০ সেকেন্ডে সাউন্ড আস্তে আস্তে কমাও (Fade-out)"
            isChecked = true
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13.5f
        }
        root.addView(cbFade, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // Running Controls
        runningRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(16), 0, 0)
        }
        val btnAdd5 = makeBtn("+৫ মিনিট", "#0284C7") {
            startService(Intent(this, SleepService::class.java).setAction(SleepService.ACTION_ADD_5))
        }
        val btnCancel = makeBtn("বাতিল করুন", "#DC2626") {
            startService(Intent(this, SleepService::class.java).setAction(SleepService.ACTION_CANCEL))
        }
        runningRow.addView(btnAdd5, LinearLayout.LayoutParams(0, dp(52), 1f).apply { rightMargin = dp(6) })
        runningRow.addView(btnCancel, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(6) })
        root.addView(runningRow)

        // Presets Grid
        presetsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(makeBtn("১৫ মিনিট", "#1E293B", "#334155") { startMinutes(15) }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { rightMargin = dp(6) })
        row1.addView(makeBtn("৩০ মিনিট", "#059669") { startMinutes(30) }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { leftMargin = dp(6) })

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(makeBtn("৪৫ মিনিট", "#1E293B", "#334155") { startMinutes(45) }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { rightMargin = dp(6) })
        row2.addView(makeBtn("৬০ মিনিট", "#1E293B", "#334155") { startMinutes(60) }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { leftMargin = dp(6) })

        val btnCustom = makeBtn("কাস্টম সময় সেট করুন", "#4F46E5") { showCustomDialog() }

        presetsBox.addView(row1)
        presetsBox.addView(row2, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        presetsBox.addView(btnCustom, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12) })
        root.addView(presetsBox)

        setContentView(root)
    }

    private fun makeBtn(txt: String, bg: String, stroke: String? = null, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = txt
            textSize = 15f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg(bg, 14, stroke)
            setOnClickListener { onClick() }
        }
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = txt
            textSize = size
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
