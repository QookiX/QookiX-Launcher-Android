package com.zhayi.qookix.compose.pages

import android.content.Context
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.optText
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class QookixUser(
    val username: String, val nickname: String, val email: String,
    val emailVerified: Boolean, val nicknameStatus: String,
    val mcName: String?, val mcUuid: String?, val mcVerified: Boolean?,
    val githubId: Long = 0L, val githubLogin: String = "",
) {
    val displayName get() = nickname.ifBlank { username }
}

internal data class QookixRegisterPolicy(
    val inviteRequired: Boolean,
    val turnstileRequired: Boolean,
    val termsUrl: String,
)

internal data class QookixRegistrationReply(
    val emailVerificationRequired: Boolean,
    val emailSent: Boolean,
    val message: String?,
)

internal data class QookixBriefUser(
    val uid: Long,
    val username: String,
    val nickname: String,
) {
    val displayName get() = nickname.ifBlank { username }
}

internal data class QookixSearchHit(
    val user: QookixBriefUser,
    val relation: String,
)

internal data class QookixFriend(
    val user: QookixBriefUser,
    val online: Boolean,
    val activityText: String,
)

internal data class QookixFriendRequest(
    val id: Long,
    val user: QookixBriefUser,
    val message: String,
)

internal data class QookixBlock(
    val user: QookixBriefUser,
)

internal data class QookixInvite(
    val id: Long,
    val roomId: String,
    val roomTitle: String,
    val roomCode: String,
    val fromUser: String,
    val gameVersion: String,
)

internal data class QookixFriendRoom(
    val id: String,
    val code: String,
    val title: String,
    val owner: String,
    val version: String,
    val playType: String = "",
    val playersCount: Int = 0,
    val visibility: String = "",
    val ownerVerified: Boolean = false,
)

internal data class QookixFriendRooms(val rooms: List<QookixFriendRoom>, val hasMore: Boolean)

internal data class QookixRoomShare(
    val roomId: String,
    val code: String,
    val title: String,
    val visibility: String,
)

internal data class CrashAiCause(
    val title: String,
    val confidence: Int,
    val evidence: String,
    val nextSteps: List<String>,
)

internal data class CrashAiResult(
    val summary: String,
    val likelyCauses: List<CrashAiCause>,
    val needMoreInfo: List<String>,
    val disclaimer: String,
)

internal data class CrashAiAnalysis(
    val result: CrashAiResult,
    val cached: Boolean,
    val model: String,
    val hash: String,
)

internal class QookixServiceError(val code: String, val status: Int = 0) : IOException(code)

internal fun qookixErrorText(context: Context, error: Throwable): String {
    val code = (error as? QookixServiceError)?.code
    if (code == null) {
        val msg = error.message?.trim().orEmpty()
        if (msg == "mc_no_account") return context.getString(R.string.qookix_mc_no_account)
        if (msg == "mc_offline_account") return context.getString(R.string.qookix_mc_offline_account)
        return msg.ifBlank { context.getString(R.string.qookix_request_error) }
    }
    return context.getString(
        when (code) {
            "invalid_credentials" -> R.string.qookix_credentials_invalid
            "invalid_two_factor_code" -> R.string.qookix_2fa_invalid
            "challenge_expired", "invalid_challenge" -> R.string.qookix_2fa_expired
            "not_logged_in" -> R.string.qookix_session_expired
            "rate_limited", "mc_bind_rate_limited", "email_change_rate_limited", "report_rate_limited" ->
                R.string.qookix_rate_limited
            "network_error" -> R.string.qookix_network_error
            "email_not_verified", "email_unverified" -> R.string.qookix_email_unverified
            "invalid_email" -> R.string.qookix_email_invalid
            "invalid_old_password" -> R.string.qookix_old_password_invalid
            "invalid_nickname" -> R.string.qookix_nickname_invalid
            "username_taken" -> R.string.qookix_username_taken
            "email_taken" -> R.string.qookix_email_taken
            "invalid_username" -> R.string.qookix_invalid_username
            "invalid_password" -> R.string.qookix_password_rule
            "account_exists" -> R.string.qookix_account_exists
            "terms_not_accepted" -> R.string.qookix_terms_required
            "invite_required" -> R.string.qookix_invite_required
            "invite_invalid" -> R.string.qookix_invite_invalid
            "turnstile_failed" -> R.string.qookix_turnstile_failed
            "register_limit_exceeded" -> R.string.qookix_register_limited
            "email_domain_not_allowed" -> R.string.qookix_email_domain_not_allowed
            "email_send_failed" -> R.string.qookix_email_send_failed
            "same_email" -> R.string.qookix_same_email
            "mc_token_malformed" -> R.string.qookix_mc_token_malformed
            "mc_token_invalid" -> R.string.qookix_mc_token_invalid
            "mc_no_entitlement" -> R.string.qookix_mc_no_entitlement
            "mc_uuid_bound_to_other" -> R.string.qookix_mc_uuid_bound_to_other
            "mc_account_already_bound" -> R.string.qookix_mc_account_already_bound
            "mc_unbind_cooldown" -> R.string.qookix_mc_unbind_cooldown
            "mc_not_bound" -> R.string.qookix_mc_not_bound
            "mc_offline_account" -> R.string.qookix_mc_offline_account
            "mc_no_account" -> R.string.qookix_mc_no_account
            "already_friends" -> R.string.qookix_already_friends
            "self_request" -> R.string.qookix_self_request
            "blocked" -> R.string.qookix_blocked
            "blocked_by_target" -> R.string.qookix_blocked_by_target
            "already_reported" -> R.string.qookix_already_reported
            "mc_verified_required" -> R.string.qookix_mc_verified_required
            else -> R.string.qookix_request_error
        },
    )
}

