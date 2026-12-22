package com.zhayi.qookix.compose

import android.content.Context
import android.util.Log
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.RustBridge
import com.zhayi.qookix.compose.pages.CrashDiagnosisDialog
import com.zhayi.qookix.compose.pages.CrashDiagnosisUi
import com.zhayi.qookix.compose.pages.DiagnosticsDialog
import com.zhayi.qookix.compose.pages.InstanceEntry
import com.zhayi.qookix.compose.pages.InstanceTab
import com.zhayi.qookix.compose.pages.parseCrashDiagnosis
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject
import java.io.File

/**
 * 「上次启动失败」提示 + 启动日志外置。
 *
 * ## 为什么要有
 *
 * 2026-11-07 真机复现：1.21.11 点启动后，JVM 窗口都出来了，**2 秒后进程静默
 * 退出**（没有 tombstone、Java 侧也没抛到 logcat），`GameGuard` 又把启动器
 * 拉回来 —— 用户只看到「闪一下」，没有任何可行动的信息；我们连日志都拿不到
 * （release 包不可 `run-as`，内部 `files/logs` 完全够不着）。
 *
 * 于是分两件事：
 *  1. Rust 侧在「跑得比 [EARLY_EXIT_SECS] 还短」时写
 *     `files/last-launch-failure.json`；下次进启动器由本文件弹出提示。
 *  2. **把内部日志镜像到应用专属外部目录**（`Android/data/<pkg>/files/logs`）。
 *     Java 层用 `getExternalFilesDir` 拿路径一定有权限，`adb pull` 就能取。
 *
 * 两件都不碰启动主链路，出问题最多是「没有提示」，不会影响游戏本身。
 */

/** Rust 写下的失败标记（字段名与 `launch.rs` 的 `json!` 保持一致）。 */
internal data class LastLaunchFailure(
    val instanceId: String,
    /** MC 版本（如 1.21.11）；老标记文件里没有这个字段，可能为空。 */
    val mcVersion: String,
    val code: Int,
    val elapsedSecs: Long,
)

private const val TAG = "LaunchFailure"
private const val MARKER = "last-launch-failure.json"

internal fun readLastLaunchFailure(ctx: Context): LastLaunchFailure? {
    val f = File(ctx.filesDir, MARKER)
    if (!f.isFile) return null
    return runCatching {
        val o = JSONObject(f.readText())
        LastLaunchFailure(
            instanceId = o.optString("instanceId"),
            mcVersion = o.optString("mcVersion").takeIf { it.isNotBlank() && it != "null" }
                .orEmpty(),
            code = o.optInt("code", 0),
            elapsedSecs = o.optLong("elapsed", 0),
        )
    }.onFailure { Log.w(TAG, "解析启动失败标记失败", it) }.getOrNull()
}

internal fun clearLastLaunchFailure(ctx: Context) {
    runCatching { File(ctx.filesDir, MARKER).delete() }
}

/**
 * 把 `files/logs/` 里的启动日志复制一份到应用专属外部目录。
 *
 * 只复制文件、覆盖同名，失败就跳过 —— 这是排查用的旁路，不能影响启动。
 */
/**
 * 把 Minecraft 自己的崩溃报告也镜像到外部目录。
 *
 * 2026-11-07：MC 崩溃时会把完整报告写到
 * `files/game/<实例>/crash-reports/crash-*.txt`（里面有异常栈、模组列表、
 * 渲染器信息）—— 那才是定位问题的第一手材料。但它在**私有目录**里，
 * release 包 `run-as` 不可用，用户和我们都拿不到。
 *
 * 这里在启动时扫一遍，按「实例前 8 位-报告名」平铺到
 * `Android/data/<pkg>/files/crash-reports/`，`adb pull` 就能取。
 * 报告通常只有几十 KB，全量复制也不心疼。
 */
internal fun mirrorCrashReportsToExternal(ctx: Context) {
    runCatching {
        val gameRoot = File(ctx.filesDir, "game")
        if (!gameRoot.isDirectory) return
        val dst = ctx.getExternalFilesDir("crash-reports") ?: return
        if (!dst.isDirectory && !dst.mkdirs()) return
        gameRoot.listFiles()?.forEach { inst ->
            val dir = File(inst, "crash-reports")
            if (!dir.isDirectory) return@forEach
            dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }?.forEach { f ->
                val tag = inst.name.take(8)
                runCatching {
                    f.copyTo(File(dst, "$tag-${f.name}"), overwrite = true)
                }
            }
        }
    }.onFailure { Log.w(TAG, "镜像崩溃报告失败", it) }
}

/**
 * 把 `files/<子目录>/` 原样镜像到 `Android/data/<pkg>/files/<子目录>/`。
 *
 * 只复制文件、覆盖同名，单文件失败就跳过 —— 这是排查用的旁路，不能影响启动。
 * 日志和诊断都走这一份实现，别再各写一遍。
 */
