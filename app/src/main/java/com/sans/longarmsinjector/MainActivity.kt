package com.sans.longarmsinjector

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

/**
 * LongArms Injector — one screen, no libraries.
 *
 * Detects the launchable apps on this headset, lets you pick one,
 * and injects liblongarms.so v2 into the ORIGINAL running game
 * with frida-inject (root). The game APK is never touched, so its
 * signature stays original and online works.
 *
 * Long arms only, NO headlock: the .so stretches hand poses only,
 * head/eyes pass through untouched. Arm length is live-adjustable
 * 1.0x-4.0x from the slider below, or from adb:
 *   adb shell setprop gs.armlength 2.5
 */
class MainActivity : Activity() {

    private lateinit var rootStatus: TextView
    private lateinit var selectedText: TextView
    private lateinit var appsBox: LinearLayout
    private lateinit var scaleText: TextView
    private lateinit var scaleBar: SeekBar
    private lateinit var autoButton: Button
    private lateinit var injectButton: Button
    private lateinit var logView: TextView
    private lateinit var scrollView: ScrollView

    private var selectedPkg: String = Injector.DEFAULT_PKG
    private var armScale: Float = 2.0f
    private var autoOn = false
    private var apps: List<Injector.AppInfo> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(WatchService.PREFS, Context.MODE_PRIVATE)
        selectedPkg = prefs.getString(WatchService.KEY_PKG, Injector.DEFAULT_PKG)
            ?: Injector.DEFAULT_PKG
        armScale = prefs.getFloat(WatchService.KEY_SCALE, 2.0f)
        autoOn = prefs.getBoolean(WatchService.KEY_AUTO, false)
        buildUi()
        checkRoot()
        loadApps()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = "LongArms Injector"
            textSize = 26f
            setPadding(0, 0, 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "Long arms only — no headlock, no speed, no world scale. Pick a game, tap INJECT, or turn AUTO on and it injects when the game launches."
            setPadding(0, 0, 0, dp(12))
        })

        rootStatus = TextView(this).apply {
            text = "Root: checking..."
            textSize = 16f
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(rootStatus)

        selectedText = TextView(this).apply {
            text = "Game: $selectedPkg"
            textSize = 16f
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(selectedText)

        root.addView(TextView(this).apply { text = "Your apps — tap one to pick it:" })
        appsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(appsBox)

        val refreshButton = Button(this).apply {
            text = "Refresh app list"
            setOnClickListener { loadApps() }
        }
        root.addView(refreshButton)

        scaleText = TextView(this).apply {
            text = "Arm length: ${fmt(armScale)}x  (1.0 = normal, 4.0 = max)"
            textSize = 16f
            setPadding(0, dp(12), 0, 0)
        }
        root.addView(scaleText)

        scaleBar = SeekBar(this).apply {
            max = 30
            progress = ((armScale - 1.0f) * 10).toInt().coerceIn(0, 30)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) {
                    armScale = 1.0f + p / 10.0f
                    getSharedPreferences(WatchService.PREFS, Context.MODE_PRIVATE).edit()
                        .putFloat(WatchService.KEY_SCALE, armScale).apply()
                    scaleText.text = "Arm length: ${fmt(armScale)}x  (1.0 = normal, 4.0 = max)"
                }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) { onApplyScale() }
            })
        }
        root.addView(scaleBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val applyButton = Button(this).apply {
            text = "Apply arm length now"
            setOnClickListener { onApplyScale() }
        }
        root.addView(applyButton)

        injectButton = Button(this).apply {
            text = "INJECT NOW"
            textSize = 22f
            gravity = Gravity.CENTER
            setOnClickListener { onInject() }
        }
        val injectParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        injectParams.topMargin = dp(12)
        injectParams.bottomMargin = dp(12)
        root.addView(injectButton, injectParams)

        autoButton = Button(this).apply {
            text = if (autoOn) "AUTO: ON — tap to stop" else "AUTO: OFF — inject when the game launches"
            textSize = 18f
            gravity = Gravity.CENTER
            setOnClickListener { onAutoToggle() }
        }
        root.addView(autoButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val verifyButton = Button(this).apply {
            text = "VERIFY"
            textSize = 18f
            gravity = Gravity.CENTER
            setOnClickListener { onVerify() }
        }
        val verifyParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        verifyParams.topMargin = dp(12)
        root.addView(verifyButton, verifyParams)

        root.addView(TextView(this).apply { text = "Log" })
        logView = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
        }
        root.addView(logView)

        scrollView = ScrollView(this).apply { addView(root) }
        setContentView(scrollView)
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.1f", v)

    private fun log(msg: String) {
        runOnUiThread {
            logView.append(msg + "\n")
            scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun checkRoot() {
        Thread {
            val (code, out) = Injector.runSu("id")
            runOnUiThread {
                rootStatus.text = if (code == 0 && out.contains("uid=0")) {
                    "Root: OK"
                } else {
                    "Root: not available — the injector needs root"
                }
            }
        }.start()
    }

    private fun loadApps() {
        Thread {
            val list = Injector.detectApps(this)
            apps = list
            // Default to Gorilla Soccer / Gorilla Tag if nothing picked yet.
            if (list.any { it.pkg == selectedPkg }.not()) {
                val fav = list.firstOrNull { it.pkg == "com.fengu.gorillasoccer" }
                    ?: list.firstOrNull { it.pkg == "com.AnotherAxiom.GorillaTag" }
                if (fav != null) selectGame(fav.pkg, fav.label, silent = true)
            }
            runOnUiThread {
                appsBox.removeAllViews()
                for (app in list) {
                    val b = Button(this).apply {
                        text = if (app.pkg == selectedPkg) "● ${app.label}  (${app.pkg})" else "${app.label}  (${app.pkg})"
                        gravity = Gravity.START
                        setOnClickListener { selectGame(app.pkg, app.label) }
                    }
                    appsBox.addView(b)
                }
                selectedText.text = "Game: ${list.firstOrNull { it.pkg == selectedPkg }?.label ?: selectedPkg}  ($selectedPkg)"
                log("Detected ${list.size} apps on this headset")
            }
        }.start()
    }

    private fun selectGame(pkg: String, label: String, silent: Boolean = false) {
        selectedPkg = pkg
        getSharedPreferences(WatchService.PREFS, Context.MODE_PRIVATE).edit()
            .putString(WatchService.KEY_PKG, pkg).apply()
        runOnUiThread {
            selectedText.text = "Game: $label  ($pkg)"
            loadApps()
        }
        if (!silent) log("Picked: $label ($pkg)")
    }

    private fun onApplyScale() {
        Thread {
            Injector.setArmScale(armScale) { log(it) }
        }.start()
    }

    private fun onInject() {
        injectButton.isEnabled = false
        Thread {
            try {
                Injector.inject(this, selectedPkg, armScale) { log(it) }
                Injector.verify(selectedPkg) { log(it) }
            } catch (e: Throwable) {
                log("Inject failed: $e")
            } finally {
                runOnUiThread { injectButton.isEnabled = true }
            }
        }.start()
    }

    private fun onAutoToggle() {
        val prefs = getSharedPreferences(WatchService.PREFS, Context.MODE_PRIVATE)
        if (!autoOn) {
            try {
                startForegroundService(Intent(this, WatchService::class.java))
                autoOn = true
                prefs.edit().putBoolean(WatchService.KEY_AUTO, true).apply()
                autoButton.text = "AUTO: ON — tap to stop"
                log("AUTO on — launch $selectedPkg and long arms inject themselves. Leave the app open or in the background; the watch keeps running.")
            } catch (e: Throwable) {
                log("Could not start AUTO watch: $e")
            }
        } else {
            stopService(Intent(this, WatchService::class.java))
            autoOn = false
            prefs.edit().putBoolean(WatchService.KEY_AUTO, false).apply()
            autoButton.text = "AUTO: OFF — inject when the game launches"
            log("AUTO off")
        }
    }

    private fun onVerify() {
        Thread {
            try {
                Injector.verify(selectedPkg) { log(it) }
                val (_, watch) = Injector.runSu("tail -5 ${Injector.WATCH_LOG}")
                if (watch.isNotBlank()) log("--- auto watch ---\n" + watch.trim())
            } catch (e: Throwable) {
                log("Verify failed: $e")
            }
        }.start()
    }
}
