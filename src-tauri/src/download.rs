use futures::StreamExt;
use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use tokio::fs;
use tokio::io::AsyncWriteExt;
use tokio::sync::Mutex;
use anyhow::{Context, Result};
use sha1::{Sha1, Digest};
use uuid::Uuid;
use crate::models::*;

lazy_static::lazy_static! {
    static ref DOWNLOAD_TASKS: Arc<Mutex<HashMap<String, DownloadProgress>>> = Arc::new(Mutex::new(HashMap::new()));
    /// 进行中下载的取消标志。
    ///
    /// 以前 `cancel_download` 只是把进度条目从表里删掉 —— 下载本身照跑不误，
    /// 前端点了「取消」没有任何效果。现在下载循环会逐块检查这个标志。
    static ref CANCEL_FLAGS: Arc<Mutex<HashMap<String, Arc<AtomicBool>>>> = Arc::new(Mutex::new(HashMap::new()));
}

/// 进度回写的最小间隔。
///
/// 完全不回写就是「一直 0%，完成时直接跳 100%」；每块都回写则频繁抢
/// `DOWNLOAD_TASKS` 的锁。200ms 与前端刷新率匹配。
const PROGRESS_INTERVAL: std::time::Duration = std::time::Duration::from_millis(200);

/// 单个候选源的下载失败原因。
enum StreamFail {
    /// 用户取消 —— 不再尝试下一个源，直接整体中止。
    Cancelled,
    /// 这个源不行（网络/SHA1），可以换下一个。
    Retry(anyhow::Error),
}

pub async fn download_file(
    url: &str,
    dest: &str,
    expected_sha1: Option<String>,
) -> Result<DownloadProgress> {
    download_file_with_cancel(url, dest, expected_sha1, None).await
}

/// 分片并发下载的阈值：小于这个大小分片反而得不偿失（多连接握手 + 落盘开销）
const CHUNK_THRESHOLD: u64 = 8 * 1024 * 1024;

/// 并发数的安全范围与默认值。
///
/// 上限**对齐桌面端**（文件 32 / 分片 16）：这里原先两边都钳在 8，用户在设置里
/// 把「同时下载文件数」拖到最大也只有桌面的四分之一并发 —— 手机上下大包
/// （几百个库 + 几千个资源对象）就一直快不起来，而同样的网络桌面端明显更快。
/// 默认值也改成与桌面一致（文件 8 / 分片 4），不只是放开上限。
/// 下限 1 = 串行；真嫌吵的用户可以自己调小。
const CONCURRENCY_MIN: i32 = 1;
const FILE_CONCURRENCY_MAX: i32 = 32;
const CHUNK_CONCURRENCY_MAX: i32 = 16;
const FILE_CONCURRENCY_DEFAULT: i32 = 8;
const CHUNK_CONCURRENCY_DEFAULT: i32 = 4;

/// 「文件级并发数」—— 从设置读（`download_threads`），读不到就用 4。
///
/// 这个字段和 `download_chunk_threads` **一直存在于 `Settings` 里**（从桌面版移植时
/// 一起带过来的，`settings.rs` 的读写也都齐），但 Android 侧的下载器从来没用过它们 ——
/// 从 `version.rs` 到 `download.rs` 全是硬编码 `const LIB_CONCURRENCY: usize = 4`，
/// 界面上也没有任何可调项。于是用户看到的就是「并行下载没得调」。
pub async fn file_concurrency() -> usize {
    match crate::settings::get_settings().await {
        Ok(s) => s.download_threads.clamp(CONCURRENCY_MIN, FILE_CONCURRENCY_MAX) as usize,
        Err(_) => FILE_CONCURRENCY_DEFAULT as usize,
    }
}

/// 「单文件分片并发数」—— 从设置读（`download_chunk_threads`），读不到就用 2。
///
/// 默认比文件级并发**更低**：分片是对同一个文件的同一条链路，条数多了收益递减，
/// 而且并发的连接都在抢同一份带宽（`download_threads` 管的是「同时下几个文件」）。
pub async fn chunk_threads() -> usize {
    match crate::settings::get_settings().await {
        Ok(s) => s.download_chunk_threads.clamp(CONCURRENCY_MIN, CHUNK_CONCURRENCY_MAX) as usize,
        Err(_) => CHUNK_CONCURRENCY_DEFAULT as usize,
    }
}

