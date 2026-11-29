package com.zhayi.qookix.compose.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.createServerBackup
import com.zhayi.qookix.compose.bridge.deleteServerBackup
import com.zhayi.qookix.compose.bridge.listServerBackups
import com.zhayi.qookix.compose.bridge.listServerCrashReports
import com.zhayi.qookix.compose.bridge.listServerPlayers
import com.zhayi.qookix.compose.bridge.readServerCrashReport
import com.zhayi.qookix.compose.bridge.restoreServerBackup
import com.zhayi.qookix.compose.bridge.serverPlayerAction
import com.zhayi.qookix.compose.bridge.setServerWhitelist
import org.json.JSONArray
import org.json.JSONObject

/** 一条 OP。`level` 是 `ops.json` 里的权限等级（1–4）。 */
data class ServerOpEntry(val name: String, val level: Int)

/** 一条白名单。 */
data class ServerAllowEntry(val name: String)

/** 一条封禁。 */
data class ServerBanEntry(val name: String, val reason: String, val expires: String)

/** 玩家域快照：三个列表 + 白名单开关 + 服务器是否在跑。 */
data class ServerPlayersSnapshot(
    val running: Boolean = false,
    val whitelistOn: Boolean = false,
    val ops: List<ServerOpEntry> = emptyList(),
    val whitelist: List<ServerAllowEntry> = emptyList(),
    val banned: List<ServerBanEntry> = emptyList(),
)

/** 一份整服备份。 */
data class ServerBackupItem(val fileName: String, val sizeBytes: Long, val modified: Long)

/** 一份崩溃报告（`source` = `minecraft` / `jvm`）。 */
data class ServerCrashItem(
    val fileName: String,
    val sizeBytes: Long,
    val modified: Long,
    val source: String,
)

/**
 * 「管理」页签的数据层：玩家 / 备份 / 崩溃报告。
 *
 * 为什么单独一个 controller 而不是塞进 `ServerDetailRepo`：
 * 那三个域是**整页**级的新功能（各自的加载态、错误态、进行中动作），
 * 混进详情页现有的 repo 只会让两边互相牵制；这里只依赖 `QookixApi`，
 * 详情页只要把实例传进来即可。
 */
