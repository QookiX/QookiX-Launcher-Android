package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.zhayi.qookix.compose.motion.pressScale
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ui.QkInlineError
import com.zhayi.qookix.compose.ui.SkeletonList
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.changedToUp

/** 皮肤管理页：上方 3D/2D 预览与账号应用，下方皮肤库网格与导入。 */
@Composable
fun SkinPage(
    state: SkinUiState,
    onSelect: (SkinEntryUi) -> Unit,
    onApply: (SkinEntryUi) -> Unit,
    onDelete: (SkinEntryUi) -> Unit,
    onImport: () -> Unit,
    onOpenSkinServer: (String) -> Unit = {},
    /** 按正版玩家名获取皮肤（输入的名字）。 */
    onFetchPlayer: (String) -> Unit = {},
    // ── 3D 预览（复用隐形 WebView 跑 skinview3d）────────────────────────
    /** 当前 3D 帧。null = 还没渲染出来。 */
    preview3d: ImageBitmap? = null,
    /** 3D 渲染中。 */
    preview3dRendering: Boolean = false,
    /** 3D 渲染失败原因。 */
    preview3dError: String? = null,
    /** 当前动画：idle / walk / run / none */
    preview3dAnimation: String = "idle",
    /** 是否纤细模型。 */
    preview3dSlim: Boolean = false,
    onPreview3dAnimation: (String) -> Unit = {},
    onPreview3dModel: (Boolean) -> Unit = {},
    onPreview3dReset: () -> Unit = {},

    // ── 拖拽旋转 / 自动旋转 / 披风 ────────────────────────────────────
    /** 拖拽旋转：把手指位移（像素）交给 3D 层走 OrbitControls。 */
    onPreview3dDrag: (Float, Float) -> Unit = { _, _ -> },
    /** 自动旋转是否开启（模型自转）。 */
    preview3dAutoRotate: Boolean = false,
    onPreview3dAutoRotate: (Boolean) -> Unit = {},

    /** 披风列表（仅正版账号有）。 */
    capes: List<CapeUi> = emptyList(),
    /** 正在加载披风列表。 */
    capesLoading: Boolean = false,
    /** 当前穿着的披风 id（null = 未穿）。 */
    selectedCapeId: String? = null,
    onSelectCape: (CapeUi?) -> Unit = {},
    /** 账号是否为正版（离线账号没有披风）。 */
    accountOnline: Boolean = false,

    /**
     * 3D 预览渲染方式：`compose`（省电，像素搬回 Compose，~25fps）
     * 或 `webview`（流畅，让那个 WebView 直接显示，~60fps）。
     *
     * 两种模式**同时生效**（WebView 一直是隐形的，只是渲染位置不同），
     * 所以切模式不需要重建 3D 场景，也不会中断正在转的动画。
     */
    previewRenderMode: String = "compose",
    /** 预览框位置回调（webview 模式用），由 SkinRoute 接 Activity。 */
    onPreviewBoxChanged: ((Boolean?, Int, Int, Int, Int) -> Unit)? = null,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 输入的正版玩家名（本地状态，不需要提升到外层）
    var playerName by remember { mutableStateOf("") }

    // ⚠️ 顶层可滚动，但**内部不能再有"无限高"的滚动组件**（2026-10-16 修）。
    //
    // 竖屏/横屏可用高度都只有 ~384dp，而这一页内容（3D 预览 + 动画/模型
    // chips + 账号 + 皮肤库 + 导入 + 按正版名获取）远超一屏，所以顶层必须能滚。
    //
    // ── 但加 `verticalScroll` 时踩了一个必崩的坑 ──────────────────────
    // 皮肤库用的是 `LazyVerticalGrid`。Compose **禁止**把惰性滚动组件放进
    // `Column(verticalScroll)` —— 两者都要求"无限高度"，冲突时直接抛：
    //
    //   IllegalStateException: Vertically scrollable component was measured
    //   with an infinity maximum height constraints, which is disallowed.
    //     at LazyGridKt$rememberLazyGridMeasurePolicy$1$1.measure
    //     at CheckScrollableContainerConstraintsKt.check...
    //
    // 表现是"一进皮肤页就闪退回桌面"（实为崩溃重启），很容易误判成
    // 3D 渲染崩了。
    //
    // ── 解法 ──────────────────────────────────────────────────────────
    // 给网格一个**有界高度**（屏幕高度的一半），它就能在约束内正常测量，
    // 自身滚动；外层继续滚其余内容。
    val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val gridMaxH = (screenH * 0.5f).coerceIn(160.dp, 420.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // 皮肤库的失败（读取 / 导入 / 删除 / 应用）原来只写进 SkinUiState.error，
        // 界面零渲染 → 用户只看到「点了没反应」（审查 P1-3）
        state.error?.let {
            Spacer(Modifier.height(QkSpacing.xs))
            QkInlineError(it)
        }

        // ── 预览区 ────────────────────────────────────────────────────
        //
        // ⚠️ 窄屏改**纵向堆叠**（2026-10-16 修）。
        //
        // 原来是 `Row { 预览列 ; Column(weight(1f)){名称/按钮} }`。
        // 竖屏（411dp）下预览框宽度 = previewH * 0.86 ≈ 165dp，加上两侧
        // padding 与间距后，右侧信息列只剩**几十 dp** —— 实测截图里
        // 「245 B · 2分钟前」被压成逐字竖排，**「应用到账号」和删除按钮
        // 完全被挤出屏幕**（点都点不到）。
        //
        // 窄屏纵向排：预览在上、信息在下，两边都有完整宽度。
        val screenW = com.zhayi.qookix.compose.ui.scaledScreenWidthDp().dp
        val stack = screenW < 560.dp
        val previewBlock: @Composable () -> Unit = {
            SkinPreview3d(
                bitmap = preview3d,
                rendering = preview3dRendering,
                error = preview3dError,
                animation = preview3dAnimation,
                slim = preview3dSlim,
                autoRotate = preview3dAutoRotate,
                onAnimation = onPreview3dAnimation,
                onModel = onPreview3dModel,
                onReset = onPreview3dReset,
                onDrag = onPreview3dDrag,
                onAutoRotate = onPreview3dAutoRotate,
                renderMode = previewRenderMode,
                onPreviewBoxChanged = onPreviewBoxChanged,
            )
        }
        val infoBlock: @Composable () -> Unit = {
            Column(modifier = Modifier.weight(1f)) {
                val sel = state.selected
                Text(
                    text = sel?.name ?: stringResource(R.string.skin_none_selected),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sel != null) {
                    Spacer(Modifier.height(QkSpacing.xxs))
                    Text(
                        text = sel.subtitle(ctx),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }

                Spacer(Modifier.height(QkSpacing.md))

                if (state.accountName.isNotBlank()) {
                    Text(
                        text = when {
                            state.skinServerName != null -> stringResource(
                                R.string.account_skin_server_current, state.accountName, state.skinServerName,
                            )
                            state.accountOnline -> stringResource(R.string.skin_current_account_online, state.accountName)
                            else -> stringResource(R.string.skin_current_account_offline, state.accountName)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(QkSpacing.sm))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                    if (state.skinServerUrl != null) {
                        com.zhayi.qookix.compose.ui.QkButton(
                            text = stringResource(R.string.account_skin_server_manage),
                            onClick = { onOpenSkinServer(state.skinServerUrl) },
                            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                            compact = true,
                        )
                    } else com.zhayi.qookix.compose.ui.QkButton(
                        text = when {
                            state.applying.isNotBlank() -> stringResource(R.string.skin_applying)
                            state.accountOnline -> stringResource(R.string.skin_upload)
                            else -> stringResource(R.string.skin_apply)
                        },
                        onClick = { sel?.let(onApply) },
                        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                        icon = Icons.Filled.Check,
                        enabled = sel != null &&
                            state.accountUuid.isNotBlank() &&
                            state.applying.isBlank(),
                        compact = true,
                    )
                    if (sel != null) {
                        com.zhayi.qookix.compose.ui.QkIconButton(
                            icon = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.skin_delete),
                            onClick = { onDelete(sel) },
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        if (stack) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(QkSpacing.lg),
            ) {
                previewBlock()
                Spacer(Modifier.height(QkSpacing.md))
                // 纵向时不需要 weight —— 它在 Column 里会撑开，
                // 用 fillMaxWidth 让内容自然占满宽度
                Box(modifier = Modifier.fillMaxWidth()) { infoBlock() }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(QkSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                previewBlock()
                infoBlock()
            }
        }


        // ── 披风（仅正版账号）────────────────────────────────────────
        //
        // 旧 UI **没有**这个区（全项目搜 `cape` 只找到 useSkinRenderer 里
        // 未被调用的 loadCape），但 Rust 侧 `fetch_player_capes` /
        // `apply_cape_to_account` 是完整可用的 —— 所以按"补齐后端已有能力"做。
        //
        // 离线账号没有披风（Mojang 侧才有），所以那里显示一句说明而不是空列表。
        if (accountOnline) {
            Spacer(Modifier.height(QkSpacing.md))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.skin_capes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (capesLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(QkSpacing.xs))

            if (capes.isEmpty()) {
                Text(
                    text = if (capesLoading) stringResource(R.string.skin_capes_loading)
                    else stringResource(R.string.skin_capes_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = QkSpacing.lg),
                )
            } else {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = QkSpacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    FilterChip(
                        selected = selectedCapeId == null,
                        onClick = { onSelectCape(null) },
                        label = { Text(stringResource(R.string.skin_cape_none)) },
                    )
                    capes.forEach { cape ->
                        FilterChip(
                            selected = selectedCapeId == cape.id,
                            onClick = { onSelectCape(cape) },
                            label = { Text(cape.name.ifBlank { cape.id }) },
                        )
                    }
                }
            }
        }

        // ── 皮肤库 ────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.skin_library),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.skin_import),
                onClick = onImport,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Tonal,
                icon = Icons.Filled.Add,
                compact = true,
            )
        }

        // ── 按正版玩家名获取 ──────────────────────────────────────────
        //
        // 用途：想把朋友的皮肤拿来用、或自己正版号的皮肤在这台设备上没同步时。
        // 正版账号的皮肤保存在官方服务器上，本地那份是空的 —— 所以要按名字去拉。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            OutlinedTextField(
                value = playerName,
                onValueChange = { playerName = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.skin_player_name)) },
                singleLine = true,
                enabled = state.fetchingPlayer.isBlank(),
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.skin_fetch),
                onClick = { onFetchPlayer(playerName) },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                enabled = playerName.isNotBlank() && state.fetchingPlayer.isBlank(),
                loading = state.fetchingPlayer.isNotBlank(),
                compact = true,
            )
        }

        state.fetchMessage?.let { msg ->
            // ⚠️ 失败/成功不能按**硬编码的中文前缀**判断：这些文案来自 string 资源，
            // 而且「保存失败：…」也被判成成功（渲染成主色）。前缀从同一批资源取。
            val failurePrefixes = listOf(
                stringResource(R.string.skin_fetch_failed, ""),
                stringResource(R.string.skin_save_failed, ""),
                stringResource(R.string.skin_fetch_no_image),
            )
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (failurePrefixes.any { msg.startsWith(it) }) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = QkSpacing.lg, vertical = 4.dp),
            )
        }

        Spacer(Modifier.height(QkSpacing.sm))

        when {
            state.loading && state.skins.isEmpty() ->
                Column(modifier = Modifier.padding(QkSpacing.lg)) {
                    SkeletonList(rows = 2, rowHeight = 120.dp)
                }

            state.skins.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.skin_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        Text(
                            text = stringResource(R.string.skin_empty_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 120.dp),
                // 有界高度 —— 外层是 verticalScroll 的 Column，
                // 用 fillMaxSize() 会让网格收到无限高约束而崩溃。
                // 见 SkinPage 函数开头关于"必崩的坑"的注释。
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = gridMaxH),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                items(state.skins, key = { it.filename }) { s ->
                    SkinCard(
                        skin = s,
                        selected = s.filename == state.selected?.filename,
                        imageUrl = if (s.filename == state.selected?.filename) {
                            state.imageDataUrl
                        } else "",
                        onClick = { onSelect(s) },
                    )
                }
            }
        }
    }
}