private fun mirrorPrivateDirToExternal(ctx: Context, subDir: String) {
    runCatching {
        val src = File(ctx.filesDir, subDir)
        if (!src.isDirectory) return
        val dst = ctx.getExternalFilesDir(subDir) ?: return
        if (!dst.isDirectory && !dst.mkdirs()) return
        src.listFiles()?.forEach { f ->
            if (f.isFile && f.length() > 0) {
                runCatching { f.copyTo(File(dst, f.name), overwrite = true) }
            }
        }
    }.onFailure { Log.w(TAG, "镜像 $subDir 到外部目录失败", it) }
}

internal fun mirrorLaunchLogsToExternal(ctx: Context) = mirrorPrivateDirToExternal(ctx, "logs")

/**
 * 把 `files/diagnostics/`（JVM 都没建起来时的失败原因）镜像到外部。
 *
 * Rust 只能写进私有目录，而 release 包不可 `run-as`；不镜像的话
 * `Android/data/<pkg>/files/diagnostics/` 永远是空的，弹窗里那句
 * 「日志与崩溃报告已保存到…」等于骗人。
 */
internal fun mirrorDiagnosticsToExternal(ctx: Context) = mirrorPrivateDirToExternal(ctx, "diagnostics")

/**
 * 挂在启动器根组合里：进来先镜像日志，再根据标记决定要不要弹「上次启动失败」。
 *
 * 关掉弹窗后删标记 —— 同一次失败只提示一次。
 */
@Composable
internal fun LaunchFailureNoticeHost() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var failure by remember { mutableStateOf<LastLaunchFailure?>(null) }

    LaunchedEffect(Unit) {
        // 复制日志 / 崩溃报告放后台线程：日志可能几 MB，别卡首帧
        Thread {
            mirrorLaunchLogsToExternal(context.applicationContext)
            mirrorCrashReportsToExternal(context.applicationContext)
            mirrorDiagnosticsToExternal(context.applicationContext)
        }.apply {
            priority = Thread.MIN_PRIORITY
        }.start()
        // 有崩溃诊断文件时，交给 CrashReportHost 弹详细结论 ——
        // 两个弹窗叠在一起会互相压暗，而且笼统提示不如直接给主因。
        if (!File(context.filesDir, "last-crash-diagnosis.json").isFile) {
            failure = readLastLaunchFailure(context)
        }
    }

    val f = failure ?: return
    QkDialog(
        onDismissRequest = {
            clearLastLaunchFailure(context)
            failure = null
        },
        icon = { com.zhayi.qookix.compose.ui.QkLaunchFailIcon() },
        title = { Text(stringResource(R.string.launch_failed_last_time_title)) },
        text = {
            Text(
                if (f.mcVersion.isNotBlank()) {
                    stringResource(
                        R.string.launch_failed_last_time_body_v,
                        f.mcVersion,
                        f.elapsedSecs,
                        f.code,
                    )
                } else {
                    stringResource(
                        R.string.launch_failed_last_time_body,
                        f.elapsedSecs,
                        f.code,
                    )
                }
            )
        },
        confirmButton = {
            QkButton(
                text = stringResource(R.string.common_close),
                onClick = {
                    clearLastLaunchFailure(context)
                    failure = null
                },
                tone = QkButtonTone.Text,
            )
        },
    )
}

private const val CRASH_PREFS = "qookix_crash"
private const val KEY_AUTO_DIALOG = "auto_dialog"

/**
 * 崩溃后是否自动弹出诊断（默认开）。
 *
 * 对应桌面端的 `suppressCrashDialog`。存在的理由：崩溃发生在自动重试 / 连续
 * 启动失败时，每一轮都弹一次会变成噪音，用户会「闭着眼睛点关闭」。
 * 关掉后崩溃报告与诊断**照常生成**，只是不再主动打扰。
 */
internal fun crashAutoDialogEnabled(context: Context): Boolean =
    context.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_AUTO_DIALOG, true)

internal fun setCrashAutoDialog(context: Context, enabled: Boolean) {
    context.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_AUTO_DIALOG, enabled).apply()
}

/** 一次崩溃通知（`launch://crash` 的 payload）。 */
private data class CrashNotice(
    val instanceId: String,
    val filename: String,
    val diagnosis: CrashDiagnosisUi,
)

/**
 * 崩溃实时弹窗 —— 桌面端 `CrashDialog.vue` 的等价物。
 *
 * ## 为什么要有
 *
 * Rust 侧 `crash::report_crash` 在退出码非 0 时会跑一遍规则引擎并写报告文件，
 * 但在此之前**没有任何地方通知前端**：用户闪退后只能自己进实例页 → 崩溃 tab →
 * 找最新报告 → 点分析，四步才能看到「是哪个模组/内存/渲染器的问题」。
 *
 * 现在报告写完后顺手发一个 `launch://crash`，这里收到就直接把结论弹出来。
 *
 * ## 边界
 *
 * - 游戏跑在独立的 `GameActivity` 上，本文件挂在启动器的根组合里，所以
 *   事件到达时弹窗只是**静默入队**，用户按返回键回到启动器才看到 —— 这正是
 *   想要的效果，不要在游戏上面盖一层对话框。
 * - payload 里带的是**已经算好的诊断**，不在这里重新分析（避免重复跑规则引擎）。
 * - 「环境诊断」复用 [DiagnosticsDialog]，和实例详情页里那个是同一份实现。
 */
