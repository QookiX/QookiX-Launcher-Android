//! 全量环境诊断报告采集、隐私脱敏与历史报告管理（移植并本地化自桌面端 `diagnostics.rs`）。

use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use tokio::fs;

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct DiagnosticSection {
    pub id: String,
    pub title: String,
    pub content: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct DiagnosticReport {
    pub generated_at: u64,
    pub sections: Vec<DiagnosticSection>,
    pub markdown: String,
    pub redacted_count: usize,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct DiagnosticReportEntry {
    pub filename: String,
    pub modified: u64,
    pub size: u64,
}

fn redact_with_count(text: &str) -> (String, usize) {
    let redacted = crate::log_export::redact(text);
    if redacted == text {
        return (redacted, 0);
    }
    let count = redacted.matches("[REDACTED]").count().max(1);
    (redacted, count)
}

fn tail_lines(path: &Path, n: usize) -> Option<String> {
    let raw = std::fs::read(path).ok()?;
    const MAX_READ: usize = 64 * 1024;
    let slice = if raw.len() > MAX_READ {
        &raw[raw.len() - MAX_READ..]
    } else {
        &raw[..]
    };
    let text = String::from_utf8_lossy(slice);
    let lines: Vec<&str> = text.lines().collect();
    let start = lines.len().saturating_sub(n);
    let out = lines[start..].join("\n");
    if out.trim().is_empty() {
        None
    } else {
        Some(out)
    }
}

fn read_android_meminfo() -> String {
    let Ok(text) = std::fs::read_to_string("/proc/meminfo") else {
        return "未知（无法读取 /proc/meminfo）".into();
    };
    let mut total_kb = 0u64;
    let mut avail_kb = 0u64;
    for line in text.lines() {
        if let Some(rest) = line.strip_prefix("MemTotal:") {
            total_kb = rest
                .split_whitespace()
                .next()
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0);
        } else if let Some(rest) = line.strip_prefix("MemAvailable:") {
            avail_kb = rest
                .split_whitespace()
                .next()
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0);
        }
    }
    if total_kb == 0 {
        return "未知".into();
    }
    format!(
        "总计 {} MB / 可用 {} MB",
        total_kb / 1024,
        avail_kb / 1024
    )
}

async fn collect_system(data_dir: &str) -> DiagnosticSection {
    let mut lines = vec![
        format!("- 启动器版本: {}", env!("CARGO_PKG_VERSION")),
        format!("- 平台 / 架构: {} / {}", std::env::consts::OS, crate::java::get_device_arch()),
        format!("- 设备内存: {}", read_android_meminfo()),
        format!("- 应用数据目录: {}", data_dir),
    ];

    if let Ok(settings) = crate::settings::get_settings().await {
        lines.push(format!("- 全局游戏目录: {}", settings.data_dir));
        lines.push(format!(
            "- 全局内存模式: {}（上限 {} MB）",
            settings.memory_mode, settings.max_memory_mb
        ));
        lines.push(format!(
            "- 下载源: {} / 代理模式: {}",
            settings.mirror, settings.proxy_mode
        ));
    }

    DiagnosticSection {
        id: "system".into(),
        title: "系统与全局设置".into(),
        content: lines.join("\n"),
    }
}

async fn collect_java() -> DiagnosticSection {
    let content = match crate::java::MultiRTManager::get_runtimes().await {
        Ok(runtimes) if !runtimes.is_empty() => runtimes
            .into_iter()
            .map(|r| {
                format!(
                    "- {} (Java {}, {}): {}",
                    r.name, r.java_version, r.arch, r.path
                )
            })
            .collect::<Vec<_>>()
            .join("\n"),
        Ok(_) => "未扫描到已安装 Java 运行时（将使用内置或按需安装）".into(),
        Err(e) => format!("读取 Java 运行时列表失败: {e}"),
    };
    DiagnosticSection {
        id: "java".into(),
        title: "Java 运行时".into(),
        content,
    }
}

