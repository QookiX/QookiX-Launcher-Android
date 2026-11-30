package com.zhayi.qookix.install

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * 在**独立进程**里跑一个 JVM（`android:process=":jvm"`），用于 Forge / NeoForge 的
 * installer / processors。
 *
 * ## 为什么必须独立进程（2026-10-23，照 ZL2 / Pojav 的做法）
 *
 * - 安卓**禁止 exec 应用私有目录里的 java**：「`Command::new(bin/java)`」实测直接失败
 *   （真机日志 `启动 installer 失败`），只能走 JNI `JNI_CreateJavaVM`。
 * - 而 `JNI_CreateJavaVM` **一个进程只能成功一次**，主进程还要用它启动 Minecraft。
 * - 所以照 ZL2 的形态：JVM 放在 `:jvm` 进程的这个 Service 里，跑完把退出码
 *   经 UDP 回环送回主进程，然后 `stopSelf()` + 杀掉本进程（否则下次起不来）。
 *
 * ## 与 Rust 的接口
 *
 * `nativeRunJvm(...)` 在 `jni_bridge.rs` 里，内部复用 `jvm_launcher::JvmLauncher`
 * （和启动游戏同一条 JLI 通道）。列表参数用 `\u001F`（Unit Separator）拼接。
 */
class JvmInstallService : Service() {