/// 用 HTTP Range 分片并发下载一个大文件，返回是否成功。
///
/// 桌面版（`QookiX-Launcher/src-tauri/src/download.rs`）早就有这套：单文件开多条连接
/// 各下一段，CDN/国内镜像对单连接限速时提升非常明显（实测常见 3~5 倍）。
/// 移植要点：
///   - 先用轻量 HEAD 探 `Accept-Ranges`，不支持就老实单流（不浪费时间）；
///   - 每片用 `Range: bytes=start-end`，落到同一文件的对应偏移；
///   - 校验放在最后（并发写没法边写边算哈希），SHA1 不匹配要删文件重下；
///   - 任何一片失败 → 整个分片下载作废，调用方回退单流（有些 CDN 嘴上说支持
///     Range、实际 416/404）。
async fn try_download_chunked(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    size: u64,
    threads: usize,
    cancels: &[Arc<AtomicBool>],
    expected_sha1: Option<&str>,
) -> anyhow::Result<bool> {
    // 调用方传的是设置里的值，这里再夹一次：0 会让下面的循环一片都不下
    let threads = threads.max(1);
    // 探 Range 支持
    let head = match client.head(url).send().await {
        Ok(r) => r,
        Err(_) => return Ok(false),
    };
    let accepts = head
        .headers()
        .get(reqwest::header::ACCEPT_RANGES)
        .and_then(|v| v.to_str().ok())
        .map(|s| s.contains("bytes"))
        .unwrap_or(false);
    if !accepts {
        return Ok(false);
    }

    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent).await.ok();
    }
    // H7 修复：**绝不先截断目标文件**。分片写进同目录的唯一临时文件，校验长度
    // 与摘要通过后才原子 rename 顶替目标 —— 失败时旧的 JAR/旧版本原样保留。
    let temp = crate::download_publish::temp_path_for(dest);
    let file = fs::File::create(&temp).await?;
    if let Err(e) = file.set_len(size).await {
        // 预分配失败（磁盘满 / 文件系统不支持稀疏文件）：以前这里 `?` 直接返回，
        // 留下一个 0 字节的 `.part-<uuid>` 临时文件；磁盘越紧，残留堆得越多。
        drop(file);
        crate::download_publish::cleanup_temp(&temp);
        tracing::warn!("[download] 分片预分配失败，回退单流：{e}");
        return Ok(false);
    }

    let chunk_size = size.div_ceil(threads as u64);
    let mut handles = Vec::new();
    for i in 0..threads {
        let start = i as u64 * chunk_size;
        if start >= size {
            break;
        }
        let end = (start + chunk_size - 1).min(size - 1);
        let client = client.clone();
        let url = url.to_string();
        let temp = temp.clone();
        let cancels = cancels.to_vec();
        handles.push(tokio::spawn(async move {
            let mut resp = client
                .get(&url)
                .header(reqwest::header::RANGE, format!("bytes={start}-{end}"))
                .send()
                .await?;
            if resp.status() != reqwest::StatusCode::PARTIAL_CONTENT {
                anyhow::bail!("分片请求未返回 206: {}", resp.status());
            }
            let mut f = fs::OpenOptions::new().write(true).open(&temp).await?;
            use tokio::io::AsyncSeekExt;
            f.seek(std::io::SeekFrom::Start(start)).await?;
            let want = end - start + 1;
            let mut got = 0u64;
            while let Some(chunk) = resp.chunk().await? {
                if cancels.iter().any(|c| c.load(Ordering::Relaxed)) {
                    anyhow::bail!("已取消");
                }
                got += chunk.len() as u64;
                f.write_all(&chunk).await?;
            }
            if got != want {
                // CDN 回 206 后提前 EOF：预分配的尾部全是 0，不校验就会被判成功（BE-05）
                anyhow::bail!("分片长度不符: bytes={start}-{end} 期望 {want}，实际 {got}");
            }
            Ok::<(), anyhow::Error>(())
        }));
    }

    // 失败必须先 abort + await：drop JoinHandle 只是 detach，残留分片会与
    // 调用方回退的单流交错写同一文件；临时文件也必须清掉（H7）。
    let mut failed = false;
    let mut rest = handles.into_iter();
    while let Some(h) = rest.next() {
        if !matches!(h.await, Ok(Ok(()))) {
            failed = true;
            break;
        }
    }
    if failed {
        for h in rest { h.abort(); let _ = h.await; }
        crate::download_publish::cleanup_temp(&temp);
        return Ok(false);
    }
    // 长度 + 摘要都过 → 原子发布；失败只删临时文件，目标旧文件不动。
    match crate::download_publish::publish_temp(&temp, dest, Some(size), expected_sha1) {
        Ok(()) => Ok(true),
        Err(e) => {
            tracing::warn!("[download] 分片文件发布失败，回退单流：{e}");
            Ok(false)
        }
    }
}

