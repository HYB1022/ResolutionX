package com.resolutionx.app

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

/** 홈 화면 바로가기용: 해상도를 먼저 낮춘 뒤 게임을 실행한다. */
class LaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PKG)
        val prefs = Prefs(this)
        // 삭제된 게임이면 해상도를 바꾸지 않는다 (바꾸면 실행할 게임이 없어 낮은 해상도로 남는다)
        if (pkg != null && pkg in prefs.pruneUninstalled()) {
            Toast.makeText(this, "게임이 삭제되어 목록에서 뺐습니다", Toast.LENGTH_SHORT).show()
        }
        if (pkg == null || pkg !in prefs.games) { finish(); return }

        // 다운스케일만 쓰고 이미 적용돼 있으면 셸이 필요 없다 (설정은 기기에 저장돼 있음).
        // 이때 Shizuku를 기다리면 게임 실행만 늦어진다.
        val needShell = prefs.useScreen || (prefs.useDownscale && pkg !in prefs.downscaledGames)

        Thread {
            val msg = if (!needShell) "" else if (Shell.awaitReady()) {
                GameWatcherService.ensureRunning(this) // 게임 종료 시 복구가 되도록
                Actions.enterGame(this, pkg)
            } else "Shizuku가 실행 중이 아니라 해상도를 바꾸지 못했습니다"
            runOnUiThread {
                if (msg.isNotBlank()) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                finish()
            }
        }.start()
    }

    companion object { const val EXTRA_PKG = "pkg" }
}