    companion object {
        private const val TAG = "QookixJvmSvc"
        private const val CHANNEL_ID = "qookix_jvm_install"
        private const val NOTI_ID = 0x4A56

        const val EXTRA_JRE = "jre"
        const val EXTRA_CLASSPATH = "classpath"
        const val EXTRA_MAIN_CLASS = "mainClass"
        const val EXTRA_JVM_ARGS = "jvmArgs"
        const val EXTRA_GAME_ARGS = "gameArgs"
        const val EXTRA_WORK_DIR = "workDir"
        const val EXTRA_PORT = "port"

        /** Rust 侧：在该进程里起 JVM，返回退出码。 */
        @JvmStatic
        external fun nativeRunJvm(
            jreHome: String,
            classpath: String,
            mainClass: String,
            jvmArgs: String,
            gameArgs: String,
            workDir: String,
        ): Int

        /** 把列表拼成 Rust 侧能切开的字符串（Unit Separator）。 */
        fun joinArgs(items: List<String>): String = items.joinToString("\u001F")

        private val started = AtomicInteger(0)

        /**
         * 启动服务。
         *
         * ⚠️ 这里**挡不住**重复请求：`started` 是进程内静态字段，本方法跑在主进程，
         * 而真正干活的是 `:jvm` 进程里的服务 —— 两边是两个 `started`。
         * 真正的判重在 `onStartCommand` 里（CAS），见那里的说明。
         * 这里的检查只用于同一进程内的调用方，保留是为了语义完整。
         */
        fun start(
            context: Context,
            jreHome: String,
            classpath: String,
            mainClass: String,
            jvmArgs: List<String>,
            gameArgs: List<String>,
            workDir: String,
            port: Int,
        ): Boolean {
            if (started.get() == 1) {
                Log.i(TAG, "已有 JVM 任务在跑，忽略本次请求")
                return false
            }
            val intent = Intent(context, JvmInstallService::class.java).apply {
                putExtra(EXTRA_JRE, jreHome)
                putExtra(EXTRA_CLASSPATH, classpath)
                putExtra(EXTRA_MAIN_CLASS, mainClass)
                putExtra(EXTRA_JVM_ARGS, joinArgs(jvmArgs))
                putExtra(EXTRA_GAME_ARGS, joinArgs(gameArgs))
                putExtra(EXTRA_WORK_DIR, workDir)
                putExtra(EXTRA_PORT, port)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "startForegroundService failed, falling back to startService", t)
                runCatching { context.startService(intent) }
                    .onFailure { Log.e(TAG, "startService fallback failed", it) }
            }
            return true
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 加载失败不要在这里把进程崩掉：崩在 onCreate 就没有任何工作线程去写结果文件，
        // Rust 侧只能一直轮询等一个永远不会出现的退出码（安装界面卡死）。
        // 交给工作线程里的 try/catch（nativeRunJvm 抛 UnsatisfiedLinkError → 写 -1）。
        runCatching { System.loadLibrary("qookix_lib") }
            .onFailure { Log.e(TAG, "加载 qookix_lib 失败，安装 JVM 将无法启动", it) }
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // 前台通知必须在**每一次** onStartCommand 里都补一次：
        // 系统对每个 `startForegroundService()` 请求都挂了一个 5 秒的 ANR 计时器，
        // 而该计时器是按 ServiceRecord 记的 —— 第二次请求会重新计时，
        // 只有再调一次 startForeground() 才会清掉。下面「重复请求」那条分支
        // 如果直接 return，5 秒后就会以「did not then call Service.startForeground()」崩溃。
        try {
            val notification = buildNotification("正在准备运行环境…")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTI_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTI_ID, notification)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground restricted; continuing or stopping cleanly", t)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                t is android.app.ForegroundServiceStartNotAllowedException
            ) {
                Log.e(TAG, "ForegroundServiceStartNotAllowedException in JvmInstallService", t)
            }
        }
        // ⚠️ 判重必须发生在**本进程**里，而且要在删结果文件之前。
        //
        // 静态 `started` 在两个进程里是两份独立字段：`start()`（主进程）里那句
        // `started.get() == 1` 永远不成立，所以重复的 `startForegroundService` 会照常
        // 进到这里。以前这里无条件 `started.set(1)` 然后起线程 → 第二个线程的
        // `JNI_CreateJavaVM` 必然失败（一个进程只能建一个 JVM），它还会把正在跑的
        // 那次安装写下的结果文件删掉/覆盖成 -1，Rust 侧就把一次正常安装判成失败。
        // 用 CAS 只放行第一个；重复的直接丢弃（同一个前台服务继续跑完第一个）。
        if (!started.compareAndSet(0, 1)) {
            Log.w(TAG, "已有 JVM 任务在跑（startId=$startId），丢弃重复启动请求")
            // ⚠️ 这里**不能** stopSelf / stopSelf(startId)：
            // 重复请求的 startId 是最新的，stopSelf(startId) 会把这个正在跑的服务一起停掉；
            // 不带参数的 stopSelf() 同样会直接停服务。直接返回即可 ——
            // 第一个请求跑完后自己会 stopForeground + stopSelf。
            return START_NOT_STICKY
        }
        // 先清掉上次的结果，避免 Rust 读到旧值就立刻判定"完成"
        runCatching { java.io.File(filesDir, "logs/jvm-install-result.txt").delete() }

        val jre = intent.getStringExtra(EXTRA_JRE) ?: ""
        val cp = intent.getStringExtra(EXTRA_CLASSPATH) ?: ""
        val mc = intent.getStringExtra(EXTRA_MAIN_CLASS) ?: ""
        val jvmArgs = intent.getStringExtra(EXTRA_JVM_ARGS) ?: ""
        val gameArgs = intent.getStringExtra(EXTRA_GAME_ARGS) ?: ""
        val workDir = intent.getStringExtra(EXTRA_WORK_DIR) ?: ""
        val port = intent.getIntExtra(EXTRA_PORT, 0)

        Thread {
            val code = try {
                nativeRunJvm(jre, cp, mc, jvmArgs, gameArgs, workDir)
            } catch (t: Throwable) {
                Log.e(TAG, "nativeRunJvm 抛异常", t)
                -1
            }
            Log.i(TAG, "JVM 结束，退出码 $code")
            // 结果落文件（Rust 侧轮询它）：比 UDP 回环简单，也不怕主进程那时正忙。
            runCatching {
                val f = java.io.File(filesDir, "logs/jvm-install-result.txt")
                f.parentFile?.mkdirs()
                f.writeText(code.toString())
            }.onFailure { Log.w(TAG, "写结果文件失败", it) }
            sendCode(port, code)
            started.set(0)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }.start()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        // ⚠️ 必须杀掉本进程：JNI_CreateJavaVM 一个进程只能成功一次，
        // 留着这个进程下次就再也起不来 JVM（ZL2 的 JvmService 也是这么做的）。
        Thread {
            Thread.sleep(300)
            android.os.Process.killProcess(android.os.Process.myPid())
        }.start()
    }

    private fun sendCode(port: Int, code: Int) {
        if (port <= 0) return
        try {
            DatagramSocket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port))
                val data = code.toString().toByteArray()
                socket.send(DatagramPacket(data, data.size))
            }
        } catch (e: Throwable) {
            Log.w(TAG, "回传退出码失败", e)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "运行环境安装", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun buildNotification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("QookiX")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
    }
}
