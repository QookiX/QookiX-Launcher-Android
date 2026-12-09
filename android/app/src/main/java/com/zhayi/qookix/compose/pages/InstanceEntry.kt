package com.zhayi.qookix.compose.pages

/**
 * 「带着某个 tab 打开实例详情」的一次性入口。
 *
 * ## 为什么需要
 *
 * 崩溃弹窗要提供「查看日志」和「崩溃分析」两个直达按钮（桌面端 `CrashDialog`
 * 就是这么做的：`?tab=logs` / `?tab=crash`）。但安卓端的换页是
 * `selectedInstanceId` + `navigate(InstanceDetail)`，**没有携带 tab 的通道** ——
 * 从外部只能打开到默认的「内容」tab，用户还得自己点两下才到日志。
 *
 * ## 为什么用对象而不是加参数
 *
 * `PageHost` 的参数表已经很长，而且这个信息只在「崩溃弹窗 → 详情页」这一条
 * 链路上用一次。做成一次性凭据（同 `PendingLaunch` 的思路）比给三层
 * composable 各加一个参数、再各加一个「消费后清空」的回调要轻得多。
 *
 * ⚠️ 必须是**一次性**的：`consume` 取走即清空，否则下次从侧栏正常进入实例
 * 时会被上一次的残留值带到日志 tab，用户会以为「点错了」。
 */
object InstanceEntry {
    private var pendingInstanceId: String? = null
    private var pendingTab: InstanceTab? = null

    /** 登记「下次打开这个实例时落在 [tab]」。 */
    fun openWithTab(instanceId: String, tab: InstanceTab) {
        if (instanceId.isBlank()) return
        pendingInstanceId = instanceId
        pendingTab = tab
    }

    /** 取走该实例的待定 tab，并立刻清空。 */
    fun consume(instanceId: String): InstanceTab? {
        if (pendingInstanceId != instanceId) return null
        val tab = pendingTab
        pendingInstanceId = null
        pendingTab = null
        return tab
    }
}