class ServerAdminController(
    private val api: QookixApi,
    private val serverId: String,
) {
    var players by mutableStateOf<ServerPlayersSnapshot?>(null)
        private set
    var playersLoading by mutableStateOf(false)
        private set
    var playersError by mutableStateOf<String?>(null)
        private set

    var backups by mutableStateOf<List<ServerBackupItem>>(emptyList())
        private set
    var backupsLoading by mutableStateOf(false)
        private set
    var backupsBusy by mutableStateOf(false)
        private set
    var backupKeep by mutableStateOf(5)

    var crashReports by mutableStateOf<List<ServerCrashItem>>(emptyList())
        private set
    var crashLoading by mutableStateOf(false)
        private set
    var crashTitle by mutableStateOf<String?>(null)
        private set
    var crashText by mutableStateOf<String?>(null)
        private set

    /** 正在进行的玩家动作（按钮禁用用），null = 空闲。 */
    var busyAction by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun dismissFeedback() {
        notice = null
        error = null
    }

    // ── 玩家 ────────────────────────────────────────────────────────────

    fun loadPlayers() {
        playersLoading = true
        playersError = null
        api.listServerPlayers(serverId) { r ->
            playersLoading = false
            r.fold(
                onSuccess = { players = parsePlayers(it) },
                onFailure = { playersError = it.message ?: it.toString() },
            )
        }
    }

    fun playerAction(kind: String, name: String, level: Int? = null, reason: String? = null) {
        if (busyAction != null) return
        busyAction = kind
        error = null
        api.serverPlayerAction(serverId, kind, name, level, reason) { r ->
            busyAction = null
            r.fold(
                onSuccess = { players = parsePlayers(it); notice = null },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    fun setWhitelist(on: Boolean) {
        api.setServerWhitelist(serverId, on) { r ->
            r.fold(
                onSuccess = { players = parsePlayers(it) },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    // ── 备份 ────────────────────────────────────────────────────────────

    fun loadBackups() {
        backupsLoading = true
        api.listServerBackups(serverId) { r ->
            backupsLoading = false
            r.fold(
                onSuccess = { arr -> backups = parseBackups(arr) },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    fun createBackup(label: String? = null) {
        if (backupsBusy) return
        backupsBusy = true
        error = null
        api.createServerBackup(serverId, label, backupKeep) { r ->
            backupsBusy = false
            r.fold(
                onSuccess = { made ->
                    notice = made.optString("fileName")
                    loadBackups()
                },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    fun deleteBackup(fileName: String) {
        if (backupsBusy) return
        backupsBusy = true
        api.deleteServerBackup(serverId, fileName) { r ->
            backupsBusy = false
            r.fold(
                onSuccess = { loadBackups() },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    fun restoreBackup(fileName: String) {
        if (backupsBusy) return
        backupsBusy = true
        api.restoreServerBackup(serverId, fileName) { r ->
            backupsBusy = false
            r.fold(
                onSuccess = { loadBackups() },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    // ── 崩溃报告 ────────────────────────────────────────────────────────

    fun loadCrashReports() {
        crashLoading = true
        api.listServerCrashReports(serverId) { r ->
            crashLoading = false
            r.fold(
                onSuccess = { o -> crashReports = parseCrash(o.optJSONArray("reports") ?: JSONArray()) },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    fun openCrashReport(fileName: String) {
        api.readServerCrashReport(serverId, fileName) { r ->
            r.fold(
                onSuccess = {
                    crashTitle = fileName
                    crashText = it.optString("text")
                },
                onFailure = { error = it.message ?: it.toString() },
            )
        }
    }

    fun closeCrashReport() {
        crashTitle = null
        crashText = null
    }

    // ── 解析（全部容错：后端字段缺了也不崩）────────────────────────────

    private fun parsePlayers(o: JSONObject): ServerPlayersSnapshot {
        val ops = mutableListOf<ServerOpEntry>()
        o.optJSONArray("ops")?.let { arr ->
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val name = it.optString("name")
                if (name.isBlank()) continue
                ops.add(ServerOpEntry(name, it.optInt("level", 4)))
            }
        }
        val whitelist = mutableListOf<ServerAllowEntry>()
        o.optJSONArray("whitelist")?.let { arr ->
            for (i in 0 until arr.length()) {
                val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                if (name.isNotBlank()) whitelist.add(ServerAllowEntry(name))
            }
        }
        val banned = mutableListOf<ServerBanEntry>()
        o.optJSONArray("banned")?.let { arr ->
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val name = it.optString("name")
                if (name.isBlank()) continue
                banned.add(
                    ServerBanEntry(
                        name = name,
                        reason = it.optString("reason"),
                        expires = it.optString("expires").ifBlank { "forever" },
                    )
                )
            }
        }
        return ServerPlayersSnapshot(
            running = o.optBoolean("running", false),
            whitelistOn = o.optBoolean("whitelistOn", false),
            ops = ops,
            whitelist = whitelist,
            banned = banned,
        )
    }

    private fun parseBackups(arr: JSONArray): List<ServerBackupItem> {
        val out = mutableListOf<ServerBackupItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("fileName")
            if (name.isBlank()) continue
            out.add(ServerBackupItem(name, optLong(o, "size"), optLong(o, "modified")))
        }
        return out
    }

    private fun parseCrash(arr: JSONArray): List<ServerCrashItem> {
        val out = mutableListOf<ServerCrashItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("fileName")
            if (name.isBlank()) continue
            out.add(
                ServerCrashItem(
                    fileName = name,
                    sizeBytes = optLong(o, "size"),
                    modified = optLong(o, "modified"),
                    source = o.optString("source").ifBlank { "minecraft" },
                )
            )
        }
        return out
    }

    /** 后端把数值写成 number 或字符串都可能（历史坑），两种都收。 */
    private fun optLong(o: JSONObject, key: String): Long =
        if (o.opt(key) is Number) o.optLong(key) else o.optString(key).toLongOrNull() ?: 0L
}