/**
 * 2D 二视图预览。
 *
 * 从 64×64 的皮肤贴图里裁出正面与背面 —— 这是 Minecraft 皮肤的标准布局：
 *   - 头部正面：矩形 (8, 8, 16, 16)
 *   - 身体正面：矩形 (20, 20, 44, 52)
 *   - 头部背面：矩形 (24, 8, 32, 16)
 *   - 身体背面：矩形 (32, 20, 56, 52)
 *
 * 用「裁 + 放大」而不是直接显示整张贴图：整张 64×64 贴图对人眼是
 * 一堆错位的色块，看不出皮肤长什么样。
 */
/**
 * 皮肤预览（**3D**）。
 *
 * ── 为什么从 2D 展开图改回 3D ──────────────────────────────────────────
 * 我一度把旧 UI 的 3D 预览降级成 2D 正面/背面展开图，理由是
 * 「3D 旋转属于锦上添花，不值得为它保留 WebView」—— **这个判断是错的**：
 *
 *   1. 那个 WebView **本来就在**（承载 Tauri IPC 注入），复用它不新增进程
 *   2. 3D 预览是旧 UI 的**实际功能**，不是装饰
 *   3. 真机探针证实它 WebGL2 可用（Adreno 650）
 *
 * 现在的做法：复用那个隐形 WebView 跑 skinview3d 离屏渲染，
 * 用 `gl.readPixels` 把画面读回来（`skin3d.js` 里手写了 PNG 编码器 ——
 * 因为这个 WebView 里 `canvas.toDataURL` 返回空白，探针实测过）。
 *
 * @param bitmap     当前帧（由外层驱动 Skin3dHost 渲染后传进来）
 * @param rendering  是否正在渲染
 * @param error      渲染失败原因
 */
