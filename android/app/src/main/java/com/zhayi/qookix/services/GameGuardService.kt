package com.zhayi.qookix.services

import android.app.Activity
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.io.File

/**
 * 启动器守护服务 —— **跑在独立进程**（`:guard`，见 AndroidManifest）。
 *
 * ## 为什么需要它
 *
 * 游戏的 JVM 与启动器在**同一个进程**里（AndroidManifest 注释里写了原因：输入/渲染桥
 * 依赖同进程）。而游戏内「强制关闭」会对该 JVM 调 `System.exit(0)`，JVM halt 时
 * `os::exit()` 会**结束整个进程** —— 启动器跟着一起消失，用户被送回桌面。
 *
 * 试过用 `android_set_exit_hook` 拦截，实测拦不住（bionic 调完钩子仍然 `_exit`），
 * 所以改走「善后」路线：本服务在独立进程里，主进程被带走时它还活着，
 * 检测到就把启动器重新拉起来。
 *
 * ## 为什么要标记文件
 *
 * 主进程死掉后就什么都不剩了，「游戏是否正在运行」这个状态必须留在磁盘上：
 * 启动器在游戏启动时写 `game_running.marker`，游戏正常结束/用户主动划掉时删掉。
 * 守护服务只在**标记存在且主进程确实没了**时才拉起启动器。
 */
class GameGuardService : Service() {

    private var thread: Thread? = null

    /**
     * 多久之内退出才算「启动失败」（秒）。
     *
     * 与 Rust 侧 `EARLY_EXIT_SECS` 保持同一个量级：正常玩起来之后
     *（1~2 分钟进世界）再崩，那是游戏内问题，不该说成「没启动成功」。
     */
    private val EARLY_EXIT_WINDOW_SECS = 300L