/// 带「所属安装任务取消标志」的下载。
///
/// 安装流水线（如 `version::install_version`）把它自己的 `TaskCtx.cancel_flag()`
/// 传进来，用户在「下载中心」点取消时，正在传的大文件也能**立刻**停下；
/// 否则要等整个阶段跑完才响应，体验上和「没反应」一样。
pub async fn download_file_with_cancel(
    url: &str,
    dest: &str,
    expected_sha1: Option<String>,
    install_cancel: Option<Arc<AtomicBool>>,
) -> Result<DownloadProgress> {
    let task_id = format!("dl_{}", Uuid::new_v4());

    // Apply the user's mirror setting to the download URL.
    // 候选顺序（镜像 → 官方 → BMCLAPI → Maven Central）见 mirror::candidate_urls。
    let settings = crate::settings::get_settings().await?;
    let mirror_base = crate::mirror::resolve_from(
        &settings.mirror,
        settings.mirror_custom.as_deref().unwrap_or(""),
    );
    let urls = crate::mirror::candidate_urls(&mirror_base, url);

    // Check if file already exists and matches SHA1
    // （空 sha1 = 没有校验和，跳过「已存在且校验通过」的快速路径，
    //   让下面按大小/续传的常规流程处理）
    if let Some(expected) = expected_sha1.as_deref().filter(|s| !s.is_empty()) {
        // 流式算哈希：原来 `fs::read` 把整个文件读进内存，几百 MB 的服务端 jar
        // 在手机上就是一次 OOM 风险（这条路径每次「已存在」判定都会走）。
        let path = Path::new(dest).to_path_buf();
        let size = fs::metadata(&path).await.map(|m| m.len()).unwrap_or(0);
        if size > 0 {
            let hashed = tokio::task::spawn_blocking(move || {
                crate::download_publish::sha1_of_file(&path)
            })
            .await;
            if matches!(&hashed, Ok(Ok(actual)) if sha1_eq(actual, expected)) {
                return Ok(DownloadProgress {
                    task_id: task_id.clone(),
                    progress: 100.0,
                    message: "Already downloaded".to_string(),
                    total_bytes: size as i64,
                    downloaded_bytes: size as i64,
                });
            }
        }
    }

    // Create destination directory
    if let Some(parent) = Path::new(dest).parent() {
        fs::create_dir_all(parent).await
            .with_context(|| format!("Failed to create directory: {}", parent.display()))?;
    }

    // 若已安装并启用可选 NodeStone 多源下载引擎插件，优先尝试；失败自动回退 HTTP。
    if settings.nodestone_enabled && url.starts_with("http") {
        let dest_path = Path::new(dest);
        match crate::nodestone_bridge::try_download_file(
            &settings.data_dir,
            url,
            dest_path,
            expected_sha1.as_deref(),
            settings.nodestone_allow_upload,
        )
        .await
        {
            Ok(Some(bytes)) => {
                let task = DownloadProgress {
                    task_id: task_id.clone(),
                    progress: 100.0,
                    message: "Downloaded (nodestone)".to_string(),
                    total_bytes: bytes as i64,
                    downloaded_bytes: bytes as i64,
                };
                DOWNLOAD_TASKS.lock().await.insert(task_id.clone(), task.clone());
                return Ok(task);
            }
            Ok(None) => {}
            Err(e) => {
                crate::util::log_line(&format!(
                    "[nodestone] 下载失败，回退内置 HTTP：{url} ({e})"
                ));
            }
        }
    }

    // 注册本次下载的取消标志
    let cancel = {
        let mut flags = CANCEL_FLAGS.lock().await;
        let flag = Arc::new(AtomicBool::new(false));
        flags.insert(task_id.clone(), flag.clone());
        flag
    };

    let client = crate::util::http_client().await;
    let dest_path = Path::new(dest).to_path_buf();
    let mut last_err: Option<anyhow::Error> = None;

    // 大文件先试**分片并发**（只在服务端支持 Range 且内容够大时用）；任何一片
    // 失败都会回落到下面的单流。`chunk_note` 记录实际走了哪条路，回传 message 便于核对。
    // 用 `String` 而不是 `&'static str`：避免原实现每下载一次就 `Box::leak` 一小段。
    let mut chunk_note: String = "single(small)".to_string();
    for candidate in &urls {
        // 探「总长度 + 是否支持 Range」：用 1 字节的 Range 请求而不是 HEAD。
        // 实测 libraries.minecraft.net 等 CDN 的 **HEAD 不返回 Content-Length**（len=0），
        // 而 `Range: bytes=0-0` 的 206 响应里 `Content-Range: bytes 0-0/总长` 一定带总长。
        let (len, supports_range) = match client
            .get(candidate)
            .header(reqwest::header::RANGE, "bytes=0-0")
            .send()
            .await
        {
            Ok(r) if r.status() == reqwest::StatusCode::PARTIAL_CONTENT => {
                let total = r
                    .headers()
                    .get(reqwest::header::CONTENT_RANGE)
                    .and_then(|v| v.to_str().ok())
                    .and_then(|s| s.rsplit('/').next())
                    .and_then(|s| s.trim().parse::<u64>().ok())
                    .unwrap_or(0);
                (total, true)
            }
            Ok(r) => (r.content_length().unwrap_or(0), false),
            Err(_) => {
                chunk_note = "single(probe-failed)".to_string();
                continue;
            }
        };
        if len < CHUNK_THRESHOLD {
            // 探到「不够大」就直接走单流，**不再探测其它候选源**：这个探测是一次完整的
            // 往返（`Range: 0-0`），而库里几百个小文件每个都会走这条路，配了镜像时
            // 每个文件白付 2 次往返 —— 这是装卸阶段最不该有的一笔开销。
            // 单流阶段仍然会逐个候选源试，正确性不受影响。
            chunk_note = format!("single(len={len})");
            break;
        }
        if !supports_range {
            chunk_note = "single(no-range)".to_string();
            continue;
        }
        // 两个取消标志都要传：原来写死 None，>8MB 走分片时取消完全无效
        let cancels: Vec<Arc<AtomicBool>> = [Some(cancel.clone()), install_cancel.clone()]
            .into_iter()
            .flatten()
            .collect();
        let threads = chunk_threads().await;
        match try_download_chunked(
            &client,
            candidate,
            &dest_path,
            len,
            threads,
            &cancels,
            expected_sha1.as_deref(),
        )
        .await
        {
            // 分片路径已在 try_download_chunked 内部完成「长度 + 摘要校验 + 原子
            // 替换目标」；这里只需要判定是否走了分片（H7）。
            Ok(true) => {
                CANCEL_FLAGS.lock().await.remove(&task_id);
                let task = DownloadProgress {
                    task_id: task_id.clone(),
                    progress: 100.0,
                    // 原来写死 "chunked x4"，但实际并发数是 chunk_threads()（默认 2、用户可调）
                    message: format!("Downloaded (chunked x{threads})"),
                    total_bytes: len as i64,
                    downloaded_bytes: len as i64,
                };
                DOWNLOAD_TASKS.lock().await.insert(task_id.clone(), task.clone());
                return Ok(task);
            }
            Ok(false) => chunk_note = "single(chunk-failed)".to_string(),
            Err(_) => chunk_note = "single(chunk-error)".to_string(),
        }
        // 分片失败后若用户已取消，不再继续试下一个源（避免取消后还打网络请求）
        if cancel.load(Ordering::Relaxed)
            || install_cancel.as_ref().is_some_and(|f| f.load(Ordering::Relaxed))
        {
            CANCEL_FLAGS.lock().await.remove(&task_id);
            return Err(anyhow::anyhow!("下载已取消"));
        }
    }
    let chunk_note = chunk_note.to_string();

    // 逐候选源下载：单个源失败（网络中断/超时/SHA1 不符）时尝试下一个
    for mapped_url in &urls {
        match stream_to_file(
            &client,
            mapped_url,
            &dest_path,
            expected_sha1.as_deref(),
            &task_id,
            &cancel,
            install_cancel.as_ref(),
            &chunk_note,
        )
        .await
        {
            Ok(task) => {
                CANCEL_FLAGS.lock().await.remove(&task_id);
                DOWNLOAD_TASKS
                    .lock()
                    .await
                    .insert(task_id.clone(), task.clone());
                return Ok(task);
            }
            Err(StreamFail::Cancelled) => {
                CANCEL_FLAGS.lock().await.remove(&task_id);
                // 只清理半截的临时 `.part`；**绝不碰目标文件** —— 目标位置可能
                // 有一份上一版可用的 JAR（H7：失败不能删掉可用旧文件）。
                crate::download_publish::cleanup_temp(&part_path(&dest_path));
                let by_install = install_cancel
                    .as_ref()
                    .is_some_and(|f| f.load(Ordering::Relaxed));
                return Err(anyhow::anyhow!(if by_install {
                    "任务已取消"
                } else {
                    "下载已取消"
                }));
            }
            Err(StreamFail::Retry(e)) => {
                last_err = Some(e);
                continue;
            }
        }
    }

    CANCEL_FLAGS.lock().await.remove(&task_id);
    Err(last_err.unwrap_or_else(|| anyhow::anyhow!("Failed to download: {}", url)))
}

