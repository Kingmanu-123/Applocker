package com.king.focuslock

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import java.util.Calendar
import java.util.Date

object Store {
    fun p(c: Context) = c.getSharedPreferences("fl", Context.MODE_PRIVATE)

    fun rules(c: Context): Map<String, Pair<Int, Int>> {
        val out = HashMap<String, Pair<Int, Int>>()
        for ((k, v) in p(c).all) {
            if (k.startsWith("r:")) {
                val s = (v as String).split("-")
                out[k.substring(2)] = Pair(s[0].toInt(), s[1].toInt())
            }
        }
        return out
    }

    fun setRule(c: Context, pkg: String, s: Int, e: Int) =
        p(c).edit().putString("r:$pkg", "$s-$e").apply()

    fun removeRule(c: Context, pkg: String) = p(c).edit().remove("r:$pkg").apply()
    fun lockUntil(c: Context) = p(c).getLong("lock", 0L)
    fun isLocked(c: Context) = System.currentTimeMillis() < lockUntil(c)
    fun setLock(c: Context, days: Int) =
        p(c).edit().putLong("lock", System.currentTimeMillis() + days * 86400000L).apply()

    fun allowedNow(s: Int, e: Int): Boolean {
        val cal = Calendar.getInstance()
        val n = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (s <= e) n in s until e else (n >= s || n < e)
    }

    fun fmt(m: Int) = String.format("%02d:%02d", m / 60, m % 60)
}

class AdminReceiver : DeviceAdminReceiver()

class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(32, 64, 32, 32)
        status = TextView(this)
        status.textSize = 15f
        root.addView(status)
        root.addView(btn("1. Enable blocking (Accessibility)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(btn("2. Protect from uninstall (Device admin)") { askAdmin() })
        root.addView(btn("3. Lock settings for N days") { askLock() })
        val hint = TextView(this)
        hint.text = "Tap an app to set allowed time. Long-press to remove its rule."
        hint.setPadding(0, 24, 0, 8)
        root.addView(hint)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun btn(t: String, f: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.setOnClickListener { f() }
        return b
    }

    private fun guard(): Boolean {
        if (Store.isLocked(this)) {
            Toast.makeText(this, "Locked until " + Date(Store.lockUntil(this)), Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    private fun refresh() {
        status.text = if (Store.isLocked(this)) "LOCKED until " + Date(Store.lockUntil(this))
        else "Unlocked - you can edit"
        list.removeAllViews()
        val rules = Store.rules(this)
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(q, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        for ((pkg, name) in apps) {
            val r = rules[pkg]
            val row = TextView(this)
            row.text = if (r != null) "$name\n   allowed ${Store.fmt(r.first)} - ${Store.fmt(r.second)}" else name
            row.textSize = 17f
            row.setPadding(8, 24, 8, 24)
            if (r != null) row.setTypeface(null, Typeface.BOLD)
            row.setOnClickListener { if (guard()) pickTime(pkg, name) }
            row.setOnLongClickListener {
                if (guard()) {
                    Store.removeRule(this, pkg)
                    refresh()
                }
                true
            }
            list.addView(row)
        }
    }

    private fun pickTime(pkg: String, name: String) {
        val from = TimePickerDialog(this, { _, h1, m1 ->
            val to = TimePickerDialog(this, { _, h2, m2 ->
                Store.setRule(this, pkg, h1 * 60 + m1, h2 * 60 + m2)
                refresh()
            }, 22, 0, true)
            to.setTitle("$name allowed UNTIL")
            to.show()
        }, 18, 0, true)
        from.setTitle("$name allowed FROM")
        from.show()
    }

    private fun askLock() {
        if (!guard()) return
        val input = EditText(this)
        input.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        input.hint = "Number of days"
        AlertDialog.Builder(this)
            .setTitle("Lock settings for how many days?")
            .setView(input)
            .setPositiveButton("LOCK") { _, _ ->
                val d = input.text.toString().toIntOrNull() ?: 0
                if (d > 0) {
                    Store.setLock(this, d)
                    refresh()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askAdmin() {
        val cn = ComponentName(this, AdminReceiver::class.java)
        val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, cn)
        startActivity(i)
    }
}

class BlockActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val t = TextView(this)
        t.text = intent.getStringExtra("msg") ?: "Blocked"
        t.setTextColor(Color.GRAY)
        t.textSize = 18f
        t.gravity = Gravity.CENTER
        t.setBackgroundColor(Color.BLACK)
        t.setOnClickListener { goHome() }
        setContentView(t)
    }

    override fun onBackPressed() = goHome()

    private fun goHome() {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
        finish()
    }
}

class LockService : AccessibilityService() {
    private val guarded = setOf(
        "com.android.settings",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller"
    )

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return

        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val r = Store.rules(this)[pkg]
            if (r != null && !Store.allowedNow(r.first, r.second)) {
                block("Blocked now\nAllowed ${Store.fmt(r.first)} - ${Store.fmt(r.second)}")
                return
            }
        }

        if (Store.isLocked(this) && pkg in guarded) {
            val root = rootInActiveWindow ?: return
            if (root.findAccessibilityNodeInfosByText("Focus Lock").isNotEmpty()) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    private fun block(msg: String) {
        try {
            val i = Intent(this, BlockActivity::class.java)
            i.putExtra("msg", msg)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(i)
        } catch (x: Exception) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    override fun onInterrupt() {}
}