@Composable
private fun SkinPreview3d(
    bitmap: ImageBitmap?,
    rendering: Boolean,
    error: String?,
    animation: String,
    slim: Boolean,
    autoRotate: Boolean,
    onAnimation: (String) -> Unit,
    onModel: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onAutoRotate: (Boolean) -> Unit,
    /** 渲染方式：compose（默认，像素搬回 Compose）/ webview（WebView 直接显示）。 */
    renderMode: String = "compose",
    /**
     * 预览框位置变化时回调 —— webview 模式下用它把 WebView 挪到本框位置。
     * 第一个参数为 null 表示"收回隐形"。
     */
    onPreviewBoxChanged: ((Boolean?, Int, Int, Int, Int) -> Unit)? = null,
) {
    Column {
        // ── 3D 画面 ────────────────────────────────────────────────────
        //
        // ⚠️ 高度要**随屏幕收缩**（2026-10-16 修）。
        //
        // 原来写死 300dp，而横屏可用高度只有 ~384dp —— 光这一个框就吃掉
        // 大半屏，下面的动画/模型/皮肤库/导入/获取全被挤出视野。
        // 实测表现：整页只剩预览框和「未选择皮肤」两行，看起来像功能没了。
        //
        // 取「屏幕高度的一半」并夹在 140–300dp：
        //   - 384dp 屏 → 192dp（留出足够空间给下面的内容）
        //   - 大屏平板 → 最多 300dp（不至于大得空洞）
        val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
        val previewH = (screenH * 0.5f).coerceIn(140.dp, 300.dp)

        // ── 拖拽旋转 ────────────────────────────────────────────────────
        //
        // 旧 UI 是 `<canvas>` + skinview3d 自带的 OrbitControls，**可以直接拖**。
        // 我们的画面是离屏读回来的静态帧，摸不到 canvas，所以要把手势
        // **翻译成位移量**再交给 JS 里的 controls：
        //
        //   手指移动 → accumulate 位移 → onDrag(dx, dy) → JS orbit() → 重取帧
        //
        // 用 `detectDragGestures`（而不是 detectHorizontalDragGestures）——
        // 后者会抢走垂直手势，导致页面滚不动。
        val dragAccum = remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

        // ── 「直接渲染」模式：把 WebView 挪到这个框的位置 ──────────────
        //
        // compose 模式（默认）：这里画 Compose 的 Image，画面是从 WebView
        //   搬回来的像素，~25fps。
        // webview 模式：这里**不画**（保持透明让下面的 WebView 露出来），
        //   并把 WebView 挪到本框的位置，~60fps。
        //
        // ⚠️⚠️ 2026-10-22 修（用户报：「选了 webview 的皮肤渲染后它一直固定在
        // 屏幕的一个位置，突破图层了」）。
        //
        // 原来的写法是 `LaunchedEffect(renderMode, boxLayout)`：
        //   - `boxLayout` 存的是 **LayoutCoordinates 对象**，
        //     滚动时对象**不变**（只是内部的 position 变了），
        //     所以 `mutableStateOf` 认为「没变」→ 不重组 → effect 不重跑
        //   - 于是 WebView 停在第一次的坐标上，页面继续滚动它却不动，
        //     视觉上就是「固定在屏幕某个位置、还盖在别的控件上面」。
        //
        // 正确做法：`onGloballyPositioned` **每次位置/大小变化都会回调**，
        // 直接在里面把最新矩形报上去，别用 LaunchedEffect 间接推导。
        //
        // 记录最近一次上报的矩形（像素）——
        //   1) 去重：位置没变就不重复上报（避免重组时空转）
        //   2) renderMode 切到 webview 的瞬间布局往往没变、回调不会触发，
        //      由 LaunchedEffect 用它补报第一次。
        var lastRect by remember {
            mutableStateOf<IntArray?>(null)
        }

        // 模式切换时上报/收回：
        //   → webview：用 lastRect 补报（布局没变时 onGloballyPositioned 不会触发）
        //   → 其它：收回 WebView（隐形 1×1）
        LaunchedEffect(renderMode) {
            if (renderMode == "webview") {
                lastRect?.let { r ->
                    onPreviewBoxChanged?.invoke(true, r[0], r[1], r[2], r[3])
                }
            } else {
                // 离开 webview 模式 → 把 WebView 收回隐形
                onPreviewBoxChanged?.invoke(null, 0, 0, 0, 0)
            }
        }

        // ── 🔴 离开本页时必须收回 WebView ────────────────────────────
        //
        // ⚠️⚠️ 2026-10-16 修（用户报的 bug：切到设置页后皮肤还在那里跑动画）。
        //
        // 原来只靠上面 `LaunchedEffect` 的 else 分支收回 —— **那是错的**：
        // `LaunchedEffect` 在离开组合时会被取消，但**取消不执行任何清理**，
        // 而离开皮肤页时 `renderMode` 和 `boxLayout` 都没变（组件正在销毁，
        // 不会重新测量），所以 effect 根本不会重跑 →
        // **WebView 一直留在屏幕上，盖着别的页面**。
        //
        // 收回必须用 `DisposableEffect` 的 `onDispose` —— 组件离开组合时
        // 它**一定会**被调用。
        DisposableEffect(renderMode) {
            onDispose {
                // 无论什么模式，离开时都确保收回（幂等，重复调用无害）
                onPreviewBoxChanged?.invoke(null, 0, 0, 0, 0)
            }
        }
        Surface(
            modifier = Modifier
                .width(previewH * 0.86f)
                .height(previewH)
                // ⚠️ LayoutCoordinates 的 positionInWindow()/size **本身就是像素**，
                // 不能再乘 density —— 乘了会放大 2.8 倍（真机实测：预览框 725px
                // 被算成 2041px，WebView 铺满整屏、把别的控件都盖住了）。
                //
                // 滚动/布局变化时这里会持续回调 → WebView 实时跟随本框。
                .onGloballyPositioned { coords ->
                    // ⚠️ 矩形**始终**记录（不只在 webview 模式）——
                    //   切到 webview 模式时布局往往没变，onGloballyPositioned
                    //   不会再触发，那时就只能靠 lastRect 补报第一次。
                    val r = intArrayOf(
                        coords.positionInWindow().x.toInt(),
                        coords.positionInWindow().y.toInt(),
                        coords.size.width,
                        coords.size.height,
                    )
                    val prev = lastRect
                    val moved = prev == null || prev[0] != r[0] || prev[1] != r[1] ||
                        prev[2] != r[2] || prev[3] != r[3]
                    lastRect = r
                    // 只有 webview 模式才真的要把 WebView 挪过去
                    if (moved && renderMode == "webview") {
                        onPreviewBoxChanged?.invoke(true, r[0], r[1], r[2], r[3])
                    }
                }
                // ⚠️ 2026-10-29（用户报「动不了」）：从 detectDragGestures 改成
                // 手写 awaitEachGesture。
                //
                // 原因：预览框在 `verticalScroll` 的 Column 里，而 `detectDragGestures`
                // 要等超过 touchSlop 才「认领」手势 —— 垂直方向往往先被父级滚动抢走，
                // 于是**只有左右能转、上下拖不动**，手感上就是「基本动不了」。
                //
                // 现在在 `awaitFirstDown` 时立刻 consume：这块区域由我独占，
                // 父级滚动不再介入，上下左右都能转。
                // ⚠️⚠️ key 必须是 Unit，**不能是 bitmap**（2026-10-29 用户报「没法拖动」）。
                //
                // 原来写 `pointerInput(bitmap)`：每拖 12dp 就触发一次 setView + 截图，
                // `preview3d` 更新 → bitmap 换了 → **pointerInput 整个被取消重建** →
                // 当前手势循环在里面 break 掉。表现就是「拖一下就没反应」。
                //
                // 手势处理不依赖 bitmap 内容，key 用 Unit 即可，整个页面存活期只建一次。
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragAccum.value = androidx.compose.ui.geometry.Offset.Zero
                        var last = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (change.changedToUp() || !change.pressed) break
                            val delta = change.position - last
                            last = change.position
                            change.consume()
                            // 累积到阈值再提交：每个像素都触发一次 evaluateJavascript
                            // + 截图会造成大量 binder 流量（系统会杀进程）。
                            val acc = dragAccum.value + delta
                            // 2026-10-29：12dp -> 4dp。12dp 在 density 2.8 下是 34px，
                            // 拖 100px 才更新 3 次 —— 视觉上就是「一格一格地卡」。
                            // 4dp 下同样的拖动有 9 次更新，配合合并调用后的单次往返，跟手感明显变好。
                            if (kotlin.math.abs(acc.x) >= 4f || kotlin.math.abs(acc.y) >= 4f) {
                                onDrag(acc.x, acc.y)
                                dragAccum.value = androidx.compose.ui.geometry.Offset.Zero
                            } else {
                                dragAccum.value = acc
                            }
                        }
                    }
                },
            shape = MaterialTheme.shapes.medium,
            // ⚠️ 2026-10-29（竖屏检查）：原来 compose 模式用 surfaceContainerLowest
            // （比页面背景还暗）、webview 模式用全透明 —— 没选皮肤时整个预览区
            // 就是一整块和背景同色的黑洞，看不出这里是个「预览框」。
            //
            // 改成两种模式都用 surfaceContainerLow（比背景略亮一档）：
            // · compose 模式：底色 + 上面画 Image
            // · webview 模式：底色仍在，WebView 的页面背景是透明的，
            //   3D canvas 叠在这层底色之上 —— 没皮肤时看到的是框，不是黑洞。
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Box(contentAlignment = Alignment.Center) {
                when {
                    // webview 模式下画面由下面的 WebView 直接显示，这里不画 
                    renderMode == "webview" -> Unit
                    bitmap != null -> androidx.compose.foundation.Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.skin_preview_3d),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    )
                    rendering -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(QkSpacing.xs))
                        Text(
                            text = stringResource(R.string.skin_rendering),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // ⚠️ 2026-10-25（阶段 4 的连带影响）：App 已不再创建 WebView，
                    // 而 3D 预览原本是靠 WebView 里的 skinview3d 离屏渲染、再把像素搬回来 ✗。
                    // 现在这条链必然不可用 → 用**中性提示**说明「只是预览不可用」，
                    // 不再用错误色 + 原始异常吓人（皮肤的选择/应用完全不受影响 ✓）。
                    error != null -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(QkSpacing.md),
                    ) {
                        Text(
                            text = stringResource(R.string.skin_preview_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> Text(
                        text = stringResource(R.string.skin_select_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(QkSpacing.sm))

        // ── 动画（旧 UI 的四种）────────────────────────────────────────
        // 加横向滚动：窄屏下 chip 会溢出，后面的选项点不到（详见 GeneralPane 的说明）
         FlowRow(
             horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
         ) {
            listOf(
                "idle" to R.string.skin_anim_idle,
                "walk" to R.string.skin_anim_walk,
                "run" to R.string.skin_anim_run,
                "none" to R.string.skin_anim_none,
            ).forEach { (id, labelRes) ->
                FilterChip(
                    selected = animation == id,
                    onClick = { onAnimation(id) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        Spacer(Modifier.height(QkSpacing.xs))

        // ── 模型（经典 / 纤细）+ 重置视角 + 自动旋转 ──────────────────
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            FilterChip(
                selected = !slim,
                onClick = { onModel(false) },
                label = { Text(stringResource(R.string.skin_model_classic)) },
            )
            FilterChip(
                selected = slim,
                onClick = { onModel(true) },
                label = { Text(stringResource(R.string.skin_model_slim)) },
            )
            FilterChip(
                selected = autoRotate,
                onClick = { onAutoRotate(!autoRotate) },
                label = { Text(stringResource(R.string.skin_auto_rotate)) },
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.skin_reset_view),
                onClick = onReset,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                compact = true,
            )
        }

        Spacer(Modifier.height(QkSpacing.xxs))
        Text(
            // 静态帧摸不到 canvas，用户不可能自己发现"能拖" —— 必须写出来
            text = stringResource(R.string.skin_drag_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun SkinView(img: ImageBitmap, label: String, front: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            modifier = Modifier
                .width(110.dp)
                .height(150.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            // 用 Canvas 手绘：把头/身/腿按标准布局拼成一个「平面人形」
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val px = w / 16f          // 头宽 8 像素 → 占半宽，所以 1 px = w/16
                val cx = w / 2f

                // 头（8×8）
                val headY = h * 0.02f
                drawSkinPart(img, this, if (front) 8 else 24, 8, 8, 8, cx - px * 4, headY, px * 8, px * 8)
                // 身体（8×12）
                val bodyY = headY + px * 8 + px * 0.06f
                drawSkinPart(img, this, if (front) 20 else 32, 20, 8, 12, cx - px * 4, bodyY, px * 8, px * 12)
                // 腿（4×12 ×2）
                val legY = bodyY + px * 12 + px * 0.06f
                drawSkinPart(img, this, if (front) 4 else 20, 20, 4, 12, cx - px * 4, legY, px * 4, px * 12)
                drawSkinPart(img, this, if (front) 20 else 4, 20, 4, 12, cx, legY, px * 4, px * 12)
            }
        }
        Spacer(Modifier.height(QkSpacing.xs))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

/**
 * 把贴图的一块画到画布上（放大）。
 *
 * 用 `drawImage` 的 srcOffset/srcSize 做裁剪 —— Compose 的 DrawScope
 * 支持直接从源图取样，不需要先切成 Bitmap。
 */
private fun drawSkinPart(
    img: ImageBitmap,
    scope: androidx.compose.ui.graphics.drawscope.DrawScope,
    srcX: Int, srcY: Int, srcW: Int, srcH: Int,
    dstX: Float, dstY: Float, dstW: Float, dstH: Float,
) {
    // IntSize 版本的 drawImage 在 compose-ui 1.6+ 可用
    scope.drawImage(
        image = img,
        srcOffset = androidx.compose.ui.unit.IntOffset(srcX, srcY),
        srcSize = androidx.compose.ui.unit.IntSize(srcW, srcH),
        dstOffset = androidx.compose.ui.unit.IntOffset(dstX.toInt(), dstY.toInt()),
        dstSize = androidx.compose.ui.unit.IntSize(dstW.toInt(), dstH.toInt()),
    )
}

@Composable
private fun SkinCard(
    skin: SkinEntryUi,
    selected: Boolean,
    imageUrl: String,
    onClick: () -> Unit,
) {
    com.zhayi.qookix.compose.ui.QkCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentPadding = PaddingValues(QkSpacing.sm),
    ) {
        Column {
            // 缩略图：选中时用已解码的，否则用 Coil 异步加载
            if (imageUrl.isNotBlank()) {
                val bmp = remember(imageUrl) { decodeDataUrl(imageUrl) }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 90.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
            } else {
                // Static placeholder for unselected cards so they don't spin infinite shimmer loops.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(90.dp)
                        .clip(RoundedCornerShape(com.zhayi.qookix.compose.theme.QkRadius.small))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }

            Spacer(Modifier.height(QkSpacing.xs))
            Text(
                text = skin.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 把 data URL 解成 Bitmap。 */
private fun decodeDataUrl(dataUrl: String): Bitmap? = try {
    val comma = dataUrl.indexOf(',')
    val payload = if (comma >= 0) dataUrl.substring(comma + 1) else dataUrl
    val bytes = Base64.decode(payload, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
} catch (e: Exception) {
    android.util.Log.w("SkinPage", "解码皮肤 data URL 失败", e)
    null
}

/**
 * 披风（对应 Rust `CapeInfo`）。
 *
 * @param id       Mojang 侧的披风 id（应用时传它）
 * @param name     显示名
 * @param dataUrl  披风贴图（用于 3D 预览里 loadCape）
 * @param active   账号当前是否正穿着它
 */
data class CapeUi(
    val id: String,
    val name: String = "",
    val dataUrl: String = "",
    val active: Boolean = false,
)