/// 并发下载一组文件（文件级并发）。
///
/// 之前 `download_libraries` / 安装流程里的库循环是**串行**的：几百个 jar 一个接一个，
/// 每次都要等一次 HTTPS 往返 + SHA1 校验，手机/移动网络下装一个实例要等很久
/// （游戏资源那部分是并发的，只有库和本体是串行 —— 这块被漏掉了）。
/// 现在按 `concurrency` 并发下载，行为与串行版一致（同样校验 SHA1、同样支持取消）。
///
/// 并发数保守取 4：移动网络下再高会互相抢带宽，反而更慢。
pub async fn download_files_concurrent(
    items: &[(String, String, Option<String>)], // (url, 目标路径, sha1)
    concurrency: usize,
    install_cancel: Option<Arc<AtomicBool>>,
) -> anyhow::Result<()> {
    download_files_reporting(items, concurrency, install_cancel, || {}).await
}

async fn download_files_reporting(
    items: &[(String, String, Option<String>)],
    concurrency: usize,
    install_cancel: Option<Arc<AtomicBool>>,
    mut on_success: impl FnMut(),
) -> Result<()> {
    let downloads = futures::stream::iter(items.iter().map(|(url, dest, sha1)| {
        let install_cancel = install_cancel.clone();
        async move {
            if install_cancel.as_ref().is_some_and(|c| c.load(Ordering::Relaxed)) {
                return None;
            }
            if let Some(parent) = Path::new(dest).parent() {
                let _ = fs::create_dir_all(parent).await;
            }
            let result = download_file_with_cancel(url, dest, sha1.clone(), install_cancel).await;
            if let Err(e) = &result {
                tracing::warn!("并发下载失败 {url}: {e}");
                crate::util::log_line(&format!("[download] 失败 {url} → {e}"));
            }
            Some(result.is_ok())
        }
    }))
    .buffer_unordered(concurrency.max(1));
    futures::pin_mut!(downloads);

    let mut failed = 0;
    while let Some(result) = downloads.next().await {
        match result {
            Some(true) => on_success(),
            Some(false) => failed += 1,
            None => {}
        }
    }
    if failed > 0 {
        anyhow::bail!("{failed} 个文件下载失败");
    }
    Ok(())
}