internal class QookixAccount(context: Context) {
    private val storage = QookixAccountStorage(context.applicationContext)
    private val mutex = Mutex()
    private val currentUser = MutableStateFlow<QookixUser?>(null)
    val user = currentUser.asStateFlow()
    private val currentShare = MutableStateFlow<QookixRoomShare?>(null)
    val activeShare = currentShare.asStateFlow()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var loaded = false
    private var session: Session? = null

    private data class Session(
        val accessToken: String,
        val refreshToken: String,
        val expiresAt: Long,
        val user: JSONObject,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("access_token", accessToken)
            .put("refresh_token", refreshToken)
            .put("expires_at", expiresAt)
            .put("user", user)
    }

    suspend fun restore() = withSession { Unit }

    /** 返回临时的两步验证挑战，或在登录完成时返回 null。 */
    suspend fun login(login: String, password: String): String? = withSession {
        val data = request(
            "/auth/login",
            JSONObject().put("login", login.trim()).put("password", password),
        )
        if (data.optBoolean("two_factor_required")) {
            data.optText("challenge_token")?.takeIf { it.isNotBlank() }
                ?: throw QookixServiceError("invalid_response")
        } else {
            finishLogin(data)
            null
        }
    }

    suspend fun verify(challenge: String, code: String) = withSession {
        val data = request(
            "/auth/login/2fa",
            JSONObject().put("challenge_token", challenge).put("code", code.trim()),
        )
        finishLogin(data)
    }

    suspend fun registerPolicy(): QookixRegisterPolicy = withContext(Dispatchers.IO) {
        val data = request("/auth/register-policy")
        QookixRegisterPolicy(
            inviteRequired = data.optBoolean("invite_required", false),
            turnstileRequired = data.optBoolean("turnstile_required", false),
            termsUrl = data.optText("terms_url").orEmpty().ifBlank { "https://docs.qookix.cn/agreement.html" },
        )
    }

    suspend fun register(
        username: String,
        email: String,
        password: String,
        nickname: String,
        inviteCode: String,
        agreedTerms: Boolean,
    ): QookixRegistrationReply = withSession {
        val body = JSONObject()
            .put("username", username.trim())
            .put("email", email.trim())
            .put("password", password)
            .put("nickname", nickname.trim())
            .put("agreed_terms", agreedTerms)
        val cleanInvite = inviteCode.trim().uppercase().replace(" ", "").replace("-", "")
        if (cleanInvite.isNotEmpty()) body.put("invite_code", cleanInvite)
        val data = request("/auth/register", body)
        if (data.has("tokens") && !data.isNull("tokens")) {
            finishLogin(data)
        }
        QookixRegistrationReply(
            emailVerificationRequired = data.optBoolean("email_verification_required", false),
            emailSent = data.optBoolean("email_sent", false),
            message = data.optText("message"),
        )
    }

