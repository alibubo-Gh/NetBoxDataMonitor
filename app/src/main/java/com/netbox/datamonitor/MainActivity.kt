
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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : Activity() {

    private val worker = Executors.newSingleThreadExecutor()

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var report: TextView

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

        val todayButton = Button(this).apply {
            text = "Today"
            isAllCaps = false
            setOnClickListener {
                showingMonth = false
                refresh()
            }
        }

        val monthButton = Button(this).apply {
            text = "This month"
            isAllCaps = false
            setOnClickListener {
                showingMonth = true
                refresh()
            }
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

        val ethernetButton = Button(this).apply {
            text = "Test Ethernet"
            isAllCaps = false
            setOnClickListener { runEthernetTest() }
        }
        root.addView(ethernetButton)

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
                    startActivity(
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                    )
                } catch (_: Exception) {
                    status.text =
                        "Could not open Usage Access settings on this TV."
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
        val ops = getSystemService(Context.APP_OPS_SERVICE)
                as AppOpsManager

        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }

        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun refresh() {
        if (!hasUsageAccess()) {
            status.text =
                "Permission required: enable Usage Access for NetBox Data Monitor."

            report.text =
                "1) Select Open Usage Access settings.\n" +
                "2) Find NetBox Data Monitor.\n" +
                "3) Turn its access ON.\n" +
                "4) Return here and press Refresh."

            return
        }

        status.text = "Reading Android network statistics…"
        report.text = ""

        val now = System.currentTimeMillis()
        val month = showingMonth
        val start = if (month) startOfMonth(now) else startOfDay(now)

        worker.execute {
            val result = try {
                readUsage(start, now, month)
            } catch (se: SecurityException) {
                "Android denied access to network statistics.\n" +
                "Check Usage Access and try again."
            } catch (e: Exception) {
                "Could not read statistics: " +
                "${e.javaClass.simpleName}: ${e.message ?: "unknown error"}"
            }

            runOnUiThread {
                status.text =
                    if (month) "Report: this month" else "Report: today"

                report.text = result
            }
        }
    }

    private data class Totals(
        var rx: Long = 0L,
        var tx: Long = 0L
    )

    private fun readUsage(
        start: Long,
        end: Long,
        month: Boolean
    ): String {

        val nsm = getSystemService(Context.NETWORK_STATS_SERVICE)
                as NetworkStatsManager

        val byUid = mutableMapOf<Int, Totals>()

        val networkTypes = listOf(
            ConnectivityManager.TYPE_WIFI,
            ConnectivityManager.TYPE_MOBILE,
            ConnectivityManager.TYPE_ETHERNET
        )

        val errors = mutableListOf<String>()

        for (type in networkTypes) {
            var stats: NetworkStats? = null

            try {
                stats = nsm.querySummary(type, null, start, end)

                val bucket = NetworkStats.Bucket()

                while (stats.hasNextBucket()) {
                    if (!stats.getNextBucket(bucket)) break

                    val uid = bucket.uid
                    if (uid < 0) continue

                    val totals = byUid.getOrPut(uid) { Totals() }

                    totals.rx += max(0L, bucket.rxBytes)
                    totals.tx += max(0L, bucket.txBytes)
                }

            } catch (e: Exception) {
                val label = when (type) {
                    ConnectivityManager.TYPE_WIFI -> "Wi-Fi"
                    ConnectivityManager.TYPE_MOBILE -> "Mobile"
                    ConnectivityManager.TYPE_ETHERNET -> "Ethernet"
                    else -> "Unknown"
                }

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

            val packages = try {
                pm.getPackagesForUid(uid)
            } catch (_: Exception) {
                null
            }

            val label = packages?.firstOrNull()?.let { pkg ->
                try {
                    pm.getApplicationLabel(
                        pm.getApplicationInfo(pkg, 0)
                    ).toString()
                } catch (_: Exception) {
                    pkg
                }
            } ?: when (uid) {
                NetworkStats.Bucket.UID_REMOVED -> "Removed apps"
                NetworkStats.Bucket.UID_TETHERING -> "Tethering"
                else -> "System / unidentified (UID $uid)"
            }

            if (packages.isNullOrEmpty() || uid < 10000) {
                systemRx += totals.rx
                systemTx += totals.tx
            } else {
                rows.add(
                    Triple(label, totals.rx, totals.tx)
                )
            }
        }

        rows.sortByDescending { it.second + it.third }

        val totalRx = byUid.values.sumOf { it.rx }
        val totalTx = byUid.values.sumOf { it.tx }

        val period = if (month) "This month" else "Today"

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
                sb.append("  ↓ ${formatBytes(rx)}")
                sb.append("    ↑ ${formatBytes(tx)}\n")
            }
        }

        sb.append(
            "\nSystem / unidentified: " +
            "↓ ${formatBytes(systemRx)}  " +
            "↑ ${formatBytes(systemTx)}\n"
        )

        if (errors.isNotEmpty()) {
            sb.append(
                "\nSome network types were unavailable: " +
                errors.joinToString()
            )
        }

        sb.append(
            "\n\nNote: Android may group shared-UID apps and system services."
        )

        return sb.toString()
    }

    private fun runEthernetTest() {
        status.text = "Testing Ethernet per-app statistics…"
        report.text = "Please wait..."

        worker.execute {
            val result = try {
                testEthernetDetails()
            } catch (e: Exception) {
                "Ethernet test failed:\n" +
                "${e.javaClass.name}\n${e.message}"
            }

            runOnUiThread {
                status.text = "Ethernet test completed"
                report.text = result
            }
        }
    }

    private fun testEthernetDetails(): String {

        val nsm = getSystemService(Context.NETWORK_STATS_SERVICE)
                as NetworkStatsManager

        val start = startOfDay(System.currentTimeMillis())
        val end = System.currentTimeMillis()

        val apps = packageManager.getInstalledApplications(0)

        val uidNames = mutableMapOf<Int, MutableList<String>>()

        for (app in apps) {
            if (app.uid >= 10000) {
                uidNames.getOrPut(app.uid) { mutableListOf() }
                    .add(
                        packageManager.getApplicationLabel(app).toString()
                    )
            }
        }

        val sb = StringBuilder()

        sb.append("ETHERNET UID DETAILS TEST\n\n")
        sb.append("Unique app UIDs: ${uidNames.size}\n\n")

        var checked = 0
        var successful = 0
        var failed = 0
        var totalRx = 0L
        var totalTx = 0L

        val errors = mutableListOf<String>()

        for ((uid, names) in uidNames) {

            var stats: NetworkStats? = null

            try {
                stats = nsm.queryDetailsForUid(
                    ConnectivityManager.TYPE_ETHERNET,
                    null,
                    start,
                    end,
                    uid
                )

                val bucket = NetworkStats.Bucket()

                var rx = 0L
                var tx = 0L

                while (stats.hasNextBucket()) {
                    if (!stats.getNextBucket(bucket)) break

                    rx += max(0L, bucket.rxBytes)
                    tx += max(0L, bucket.txBytes)
                }

                successful++

                totalRx += rx
                totalTx += tx

                if (rx > 0L || tx > 0L) {
                    sb.append(names.distinct().joinToString(", ").take(40))
                    sb.append(" (UID $uid)\n")
                    sb.append("  Download: ${formatBytes(rx)}\n")
                    sb.append("  Upload: ${formatBytes(tx)}\n\n")
                }

            } catch (e: Exception) {
                failed++

                if (errors.size < 10) {
                    errors.add(
                        "UID $uid: ${e.javaClass.simpleName}: " +
                        "${e.message ?: "no message"}"
                    )
                }

            } finally {
                stats?.close()
            }

            checked++
        }

        sb.append("\nTEST SUMMARY\n")
        sb.append("UIDs checked: $checked\n")
        sb.append("Successful queries: $successful\n")
        sb.append("Failed queries: $failed\n")
        sb.append("Total download: ${formatBytes(totalRx)}\n")
        sb.append("Total upload: ${formatBytes(totalTx)}\n")

        if (errors.isNotEmpty()) {
            sb.append("\nERROR EXAMPLES:\n")
            errors.forEach {
                sb.append("$it\n")
            }
        }

        if (totalRx == 0L && totalTx == 0L) {
            sb.append(
                "\nNo Ethernet traffic was returned for app UIDs."
            )
        }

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

        return String.format(
            Locale.US,
            "%.2f %s",
            value,
            units[index]
        )
    }
}