@Composable
internal fun CrashReportHost(
    bridge: RustBridge,
    bridgeReady: Boolean,
    onOpenInstance: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val api = remember(bridge) { QookixApi(bridge) }
    var notice by remember { mutableStateOf<CrashNotice?>(null) }
    var diagnosticsFor by remember { mutableStateOf<String?>(null) }
    var autoEnabled by remember { mutableStateOf(crashAutoDialogEnabled(context)) }

    // 权威来源：Rust 在 `report_crash` 里落盘的诊断文件。
    //
    // 安卓端游戏 JVM 和启动器同进程，崩溃时进程常常一起没了 —— 事件送不到，
    // 或者送到了但 GameGuard 拉回来的是新进程，内存状态已丢。所以这里在
    // 组合挂载时先读文件；事件监听只作为「同进程内 UI 还活着」时的快速通道。
    LaunchedEffect(Unit) {
        val file = File(context.filesDir, "last-crash-diagnosis.json")
        if (!file.isFile) return@LaunchedEffect
        val enabled = crashAutoDialogEnabled(context)
        runCatching {
            val o = JSONObject(file.readText())
            val diagObj = o.optJSONObject("diagnosis") ?: return@runCatching
            // 用户关了自动弹窗：文件照样消费掉（不能留到下次），只是不展示。
            if (!enabled) return@runCatching
            val filename = o.optString("filename").ifBlank { "crash-report.txt" }
            notice = CrashNotice(
                instanceId = o.optString("instanceId"),
                filename = filename,
                diagnosis = parseCrashDiagnosis(filename, diagObj),
            )
            // 有详细诊断时不要再弹「上次启动没有成功」那条笼统提示，两个弹窗会叠。
            clearLastLaunchFailure(context)
        }.onFailure { Log.w(TAG, "解析 last-crash-diagnosis 失败", it) }
        file.delete()
    }

    DisposableEffect(bridgeReady) {
        if (!bridgeReady) {
            onDispose { }
        } else {
            val sub = bridge.listen("launch://crash") { payload ->
                runCatching {
                    val o = JSONObject(payload)
                    val diagObj = o.optJSONObject("diagnosis") ?: return@runCatching
                    // 每次事件都重新读设置：用户可能刚在弹窗里关掉自动弹出。
                    if (!crashAutoDialogEnabled(context)) return@runCatching
                    val filename = o.optString("filename").ifBlank { "crash-report.txt" }
                    notice = CrashNotice(
                        instanceId = o.optString("instanceId"),
                        filename = filename,
                        diagnosis = parseCrashDiagnosis(filename, diagObj),
                    )
                }.onFailure { Log.w(TAG, "解析 launch://crash 失败", it) }
            }
            onDispose { bridge.unlisten(sub) }
        }
    }

    fun copy(text: String) {
        runCatching {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("QookiX", text))
        }
    }

    fun openTab(n: CrashNotice, tab: InstanceTab) {
        notice = null
        if (n.instanceId.isBlank()) return
        // 一次性凭据：详情页挂载时取走并落到指定 tab
        InstanceEntry.openWithTab(n.instanceId, tab)
        onOpenInstance(n.instanceId)
    }

    notice?.let { n ->
        CrashDiagnosisDialog(
            diagnosis = n.diagnosis,
            onOpenLogs = { openTab(n, InstanceTab.Logs) },
            onOpenCrashes = { openTab(n, InstanceTab.Crash) },
            onOpenInstance = {
                notice = null
                onOpenInstance(n.instanceId)
            },
            // 先收起崩溃弹窗再开诊断：两个 QkDialog 同时叠着会互相压暗，
            // 而且诊断弹窗自己就是全屏级的，用户看不到底下的结论。
            onOpenDiagnostics = {
                notice = null
                diagnosticsFor = n.instanceId
            },
            onDisableAuto = if (autoEnabled) {
                {
                    setCrashAutoDialog(context, false)
                    autoEnabled = false
                    notice = null
                    QkFeedback.show("已关闭崩溃自动弹窗，可在「设置 → 外观 → 崩溃诊断」重新开启")
                }
            } else {
                null
            },
            onCopyText = ::copy,
            onDismiss = { notice = null },
        )
    }

    diagnosticsFor?.let { id ->
        DiagnosticsDialog(
            api = api,
            instanceId = id,
            onCopyText = ::copy,
            onDismiss = { diagnosticsFor = null },
        )
    }
}
