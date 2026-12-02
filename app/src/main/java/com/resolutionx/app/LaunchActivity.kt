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

        Thread {
            val msg = if (Shell.awaitReady()) {
                GameWatcherService.ensureRunning(this) // 게임 종료 시 복구가 되도록
                Actions.enterGame(this, pkg)
            } else "Shizuku가 실행 중이 아니라 해상도를 바꾸지 못했습니다"
            runOnUiThread {
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                finish()
            }
        }.start()
    }

    companion object { const val EXTRA_PKG = "pkg" }
}