    suspend fun resendVerification(login: String) = withContext(Dispatchers.IO) {
        request("/auth/resend-verification", JSONObject().put("login", login.trim()))
        Unit
    }

    suspend fun forgotPassword(login: String) = withContext(Dispatchers.IO) {
        request("/auth/forgot-password", JSONObject().put("login", login.trim()))
        Unit
    }

    suspend fun bindMinecraft(mcAccessToken: String) = withSession {
        val data = authorized("/me/mc/bind", JSONObject().put("mc_access_token", mcAccessToken.trim()))
        val user = data.optJSONObject("user") ?: authorized("/me").optJSONObject("user")
            ?: throw QookixServiceError("invalid_response")
        update(requireSession().copy(user = user))
    }

    suspend fun unbindMinecraft() = withSession {
        val data = authorized("/me/mc/unbind", JSONObject().put("confirm", true))
        val user = data.optJSONObject("user") ?: authorized("/me").optJSONObject("user")
            ?: throw QookixServiceError("invalid_response")
        update(requireSession().copy(user = user))
    }

    suspend fun refreshProfile() = withSession {
        val user = authorized("/me").optJSONObject("user") ?: throw QookixServiceError("invalid_response")
        update(requireSession().copy(user = user))
    }

    suspend fun changeNickname(nickname: String) = withSession {
        val data = authorized("/me", JSONObject().put("nickname", nickname.trim()), "PATCH")
        val user = data.optJSONObject("user") ?: authorized("/me").optJSONObject("user")
            ?: throw QookixServiceError("invalid_response")
        update(requireSession().copy(user = user))
    }

    suspend fun changeEmail(email: String) = withSession {
        authorized("/me/email/start", JSONObject().put("new_email", email.trim().lowercase()))
        Unit
    }

    suspend fun changePassword(old: String, new: String) = withSession {
        val data = authorized("/me/password", JSONObject().put("old_password", old).put("new_password", new))
        data.optJSONObject("tokens")?.let {
            val active = requireSession()
            update(sessionFrom(it, active.user, active.refreshToken))
        }
        Unit
    }

    suspend fun twoFactorStatus() = withSession { authorized("/me/2fa") }
    suspend fun prepareTwoFactor() = withSession { authorized("/me/2fa/setup", JSONObject()) }
    suspend fun enableTwoFactor(code: String) = withSession {
        authorized("/me/2fa/enable", JSONObject().put("code", code.trim()))
        Unit
    }

    suspend fun disableTwoFactor(password: String, code: String) = withSession {
        authorized("/me/2fa/disable", JSONObject().put("password", password).put("code", code.trim()))
        Unit
    }

    suspend fun cloudFavorites() = withSession { readCloudFavorites() }

    suspend fun syncFavorites(local: JSONArray): JSONArray = withSession {
        val cloud = readCloudFavorites()
        val merged = mergeFavoriteSnapshots(local, cloud)
        authorized("/me/settings", JSONObject().put("key", "favorites").put("value", merged), "PUT")
        merged
    }

    private fun readCloudFavorites(): JSONArray {
        val data = authorized("/me/settings?key=favorites")
        val items = data.optJSONArray("items") ?: throw QookixServiceError("invalid_response")
        if (items.length() == 0) return JSONArray()
        val item = items.optJSONObject(0) ?: throw QookixServiceError("invalid_response")
        if (item.has("value") && item.isNull("value")) return JSONArray()
        return item.optJSONArray("value") ?: throw QookixServiceError("invalid_response")
    }

    suspend fun logout() = withSession {
        heartbeatJob?.cancel()
        heartbeatJob = null
        currentShare.value = null
        val token = session?.accessToken
        update(null)
        if (token != null) runCatching { request("/auth/logout", JSONObject(), token) }
        Unit
    }

    // ── 好友与联机邀请 ──────────────────────────────────────────────────