async fn collect_instance(instance_id: &str) -> DiagnosticSection {
    let Ok(inst) = crate::instances::get_instance(instance_id).await else {
        return DiagnosticSection {
            id: "instance".into(),
            title: "实例信息".into(),
            content: format!("无法读取实例 `{instance_id}`"),
        };
    };

    let mut lines = vec![
        format!("- 实例 ID / 名称: {} / {}", inst.id, inst.name),
        format!(
            "- 游戏版本 / 加载器: {} / {:?} ({})",
            inst.mc_version,
            inst.loader,
            inst.loader_version.as_deref().unwrap_or("无")
        ),
        format!(
            "- 实例渲染器: {}",
            inst.renderer.as_deref().unwrap_or("auto")
        ),
        format!(
            "- 实例内存: 模式={} / 上限={} MB",
            inst.memory_mode.as_deref().unwrap_or("跟随全局"),
            inst.max_memory_mb.map(|v| v.to_string()).unwrap_or_else(|| "自动".into())
        ),
        format!(
            "- 实例 Java 路径: {}",
            if inst.java_dir.trim().is_empty() {
                "跟随默认"
            } else {
                inst.java_dir.as_str()
            }
        ),
        format!(
            "- 内容统计: 模组 {} 个 / 资源包 {} 个 / 光影 {} 个",
            inst.mods.len(),
            inst.resource_packs.len(),
            inst.shaders.len()
        ),
    ];

    if !inst.mods.is_empty() {
        lines.push("- 已记录模组（前 40 个）:".into());
        for m in inst.mods.iter().take(40) {
            let state = if m.enabled { "启用" } else { "禁用" };
            let name = m.name.as_deref().unwrap_or(&m.filename);
            lines.push(format!("  - [{}] {} ({})", state, name, m.filename));
        }
    }

    DiagnosticSection {
        id: "instance".into(),
        title: "当前实例配置".into(),
        content: lines.join("\n"),
    }
}

/// 实例自检：关键文件是否齐全。
///
/// 桌面端对应 `实例自检` 一节。`instance_files::check_instance_files` 早就有了
/// （「补全游戏文件」功能的检查部分），但**一直没进诊断报告** —— 于是
/// 「为什么启动不了」这个最常见的问题，诊断报告里只有事后日志、没有事前体检。
async fn collect_instance_check(instance_id: &str) -> DiagnosticSection {
    let content = match crate::instance_files::check_instance_files(instance_id.to_string()).await {
        Ok(rep) => {
            let mut lines = vec![
                format!("- 关键文件: {}/{} 就绪", rep.ok, rep.total),
                format!("- 可启动: {}", if rep.can_launch { "是" } else { "否" }),
            ];
            if rep.missing.is_empty() {
                lines.push("- 未发现缺失项".into());
            } else {
                lines.push(format!("- 缺失项（{} 项，前 20 条）:", rep.missing.len()));
                for m in rep.missing.iter().take(20) {
                    let fixable = if m.fixable { "可补全" } else { "需手动处理" };
                    lines.push(format!("  - [{}] {}（{}）", m.kind, m.detail, fixable));
                }
            }
            if !rep.advice.trim().is_empty() {
                lines.push(format!("- 建议: {}", rep.advice));
            }
            lines.join("\n")
        }
        Err(e) => format!("- 自检失败: {e}"),
    };

    DiagnosticSection {
        id: "instance_check".into(),
        title: "实例自检".into(),
        content,
    }
}

