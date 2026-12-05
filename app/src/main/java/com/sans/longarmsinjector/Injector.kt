package com.sans.longarmsinjector

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Shared injector for LongArms v2 (adb-adjustable, NO headlock).
 *
 * Stages the bundled frida-inject + load-longarms.js + liblongarms.so
 * (v2, md5 981270418e3e44a225860b2391777ed5), copies the .so into the
 * GAME'S OWN data folder (/data/data/<pkg>/liblongarms.so — the game
 * cannot dlopen from /data/local/tmp, proven 2026-12-02), generates
 * the loader .js for that package, and injects with frida-inject
 * as root into the ORIGINAL running game. The game APK is NEVER
 * touched, so its signature stays intact and online works.
 *
 * Head/eyes are never scaled by the .so — see longarms.cpp:
 * scalePosition() returns 1.0f for head-like nodes. Only hands
 * are stretched, by the live arm scale (gs.armlength, 1.0-4.0).
 */
object Injector {

    const val TMP = "/data/local/tmp"
    const val GAME_ACTIVITY = "com.unity3d.player.UnityPlayerActivity"
    const val INJECT_LOG = "$TMP/longarms-inject.log"
    const val WATCH_LOG = "$TMP/longarms-watch.log"
    const val DEFAULT_PKG = "com.fengu.gorillasoccer"

    data class AppInfo(val label: String, val pkg: String, val version: String)