    suspend fun searchUsers(query: String, limit: Int = 10): List<QookixSearchHit> = withSession {
        val q = query.trim()
        if (q.isEmpty()) return@withSession emptyList()
        val encoded = URLEncoder.encode(q, "UTF-8")
        val data = authorized("/users/search?q=$encoded&limit=${limit.coerceIn(1, 20)}")
        val arr = data.optJSONArray("users") ?: return@withSession emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val u = parseBriefUser(obj.optJSONObject("user") ?: obj) ?: return@mapNotNull null
            QookixSearchHit(u, obj.optText("relation").orEmpty())
        }
    }

    suspend fun friends(): List<QookixFriend> = withSession {
        val data = authorized("/friends")
        val arr = data.optJSONArray("friends") ?: return@withSession emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val u = parseBriefUser(obj.optJSONObject("user") ?: return@mapNotNull null) ?: return@mapNotNull null
            val online = obj.optBoolean("online", false)
            val act = obj.optJSONObject("activity")
            val actText = if (act != null) {
                val head = listOfNotNull(act.optText("mc_version"), act.optText("loader"))
                    .filter { it.isNotBlank() }.joinToString(" ")
                val tail = act.optText("instance")?.takeIf { it.isNotBlank() }
                    ?: act.optText("server")?.takeIf { it.isNotBlank() }
                    ?: ""
                listOf(head, tail).filter { it.isNotBlank() }.joinToString(" · ")
            } else ""
            QookixFriend(u, online, actText)
        }
    }

    suspend fun friendRequests(kind: String): List<QookixFriendRequest> = withSession {
        val t = if (kind == "outgoing") "outgoing" else "incoming"
        val data = authorized("/friends/requests?type=$t")
        val arr = data.optJSONArray("requests") ?: return@withSession emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = obj.optLong("id", 0)
            val userObj = obj.optJSONObject(if (t == "incoming") "from_user" else "to_user")
                ?: obj.optJSONObject("user") ?: return@mapNotNull null
            val u = parseBriefUser(userObj) ?: return@mapNotNull null
            if (id <= 0) return@mapNotNull null
            QookixFriendRequest(id, u, obj.optText("message").orEmpty())
        }
    }

    suspend fun sendFriendRequest(toUid: Long, message: String? = null) = withSession {
        val body = JSONObject().put("to_uid", toUid)
        message?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("message", it.take(100)) }
        authorized("/friends/requests", body)
        Unit
    }

    suspend fun respondFriendRequest(requestId: Long, action: String) = withSession {
        val path = when (action) {
            "accept" -> "/friends/requests/accept"
            "reject" -> "/friends/requests/reject"
            "cancel" -> "/friends/requests/cancel"
            else -> throw QookixServiceError("invalid_action")
        }
        authorized(path, JSONObject().put("request_id", requestId))
        Unit
    }

    suspend fun removeFriend(uid: Long) = withSession {
        authorized("/friends/remove", JSONObject().put("uid", uid))
        Unit
    }

    suspend fun blocks(): List<QookixBlock> = withSession {
        val data = authorized("/blocks")
        val arr = data.optJSONArray("blocks") ?: return@withSession emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val u = parseBriefUser(obj.optJSONObject("user") ?: obj) ?: return@mapNotNull null
            QookixBlock(u)
        }
    }

    suspend fun setBlock(uid: Long, blocked: Boolean) = withSession {
        if (blocked) {
            authorized("/blocks", JSONObject().put("uid", uid))
        } else {
            authorized("/blocks?uid=$uid", method = "DELETE")
        }
        Unit
    }

    suspend fun invites(): List<QookixInvite> = withSession {
        val data = authorized("/rooms/invites")
        val arr = data.optJSONArray("invites") ?: return@withSession emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = obj.optLong("id", 0)
            if (id <= 0) return@mapNotNull null
            val room = obj.optJSONObject("room")
            val from = obj.optJSONObject("from_user")
            val fromName = from?.optText("nickname").orEmpty()
                .ifBlank { from?.optText("username").orEmpty() }
            QookixInvite(
                id = id,
                roomId = room?.optText("id") ?: obj.optText("room_id").orEmpty(),
                roomTitle = room?.optText("title").orEmpty(),
                roomCode = room?.optText("code").orEmpty(),
                fromUser = fromName,
                gameVersion = room?.optText("game_version").orEmpty(),
            )
        }
    }

    suspend fun sendInvite(roomId: String, toUid: Long) = withSession {
        authorized("/rooms/invites", JSONObject().put("room_id", roomId).put("to_uid", toUid))
        Unit
    }

    suspend fun acceptInvite(inviteId: Long): String = withSession {
        val data = authorized("/rooms/invites/accept", JSONObject().put("invite_id", inviteId))
        data.optJSONObject("room")?.optText("code")
            ?: data.optText("code")
            ?: throw QookixServiceError("invalid_response")
    }

    suspend fun declineInvite(inviteId: Long) = withSession {
        authorized("/rooms/invites/decline", JSONObject().put("invite_id", inviteId))
        Unit
    }

    // ── 房间目录与分享 ──────────────────────────────────────────────────

    suspend fun friendRooms(page: Int): QookixFriendRooms = withSession {
        parseRoomsResponse(authorized("/rooms?scope=friends&page=$page&limit=$ROOM_PAGE_SIZE"))
    }

    suspend fun publicRooms(
        query: String = "",
        page: Int = 1,
        version: String = "",
        playType: String = "",
        minPlayers: Int = 0,
    ): QookixFriendRooms = withSession {
        val params = mutableListOf("page=${page.coerceAtLeast(1)}", "limit=$ROOM_PAGE_SIZE")
        query.trim().takeIf { it.isNotEmpty() }?.let { params.add("q=${URLEncoder.encode(it, "UTF-8")}") }
        version.trim().takeIf { it.isNotEmpty() }?.let { params.add("version=${URLEncoder.encode(it, "UTF-8")}") }
        playType.trim().takeIf { it.isNotEmpty() }?.let { params.add("play_type=${URLEncoder.encode(it.lowercase(), "UTF-8")}") }
        if (minPlayers > 0) params.add("min_players=$minPlayers")
        parseRoomsResponse(authorized("/rooms/public?${params.joinToString("&")}"))
    }

    suspend fun shareRoom(
        code: String,
        visibility: String,
        title: String,
        gameVersion: String,
        playType: String,
    ): QookixRoomShare = withSession {
        currentShare.value?.let { old ->
            heartbeatJob?.cancel()
            runCatching { authorized("/rooms/close", JSONObject().put("room_id", old.roomId)) }
            currentShare.value = null
        }
        val vis = if (visibility == "public") "public" else "friends"
        val cleanTitle = title.trim().take(60)
        val body = JSONObject().put("code", code.trim()).put("visibility", vis)
        if (cleanTitle.isNotEmpty()) body.put("title", cleanTitle)
        gameVersion.trim().takeIf { it.isNotEmpty() }?.let { body.put("game_version", it) }
        playType.trim().takeIf { it.isNotEmpty() }?.let { body.put("play_type", it.lowercase()) }
        val data = authorized("/rooms", body)
        val roomId = data.optJSONObject("room")?.optText("id")?.takeIf { it.isNotBlank() }
            ?: throw QookixServiceError("invalid_response")
        val share = QookixRoomShare(roomId, code.trim(), cleanTitle, vis)
        currentShare.value = share
        startHeartbeat(roomId)
        share
    }

    suspend fun stopShare() = withSession {
        heartbeatJob?.cancel()
        heartbeatJob = null
        val old = currentShare.value ?: return@withSession
        currentShare.value = null
        runCatching { authorized("/rooms/close", JSONObject().put("room_id", old.roomId)) }
        Unit
    }

    suspend fun reportRoom(roomId: String, reason: String) = withSession {
        authorized("/rooms/report", JSONObject().put("room_id", roomId).put("reason", reason.trim()))
        Unit
    }

    private fun startHeartbeat(roomId: String) {
        heartbeatJob?.cancel()
        heartbeatJob = bgScope.launch {
            while (isActive) {
                delay(45_000)
                try {
                    withSession {
                        if (currentShare.value?.roomId != roomId) return@withSession
                        authorized("/rooms/heartbeat", JSONObject().put("room_id", roomId))
                    }
                } catch (e: QookixServiceError) {
                    if (e.code in setOf("room_closed", "room_removed", "room_not_found", "not_room_owner")) {
                        currentShare.value = null
                        break
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    // ── AI 崩溃报告分析 ─────────────────────────────────────────────────

    suspend fun analyzeCrashWithAi(payload: JSONObject): CrashAiAnalysis = withSession {
        val data = authorized("/crash/analyze", payload, readTimeoutMs = 60_000)
        val resObj = data.optJSONObject("result") ?: throw QookixServiceError("invalid_response")
        val causesArr = resObj.optJSONArray("likely_causes") ?: JSONArray()
        val causes = (0 until causesArr.length()).mapNotNull { i ->
            val c = causesArr.optJSONObject(i) ?: return@mapNotNull null
            val stepsArr = c.optJSONArray("next_steps") ?: JSONArray()
            val steps = (0 until stepsArr.length()).mapNotNull { j ->
                stepsArr.optString(j).takeIf { it.isNotBlank() }
            }
            CrashAiCause(
                title = c.optText("title").orEmpty(),
                confidence = c.optInt("confidence", 0),
                evidence = c.optText("evidence").orEmpty(),
                nextSteps = steps,
            )
        }
        val infoArr = resObj.optJSONArray("need_more_info") ?: JSONArray()
        val needMoreInfo = (0 until infoArr.length()).mapNotNull { i ->
            infoArr.optString(i).takeIf { it.isNotBlank() }
        }
        CrashAiAnalysis(
            result = CrashAiResult(
                summary = resObj.optText("summary").orEmpty(),
                likelyCauses = causes,
                needMoreInfo = needMoreInfo,
                disclaimer = resObj.optText("disclaimer").orEmpty(),
            ),
            cached = data.optBoolean("cached", false),
            model = data.optText("model").orEmpty(),
            hash = data.optText("hash").orEmpty(),
        )
    }

    suspend fun submitCrashAiFeedback(
        hash: String,
        helpful: Boolean,
        reason: String = "",
        detail: String = "",
    ) = withSession {
        authorized(
            "/crash/feedback",
            JSONObject()
                .put("hash", hash.trim())
                .put("helpful", helpful)
                .put("reason", reason.trim())
                .put("detail", detail.trim()),
        )
        Unit
    }

    private fun parseBriefUser(obj: JSONObject): QookixBriefUser? {
        val uid = obj.optLong("uid", 0)
        val username = obj.optText("username").orEmpty()
        if (uid <= 0 || username.isBlank()) return null
        return QookixBriefUser(uid, username, obj.optText("nickname").orEmpty())
    }

    private fun parseRoomsResponse(data: JSONObject): QookixFriendRooms {
        val rooms = data.optJSONArray("rooms") ?: throw QookixServiceError("invalid_response")
        val active = (0 until rooms.length()).mapNotNull { index ->
            val room = rooms.optJSONObject(index) ?: return@mapNotNull null
            val code = room.optText("code").orEmpty()
            val id = room.optText("id").orEmpty()
            if (room.optString("status") != "active" || id.isBlank() || code.isBlank()) return@mapNotNull null
            val owner = room.optJSONObject("owner")
            QookixFriendRoom(
                id = id,
                code = code,
                title = room.optText("title").orEmpty(),
                owner = owner?.optText("nickname").orEmpty().ifBlank { owner?.optText("username").orEmpty() },
                version = room.optText("game_version").orEmpty(),
                playType = room.optText("play_type").orEmpty(),
                playersCount = room.optInt("players_count", 0),
                visibility = room.optText("visibility").orEmpty(),
                ownerVerified = owner?.optBoolean("mc_verified", false) == true,
            )
        }
        return QookixFriendRooms(active, rooms.length() >= ROOM_PAGE_SIZE)
    }

    // 刷新令牌每次只能使用一次。读取、续期和写回在同一把锁里完成。
    internal suspend fun <T> withSession(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                session = storage.read()?.let { stored ->
                    val access = stored.optText("access_token").orEmpty()
                    val user = stored.optJSONObject("user")
                    if (access.isBlank() || user == null) null
                    else Session(access, stored.optString("refresh_token"), stored.optLong("expires_at"), user)
                }
                currentUser.value = session?.user?.let(::profile)
                QookixCfKeySync.sync(session?.accessToken, forceFetch = false)
                loaded = true
            }
            block()
        }
    }

    private fun finishLogin(data: JSONObject) {
        val tokens = data.optJSONObject("tokens") ?: throw QookixServiceError("invalid_response")
        val user = data.optJSONObject("user") ?: request("/me", token = accessToken(tokens)).optJSONObject("user")
            ?: throw QookixServiceError("invalid_response")
        update(sessionFrom(tokens, user))
    }

    internal fun authorized(
        path: String,
        body: JSONObject? = null,
        method: String = if (body == null) "GET" else "POST",
        readTimeoutMs: Int = 15_000,
    ): JSONObject {
        var active = requireSession()
        if (active.expiresAt > 0 && active.expiresAt <= now() + 30) active = refresh(active)
        return try {
            request(path, body, active.accessToken, method, readTimeoutMs)
        } catch (error: QookixServiceError) {
            if (!error.invalidToken()) throw error
            val renewed = refresh(active)
            try {
                request(path, body, renewed.accessToken, method, readTimeoutMs)
            } catch (retryError: QookixServiceError) {
                if (retryError.invalidToken()) expire()
                throw retryError
            }
        }
    }

    private fun refresh(active: Session): Session {
        if (active.refreshToken.isBlank()) expire()
        val data = try {
            request("/auth/refresh", JSONObject().put("refresh_token", active.refreshToken))
        } catch (error: QookixServiceError) {
            if (error.invalidToken()) expire()
            throw error
        }
        val tokens = data.optJSONObject("tokens") ?: throw QookixServiceError("invalid_response")
        return sessionFrom(tokens, active.user, active.refreshToken).also(::update)
    }

    private fun expire(): Nothing {
        update(null)
        throw QookixServiceError("not_logged_in")
    }

    internal fun applyUser(user: JSONObject) = update(requireSession().copy(user = user))

    private fun update(next: Session?) {
        storage.write(next?.toJson()); session = next; currentUser.value = next?.user?.let(::profile)
        QookixCfKeySync.sync(next?.accessToken, forceFetch = next != null)
    }

    private fun requireSession(): Session = session ?: throw QookixServiceError("not_logged_in")

    private fun QookixServiceError.invalidToken() = status == 401 || code in INVALID_TOKENS

    private fun sessionFrom(tokens: JSONObject, user: JSONObject, formerRefresh: String = "") = Session(
        accessToken(tokens),
        tokens.optText("refresh_token")?.takeIf { it.isNotBlank() } ?: formerRefresh,
        now() + tokens.optLong("expires_in", 7200).coerceAtLeast(0),
        user,
    )

    private fun accessToken(tokens: JSONObject): String =
        tokens.optText("access_token")?.takeIf { it.isNotBlank() } ?: throw QookixServiceError("invalid_response")

    private fun profile(user: JSONObject) = QookixUser(
        user.optText("username").orEmpty(), user.optText("nickname").orEmpty(),
        user.optText("email").orEmpty(), user.optBoolean("email_verified"),
        user.optText("nickname_status").orEmpty(), user.opt("mc_name") as? String,
        user.opt("mc_uuid") as? String, user.opt("mc_verified") as? Boolean,
        user.optLong("github_id", 0L), user.optText("github_login").orEmpty(),
    )

    internal fun request(
        path: String,
        body: JSONObject? = null,
        token: String? = null,
        method: String = if (body == null) "GET" else "POST",
        readTimeoutMs: Int = 15_000,
    ): JSONObject {
        val connection = (URL("$BASE/api/v1$path").openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status == 429) throw QookixServiceError("rate_limited", status)
            val ok = status in 200..299
            val stream = if (ok) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            val response = text?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (ok && response?.optBoolean("ok") == true) return response.optJSONObject("data") ?: JSONObject()
            val code = response?.optJSONObject("error")?.optText("code") ?: "invalid_response"
            throw QookixServiceError(code, status)
        } catch (error: QookixServiceError) {
            throw error
        } catch (_: IOException) {
            throw QookixServiceError("network_error")
        } finally {
            connection.disconnect()
        }
    }

    private fun now() = System.currentTimeMillis() / 1000

    private companion object {
        const val BASE = "https://service.qookix.cn"
        const val ROOM_PAGE_SIZE = 20
        val INVALID_TOKENS = setOf("token_revoked", "token_reused", "invalid_token", "unauthorized")
    }
}
