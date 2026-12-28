package com.netbox.datamonitor

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var report: TextView
    private lateinit var todayButton: Button
    private lateinit var monthButton: Button
    private var showingMonth = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refresh()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 24)
            setBackgroundColor(0xFF101820.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)

        val title = TextView(this).apply {
            text = "NetBox Data Monitor"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 18)
        }
        root.addView(title)

        status = TextView(this).apply {
            textSize = 17f
            setTextColor(0xFFFFD166.toInt())
            setPadding(0, 8, 0, 16)
        }
        root.addView(status)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        todayButton = Button(this).apply {
            text = "Today"
            isAllCaps = false
            setOnClickListener { showingMonth = false; refresh() }
        }
        monthButton = Button(this).apply {
            text = "This month"
            isAllCaps = false
            setOnClickListener { showingMonth = true; refresh() }
        }
        controls.addView(todayButton)
        controls.addView(monthButton)
        root.addView(controls)

        val refreshButton = Button(this).apply {
            text = "Refresh"
            isAllCaps = false
            setOnClickListener { refresh() }
        }
        root.addView(refreshButton)

        report = TextView(this).apply {
            textSize = 17f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 20, 0, 20)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        root.addView(report)

        val permissionButton = Button(this).apply {
            text = "Open Usage Access settings"
            isAllCaps = false
            setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: Exception) {
                    status.text = "Could not open Usage Access settings on this TV."
                }
            }
        }
        root.addView(permissionButton)

        val note = TextView(this).apply {
            text = "Counts are provided by Android system network statistics. Some TV firmware may omit or group certain system traffic. Compare the total with your modem/provider counter before relying on it."
            textSize = 14f
            setTextColor(0xFFB8C4CE.toInt())
            setPadding(0, 18, 0, 0)
        }
        root.addView(note)
    }

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun refresh() {
        if (!hasUsageAccess()) {
            status.text = "Permission required: enable Usage Access for NetBox Data Monitor."
            report.text = "1) Select 'Open Usage Access settings'.\n2) Find NetBox Data Monitor.\n3) Turn its access ON.\n4) Return here and press Refresh."
            return
        }

        status.text = "Reading Android network statistics…"
        report.text = ""
        val now = System.currentTimeMillis()
        val start = if (showingMonth) startOfMonth(now) else startOfDay(now)

        worker.execute {
            val result = try {
                readUsage(start, now)
            } catch (se: SecurityException) {
                "Android denied access to network statistics.\nCheck Usage Access and try again."
            } catch (e: Exception) {
                "Could not read statistics: ${e.javaClass.simpleName}: ${e.message ?: "unknown error"}"
            }
            runOnUiThread {
                status.text = if (showingMonth) "Report: this month" else "Report: today"
                report.text = result
            }
        }
    }

    private data class Totals(var rx: Long = 0L, var tx: Long = 0L)

    private fun readUsage(start: Long, end: Long): String {
        val nsm = getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val byUid = mutableMapOf<Int, Totals>()
        val networkTypes = listOf(
            ConnectivityManager.TYPE_WIFI to "Wi-Fi",
            ConnectivityManager.TYPE_MOBILE to "Mobile",
            ConnectivityManager.TYPE_ETHERNET to "Ethernet"
        )
        val errors = mutableListOf<String>()

        for ((type, label) in networkTypes) {
            var stats: NetworkStats? = null
            try {
                stats = nsm.querySummary(type, null, start, end)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    if (!stats.getNextBucket(bucket)) break
                    val uid = bucket.uid
                    if (uid < 0) continue
                    val t = byUid.getOrPut(uid) { Totals() }
                    t.rx += max(0L, bucket.rxBytes)
                    t.tx += max(0L, bucket.txBytes)
                }
            } catch (e: Exception) {
                errors.add("$label: ${e.javaClass.simpleName}")
            } finally {
                stats?.close()
            }
        }

        val pm = packageManager
        val rows = mutableListOf<Triple<String, Long, Long>>()
        var systemRx = 0L
        var systemTx = 0L

        for ((uid, totals) in byUid) {
            val packages = try { pm.getPackagesForUid(uid) } catch (_: Exception) { null }
            val label = packages?.firstOrNull()?.let { pkg ->
                try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
                catch (_: Exception) { pkg }
            } ?: when (uid) {
                NetworkStats.Bucket.UID_REMOVED -> "Removed apps"
                NetworkStats.Bucket.UID_TETHERING -> "Tethering"
                else -> "System / unidentified (UID $uid)"
            }

            if (packages.isNullOrEmpty() || uid < 10000) {
                systemRx += totals.rx
                systemTx += totals.tx
            } else {
                rows.add(Triple(label, totals.rx, totals.tx))
            }
        }

        rows.sortByDescending { it.second + it.third }
        val totalRx = byUid.values.sumOf { it.rx }
        val totalTx = byUid.values.sumOf { it.tx }
        val period = if (showingMonth) "This month" else "Today"
        val sb = StringBuilder()
        sb.append("$period — all interfaces\n")
        sb.append("Received: ${formatBytes(totalRx)}\n")
        sb.append("Sent:     ${formatBytes(totalTx)}\n")
        sb.append("Total:    ${formatBytes(totalRx + totalTx)}\n\n")
        sb.append("PER-APP USAGE (download / upload)\n")
        if (rows.isEmpty()) {
            sb.append("No per-app rows returned by Android.\n")
        } else {
            rows.forEach { (name, rx, tx) ->
                sb.append("${name.take(24)}\n")
                sb.append("  ↓ ${formatBytes(rx)}    ↑ ${formatBytes(tx)}\n")
            }
        }
        sb.append("\nSystem / unidentified: ↓ ${formatBytes(systemRx)}  ↑ ${formatBytes(systemTx)}\n")
        if (errors.isNotEmpty()) {
            sb.append("\nSome network types were unavailable: ${errors.joinToString()}")
        }
        sb.append("\n\nNote: Android may group shared-UID apps and system services.")
        return sb.toString()
    }

    private fun startOfDay(time: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = time
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun startOfMonth(time: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = time
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        do {
            value /= 1024.0
            index++
        } while (value >= 1024.0 && index < units.lastIndex)
        return String.format(Locale.US, "%.2f %s", value, units[index])
    }
}
