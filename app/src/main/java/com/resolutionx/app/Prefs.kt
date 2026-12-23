package com.resolutionx.app

import android.content.Context
import android.content.pm.PackageManager

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("resolutionx", Context.MODE_PRIVATE)

    init {
        // 1.1.0: 기본 방식을 화면 축소에서 Game Mode 다운스케일로 바꿨다.
        // 화면 해상도를 낮추면 ZUI 런처가 폰 모드로 바뀌어 태스크바·화면 방향·게임 도우미 바가 깨진다.
        if (!sp.getBoolean("migrated110", false)) {
            sp.edit()
                .putBoolean("useScreen", false)
                .putBoolean("useDownscale", true)
                .putBoolean("migrated110", true)
                .apply()
        }
    }

    /** 삭제된 게임을 목록에서 뺀다. 지운 패키지 목록을 돌려준다. */
    fun pruneUninstalled(): Set<String> {
        val pm = app.packageManager
        val gone = games.filterTo(mutableSetOf()) {
            try { pm.getApplicationInfo(it, 0); false } catch (_: PackageManager.NameNotFoundException) { true }
        }
        if (gone.isNotEmpty()) {
            games = games - gone
            downscaledGames = downscaledGames - gone
            pendingRestart = pendingRestart - gone
            gamePcts = gamePcts - gone
        }
        return gone
    }

    /** 게임별 다운스케일 비율. 없으면 기본 비율([downscalePct])을 쓴다. "pkg=pct" 문자열 집합으로 저장. */
    var gamePcts: Map<String, Int>
        get() = sp.getStringSet("gamePcts", null).orEmpty().mapNotNull {
            val (k, v) = it.split('=', limit = 2).takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            v.toIntOrNull()?.let { pct -> k to pct }
        }.toMap()
        set(v) = sp.edit().putStringSet("gamePcts", v.map { (k, pct) -> "$k=$pct" }.toSet()).apply()

    fun pctFor(pkg: String): Int = gamePcts[pkg] ?: downscalePct

    fun setGamePct(pkg: String, pct: Int?) {
        gamePcts = if (pct == null) gamePcts - pkg else gamePcts + (pkg to pct)
    }

    /** 실행 중에 비율을 바꿔서 재시작해야 반영되는 게임 */
    var pendingRestart: Set<String>
        get() = sp.getStringSet("pendingRestart", null)?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("pendingRestart", v).apply()

    /** 메인 화면의 '고급' 섹션을 펼쳐 두었는지 */
    var advancedOpen: Boolean
        get() = sp.getBoolean("advancedOpen", false)
        set(v) = sp.edit().putBoolean("advancedOpen", v).apply()

    var games: Set<String>
        get() = sp.getStringSet("games", null)?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("games", v).apply()

    /** 화면 전체 해상도 축소 사용 여부 (wm size / wm density). 고급 옵션. */
    var useScreen: Boolean
        get() = sp.getBoolean("useScreen", false)
        set(v) = sp.edit().putBoolean("useScreen", v).apply()

    /** 물리 해상도 대비 비율(%) */
    var scalePct: Int
        get() = sp.getInt("scalePct", -1)
        set(v) = sp.edit().putInt("scalePct", v).apply()

    /** 게임별 다운스케일 사용 여부 (cmd game). 기본 방식. */
    var useDownscale: Boolean
        get() = sp.getBoolean("useDownscale", true)
        set(v) = sp.edit().putBoolean("useDownscale", v).apply()

    /** 다운스케일 비율(%) — 5% 단위. 기본 70%: 3040×1904 → 2128×1332, 실측 120fps 유지 */
    var downscalePct: Int
        get() = sp.getInt("downscalePct", RECOMMENDED_DOWNSCALE_PCT)
        set(v) = sp.edit().putInt("downscalePct", v).apply()

    /** 게임 진입/이탈 시 자동 적용/복구 */
    var autoSwitch: Boolean
        get() = sp.getBoolean("autoSwitch", true)
        set(v) = sp.edit().putBoolean("autoSwitch", v).apply()

    /** 현재 이 앱이 적용해 둔 화면 해상도 ("WxH@dpi"), 없으면 null */
    var appliedScreen: String?
        get() = sp.getString("appliedScreen", null)
        set(v) = sp.edit().putString("appliedScreen", v).apply()

    /** 다운스케일을 적용해 둔 게임 목록 (해제할 때 사용) */
    var downscaledGames: Set<String>
        get() = sp.getStringSet("downscaledGames", null)?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("downscaledGames", v).apply()

    /** 사용자가 자동 전환 서비스를 켜 두었는지 (강제 종료 시 시스템이 목록에서 빼버리므로 따로 기억) */
    var serviceWanted: Boolean
        get() = sp.getBoolean("serviceWanted", false)
        set(v) = sp.edit().putBoolean("serviceWanted", v).apply()

    /** 앱을 열 때 새 버전이 있으면 바로 설치 */
    var autoUpdate: Boolean
        get() = sp.getBoolean("autoUpdate", true)
        set(v) = sp.edit().putBoolean("autoUpdate", v).apply()

    var physical: String?
        get() = sp.getString("physical", null)
        set(v) = sp.edit().putString("physical", v).apply()

    companion object { const val RECOMMENDED_DOWNSCALE_PCT = 70 }
}