/// 下载**单个**源：边下边写边算 SHA1，并节流回写进度。
///
/// 三个修复（对比旧实现）：
///   1. 旧实现 `response.bytes()` 把整个响应读进内存 —— `assets` 里单个文件可以几百 MB，
///      手机上直接 OOM；现在按块 `chunk()` 流式落盘。
///   2. 旧实现校验 SHA1 时又 `fs::read` 把整个文件读**第二遍**；现在哈希在写的同时累计。
///   3. 旧实现只在**完成时**写一次进度（前端永远是 0% → 100%）；现在每 200ms 回写一次。
/// 半成品文件路径：`xxx.jar` → `xxx.jar.part`。
///
/// 单独放一个文件而不是「直接写目标名」，是为了让「下了一半」永远不会被当成完整文件
/// （跳过判断、启动校验都只看目标文件存不存在）。补上 `.part` 后缀而不是替换扩展名，
/// 免得 `a.b.c` 这种名字被改得认不出来。
fn part_path(dest: &Path) -> std::path::PathBuf {
    let mut s = dest.as_os_str().to_os_string();
    s.push(".part");
    std::path::PathBuf::from(s)
}

/// 摘要比对统一走这里：清单（Mojang / 加载器 profile / 第三方接口）给出的 SHA1
/// 大小写并不保证收敛，裸 `==` 比对会把大写摘要判成「不符」—— 已经下好的文件
/// 每次都被重下，刚下完的文件还会被当成哈希错误删掉重试。
fn sha1_eq(actual: &str, expected: &str) -> bool {
    actual.eq_ignore_ascii_case(expected)
}