    /** 主进程 pid（Service 没有 Activity 那个 intent 属性，从 onStartCommand 的参数取） */
    private var mainPid: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getIntExtra(EXTRA_MAIN_PID, -1)?.let { mainPid = it }
        thread?.interrupt()
        thread = Thread({ watchLoop() }, "qookix-guard").apply {
            isDaemon = true
            start()
        }
        // 被系统重启服务时也要接着盯
        return START_STICKY
    }

    override fun onDestroy() {
        thread?.interrupt()
        thread = null
        super.onDestroy()
    }

    private fun watchLoop() {
        while (!Thread.currentThread().isInterrupted) {
            try {
                // 150ms：主进程是**游戏退出那一刻**被带走的，间隔越长，用户盯着
                // 桌面的时间越久（观感就是「闪退」）。1 秒轮询实测要空等 1~2 秒，
                // 400ms 已经好很多；2026-11-05 再压到 150ms —— 循环体只是
                // `File.exists()` + 一次进程存活判断，代价可以忽略，
                // 但能把「桌面空白期」再砍掉 0.25 秒。
                Thread.sleep(150)
            } catch (_: InterruptedException) {
                return
            }
            val marker = markerFile(this)
            // 没有标记 = 没在跑游戏（或已经正常结束）→ 没什么要管的
            if (!marker.exists()) continue
            if (isProcessAlive(mainPid)) continue

            // 主进程被游戏带走了：清标记，把启动器拉回来，然后结束自己
            Log.w(TAG, "主进程 $mainPid 已消失（被游戏退出带走），重新拉起启动器")
            // 2026-11-07：先判断这次是「启动中途崩了」还是「玩家正常退出」。
            // MC 崩溃会在 Java 里直接 System.exit，主进程内的收尾代码执行不到，
            // 只有本服务（独立进程）活着 —— 由它把失败记下来。
            recordAbnormalExitIfLaunching()
            marker.delete()
            relaunchLauncher()
            stopSelf()
            return
        }
    }

    /**
     * 主进程消失时判断：这次是「启动中途崩了」还是「玩家自己退出」。
     *
     * 判据是主进程留下的 `launch-in-progress.json`（Rust 在创建 JVM 前写、
     * 正常返回时删）。它还在 = JVM 没走到正常返回，是被 `System.exit` /
     * 崩溃带走的 → 写一份 `last-launch-failure.json`，下次进启动器由
     * `LaunchFailureNotice` 弹提示。
     *
     * 整段都包在 runCatching 里：守护进程的首要职责是把启动器拉回来，
     * 记录失败信息只是附带，绝不能因此不拉起。
     */
    private fun recordAbnormalExitIfLaunching() {
        runCatching {
            // 已经跑到过游戏窗口 → 这次是「用户自己退出」或「玩过之后崩」，
            // 不能报「上次启动失败」（MC 退出同样走 System.exit，进程层面分不出来）。
            if (com.zhayi.qookix.LaunchMarkers.wasStarted(this)) {
                com.zhayi.qookix.LaunchMarkers.clear(this)
                Log.i(TAG, "游戏已经跑起来过，按正常退出处理")
                return
            }
            val inProgress = java.io.File(filesDir, "launch-in-progress.json")
            if (!inProgress.isFile) return
            val o = org.json.JSONObject(inProgress.readText())
            val startedAt = o.optLong("at", 0L)
            val nowSec = System.currentTimeMillis() / 1000
            val elapsed = if (startedAt > 0) (nowSec - startedAt).coerceAtLeast(0) else 0L
            // 玩了好几个小时才崩（或玩家关了机）—— 这不算「启动失败」，
            // 报这个只会误导。只记「刚起来没多久就没了」这一种。
            if (elapsed > EARLY_EXIT_WINDOW_SECS) {
                inProgress.delete()
                Log.i(TAG, "主进程在游戏运行 ${elapsed}s 后消失，不记为启动失败")
                return
            }
            java.io.File(filesDir, "last-launch-failure.json").writeText(
                org.json.JSONObject()
                    .put("instanceId", o.optString("instanceId"))
                    .put("mcVersion", o.optString("mcVersion"))
                    .put("code", -1)
                    .put("elapsed", elapsed)
                    .put("at", nowSec)
                    .toString()
            )
            inProgress.delete()
            Log.w(TAG, "记录一次异常退出（存活 ${elapsed}s）")
        }.onFailure { Log.w(TAG, "记录异常退出失败", it) }
    }

    private fun isProcessAlive(pid: Int): Boolean {
        if (pid <= 0) return true // 拿不到 pid 就别乱动
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses?.any { it.pid == pid } == true
    }


    private fun relaunchLauncher() {
        // ⚠️ 必须拉起**当前的 LAUNCHER**（ComposeMainActivity）。
        //
        // 这里原来硬编码 `com.zhayi.qookix.MainActivity` —— 那是旧 Vue 时代的入口，
        // 2026-10-13 起 LAUNCHER 已改成 `compose.ComposeMainActivity`。
        //
        // 后果（实测）：游戏退出 / 启动失败后，守护服务把用户拉回**旧空壳 Activity**，
        // 界面一片空白，用户以为「启动器坏了」，只能手动杀进程重开。
        //
        // 用 LAUNCHER intent（而不是写死类名），以后再换入口也只需改 LAUNCHER_CLASS。
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(packageName, LAUNCHER_CLASS)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            )
        }
        // 先试直接拉起：Android 12 以前可以，12+ 在后台会被系统拦
        // （logcat: Background activity launch blocked!），所以必须配一条通知兜底。
        val launched = runCatching { startActivity(intent) }.isSuccess
        if (!launched) {
            Log.w(TAG, "直接拉起被系统拒绝，改用通知兜底")
        }
        notifyGameFinished(intent)
    }

    /** 兜底：发一条高优先级通知，用户点一下回到启动器（用户点击可绕过后台启动限制） */
    private fun notifyGameFinished(openIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "游戏结束提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "游戏退出后把启动器带回来" }
                nm.createNotificationChannel(ch)
            }
        }
        val pi = android.app.PendingIntent.getActivity(
            this, 0, openIntent,
            android.app.PendingIntent.FLAG_IMMUTABLE or
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = com.zhayi.qookix.qkNotificationBuilder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("游戏已退出")
            .setContentText("点此返回启动器")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(Notification.PRIORITY_HIGH)
            .build()
        val nm2 = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm2.notify(NOTIFICATION_ID, n) }
            .onFailure { Log.w(TAG, "通知发送失败", it) }
    }

    companion object {
        /** 当前启动器入口 —— 换 LAUNCHER 时只改这一处。 */
        const val LAUNCHER_CLASS = "com.zhayi.qookix.compose.ComposeMainActivity"
        private const val TAG = "GameGuard"
        private const val CHANNEL_ID = "game_guard_channel"
        /**
         * ⚠️ 通知 id 只在**包级**唯一（与进程无关）：不能和 ServerService 的
         * `NOTIF_ID = 4201` 撞号，否则「游戏已退出」和「Minecraft 服务器」会互相覆盖
         * —— 开服的同时玩游戏，退出游戏的提示会把服务器常驻通知顶掉，反过来停服时
         * `nm.cancel(4201)` 又会撤掉游戏退出的返回提示。
         */
        private const val NOTIFICATION_ID = 4203
        const val EXTRA_MAIN_PID = "main_pid"
        const val MARKER_NAME = "game_running.marker"

        /** 标记文件放在 filesDir：独立进程与主进程共享同一份（不需要 ContentProvider） */
        fun markerFile(ctx: Context): File = File(ctx.filesDir, MARKER_NAME)

        /**
         * 游戏退出后重启应用进程（`launch://exit` 到达时由启动器调用）。
         *
         * ## 为什么必须重启进程
         *
         * 同一个进程里**只能启动一次游戏**：`JNI_CreateJavaVM` 只能成功一次，
         * 而且第二次启动时 LWJGL 会报 `liblwjgl.so already loaded in another
         * classloader`。所以游戏一退出就得换个进程。
         *
         * ## 为什么本进程里**不能**先 startActivity
         *
         * 以前这里先 `startActivity(launcher intent)` 再延迟 `exit(0)` ——
         * 那个界面是**本进程**里的新实例，几毫秒后就被 `exit(0)` 一起带走，
         * 用户看到的就是「回到启动器 → 立刻消失 → 又被拉起来一次」。
         * 守护进程（`:guard`，独立进程，400ms 轮询标记 + 主进程存活性）本来就
         * 负责这件事，让它做**唯一一次**拉起，界面只出现一次。
         */
        fun restartLauncherProcess(activity: Activity) {
            Log.i(TAG, "游戏已退出 → 通过 :guard 透明中转重启应用进程")
            val relayed = runCatching {
                markerFile(activity).delete()
                val relay = Intent(activity, RestartRelayActivity::class.java).apply {
                    putExtra(EXTRA_MAIN_PID, android.os.Process.myPid())
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                activity.startActivity(relay)
            }.onFailure { Log.w(TAG, "拉起中转页失败，退回直接拉起", it) }.isSuccess
            if (!relayed) {
                runCatching {
                    activity.packageManager.getLaunchIntentForPackage(activity.packageName)?.let { i ->
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        activity.startActivity(i)
                    }
                }.onFailure { Log.w(TAG, "拉起自身失败", it) }
            }
            android.os.Handler(activity.mainLooper)
                .postDelayed({ Runtime.getRuntime().exit(0) }, if (relayed) 100L else 800L)
        }

        /** 游戏启动时调用：写标记 + 起守护（独立进程） */
        fun arm(ctx: Context) {
            runCatching {
                markerFile(ctx).writeText(System.currentTimeMillis().toString())
                val pid = android.os.Process.myPid()
                ctx.startService(
                    Intent(ctx, GameGuardService::class.java).putExtra(EXTRA_MAIN_PID, pid)
                )
            }.onFailure { Log.w(TAG, "守护启动失败", it) }
        }

        /** 游戏结束 / 用户主动划掉时调用：清标记并停守护 */
        fun disarm(ctx: Context) {
            runCatching {
                markerFile(ctx).delete()
                ctx.stopService(Intent(ctx, GameGuardService::class.java))
            }.onFailure { Log.w(TAG, "守护停止失败", it) }
        }
    }
}




