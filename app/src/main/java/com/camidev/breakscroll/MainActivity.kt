package com.camidev.breakscroll

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.camidev.breakscroll.accessibility.InstagramScrollAccessibilityService
import com.camidev.breakscroll.accessibility.ScrollSessionState
import com.camidev.breakscroll.data.ScrollCountStore

class MainActivity : AppCompatActivity() {

    private lateinit var store: ScrollCountStore
    private lateinit var statusText: TextView
    private lateinit var sessionCountText: TextView
    private lateinit var todayCountText: TextView
    private lateinit var historyContainer: LinearLayout
    private lateinit var currentLimitText: TextView
    private lateinit var maxLimitInput: EditText

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* sem ação extra */ }

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val today = intent.getIntExtra(Constants.EXTRA_TODAY_COUNT, store.getTodayCount())
            val session = intent.getIntExtra(Constants.EXTRA_SESSION_COUNT, ScrollSessionState.sessionCount)
            todayCountText.text = getString(R.string.label_today_count, today)
            sessionCountText.text = getString(R.string.label_session_count, session)
            renderHistory()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        store = ScrollCountStore(applicationContext)
        statusText = findViewById(R.id.statusText)
        sessionCountText = findViewById(R.id.sessionCountText)
        todayCountText = findViewById(R.id.todayCountText)
        historyContainer = findViewById(R.id.historyContainer)
        currentLimitText = findViewById(R.id.currentLimitText)
        maxLimitInput = findViewById(R.id.maxLimitInput)

        findViewById<Button>(R.id.enableButton).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.saveLimitButton).setOnClickListener {
            val limit = maxLimitInput.text.toString().toIntOrNull() ?: 0
            store.setMaxLimit(limit)
            maxLimitInput.text.clear()
            renderCurrentLimit()
        }

        requestNotificationPermissionIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(Constants.ACTION_SCROLL_UPDATE)
        ContextCompat.registerReceiver(this, updateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(updateReceiver)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        todayCountText.text = getString(R.string.label_today_count, store.getTodayCount())
        sessionCountText.text = getString(R.string.label_session_count, ScrollSessionState.sessionCount)
        renderHistory()
        renderCurrentLimit()
    }

    private fun renderCurrentLimit() {
        val limit = store.getMaxLimit()
        currentLimitText.text = if (limit > 0) {
            getString(R.string.label_current_limit, limit)
        } else {
            getString(R.string.label_current_limit_disabled)
        }
    }

    private fun refreshStatus() {
        val enabled = isAccessibilityServiceEnabled()
        statusText.text = if (enabled) {
            getString(R.string.status_service_enabled)
        } else {
            getString(R.string.status_service_disabled)
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabledServices = manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        )
        return enabledServices.any {
            it.resolveInfo.serviceInfo.packageName == packageName &&
                it.resolveInfo.serviceInfo.name == InstagramScrollAccessibilityService::class.java.name
        }
    }

    private fun renderHistory() {
        historyContainer.removeAllViews()
        store.getHistory(Constants.HISTORY_DAYS).forEach { (date, count) ->
            val row = TextView(this).apply {
                text = getString(R.string.label_history_row, date, count)
                setPadding(0, 8, 0, 8)
            }
            historyContainer.addView(row)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