/// 渲染后端与原生库。
///
/// 桌面端这一节叫「显卡」，收集 GPU 与驱动版本 —— 那套判据在手机上不成立
/// （没有独立显卡驱动）。安卓端真正的崩溃源是**渲染器 .so 缺失 / 加载失败**：
/// MobileGlues、GL4ES、LWJGL 之中缺一个就是 `UnsatisfiedLinkError` 直接闪退。
/// 所以这里报的是「本次用的哪个渲染器 / 推荐哪个 / natives 里有哪些 .so」。
async fn collect_renderer(data_dir: &str, instance_id: Option<&str>) -> DiagnosticSection {
    let mut lines: Vec<String> = Vec::new();

    if let Some(id) = instance_id {
        if let Ok(inst) = crate::instances::get_instance(id).await {
            lines.push(format!(
                "- 实例渲染器: {}",
                inst.renderer.as_deref().unwrap_or("auto")
            ));
            lines.push(format!("- MC 版本: {}", inst.mc_version));
        }
        match crate::renderer_health::check(id).await {
            Ok(Some(issue)) => {
                lines.push(format!(
                    "- ⚠ 最近一次启动疑似渲染器不匹配: 用了 {}，该版本推荐 {}",
                    issue.used_name, issue.recommended_name
                ));
                lines.push(format!("  - 原因: {}", issue.reason));
                for e in issue.evidence.iter().take(5) {
                    lines.push(format!("  - 证据: {e}"));
                }
            }
            Ok(None) => lines.push("- 最近一次启动未发现渲染器失败特征".into()),
            Err(e) => lines.push(format!("- 渲染器健康检查失败: {e}")),
        }
    }

    // natives 目录：APK 里的 .so 会被抽到 `<data>/natives`
    let natives = Path::new(data_dir).join("natives");
    lines.push(format!("- 原生库目录: {}", natives.display()));

    // 必带库：缺了任何一项都一定起不来，所以标 ❌ 是准确的告警。
    const REQUIRED: [(&str, &str); 3] = [
        ("liblwjgl.so", "LWJGL 核心"),
        ("liblwjgl_opengl.so", "LWJGL OpenGL 绑定"),
        ("libopenal.so", "OpenAL 音频"),
    ];
    // 渲染器：GL4ES 随包分发；MobileGlues 是**按需下载的插件**，没装是正常的
    // —— 把「未安装插件」报成「缺失」会让每个用 GL4ES 的用户都以为坏了。
    const RENDERERS: [(&str, &str, bool); 2] = [
        ("libgl4es_114.so", "GL4ES", true),
        ("libmobileglues.so", "MobileGlues", false),
    ];

    for (file, desc) in REQUIRED {
        let p = natives.join(file);
        match std::fs::metadata(&p) {
            Ok(meta) if meta.len() > 0 => {
                lines.push(format!("  - ✅ {}（{}）{} KB", file, desc, meta.len() / 1024))
            }
            Ok(_) => lines.push(format!("  - ⚠ {}（{}）文件为空", file, desc)),
            Err(_) => lines.push(format!("  - ❌ {}（{}）缺失", file, desc)),
        }
    }
    for (file, desc, bundled) in RENDERERS {
        let p = natives.join(file);
        match std::fs::metadata(&p) {
            Ok(meta) if meta.len() > 0 => {
                lines.push(format!("  - ✅ {}（{}）{} KB", file, desc, meta.len() / 1024))
            }
            Ok(_) => lines.push(format!("  - ⚠ {}（{}）文件为空", file, desc)),
            Err(_) if bundled => lines.push(format!("  - ❌ {}（{}）缺失", file, desc)),
            Err(_) => lines.push(format!(
                "  - ⬜ {}（{}）未安装：按需下载的插件，仅在使用该渲染器时需要",
                file, desc
            )),
        }
    }

    DiagnosticSection {
        id: "renderer".into(),
        title: "渲染后端".into(),
        content: lines.join("\n"),
    }
}

/// 网络与镜像：逐个探测下载源的可达性。
///
/// 只做 **TCP 443 连通 + 握手耗时**，不发 HTTP 请求：
///   · 诊断报告要快（用户是出问题时才点的），TLS 握手三次往返会拖到十几秒；
///   · 缺 API Key、被 CDN 拦 UA 这些情况会让 HTTP 状态码产生误判，
///     而「连不连得上」才是用户真正要知道的。
///
/// DNS 解析包含在内（`TcpStream::connect` 走 getaddrinfo）——
/// 国内最常见的故障就是 DNS 污染导致根本解析不出来。
async fn collect_network() -> DiagnosticSection {
    const TARGETS: [(&str, &str); 5] = [
        ("Mojang 元数据", "piston-meta.mojang.com"),
        ("Mojang 资源库", "libraries.minecraft.net"),
        ("BMCLAPI 镜像", "bmclapi2.bangbang93.com"),
        ("Modrinth CDN", "cdn.modrinth.com"),
        ("GitHub（JRE / 更新）", "github.com"),
    ];

    let mut lines: Vec<String> = Vec::new();
    if let Ok(settings) = crate::settings::get_settings().await {
        lines.push(format!("- 当前下载源: {}", settings.mirror));
        lines.push(format!("- 代理模式: {}", settings.proxy_mode));
    }

    // 并发探测：串行时「三个不通 + 两个通」最坏要 9 秒，而这个报告是
    // 弹窗里同步展示的，用户会以为卡死了。并发后最坏只等一个超时周期。
    let probes = TARGETS.iter().map(|(name, host)| async move {
        let addr = format!("{host}:443");
        let start = std::time::Instant::now();
        let result = tokio::time::timeout(
            std::time::Duration::from_secs(3),
            tokio::net::TcpStream::connect(&addr),
        )
        .await;
        let text = match result {
            Ok(Ok(_)) => format!("{} ms", start.elapsed().as_millis()),
            Ok(Err(e)) => format!("失败（{e}）"),
            Err(_) => "超时（>3s）".into(),
        };
        format!("- {name}（{host}）: {text}")
    });
    lines.extend(futures::future::join_all(probes).await);

    DiagnosticSection {
        id: "network".into(),
        title: "网络与镜像".into(),
        content: lines.join("\n"),
    }
}

