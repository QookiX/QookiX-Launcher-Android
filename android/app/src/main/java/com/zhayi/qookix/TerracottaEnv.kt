package com.zhayi.qookix

import android.content.Context
import java.io.File

/**
 * 陶瓦联机要用到的两项环境信息（游戏内面板与 [com.zhayi.qookix.services.GameService]
 * 的自动开房都要用，所以抽出来放一处，避免两边各写一份）。
 */

/**
 * 当前游玩账号名：读 `files/accounts/` 里第一个 json 的 `username`（拿不到就 `player`）。
 *
 * 用途：陶瓦房间里的玩家标识 —— 不带名字时房间里会显示 `Terracotta Anonymous Host`。
 */
internal fun currentPlayerName(ctx: Context): String {
    return try {
        val dir = File(ctx.filesDir, "accounts")
        val f = dir.listFiles()?.firstOrNull { it.name.endsWith(".json") } ?: return "player"
        Regex("\"username\"\\s*:\\s*\"([^\"]+)\"").find(f.readText())?.groupValues?.get(1) ?: "player"
    } catch (t: Throwable) {
        "player"
    }
}

/**
 * 系统里是否有别的 VPN 在生效。
 *
 * 为什么陶瓦联机要关心这个：EasyTier 需要 TUN，而 Android **只允许一个 VPN** ——
 * 玩家开着 Clash / v2ray 的 TUN 模式时，陶瓦拿不到 TUN 只能降级，实测就是**连不上房间**
 * （真机复现：关掉手机上的 VPN 后立刻就能加入）。所以有 VPN 时要在界面上直说「先关掉」。
 *
 * ## 为什么不用 ConnectivityManager
 *
 * `ConnectivityManager.getAllNetworks()` / `getNetworkCapabilities()` 都要
 * `ACCESS_NETWORK_STATE` 权限，而本项目**刻意没申请**这条权限 —— 一调就抛
 * `SecurityException`。旧实现把它 catch 成 false，于是「开着 Clash 也永远不提示」，
 * 这条提示等于不存在（HostCapabilities 里的系统代理判断早就踩过同一个坑）。
 *
 * 改成按**网卡名**判断：不需要任何权限，Clash / v2ray / WireGuard 的 TUN 网卡在 Android 上
 * 一律叫 `tun0` / `tun1`，PPTP/L2TP 是 `ppp0`，iOS 风格的叫 `utun*`。
 * 这是全项目唯一的实现，[HostCapabilities] 的系统代理判断也调它（不要各写一份）。
 */
internal fun isVpnActive(@Suppress("UNUSED_PARAMETER") ctx: Context): Boolean {
    return try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().any { nif ->
            nif.isUp && nif.name.lowercase().let { name ->
                name.startsWith("tun") || name.startsWith("ppp") ||
                    name.startsWith("ipsec") || name.startsWith("utun")
            }
        }
    } catch (t: Throwable) {
        false
    }
}