/// 带**重试退避**的外层：同一个源最多试 3 次（间隔 200ms / 600ms）。
///
/// 移动网络下「下到一半断流」比「连不上」常见得多，而以前这里失败就直接换下一个源 ——
/// 只有一个源的场景（官方地址）等于当场失败，换源也未必更快。
/// 配合下面的 `.part` 续传，重试只补没下完的那段，代价很小。
///
/// 只对「已经下了点东西」的失败重试：一次都没下下来说明这个源根本不通（或内容不对，
/// 例如哈希不符 —— 那时 `.part` 已被删掉），重试纯属浪费时间，直接交给调用方换源。
async fn stream_to_file(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    expected_sha1: Option<&str>,
    task_id: &str,
    cancel: &Arc<AtomicBool>,
    install_cancel: Option<&Arc<AtomicBool>>,
    chunk_note: &str,
) -> std::result::Result<DownloadProgress, StreamFail> {
    let part = part_path(dest);
    let mut last: Option<StreamFail> = None;
    for attempt in 0..3u32 {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(
                200 * 3u64.pow(attempt - 1),
            ))
            .await;
        }
        match stream_to_file_once(
            client,
            url,
            dest,
            expected_sha1,
            task_id,
            cancel,
            install_cancel,
            chunk_note,
        )
        .await
        {
            Ok(p) => return Ok(p),
            Err(StreamFail::Cancelled) => return Err(StreamFail::Cancelled),
            Err(e) => {
                let landed = fs::metadata(&part).await.map(|m| m.len()).unwrap_or(0);
                last = Some(e);
                if landed == 0 {
                    break;
                }
            }
        }
    }
    Err(last.unwrap_or_else(|| StreamFail::Retry(anyhow::anyhow!("Failed to download {url}"))))
}

/// 等到任一取消标志被置位（200ms 轮询）。
///
/// 为什么轮询而不是通知：取消标志是 `AtomicBool`，设置方散落在 `cancel_download`
/// 和安装任务两处，改成 notify 要动四个文件；而对「点取消」这个动作来说，
/// 200ms 的响应延迟已经完全够用。
async fn wait_cancelled(cancel: &Arc<AtomicBool>, install: Option<&Arc<AtomicBool>>) {
    loop {
        if cancel.load(Ordering::Relaxed) || install.is_some_and(|f| f.load(Ordering::Relaxed)) {
            return;
        }
        tokio::time::sleep(std::time::Duration::from_millis(200)).await;
    }
}

