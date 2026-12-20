package com.zhayi.qookix.services

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.util.Log

/**
 * 透明中转 Activity（跑在 `:guard` 独立进程，ProcessPhoenix 同款方案）。
 *
 * 游戏退出需要重启主进程（同一进程只能 `JNI_CreateJavaVM` / 加载 LWJGL 一次），
 * 但 Android 12+ / ColorOS 等 ROM 会拦截后台服务直接 `startActivity`。
 * 由仍在**前台**的主进程先拉起本透明页面接住前台焦点，等主进程退出后再由本页面
 * 把 [GameGuardService.LAUNCHER_CLASS] 拉起并立即关闭，彻底绕开后台启动限制（BAL）。
 */
class RestartRelayActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        val mainPid = intent.getIntExtra(GameGuardService.EXTRA_MAIN_PID, -1)
        runCatching { GameGuardService.markerFile(this).delete() }

        Thread({
            val deadline = System.currentTimeMillis() + 2_000L
            while (mainPid > 0 && System.currentTimeMillis() < deadline && isPidAlive(mainPid)) {
                runCatching { Thread.sleep(50) }
            }
            val launchIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setClassName(packageName, GameGuardService.LAUNCHER_CLASS)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
            }
            runCatching { startActivity(launchIntent) }
                .onFailure { Log.w(TAG, "中转拉起启动器失败", it) }
            runOnUiThread {
                finish()
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }, "qookix-restart-relay").apply {
            isDaemon = true
            start()
        }
    }

    private fun isPidAlive(pid: Int): Boolean {
        if (pid <= 0 || pid == Process.myPid()) return false
        return runCatching {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.runningAppProcesses?.any { it.pid == pid } == true
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "RestartRelay"
    }
}