    /** Runs one command as root, returns (exitCode, combined output). */
    fun runSu(cmd: String): Pair<Int, String> {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val out = p.inputStream.bufferedReader().readText() +
                p.errorStream.bufferedReader().readText()
            val code = p.waitFor()
            Pair(code, out)
        } catch (e: Exception) {
            Pair(-1, e.toString())
        }
    }

    fun findPid(pkg: String): String? {
        val (code, out) = runSu("pidof $pkg")
        if (code != 0) return null
        val pid = out.trim().split("\\s+".toRegex()).firstOrNull().orEmpty()
        return if (pid.isNotEmpty() && pid.all { it.isDigit() }) pid else null
    }

    /** Launches the game and waits up to 20 s for its process. */
    fun launchGame(pkg: String): String? {
        runSu("am start -n $pkg/$GAME_ACTIVITY")
        repeat(10) {
            Thread.sleep(2000)
            findPid(pkg)?.let { return it }
        }
        runSu("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
        repeat(10) {
            Thread.sleep(2000)
            findPid(pkg)?.let { return it }
        }
        return null
    }

    /** Detects the launchable apps installed on this headset, sorted by name. */
    fun detectApps(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(intent, 0)
        val seen = HashSet<String>()
        val out = ArrayList<AppInfo>()
        for (ri in resolved) {
            val pkg = ri.activityInfo.packageName
            if (!seen.add(pkg)) continue
            if (pkg == ctx.packageName) continue
            val label = ri.loadLabel(pm)?.toString() ?: pkg
            val version = try {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0).versionName ?: "?"
            } catch (e: Exception) { "?" }
            out.add(AppInfo(label, pkg, version))
        }
        out.sortBy { it.label.lowercase(Locale.US) }
        return out
    }

    fun detectGame(ctx: Context, pkg: String, log: (String) -> Unit) {
        try {
            @Suppress("DEPRECATION")
            val info = ctx.packageManager.getPackageInfo(pkg, 0)
            log("Game detected: ${info.applicationInfo?.loadLabel(ctx.packageManager) ?: pkg} ${info.versionName ?: "?"} ($pkg)")
        } catch (e: Exception) {
            log("Game not installed? $pkg ($e)")
        }
    }

    /** Sets the live arm length (1.0-4.0) via setprop, as root. */
    fun setArmScale(scale: Float, log: (String) -> Unit = {}): Boolean {
        val s = String.format(Locale.US, "%.1f", scale.coerceIn(1.0f, 4.0f))
        val (code, out) = runSu("setprop gs.armlength $s; setprop debug.gs.armlength $s; getprop gs.armlength")
        val ok = code == 0
        log(if (ok) "Arm length set to ${s}x (gs.armlength)" else "Could not set arm length: $out")
        return ok
    }

    /** Detects libOVRPlugin.so mapped inside the running game process. */
    fun detectLibrary(pid: String, log: (String) -> Unit) {
        val (_, out) = runSu("grep libOVRPlugin.so /proc/$pid/maps | head -2")
        if (out.isBlank()) {
            log("Note: libOVRPlugin.so is not mapped yet — if this game is pure OpenXR (Unity 6), long arms will not land in it")
        } else {
            log("OVRPlugin detected in game process")
        }
    }

    /**
     * Injects liblongarms.so v2 into the game. Launches the game first
     * if it is not running. Applies the saved arm scale first.
     */
    fun inject(ctx: Context, pkg: String, scale: Float, log: (String) -> Unit): Boolean {
        log("== LongArms Injector v2 (arm ${String.format(Locale.US, "%.1f", scale)}x, head untouched) ==")
        detectGame(ctx, pkg, log)
        setArmScale(scale, log)

        // 1. Stage frida-inject + loader template + .so from assets.
        val cacheInject = File(ctx.cacheDir, "frida-inject")
        val cacheSo = File(ctx.cacheDir, "liblongarms.so")
        val cacheJs = File(ctx.cacheDir, "load-longarms.js")
        try {
            ctx.assets.open("frida-inject").use { input ->
                FileOutputStream(cacheInject).use { output -> input.copyTo(output) }
            }
            ctx.assets.open("liblongarms.so").use { input ->
                FileOutputStream(cacheSo).use { output -> input.copyTo(output) }
            }
            val template = ctx.assets.open("load-longarms.js").bufferedReader().readText()
            cacheJs.writeText(template.replace("__PKG__", pkg))
        } catch (e: Exception) {
            log("Missing bundled files in app assets: $e")
            return false
        }
        log("Staged frida-inject (${cacheInject.length()} bytes) + liblongarms.so (${cacheSo.length()} bytes, md5 981270418e3e44a225860b2391777ed5)")

        // 2. Copy them as root. The .so MUST live in the game's own
        // data folder — the game cannot dlopen from /data/local/tmp.
        val gameDir = "/data/data/$pkg"
        val (cpCode, cpOut) = runSu(
            "cp '${cacheInject.absolutePath}' $TMP/frida-inject && " +
                "cp '${cacheSo.absolutePath}' $gameDir/liblongarms.so && " +
                "cp '${cacheSo.absolutePath}' $TMP/liblongarms.so && " +
                "cp '${cacheJs.absolutePath}' $TMP/load-longarms.js && " +
                "chmod 755 $TMP/frida-inject $gameDir/liblongarms.so $TMP/liblongarms.so && " +
                "chmod 644 $TMP/load-longarms.js && echo COPIED"
        )
        if (cpCode != 0 || !cpOut.contains("COPIED")) {
            log("Copy failed: $cpOut")
            return false
        }

        // 3. Find the game PID, launching it if needed.
        var pid = findPid(pkg)
        if (pid == null) {
            log("Game isn't running — launching it...")
            pid = launchGame(pkg)
            if (pid == null) {
                log("Game did not start — launch $pkg yourself, then inject again")
                return false
            }
        }
        log("Game PID: $pid")
        detectLibrary(pid, log)

        // 4. Inject, detached — frida-inject stays attached; output
        // goes to longarms-inject.log.
        runSu("pkill -f 'frida-inject.*load-longarms.js'; nohup $TMP/frida-inject -p $pid -s $TMP/load-longarms.js > $INJECT_LOG 2>&1 &")
        Thread.sleep(5000)
        val (_, injectLog) = runSu("tail -5 $INJECT_LOG")
        if (injectLog.isNotBlank()) log(injectLog.trim()) else log("(no output from frida-inject yet)")
        return true
    }

    /**
     * One verdict line. Checks (a) frida-inject is alive, (b) the .so
     * is mapped in the game, (c) LONGARMS log says hooks installed.
     */
    fun verify(pkg: String, log: (String) -> Unit) {
        val pid = findPid(pkg)
        if (pid == null) {
            log("VERDICT: Game isn't running")
            return
        }
        val (_, pgrepOut) = runSu("pgrep -f frida-inject")
        if (pgrepOut.trim().isEmpty()) {
            log("VERDICT: NOT LIVE — frida-inject is not running, tap INJECT")
            return
        }
        val (_, maps) = runSu("grep liblongarms.so /proc/$pid/maps | head -1")
        val mapped = maps.contains("liblongarms.so")
        val (_, lc) = runSu("logcat -d -s LONGARMS 2>/dev/null | tail -5")
        if (lc.isNotBlank()) log(lc.trim())
        when {
            mapped && lc.contains("ALL HOOKS INSTALLED") ->
                log("VERDICT: MOD LIVE — long arms on, head untouched")
            mapped ->
                log("VERDICT: LOADED BUT NOT RUNNING — .so is in the game but hooks have not installed yet. Wait 15s and tap VERIFY again")
            else ->
                log("VERDICT: NOT LIVE — liblongarms.so is not in the game memory, tap INJECT")
        }
    }
}