async fn collect_crashes(instance_id: Option<&str>) -> Option<DiagnosticSection> {
    let id = instance_id?;
    let logs = crate::crash::list_crash_logs(id).await.ok()?;
    if logs.is_empty() {
        return Some(DiagnosticSection {
            id: "crashes".into(),
            title: "最近崩溃记录".into(),
            content: "暂无崩溃报告或 JVM 错误日志".into(),
        });
    }

    let mut lines = Vec::new();
    for entry in logs.iter().take(3) {
        let summary = match crate::crash::analyze_report(id, &entry.filename).await {
            Ok(d) => format!("{}（置信度 {}%）", d.title, d.confidence),
            Err(_) => "未分析".into(),
        };
        lines.push(format!(
            "- `{}` ({} bytes, {}) → {}",
            entry.filename, entry.size, entry.kind, summary
        ));
    }

    Some(DiagnosticSection {
        id: "crashes".into(),
        title: "最近崩溃记录".into(),
        content: lines.join("\n"),
    })
}

async fn collect_logs(data_dir: &str, instance_id: Option<&str>) -> Vec<DiagnosticSection> {
    let mut sections = Vec::new();
    let data = Path::new(data_dir);

    if let Some(err_tail) = tail_lines(&data.join("diagnostics/last-launch-error.txt"), 40) {
        sections.push(DiagnosticSection {
            id: "last_error".into(),
            title: "最近启动失败记录".into(),
            content: format!("```\n{err_tail}\n```"),
        });
    }

    if let Some(id) = instance_id {
        if let Some(launch_tail) = tail_lines(&data.join("logs").join(format!("launch-{id}.log")), 80) {
            sections.push(DiagnosticSection {
                id: "launch_log".into(),
                title: "启动器日志（尾部 80 行）".into(),
                content: format!("```\n{launch_tail}\n```"),
            });
        }
        if let Ok(inst_dir) = crate::settings::instance_dir(id).await {
            if let Some(latest_tail) = tail_lines(&inst_dir.join("logs/latest.log"), 80) {
                sections.push(DiagnosticSection {
                    id: "latest_log".into(),
                    title: "游戏 latest.log（尾部 80 行）".into(),
                    content: format!("```\n{latest_tail}\n```"),
                });
            }
        }
    }

    sections
}

fn render_markdown(generated_at: u64, sections: &[DiagnosticSection]) -> String {
    let mut out = format!("# QookiX Launcher 诊断报告\n\n生成时间戳: `{generated_at}`\n\n");
    for s in sections {
        out.push_str(&format!("## {}\n\n{}\n\n", s.title, s.content));
    }
    out
}

