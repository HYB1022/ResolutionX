package com.resolutionx.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.*
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val worker = Executors.newSingleThreadExecutor()

    private lateinit var content: LinearLayout
    private lateinit var tvHeaderStatus: TextView
    private lateinit var cardSetup: View
    private lateinit var tvSetupTitle: TextView
    private lateinit var tvSetupBody: TextView
    private lateinit var btnShizuku: Button
    private lateinit var gamesContainer: LinearLayout
    private lateinit var swDownscale: Switch
    private lateinit var downscaleBody: View
    private lateinit var tvDownscale: TextView
    private lateinit var sbDownscale: SeekBar
    private lateinit var tvAdvancedArrow: View
    private lateinit var advancedBody: View
    private lateinit var swScreen: Switch
    private lateinit var screenBody: View
    private lateinit var tvScale: TextView
    private lateinit var sbScale: SeekBar
    private lateinit var tvDisplay: TextView
    private lateinit var swAuto: Switch
    private lateinit var tvA11y: TextView
    private lateinit var rowA11y: View
    private lateinit var tvLog: TextView
    private lateinit var tvUpdate: TextView
    private lateinit var tvUpdateAction: TextView
    private lateinit var rowUpdate: View
    private lateinit var tvDownscaleState: TextView

    private var physical: Display? = null
    private var updateChecked = false // 앱 프로세스당 한 번만 자동 확인
    private var pendingRelease: Updater.Release? = null

    /** 게임별 실제 상태 (Shizuku로 읽음). 비어 있으면 아직 모르는 것. */
    private data class GameStatus(val scale: Double?, val running: Boolean)
    private var status: Map<String, GameStatus> = emptyMap()

    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refreshAll(); reconnectService(); syncDownscale() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refreshAll() } }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refreshAll(); syncDownscale() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        content = findViewById(R.id.content)
        setupFrame()

        tvHeaderStatus = findViewById(R.id.tvHeaderStatus)
        cardSetup = findViewById(R.id.cardSetup)
        tvSetupTitle = findViewById(R.id.tvSetupTitle)
        tvSetupBody = findViewById(R.id.tvSetupBody)
        btnShizuku = findViewById(R.id.btnShizuku)
        gamesContainer = findViewById(R.id.gamesContainer)
        swDownscale = findViewById(R.id.swDownscale)
        downscaleBody = findViewById(R.id.downscaleBody)
        tvDownscale = findViewById(R.id.tvDownscale)
        sbDownscale = findViewById(R.id.sbDownscale)
        tvAdvancedArrow = findViewById(R.id.tvAdvancedArrow)
        advancedBody = findViewById(R.id.advancedBody)
        swScreen = findViewById(R.id.swScreen)
        screenBody = findViewById(R.id.screenBody)
        tvScale = findViewById(R.id.tvScale)
        sbScale = findViewById(R.id.sbScale)
        tvDisplay = findViewById(R.id.tvDisplay)
        swAuto = findViewById(R.id.swAuto)
        tvA11y = findViewById(R.id.tvA11y)
        rowA11y = findViewById(R.id.rowA11y)
        tvLog = findViewById(R.id.tvLog)
        tvUpdate = findViewById(R.id.tvUpdate)
        tvUpdateAction = findViewById(R.id.tvUpdateAction)
        rowUpdate = findViewById(R.id.rowUpdate)
        tvDownscaleState = findViewById(R.id.tvDownscaleState)

        btnShizuku.setOnClickListener { requestShizuku() }
        findViewById<View>(R.id.rowAddGame).setOnClickListener { pickGames(showAll = false, prefs.games.toMutableSet()) }

        // 스위치가 있는 줄은 줄 전체를 눌러도 켜고 끈다 (One UI 방식)
        listOf(
            R.id.rowDownscale to swDownscale, R.id.rowScreen to swScreen,
            R.id.rowAuto to swAuto, R.id.rowAutoUpdate to findViewById<Switch>(R.id.swAutoUpdate),
        ).forEach { (row, sw) -> findViewById<View>(row).setOnClickListener { sw.toggle() } }

        // --- 렌더 해상도 낮추기 (기본 방식)
        swDownscale.isChecked = prefs.useDownscale
        downscaleBody.visibility = if (prefs.useDownscale) View.VISIBLE else View.GONE
        updateDownscaleState()
        swDownscale.setOnCheckedChangeListener { _, on ->
            prefs.useDownscale = on
            downscaleBody.visibility = if (on) View.VISIBLE else View.GONE
            updateDownscaleState()
            if (on) applyDownscale(prefs.games)
            else bg {
                prefs.pendingRestart = emptySet()
                prefs.downscaledGames.map { Resolution.resetDownscale(this, it) }.joinToString("\n") +
                    "\n해제한 배율은 게임을 다시 시작하면 반영됩니다."
            }
            renderGames()
        }
        sbDownscale.progress = pctToProgress(prefs.downscalePct)
        sbDownscale.setOnSeekBarChangeListener(seek(
            onUser = { v -> prefs.downscalePct = progressToPct(v); updateDownscaleLabel() },
            onStop = { applyDownscale(gamesUsingDefault()) }, // 손을 뗐을 때 한 번만 적용
        ))
        findViewById<View>(R.id.rowDownscaleRecommended).setOnClickListener {
            prefs.downscalePct = Prefs.RECOMMENDED_DOWNSCALE_PCT
            sbDownscale.progress = pctToProgress(prefs.downscalePct)
            updateDownscaleLabel()
            applyDownscale(gamesUsingDefault())
        }
        updateDownscaleLabel()

        // --- 고급
        findViewById<View>(R.id.rowAdvanced).setOnClickListener { setAdvancedOpen(advancedBody.visibility != View.VISIBLE) }
        setAdvancedOpen(prefs.advancedOpen || prefs.useScreen)

        swScreen.isChecked = prefs.useScreen
        screenBody.visibility = if (prefs.useScreen) View.VISIBLE else View.GONE
        swScreen.setOnCheckedChangeListener { _, on ->
            if (!on) {
                prefs.useScreen = false
                screenBody.visibility = View.GONE
                renderGames()
                return@setOnCheckedChangeListener
            }
            if (prefs.useScreen) return@setOnCheckedChangeListener // 코드에서 되돌린 경우
            AlertDialog.Builder(this)
                .setTitle("화면 전체 해상도 축소를 켤까요?")
                .setMessage(
                    "해상도를 낮춘 동안 ZUI 런처가 기기를 폰으로 인식합니다.\n\n" +
                        "• 게임 중에 태스크바가 사라집니다\n" +
                        "• 게임에서 나오면 홈 화면이 잠시 세로로 바뀝니다\n" +
                        "• 게임 도우미 바가 화면 밖으로 밀려 안 보일 수 있습니다\n\n" +
                        "렌더 해상도 낮추기가 적용되지 않는 게임에만 쓰는 것을 권장합니다."
                )
                .setPositiveButton("켜기") { _, _ ->
                    prefs.useScreen = true
                    screenBody.visibility = View.VISIBLE
                    renderGames()
                }
                .setNegativeButton("취소") { _, _ -> swScreen.isChecked = false }
                .setOnCancelListener { swScreen.isChecked = false }
                .show()
        }
        sbScale.setOnSeekBarChangeListener(seek { v ->
            prefs.scalePct = v + 50
            updateScaleLabel()
        })
        findViewById<View>(R.id.rowScaleRecommended).setOnClickListener {
            physical?.let { prefs.scalePct = Resolution.recommendedPct(it) }
            sbScale.progress = Actions.effectivePct(this) - 50
            updateScaleLabel()
        }
        swAuto.isChecked = prefs.autoSwitch
        swAuto.setOnCheckedChangeListener { _, on -> prefs.autoSwitch = on }
        rowA11y.setOnClickListener {
            if (GameWatcherService.running) toast("이미 켜져 있습니다") else enableAccessibility()
        }
        findViewById<View>(R.id.rowApply).setOnClickListener {
            bg { Resolution.applyScreen(this, Actions.effectivePct(this)) }
        }
        findViewById<View>(R.id.rowReset).setOnClickListener { confirmResetAll() }

        // --- 업데이트
        tvUpdate.text = "현재 버전 ${BuildConfig.VERSION_NAME}"
        rowUpdate.setOnClickListener {
            val r = pendingRelease
            if (r == null) checkUpdate(auto = false) else installUpdate(r)
        }
        findViewById<Switch>(R.id.swAutoUpdate).apply {
            isChecked = prefs.autoUpdate
            setOnCheckedChangeListener { _, on -> prefs.autoUpdate = on }
        }

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        Shizuku.addRequestPermissionResultListener(permListener)
    }

    override fun onResume() {
        super.onResume()
        renderGames() // 앱을 떠난 사이 게임이 삭제됐을 수 있으므로 돌아올 때마다 다시 그린다
        refreshAll()
        reconnectService()
        syncDownscale()
        if (!updateChecked) { updateChecked = true; checkUpdate(auto = true) }
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        Shizuku.removeRequestPermissionResultListener(permListener)
        worker.shutdown()
        super.onDestroy()
    }

    // ---------- 상태 ----------

    private fun refreshAll() {
        refreshStatus()
        refreshGameStatus()
        if (Shell.hasPermission()) worker.execute {
            val state = Resolution.readState()
            if (state != null) prefs.physical = state.physical.encode()
            runOnUiThread {
                physical = state?.physical
                tvDisplay.text = if (state == null) "해상도 정보를 읽지 못했습니다" else
                    "기본 ${state.physical} · 현재 ${state.override ?: state.physical}" +
                        if (state.override != null) " (낮춘 상태)" else ""
                sbScale.progress = Actions.effectivePct(this) - 50
                updateScaleLabel()
                updateDownscaleLabel()
            }
        } else {
            physical = Display.parse(prefs.physical)
            tvDisplay.text = "Shizuku 연결 후 해상도 정보가 표시됩니다"
            sbScale.progress = Actions.effectivePct(this).coerceIn(50, 100) - 50
            updateScaleLabel()
            updateDownscaleLabel()
        }
    }

    private fun refreshStatus() {
        val alive = Shell.binderAlive()
        val granted = Shell.hasPermission()
        tvHeaderStatus.text = if (granted) "Shizuku 연결됨" else "Shizuku 연결 필요"
        tvHeaderStatus.setTextColor(getColor(if (granted) R.color.text_secondary else R.color.warn))
        cardSetup.visibility = if (granted) View.GONE else View.VISIBLE
        if (!alive) {
            tvSetupTitle.text = "Shizuku를 실행해 주세요"
            tvSetupBody.text = "게임을 추가하거나 비율을 바꿀 때 Shizuku가 필요합니다. " +
                "Shizuku 앱에서 무선 디버깅으로 시작하세요. 재부팅하면 다시 시작해야 합니다.\n" +
                "이미 적용된 게임은 Shizuku 없이도 그대로 유지됩니다."
            btnShizuku.text = "Shizuku 열기"
        } else if (!granted) {
            tvSetupTitle.text = "Shizuku 권한이 필요합니다"
            tvSetupBody.text = "아래 버튼을 누르고 Shizuku 창에서 허용을 눌러 주세요."
            btnShizuku.text = "권한 허용"
        }

        val running = GameWatcherService.running
        val enabled = GameWatcherService.isEnabled(this) || prefs.serviceWanted
        tvA11y.text = when {
            running -> "켜짐"
            enabled -> "멈춤 (앱이 강제 종료됨) · 눌러서 다시 켜기"
            else -> "꺼짐 · 눌러서 켜기"
        }
        tvA11y.setTextColor(getColor(if (running) R.color.accent else R.color.text_secondary))
    }

    private fun updateDownscaleState() {
        tvDownscaleState.text = if (prefs.useDownscale) "사용 중" else "사용 안 함"
        tvDownscaleState.setTextColor(getColor(if (prefs.useDownscale) R.color.accent else R.color.text_secondary))
    }

    /** 게임별 실제 다운스케일과 실행 여부를 읽어 목록을 다시 그린다. */
    private fun refreshGameStatus() {
        if (!Shell.hasPermission()) { status = emptyMap(); renderGames(); return }
        val games = prefs.games
        worker.execute {
            val s = games.associateWith { GameStatus(Resolution.currentDownscale(it), Resolution.isRunning(it)) }
            // 재시작이 필요하다고 표시한 게임이 그 사이 종료됐으면 표시를 지운다
            prefs.pendingRestart = prefs.pendingRestart.filterTo(mutableSetOf()) { s[it]?.running == true }
            runOnUiThread { status = s; renderGames() }
        }
    }

    private fun updateScaleLabel() {
        val pct = sbScale.progress + 50
        tvScale.text = "$pct%" + (physical?.scaled(pct)?.let { " · $it" } ?: "")
    }

    private fun updateDownscaleLabel() {
        val pct = prefs.downscalePct
        tvDownscale.text = "$pct%" + (renderSize(pct)?.let { " · 렌더 $it" } ?: "")
    }

    /** 다운스케일 비율에 따른 게임 렌더 해상도 (가로×세로) */
    private fun renderSize(pct: Int): String? =
        physical?.scaled(pct)?.let { "${maxOf(it.w, it.h)}×${minOf(it.w, it.h)}" }

    private fun setAdvancedOpen(open: Boolean) {
        prefs.advancedOpen = open
        advancedBody.visibility = if (open) View.VISIBLE else View.GONE
        tvAdvancedArrow.animate().rotation(if (open) -90f else 90f).setDuration(150).start()
    }

    // ---------- 다운스케일 적용 ----------

    private fun gamesUsingDefault() = prefs.games - prefs.gamePcts.keys

    /**
     * 다운스케일을 주어진 게임에 (다시) 적용한다. 실행 중인 게임은 재시작해야 반영되므로 표시하고 묻는다.
     */
    private fun applyDownscale(pkgs: Collection<String>) {
        if (!prefs.useDownscale || pkgs.isEmpty()) { renderGames(); return }
        if (!Shell.hasPermission()) { toast("Shizuku 연결 후 적용됩니다"); renderGames(); return }
        worker.execute {
            val log = pkgs.joinToString("\n") { Resolution.applyDownscale(this, it, prefs.pctFor(it)) }
            val running = pkgs.filter { Resolution.isRunning(it) }
            if (running.isNotEmpty()) prefs.pendingRestart = prefs.pendingRestart + running
            runOnUiThread {
                appendLog(log)
                refreshAll()
                if (running.isNotEmpty()) askRestart(running)
            }
        }
    }

    /**
     * 다운스케일이 켜져 있는데 실제 배율이 설정과 다른 게임에 다시 적용한다
     * (업데이트 직후, Shizuku 연결 직후, 다른 곳에서 Game Mode를 바꾼 경우 등).
     * 저장된 목록이 아니라 기기의 실제 Game Mode 설정과 비교한다.
     * refreshAll()에서 부르면 실패할 때마다 다시 적용을 반복하므로 따로 부른다.
     */
    private fun syncDownscale() {
        if (!prefs.useDownscale || !Shell.hasPermission()) return
        prefs.pruneUninstalled()
        val games = prefs.games
        if (games.isEmpty()) return
        bg {
            games.filter { pkg ->
                val want = prefs.pctFor(pkg) / 100.0
                Resolution.currentDownscale(pkg)?.let { cur -> abs(cur - want) > 0.001 } ?: true
            }.joinToString("\n") { Resolution.applyDownscale(this, it, prefs.pctFor(it)) }
        }
    }

    private fun askRestart(pkgs: List<String>) {
        val names = pkgs.joinToString(", ") { labelOf(it) }
        AlertDialog.Builder(this)
            .setTitle("지금 다시 시작할까요?")
            .setMessage("$names 실행 중입니다. 바꾼 비율은 게임을 다시 시작해야 반영됩니다.\n저장하지 않은 진행은 사라질 수 있습니다.")
            .setPositiveButton("다시 시작") { _, _ -> pkgs.forEach { restartGame(it) } }
            .setNegativeButton("나중에", null)
            .show()
    }

    private fun confirmRestart(pkg: String) {
        AlertDialog.Builder(this)
            .setTitle("${labelOf(pkg)} 다시 시작")
            .setMessage("게임을 종료하고 다시 실행해서 바꾼 비율을 반영합니다.\n저장하지 않은 진행은 사라질 수 있습니다.")
            .setPositiveButton("다시 시작") { _, _ -> restartGame(pkg) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun restartGame(pkg: String) {
        worker.execute {
            val r = Resolution.forceStop(pkg)
            prefs.pendingRestart = prefs.pendingRestart - pkg
            runOnUiThread {
                if (!r.ok) appendLog("종료 실패($pkg): $r")
                startActivity(launchIntent(pkg))
            }
        }
    }

    private fun confirmResetAll() {
        AlertDialog.Builder(this)
            .setTitle("모두 원래대로 되돌릴까요?")
            .setMessage("화면 해상도와 모든 게임의 다운스케일을 해제합니다.")
            .setPositiveButton("되돌리기") { _, _ ->
                bg {
                    val log = mutableListOf(Resolution.resetScreen(this))
                    prefs.games.forEach { log += Resolution.resetDownscale(this, it) }
                    prefs.pendingRestart = emptySet()
                    log.joinToString("\n")
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ---------- 업데이트 ----------

    private fun checkUpdate(auto: Boolean) {
        tvUpdate.text = "현재 버전 ${BuildConfig.VERSION_NAME} · 확인 중…"
        rowUpdate.isEnabled = false
        worker.execute {
            val result = runCatching { Updater.latest() }
            // 앱을 막 열었을 때는 Shizuku 바인더가 아직 안 붙었을 수 있다
            val shizuku = if (auto) Shell.awaitReady(3000) else Shell.hasPermission()
            runOnUiThread {
                rowUpdate.isEnabled = true
                val r = result.getOrElse {
                    tvUpdate.text = "현재 버전 ${BuildConfig.VERSION_NAME} · 확인 실패"
                    tvUpdateAction.text = "다시 확인"
                    if (!auto) appendLog("업데이트 확인 실패: ${it.message}")
                    return@runOnUiThread
                }
                if (!Updater.isNewer(r.version, BuildConfig.VERSION_NAME)) {
                    tvUpdate.text = "현재 버전 ${BuildConfig.VERSION_NAME} · 최신 버전입니다"
                    tvUpdateAction.text = "확인"
                    return@runOnUiThread
                }
                pendingRelease = r
                tvUpdate.text = "현재 버전 ${BuildConfig.VERSION_NAME} · 새 버전 ${r.version} 있음"
                tvUpdateAction.text = "업데이트"
                if (auto && prefs.autoUpdate && shizuku) installUpdate(r)
            }
        }
    }

    private fun installUpdate(r: Updater.Release) {
        if (!Shell.hasPermission()) {
            // Shizuku 없이는 조용히 설치할 수 없으니 릴리즈 페이지를 연다
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.RELEASES_URL)))
            return
        }
        tvUpdate.text = "새 버전 ${r.version} 받는 중…"
        rowUpdate.isEnabled = false
        worker.execute {
            val msg = try { Updater.install(this, r) } catch (e: Throwable) { "업데이트 실패: ${e.message}" }
            runOnUiThread {
                appendLog(msg)
                toast(msg)
                rowUpdate.isEnabled = true
                tvUpdate.text = "현재 버전 ${BuildConfig.VERSION_NAME} · 새 버전 ${r.version} 있음"
            }
        }
    }

    // ---------- Shizuku · 접근성 ----------

    private fun requestShizuku() {
        if (!Shell.binderAlive()) {
            val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (i != null) startActivity(i)
            else {
                toast("Shizuku 앱을 먼저 설치하고 실행해 주세요")
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api")))
            }
            return
        }
        if (Shizuku.isPreV11()) { toast("Shizuku 버전이 너무 낮습니다"); return }
        Shizuku.requestPermission(REQ_SHIZUKU)
    }

    private fun enableAccessibility() {
        if (Shell.hasPermission()) {
            bg { GameWatcherService.enableViaShell(this).also { Thread.sleep(800) } }
        } else {
            toast("설정 > 접근성에서 ResolutionX를 켜 주세요")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    /** 강제 종료로 서비스가 끊겼으면 자동으로 다시 붙인다 */
    private fun reconnectService() {
        if (GameWatcherService.needsReconnect(this) && Shell.hasPermission()) {
            bg { GameWatcherService.ensureRunning(this).also { Thread.sleep(800) } }
        }
    }

    // ---------- 게임 선택 ----------

    private data class AppEntry(val pkg: String, val label: String, val isGame: Boolean) {
        val isRemote get() = RemoteApps.isRemote(pkg, label)
    }

    private fun launchableApps(): List<AppEntry> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != packageName }
            .map { AppEntry(it.packageName, it.loadLabel(pm).toString(), it.category == ApplicationInfo.CATEGORY_GAME) }
            .sortedWith(compareBy<AppEntry>({ !it.isGame }, { it.label.lowercase() }))
    }

    /**
     * 게임 선택 창. 기본은 게임으로 분류된 앱(과 이미 고른 앱)만 보여 주고, 버튼으로 모든 앱을 볼 수 있다.
     * [selected]는 창을 다시 열어도 고른 상태가 유지되도록 넘겨받는다.
     */
    private fun pickGames(showAll: Boolean, selected: MutableSet<String>) {
        val all = launchableApps()
        val gamesOnly = all.filter { it.isGame || it.pkg in selected }
        val apps = if (showAll || gamesOnly.isEmpty()) all else gamesOnly
        val labels = apps.map {
            (if (it.isGame) "🎮 " else "") + it.label + (if (it.isRemote) "  ⚠ 원격 앱" else "")
        }.toTypedArray()
        val checked = apps.map { it.pkg in selected }.toBooleanArray()
        val b = AlertDialog.Builder(this)
            .setTitle(if (apps === all) "게임 선택 (모든 앱)" else "게임 선택")
            .setMultiChoiceItems(labels, checked) { _, i, on ->
                if (on) selected += apps[i].pkg else selected -= apps[i].pkg
            }
            .setPositiveButton("확인") { _, _ ->
                // 새로 추가한 원격 앱만 경고한다 (이미 경고를 보고 남겨 둔 앱은 다시 묻지 않음).
                val newRemote = all.filter { it.isRemote && it.pkg in selected && it.pkg !in prefs.games }
                if (newRemote.isEmpty()) saveGames(selected)
                else warnRemote(newRemote.map { it.label }) { keep ->
                    saveGames(if (keep) selected else selected - newRemote.map { it.pkg }.toSet())
                }
            }
            .setNegativeButton("취소", null)
        if (gamesOnly.isNotEmpty()) {
            b.setNeutralButton(if (apps === all) "게임만 보기" else "모든 앱 보기") { _, _ ->
                pickGames(!(apps === all), selected)
            }
        }
        b.show()
    }

    private fun saveGames(selected: Set<String>) {
        val removed = prefs.games - selected
        val added = selected - prefs.games
        prefs.games = selected
        prefs.pendingRestart = prefs.pendingRestart - removed
        removed.forEach { prefs.setGamePct(it, null) }
        if (removed.isNotEmpty()) bg { removed.joinToString("\n") { Resolution.resetDownscale(this, it) } }
        if (added.isNotEmpty()) applyDownscale(added) else renderGames()
    }

    private fun warnRemote(labels: List<String>, onChoice: (keep: Boolean) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("원격 스트리밍 앱은 권장하지 않습니다")
            .setMessage(
                "${labels.joinToString(", ")}은(는) 원격 스트리밍 앱입니다.\n\n" +
                    "• 스트리밍 중에 해상도가 바뀌면 소리와 입력은 되는데 화면만 멈출 수 있습니다.\n" +
                    "• Apollo 같은 호스트는 태블릿 해상도에 맞춰 PC 가상 디스플레이를 만듭니다. " +
                    "낮춘 해상도로 접속하면 PC 게임이 그 해상도를 저장해서, 나중에 원래 해상도로 접속해도 화면이 멈출 수 있습니다.\n\n" +
                    "스트리밍 해상도는 원격 앱 설정에서 바꾸는 것을 권장합니다."
            )
            .setPositiveButton("빼고 저장") { _, _ -> onChoice(false) }
            .setNegativeButton("그래도 추가") { _, _ -> onChoice(true) }
            .setCancelable(false)
            .show()
    }

    // ---------- 게임 목록 ----------

    private fun renderGames() {
        gamesContainer.removeAllViews()
        val pm = packageManager
        val gone = prefs.pruneUninstalled()
        if (gone.isNotEmpty()) {
            getSystemService(ShortcutManager::class.java)
                ?.disableShortcuts(gone.map { "launch_$it" }, "게임이 삭제되었습니다")
            appendLog("삭제된 게임을 목록에서 뺐습니다: ${gone.joinToString(", ")}")
        }
        val games = prefs.games
        if (games.isEmpty()) {
            gamesContainer.addView(TextView(this).apply {
                text = "아직 고른 게임이 없습니다.\n아래 '게임 추가'를 눌러 해상도를 낮출 게임을 고르세요."
                setTextColor(getColor(R.color.text_secondary))
                textSize = 14f
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(dp(24), dp(20), dp(24), dp(20))
            })
            return
        }
        val pending = prefs.pendingRestart
        games.sortedBy { labelOf(it).lowercase() }.forEachIndexed { i, pkg ->
            val info = try { pm.getApplicationInfo(pkg, 0) } catch (_: PackageManager.NameNotFoundException) { null }
            val label = info?.loadLabel(pm)?.toString() ?: pkg
            val st = status[pkg]
            val needsRestart = pkg in pending && st?.running == true

            // 아이콘 오른쪽부터 시작하는 구분선 (One UI 목록 방식)
            if (i > 0) gamesContainer.addView(View(this).apply {
                setBackgroundColor(getColor(R.color.divider))
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
                marginStart = dp(24 + GAME_ICON_DP + 16); marginEnd = dp(24)
            })

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(76)
                setPadding(dp(24), dp(12), dp(8), dp(12))
                setBackgroundResource(R.drawable.row_ripple)
                isClickable = true
                isFocusable = true
                setOnClickListener { editGamePct(pkg) }
            }
            row.addView(ImageView(this).apply {
                info?.let { setImageDrawable(it.loadIcon(pm)) }
                layoutParams = LinearLayout.LayoutParams(dp(GAME_ICON_DP), dp(GAME_ICON_DP)).apply { marginEnd = dp(16) }
            })
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = label
                textSize = 17f
                setTextColor(getColor(R.color.text_primary))
            })
            val (sub, color) = subtitle(pkg, st, needsRestart)
            col.addView(TextView(this).apply {
                text = sub
                textSize = 14f
                setPadding(0, dp(2), 0, 0)
                setTextColor(getColor(color))
            })
            if (RemoteApps.isRemote(pkg, label)) col.addView(TextView(this).apply {
                text = "원격 앱: 스트리밍 화면이 멈출 수 있음"
                textSize = 13f
                setTextColor(getColor(R.color.warn))
            })
            row.addView(col)

            if (info != null) {
                row.addView(textAction(if (needsRestart) "재시작" else "실행",
                    if (needsRestart) R.color.warn else R.color.accent) {
                    if (needsRestart) confirmRestart(pkg) else startActivity(launchIntent(pkg))
                })
            }
            row.addView(textAction("⋮", R.color.text_secondary, sizeSp = 22f) { v -> showGameMenu(v, pkg, info) }
                .apply { contentDescription = "더 보기" })
            gamesContainer.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    /** 줄 오른쪽에 놓는 글자 버튼 (테두리 없음, 둥근 물결 효과) */
    private fun textAction(label: String, colorRes: Int, sizeSp: Float = 15f, onClick: (View) -> Unit) =
        TextView(this).apply {
            text = label
            textSize = sizeSp
            if (sizeSp < 20f) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(getColor(colorRes))
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            val ta = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            background = ta.getDrawable(0)
            ta.recycle()
            isClickable = true
            isFocusable = true
            setOnClickListener(onClick)
        }

    // ---------- 화면 틀 (One UI 큰 제목 · 여백) ----------

    private fun setupFrame() {
        val root = findViewById<View>(R.id.root)
        val scroll = findViewById<ScrollView>(R.id.scroll)
        val toolbar = findViewById<View>(R.id.toolbar)
        val header = findViewById<View>(R.id.header)
        val bigTitle = findViewById<View>(R.id.tvBigTitle)
        val smallTitle = findViewById<TextView>(R.id.tvSmallTitle)

        // 카드 안 줄의 물결 효과가 둥근 모서리 밖으로 나가지 않게 자른다
        fun clipCards(v: View) {
            if (v.tag == "card") v.clipToOutline = true
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) clipCards(v.getChildAt(i))
        }
        clipCards(content)

        var topInset = 0
        var bottomInset = 0
        fun layoutFrame() {
            val w = root.width
            val h = root.height
            if (w == 0) return
            // 넓은 화면(가로 태블릿)에서는 내용 폭을 제한하고 가운데 정렬
            val side = maxOf(dp(12), (w - scroll.paddingLeft - scroll.paddingRight - dp(MAX_CONTENT_DP)) / 2)
            content.setPadding(side, topInset, side, bottomInset + dp(32))
            smallTitle.setPadding(scroll.paddingLeft + side + dp(12), 0, 0, 0)
            // One UI처럼 화면 위쪽을 큰 제목에 내준다 (화면 높이의 약 30%)
            val headerH = maxOf(dp(170), (h * 0.3).toInt()) - topInset / 2
            if (header.layoutParams.height != headerH) {
                header.layoutParams = header.layoutParams.apply { height = headerH }
            }
        }

        // Android 15+ edge-to-edge: 상태바·내비게이션바·카메라 컷아웃만큼 여백
        root.setOnApplyWindowInsetsListener { _, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            topInset = b.top
            bottomInset = b.bottom
            toolbar.setPadding(b.left, b.top, b.right, 0)
            scroll.setPadding(b.left, 0, b.right, 0)
            root.post { layoutFrame() }
            insets
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) root.post { layoutFrame() }
        }

        // 스크롤하면 큰 제목은 흐려지고 툴바의 작은 제목이 나타난다
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val h = header.height.coerceAtLeast(1)
            bigTitle.alpha = (1f - y / (h * 0.45f)).coerceIn(0f, 1f)
            tvHeaderStatus.alpha = bigTitle.alpha
            smallTitle.alpha = ((y - h * 0.45f) / dp(40)).coerceIn(0f, 1f)
        }
    }

    /** 게임 줄의 두 번째 줄: 지금 상태와 그 색 */
    private fun subtitle(pkg: String, st: GameStatus?, needsRestart: Boolean): Pair<String, Int> {
        val secondary = R.color.text_secondary
        if (!prefs.useDownscale) {
            return (if (prefs.useScreen) "화면 축소로 적용 (고급)" else "렌더 해상도 낮추기가 꺼져 있음") to secondary
        }
        val pct = prefs.pctFor(pkg)
        val base = "$pct%" + if (pkg in prefs.gamePcts) " (게임별)" else ""
        val render = renderSize(pct)?.let { " · 렌더 $it" } ?: ""
        return when {
            !Shell.hasPermission() -> "$base$render · Shizuku 연결 후 상태 확인" to secondary
            st == null -> "$base · 확인 중…" to secondary
            st.scale == null -> "적용 안 됨 · 이 게임은 지원하지 않을 수 있음 (로그 확인)" to R.color.warn
            abs(st.scale - pct / 100.0) > 0.001 -> "$base · 적용 중…" to secondary
            needsRestart -> "$base 적용됨 · 재시작해야 반영" to R.color.warn
            else -> "$base 적용됨$render" to R.color.ok
        }
    }

    private fun showGameMenu(anchor: View, pkg: String, info: ApplicationInfo?) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "비율 바꾸기")
        if (pkg in prefs.gamePcts) menu.menu.add(0, 2, 1, "기본 비율 사용 (${prefs.downscalePct}%)")
        if (info != null) menu.menu.add(0, 3, 2, "홈 화면 바로가기 추가")
        menu.menu.add(0, 4, 3, "목록에서 빼기")
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> editGamePct(pkg)
                2 -> { prefs.setGamePct(pkg, null); applyDownscale(listOf(pkg)) }
                3 -> info?.let { i -> pinShortcut(pkg, i) }
                4 -> saveGames(prefs.games - pkg)
            }
            true
        }
        menu.show()
    }

    /** 게임별 비율 창 */
    private fun editGamePct(pkg: String) {
        var pct = prefs.pctFor(pkg)
        val label = TextView(this).apply {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.accent))
        }
        fun update() { label.text = "$pct%" + (renderSize(pct)?.let { " · 렌더 $it" } ?: "") }
        update()
        val bar = SeekBar(this).apply {
            max = 12
            progress = pctToProgress(pct)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnSeekBarChangeListener(seek { v -> pct = progressToPct(v); update() })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), 0)
            addView(label)
            addView(bar)
            addView(TextView(this@MainActivity).apply {
                text = "낮출수록 fps와 발열이 좋아지고 화면이 흐려집니다. 70%가 화질과 성능의 균형점입니다."
                textSize = 13f
                setTextColor(getColor(R.color.text_secondary))
            })
        }
        val b = AlertDialog.Builder(this)
            .setTitle(labelOf(pkg))
            .setView(box)
            .setPositiveButton("저장") { _, _ ->
                prefs.setGamePct(pkg, if (pct == prefs.downscalePct) null else pct)
                applyDownscale(listOf(pkg))
            }
            .setNegativeButton("취소", null)
        if (pkg in prefs.gamePcts) {
            b.setNeutralButton("기본 비율 사용") { _, _ -> prefs.setGamePct(pkg, null); applyDownscale(listOf(pkg)) }
        }
        b.show()
    }

    private fun launchIntent(pkg: String) =
        Intent(this, LaunchActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(LaunchActivity.EXTRA_PKG, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun pinShortcut(pkg: String, info: ApplicationInfo) {
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { toast("런처가 바로가기 추가를 지원하지 않습니다"); return }
        val label = info.loadLabel(packageManager).toString()
        val shortcut = ShortcutInfo.Builder(this, "launch_$pkg")
            .setShortLabel("$label (RX)")
            .setLongLabel("$label - ResolutionX로 실행")
            .setIcon(Icon.createWithBitmap(info.loadIcon(packageManager).toBitmap(dp(108))))
            .setIntent(launchIntent(pkg))
            .build()
        sm.requestPinShortcut(shortcut, null)
    }

    private fun labelOf(pkg: String): String = try {
        packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString()
    } catch (_: PackageManager.NameNotFoundException) { pkg }

    // ---------- 유틸 ----------

    /** 백그라운드에서 실행하고 결과를 로그에 남긴다. */
    private fun bg(block: () -> String) {
        worker.execute {
            val msg = try { block() } catch (e: Throwable) { "오류: ${e.message}" }
            runOnUiThread {
                appendLog(msg)
                refreshAll()
            }
        }
    }

    private fun appendLog(msg: String) {
        if (msg.isBlank()) return
        val t = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val old = tvLog.text.toString().takeUnless { it == "(없음)" }.orEmpty()
        tvLog.text = "[$t] $msg\n$old"
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun pctToProgress(pct: Int) = ((pct - 30) / 5).coerceIn(0, 12)
    private fun progressToPct(p: Int) = 30 + p * 5

    private fun Drawable.toBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        setBounds(0, 0, size, size)
        draw(c)
        return bmp
    }

    // onUser를 마지막에 둬서 `seek { v -> ... }` 형태의 후행 람다가 onUser로 들어가게 한다.
    private fun seek(onStop: () -> Unit = {}, onUser: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) onUser(v) }
        override fun onStartTrackingTouch(sb: SeekBar) {}
        override fun onStopTrackingTouch(sb: SeekBar) = onStop()
    }

    companion object {
        private const val REQ_SHIZUKU = 1001
        private const val MAX_CONTENT_DP = 760
        private const val GAME_ICON_DP = 48
    }
}
