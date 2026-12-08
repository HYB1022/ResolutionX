package com.resolutionx.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases에서 새 버전을 확인하고 Shizuku로 설치한다.
 * 모든 함수는 백그라운드 스레드에서 호출할 것.
 */
object Updater {
    private const val REPO = "HYB1022/ResolutionX"
    const val RELEASES_URL = "https://github.com/$REPO/releases/latest"
    private const val TMP_APK = "/data/local/tmp/resolutionx_update.apk"

    data class Release(val version: String, val apkUrl: String)

    /**
     * 최신 릴리즈. 확인에 실패하면 예외.
     * GitHub API는 IP당 시간당 60회 제한이 있어 VPN(공유 IP)에서 자주 막힌다.
     * 그래서 웹 주소 releases/latest가 최신 태그로 리다이렉트되는 것을 이용하고,
     * APK 주소는 릴리즈 파일 이름 규칙(ResolutionX-v버전.apk)으로 만든다.
     */
    fun latest(): Release {
        val conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "ResolutionX-Updater")
        }
        try {
            val location = conn.getHeaderField("Location")
            if (conn.responseCode !in 300..399 || location == null) error("HTTP ${conn.responseCode}")
            val tag = location.substringAfterLast("/tag/", "").ifEmpty { error("릴리즈를 찾지 못했습니다: $location") }
            val version = tag.removePrefix("v")
            return Release(version, "https://github.com/$REPO/releases/download/$tag/ResolutionX-$tag.apk")
        } finally {
            conn.disconnect()
        }
    }

    /** a가 b보다 새 버전이면 true ("1.2.0" 형식) */
    fun isNewer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /**
     * APK를 받아 검사한 뒤 Shizuku로 설치하고 앱을 다시 실행한다.
     * 설치가 시작되면 이 앱 프로세스는 곧 종료된다.
     */
    fun install(ctx: Context, release: Release): String {
        if (!Shell.hasPermission()) return "Shizuku가 연결되지 않아 자동 설치할 수 없습니다"
        val file = File(ctx.cacheDir, "update.apk")
        get(release.apkUrl).use { input -> file.outputStream().use { input.copyTo(it) } }

        // 다른 앱이나 같은/낮은 버전을 설치하지 않도록 확인 (서명은 설치할 때 Android가 확인한다)
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
            ?: return "받은 파일이 APK가 아닙니다".also { file.delete() }
        val current = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
        if (info.packageName != ctx.packageName) return "다른 앱의 APK입니다: ${info.packageName}".also { file.delete() }
        if (info.longVersionCode <= current) return "받은 APK가 현재 버전보다 높지 않습니다".also { file.delete() }

        // 셸이 읽을 수 있는 곳으로 복사한다 (앱 캐시 폴더는 셸이 읽지 못한다)
        val copy = file.inputStream().use { Shell.runWithInput("cat > $TMP_APK", it) }
        file.delete()
        if (!copy.ok) return "업데이트 파일 복사 실패: $copy"

        // 앱이 종료돼도 끝까지 돌도록 분리해서 실행한다 (Shizuku는 앱이 죽으면 앱이 띄운 프로세스를 정리한다)
        val me = "${ctx.packageName}/${MainActivity::class.java.name}"
        val r = Shell.run(
            "setsid sh -c 'pm install -r $TMP_APK > $TMP_APK.log 2>&1; rm -f $TMP_APK; am start -n $me' " +
                "</dev/null >/dev/null 2>&1 &"
        )
        return if (r.ok) "업데이트 ${release.version} 설치 중… 앱이 다시 시작됩니다" else "업데이트 설치 실패: $r"
    }

    private fun get(url: String) = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "ResolutionX-Updater")
        if (responseCode !in 200..299) error("HTTP $responseCode ($url)")
        inputStream
    }
}