/// 采集当前设备、Java、实例与日志尾部信息并脱敏生成诊断报告。
pub async fn collect(instance_id: Option<String>) -> Result<DiagnosticReport, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    let clean_id = instance_id
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());

    if let Some(ref id) = clean_id {
        crate::fsutil::validate_id(id, "实例")?;
    }

    // 顺序对齐桌面端：系统 → 渲染后端（显卡）→ Java → 实例 → 自检 →
    // 网络 → 崩溃 → 日志。用户排查时的阅读顺序也是「环境 → 能不能跑 → 跑过没过」。
    let mut sections = vec![
        collect_system(&data_dir).await,
        collect_renderer(&data_dir, clean_id.as_deref()).await,
        collect_java().await,
    ];
    if let Some(ref id) = clean_id {
        sections.push(collect_instance(id).await);
        sections.push(collect_instance_check(id).await);
    }
    sections.push(collect_network().await);
    if let Some(crashes) = collect_crashes(clean_id.as_deref()).await {
        sections.push(crashes);
    }
    sections.extend(collect_logs(&data_dir, clean_id.as_deref()).await);

    let mut total_redacted = 0usize;
    for sec in &mut sections {
        let (clean, n) = redact_with_count(&sec.content);
        sec.content = clean;
        total_redacted += n;
    }

    let generated_at = chrono::Utc::now().timestamp().max(0) as u64;
    let markdown = render_markdown(generated_at, &sections);

    Ok(DiagnosticReport {
        generated_at,
        sections,
        markdown,
        redacted_count: total_redacted,
    })
}

async fn reports_dir() -> Result<PathBuf, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    Ok(Path::new(&data_dir).join("diagnostics").join("reports"))
}

fn valid_report_filename(name: &str) -> bool {
    crate::util::is_safe_filename(name)
        && name.starts_with("diag-")
        && name.ends_with(".md")
}

/// 保存诊断报告到本地历史目录（最多保留最近 20 份）。
pub async fn save_report(markdown: &str, generated_at: u64) -> Result<String, String> {
    let dir = reports_dir().await?;
    fs::create_dir_all(&dir)
        .await
        .map_err(|e| format!("创建诊断报告目录失败: {e}"))?;
    let filename = format!("diag-{}.md", generated_at);
    let path = dir.join(&filename);
    let (clean, _) = redact_with_count(markdown);
    fs::write(&path, clean)
        .await
        .map_err(|e| format!("保存诊断报告失败: {e}"))?;
    prune_reports(20).await;
    Ok(filename)
}

/// 列出已保存的历史诊断报告（按修改时间倒序）。
pub async fn list_reports() -> Result<Vec<DiagnosticReportEntry>, String> {
    let dir = reports_dir().await?;
    let mut out = Vec::new();
    if let Ok(mut rd) = fs::read_dir(&dir).await {
        while let Ok(Some(entry)) = rd.next_entry().await {
            let name = entry.file_name().to_string_lossy().to_string();
            if !valid_report_filename(&name) {
                continue;
            }
            if let Ok(meta) = fs::metadata(entry.path()).await {
                let modified = meta
                    .modified()
                    .ok()
                    .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                    .map(|d| d.as_secs())
                    .unwrap_or(0);
                out.push(DiagnosticReportEntry {
                    filename: name,
                    modified,
                    size: meta.len(),
                });
            }
        }
    }
    out.sort_by_key(|e| std::cmp::Reverse(e.modified));
    Ok(out)
}

/// 读取某份历史诊断报告原文。
pub async fn read_report(filename: &str) -> Result<String, String> {
    if !valid_report_filename(filename) {
        return Err("非法的诊断报告文件名".into());
    }
    let path = reports_dir().await?.join(filename);
    if !path.is_file() {
        return Err("诊断报告不存在".into());
    }
    fs::read_to_string(&path)
        .await
        .map_err(|e| format!("读取诊断报告失败: {e}"))
}

/// 删除某份历史诊断报告。
pub async fn delete_report(filename: &str) -> Result<(), String> {
    if !valid_report_filename(filename) {
        return Err("非法的诊断报告文件名".into());
    }
    let path = reports_dir().await?.join(filename);
    if !path.is_file() {
        return Err("诊断报告不存在".into());
    }
    fs::remove_file(&path)
        .await
        .map_err(|e| format!("删除诊断报告失败: {e}"))
}

/// 自动清理旧的诊断报告，保留最近 `keep` 份。
pub async fn prune_reports(keep: usize) {
    let Ok(list) = list_reports().await else {
        return;
    };
    if list.len() <= keep {
        return;
    }
    let Ok(dir) = reports_dir().await else {
        return;
    };
    for old in list.into_iter().skip(keep) {
        let _ = fs::remove_file(dir.join(old.filename)).await;
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn native_invoke_collect_diagnostics_does_not_panic() {
        let res = crate::commands::native_invoke("collect_diagnostics", r#"{"instanceId":null}"#);
        assert!(!res.contains("nativeInvoke panic"), "panicked: {res}");
    }
}