async fn stream_to_file_once(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    expected_sha1: Option<&str>,
    task_id: &str,
    cancel: &Arc<AtomicBool>,
    install_cancel: Option<&Arc<AtomicBool>>,
    chunk_note: &str,
) -> std::result::Result<DownloadProgress, StreamFail> {
    // 断点续传：上次被中断留下的 `.part` 接着下。手机上「切后台被杀 / 弱网断流」很常见，
    // 从头再来意味着前面下的几百 MB 全白费 —— 这是弱网体感最差的一环。
    let part = part_path(dest);
    let mut existing = fs::metadata(&part).await.map(|m| m.len()).unwrap_or(0);

    // 断点失效（416）时丢掉本地半截文件，**立刻重发一次不带 Range 的请求**。
    // 以前这里直接报错返回，而 `stream_to_file` 看到 `.part` 已被删（landed == 0）
    // 就认定「这个源根本不通」不再重试 —— 只有一个候选源（官方地址）时，一次 416
    // 就让整次下载失败，明明从头下一次就能成功。
    let (mut response, status) = loop {
        let mut request = client.get(url);
        if existing > 0 {
            request = request.header(reqwest::header::RANGE, format!("bytes={existing}-"));
        }
        let resp = request
            .send()
            .await
            .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to download {url}: {e}")))?;
        let status = resp.status();
        if status == reqwest::StatusCode::RANGE_NOT_SATISFIABLE && existing > 0 {
            // 本地 .part 比服务端文件还大（服务端换过包/截断过）→ 丢掉重来
            let _ = fs::remove_file(&part).await;
            existing = 0;
            continue;
        }
        break (resp, status);
    };

    // ⚠️ 2026-10-29（外部审计 B12 核实成立）：这里原来**完全不看状态码** ——
    // 服务器返回 404/403/500 时，错误页面（HTML）会被当成内容写进 .part，
    // 拿不到 sha1 的资源（多数 CurseForge 文件、第三方镜像）就此"下载成功"，
    // 装进实例的是一个几 KB 的 HTML。现在非 2xx 一律拒绝。
    if !status.is_success() {
        return Err(StreamFail::Retry(anyhow::anyhow!(
            "下载失败：HTTP {}（{url}）",
            status.as_u16()
        )));
    }

    // 状态码 200 也可能是网页（镜像登录页 / 限流页 / 假 CDN）。没有 sha1 的资源
    // 以前会把这段 HTML 原样落盘并当成「下载成功」，与 `netdl` 共用同一套判定。
    if crate::netdl::looks_like_html(&response) {
        let _ = fs::remove_file(&part).await;
        return Err(StreamFail::Retry(anyhow::anyhow!(
            "返回的是网页而不是文件（镜像登录页？）：{url}"
        )));
    }

    // 只有服务端真的从断点接了（206）才算续传；否则（200 / 不支持 Range）从头写
    let resumed = existing > 0 && status == reqwest::StatusCode::PARTIAL_CONTENT;

    let total_size = if resumed {
        response
            .headers()
            .get(reqwest::header::CONTENT_RANGE)
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.rsplit('/').next())
            .and_then(|s| s.trim().parse::<i64>().ok())
            .unwrap_or(0)
    } else {
        response.content_length().unwrap_or(0) as i64
    };

    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent)
            .await
            .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to create directory: {e}")))?;
    }

    let mut hasher = Sha1::new();
    let mut downloaded: i64 = 0;
    let mut file = if resumed {
        // 续传时哈希要从 0 开始累计，先把已有那段补进哈希器。
        // 不做校验（没给 sha1）时就只记字节数，省掉一次整文件读。
        if expected_sha1.is_some() {
            use tokio::io::AsyncReadExt;
            let mut old = fs::File::open(&part)
                .await
                .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to read {}: {e}", part.display())))?;
            let mut buf = vec![0u8; 256 * 1024];
            loop {
                let n = old
                    .read(&mut buf)
                    .await
                    .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to hash {}: {e}", part.display())))?;
                if n == 0 {
                    break;
                }
                hasher.update(&buf[..n]);
                downloaded += n as i64;
            }
        } else {
            downloaded = existing as i64;
        }
        fs::OpenOptions::new()
            .append(true)
            .open(&part)
            .await
            .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to open {}: {e}", part.display())))?
    } else {
        fs::File::create(&part)
            .await
            .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to create {}: {e}", part.display())))?
    };

    let mut last_report = std::time::Instant::now();

    loop {
        // ⚠️ 2026-10-27 真机：`chunk().await` 会**一直阻塞到有数据**，服务器挂起连接时
        // 循环开头的取消检查永远轮不到，用户点「取消」完全没反应。改成 select! 同时等
        // 「下一块数据」和「取消轮询」（两个取消来源都要看），取消最多 200ms 生效。
        let chunk = tokio::select! {
            c = response.chunk() => match c {
                Ok(Some(c)) => c,
                Ok(None) => break,
                Err(e) => {
                    return Err(StreamFail::Retry(anyhow::anyhow!(
                        "Download interrupted for {url}: {e}"
                    )))
                }
            },
            _ = wait_cancelled(cancel, install_cancel) => {
                return Err(StreamFail::Cancelled)
            }
        };
        hasher.update(&chunk);
        file.write_all(&chunk)
            .await
            .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to write file: {e}")))?;
        downloaded += chunk.len() as i64;

        if last_report.elapsed() >= PROGRESS_INTERVAL {
            last_report = std::time::Instant::now();
            write_progress(task_id, total_size, downloaded).await;
        }
    }

    file.flush()
        .await
        .map_err(|e| StreamFail::Retry(anyhow::anyhow!("Failed to flush file: {e}")))?;
    drop(file);

    // 长度校验（单流路径以前**完全没有**）：服务端用 chunked 编码提前收尾时，
    // `chunk()` 只返回 None 表示「结束」而不报错 —— 半截文件会被当成下完。
    // 保留 `.part`，下一次重试从断点续传补齐。
    if total_size > 0 && downloaded < total_size {
        return Err(StreamFail::Retry(anyhow::anyhow!(
            "下载不完整：已收 {downloaded}/{total_size} 字节（{url}）"
        )));
    }

    // 空串 sha1 = 没有校验和（加载器 profile 就是这种情况），跳过校验
    if let Some(expected) = expected_sha1.filter(|s| !s.is_empty()) {
        let actual = format!("{:x}", hasher.finalize());
        if !sha1_eq(&actual, expected) {
            // 删的是 `.part`：目标文件此刻还不存在（下完才改名）
            let _ = fs::remove_file(&part).await;
            return Err(StreamFail::Retry(anyhow::anyhow!(
                "SHA1 mismatch from {url}: expected {expected}, got {actual}"
            )));
        }
    }

    // 收尾：`.part` 原子改名成正式文件。
    // 于是「目标文件存在」永远等价于「这份文件是完整的」—— 跳过判断与启动校验
    // 都不必再担心把半截文件当成下好了（弱网下这正是坏档的常见来源）。
    if let Err(e) = fs::rename(&part, dest).await {
        let _ = fs::remove_file(&part).await;
        return Err(StreamFail::Retry(anyhow::anyhow!(
            "Failed to finalize {}: {e}",
            dest.display()
        )));
    }

    let progress = if total_size > 0 {
        (downloaded as f32 / total_size as f32) * 100.0
    } else {
        100.0
    };
    let task = DownloadProgress {
        task_id: task_id.to_string(),
        progress,
        // 带上「实际走了哪条路」，真机核对分片是否生效就靠这个（见 chunk_note）
        message: format!("Downloaded {downloaded} bytes [{chunk_note}]"),
        total_bytes: total_size,
        downloaded_bytes: downloaded,
    };
    write_progress_full(task_id, task.clone()).await;
    Ok(task)
}

async fn write_progress(task_id: &str, total: i64, done: i64) {
    let progress = if total > 0 {
        (done as f32 / total as f32) * 100.0
    } else {
        0.0
    };
    write_progress_full(
        task_id,
        DownloadProgress {
            task_id: task_id.to_string(),
            progress,
            message: format!("Downloaded {done} bytes"),
            total_bytes: total,
            downloaded_bytes: done,
        },
    )
    .await;
}

async fn write_progress_full(task_id: &str, task: DownloadProgress) {
    DOWNLOAD_TASKS
        .lock()
        .await
        .insert(task_id.to_string(), task);
}

/// 取消下载：把标志置 true，下载循环下一块就会停下并删掉半截文件。
pub async fn cancel_download(task_id: &str) -> Result<()> {
    let flag = CANCEL_FLAGS.lock().await.get(task_id).cloned();
    match flag {
        Some(f) => {
            f.store(true, Ordering::Relaxed);
            Ok(())
        }
        // 找不到就说明已经结束（或 id 不对）——告诉调用方，别让前端静默以为取消了
        None => Err(anyhow::anyhow!("没有进行中的下载任务: {task_id}")),
    }
}

pub async fn get_progress(task_id: &str) -> Result<DownloadProgress> {
    let tasks = DOWNLOAD_TASKS.lock().await;
    tasks.get(task_id)
        .cloned()
        .ok_or_else(|| anyhow::anyhow!("Task not found: {}", task_id))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sha1_compare_ignores_case() {
        let lower = "a9993e364706816aba3e25717850c26c9cd0d89d";
        assert!(sha1_eq(lower, &lower.to_ascii_uppercase()));
        assert!(sha1_eq(&lower.to_ascii_uppercase(), lower));
        assert!(!sha1_eq(lower, "0000000000000000000000000000000000000000"));
    }

    #[test]
    fn part_path_appends_instead_of_replacing_extension() {
        assert_eq!(
            part_path(Path::new("/tmp/a.b.c")),
            std::path::PathBuf::from("/tmp/a.b.c.part")
        );
    }
}

#[path = "download_libraries.rs"]
mod library_download;
pub use library_download::{download_libraries, download_libraries_tracked, report_loader_libraries};
