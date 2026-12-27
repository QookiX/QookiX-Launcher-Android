//! 崩溃日志：列出/读取/删除实例的崩溃报告（crash-reports/*.txt）与 JVM 错误日志
//! （hs_err_pid*.log），并使用规则引擎 + 堆栈反查做本地诊断分析。

use crate::models::{CrashCause, CrashDetail, CrashDiagnosis, CrashLogEntry};
use regex::Regex;
use std::path::PathBuf;
use std::sync::OnceLock;
use tokio::fs;

/// 游戏非零退出时记录崩溃报告（供 launch 流程调用）。
pub async fn report_crash(instance_id: &str, exit_code: i32) -> anyhow::Result<()> {
    crate::fsutil::validate_id(instance_id, "实例").map_err(|e| anyhow::anyhow!(e))?;
    let crash_dir = crate::settings::instance_game_dir(instance_id)
        .await?
        .join("crash-reports");
    fs::create_dir_all(&crash_dir).await?;

    let timestamp = chrono::Utc::now();
    let filename = format!("crash-launcher-{}.txt", timestamp.format("%Y-%m-%d_%H-%M-%S"));
    let crash_file = crash_dir.join(filename);

    let mut content = format!(
        "QookiX 启动器退出报告\n\
         ====================\n\
         时间: {}\n\
         实例: {}\n\
         退出码: {}\n\n\
         说明: 这是游戏进程退出时由启动器写入的记录。\n\
         如果这是崩溃，Minecraft 自身通常还会在同一目录下写一份 `crash-*.txt`，请一并查看。\n",
        timestamp.to_rfc3339(),
        instance_id,
        exit_code
    );

    let launch_log = crate::launch::read_instance_log(instance_id)
        .await
        .unwrap_or_default();
    if !launch_log.trim().is_empty() {
        let tail: String = {
            const MAX_LOG_CHARS: usize = 16_000;
            let text = launch_log.trim();
            if text.chars().count() > MAX_LOG_CHARS {
                let skip = text.chars().count() - MAX_LOG_CHARS;
                text.chars().skip(skip).collect()
            } else {
                text.to_string()
            }
        };
        content.push_str("\n===== 启动日志（尾部）=====\n");
        content.push_str(&crate::log_export::redact(&tail));
        content.push('\n');
    }

    // 诊断一次、两处复用：写进报告文件，同时推给前端。
    //
    // 以前这段在 `if !launch_log.is_empty()` 里面，没有启动日志的崩溃
    // 就完全不做分析（连弹窗都没有可展示的结论）。挪出来之后，
    // 「退出码非 0」这件事本身就足以给出一个兜底诊断。
    let diag = analyze_text(&content, Some(exit_code));
    if let Some(cause) = diag.causes.first() {
        content.push_str("\n===== 启动器诊断 =====\n");
        content.push_str(&format!("{}\n原因：{}\n建议：{}\n", cause.title, cause.reason, cause.advice));
    }

    fs::write(&crash_file, content).await?;

    let filename = crash_file
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or_default()
        .to_string();

    // 落盘一份诊断，等下次进启动器再消费。
    //
    // ⚠️ 为什么不能只靠 `launch://crash`：安卓端游戏 JVM 和启动器**同进程**。
    //   · 崩到进程被杀（FORTIFY abort / SIGSEGV）时，事件根本没机会送达；
    //   · 就算送达，GameGuard 把启动器拉回来的是**新进程**，内存里的状态也丢了。
    // 桌面端没这个问题（游戏是子进程，启动器一直活着），所以它的事件模型
    // 不能照搬到安卓。事件仍然发（同一进程内 UI 还活着时能立刻弹），
    // 但**权威来源是这个文件**。
    if let Some(dir) = crate::settings::data_dir_sync() {
        let body = serde_json::json!({
            "instanceId": instance_id,
            "filename": filename,
            "at": timestamp.to_rfc3339(),
            "diagnosis": diag,
        });
        let path = std::path::Path::new(&dir).join("last-crash-diagnosis.json");
        if let Err(e) = std::fs::write(&path, body.to_string()) {
            println!("[crash] 写崩溃诊断文件失败：{e}");
        }
        // 事件在写文件之后发：前端可能会根据 filename 去读原文，
        // 先发后写有概率读到半截文件。
        crate::progress::push("launch://crash", body);
    }
    Ok(())
}

/// 列出实例目录下的崩溃报告与 JVM 错误日志。
pub async fn list_crash_logs(instance_id: &str) -> Result<Vec<CrashLogEntry>, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    let inst_dir = crate::settings::instance_game_dir(instance_id)
        .await
        .map_err(|e| e.to_string())?;
    let mut out: Vec<CrashLogEntry> = Vec::new();

    let crash_dir = inst_dir.join("crash-reports");
    if let Ok(mut entries) = fs::read_dir(&crash_dir).await {
        while let Ok(Some(entry)) = entries.next_entry().await {
            let name = entry.file_name().to_string_lossy().to_string();
            if name.starts_with("crash-") && name.ends_with(".txt") {
                if let Ok(meta) = fs::metadata(entry.path()).await {
                    out.push(CrashLogEntry {
                        modified: meta
                            .modified()
                            .ok()
                            .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                            .map(|d| d.as_secs())
                            .unwrap_or(0),
                        size: meta.len(),
                        filename: name,
                        kind: "crash".into(),
                    });
                }
            }
        }
    }

    if let Ok(mut entries) = fs::read_dir(&inst_dir).await {
        while let Ok(Some(entry)) = entries.next_entry().await {
            let name = entry.file_name().to_string_lossy().to_string();
            if name.starts_with("hs_err_pid") && name.ends_with(".log") {
                if let Ok(meta) = fs::metadata(entry.path()).await {
                    out.push(CrashLogEntry {
                        modified: meta
                            .modified()
                            .ok()
                            .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                            .map(|d| d.as_secs())
                            .unwrap_or(0),
                        size: meta.len(),
                        filename: name,
                        kind: "jvm".into(),
                    });
                }
            }
        }
    }

    out.sort_by_key(|e| std::cmp::Reverse(e.modified));
    Ok(out)
}

/// 解析崩溃报告路径（crash-reports 下的 crash-*.txt 或实例根下的 hs_err_pid*.log）。
async fn resolve_report_path(instance_id: &str, filename: &str) -> Result<PathBuf, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    crate::fsutil::validate_name(filename)?;
    if !crate::util::is_safe_filename(filename) {
        return Err("非法的文件名".into());
    }
    let inst_dir = crate::settings::instance_game_dir(instance_id)
        .await
        .map_err(|e| e.to_string())?;
    let path = if filename.starts_with("crash-") {
        inst_dir.join("crash-reports").join(filename)
    } else if filename.starts_with("hs_err_pid") {
        inst_dir.join(filename)
    } else {
        return Err("不支持的崩溃报告文件名".into());
    };
    if !path.is_file() {
        return Err("崩溃报告文件不存在".into());
    }
    Ok(path)
}

/// 读取崩溃报告原文。
pub async fn get_report_content(instance_id: &str, filename: &str) -> Result<String, String> {
    let path = resolve_report_path(instance_id, filename).await?;
    fs::read_to_string(&path)
        .await
        .map_err(|e| format!("读取崩溃报告失败: {e}"))
}

/// 删除单个崩溃报告或 JVM 错误日志。
pub async fn delete_crash_log(instance_id: &str, filename: &str) -> Result<(), String> {
    let path = resolve_report_path(instance_id, filename).await?;
    fs::remove_file(&path)
        .await
        .map_err(|e| format!("删除崩溃报告失败: {e}"))
}

/// 对崩溃报告文件做规则化诊断。
pub async fn analyze_report(instance_id: &str, filename: &str) -> Result<CrashDiagnosis, String> {
    let content = get_report_content(instance_id, filename).await?;
    let mut d = analyze_text(&content, None);
    d.crash_report = Some(filename.to_string());
    Ok(d)
}

// ---------------------------------------------------------------------------
// 规则集
// ---------------------------------------------------------------------------

struct RuleSpec {
    id: &'static str,
    severity: &'static str,
    title: &'static str,
    reason: &'static str,
    advice: &'static str,
    pattern: &'static str,
    confidence: u32,
}

const RULE_SPECS: &[RuleSpec] = &[
    // ---------------------------------------------------------------- 调试崩溃
    RuleSpec {
        id: "debug_crash",
        severity: "unknown",
        title: "手动触发的调试崩溃",
        reason: "这是你在游戏中手动触发的调试崩溃，游戏本身没有问题。",
        advice: "游戏运行正常，无需任何修复。",
        pattern: r"Manually triggered debug crash",
        confidence: 100,
    },
    // ---------------------------------------------------------------- 安卓渲染与权限专属
    RuleSpec {
        id: "android_renderer_so_missing",
        severity: "gl",
        title: "渲染器原生库加载失败：{name}",
        reason: "Android 动态链接器无法加载渲染器或图形库 {name}，通常因缺少插件、渲染器与当前游戏/光影不兼容或 ABI 不匹配。",
        advice: "请前往「设置 → 插件」确认已安装对应渲染器插件，或在「设置 → 渲染器」切换为内置渲染器（如 MobileGlues / GL4ES）后重试。",
        pattern: r"(?i)UnsatisfiedLinkError:\s*(?:dlopen failed:\s*)?(?P<name>[^\n]*(?:libmobileglues|libgl4es|libzink|libvulkan|libGLES|libEGL|liblwjgl)[^\n]*)",
        confidence: 92,
    },
    RuleSpec {
        id: "android_storage_permission",
        severity: "jvm",
        title: "存储访问权限受限",
        reason: "游戏或启动器在读写存储目录时被系统拒绝（Permission denied / EACCES）。",
        advice: "请前往「设置 → 存储」授予「所有文件访问」权限，或将游戏目录切换回默认私有目录后重试。",
        pattern: r"(?i)(?:Permission denied|EACCES|Operation not permitted)[^\n]*(?:/storage/emulated|/sdcard|Android/data)",
        confidence: 88,
    },
    RuleSpec {
        id: "android_glsl_shader_error",
        severity: "gl",
        title: "着色器编译失败（GLSL）",
        reason: "移动 GPU 驱动或当前 OpenGL 转换后端无法编译该光影/核心着色器。",
        advice: "请关闭或更换轻量光影包，或在「设置 → 渲染器」中尝试其他兼容度更高的渲染后端（如 MobileGlues）。",
        pattern: r"(?i)Shader compilation failed|Error compiling (?:vertex|fragment) shader|GLSL[^\n]*error",
        confidence: 80,
    },
    // ---------------------------------------------------------------- 模组：确定
    RuleSpec {
        id: "mod_crash_forge",
        severity: "mod",
        title: "模组 {name} 导致游戏崩溃",
        reason: "模组 {name}（{id}）在加载/初始化阶段抛出异常，导致游戏终止。",
        advice: "请尝试禁用或更新模组 {name}（{id}）后重新启动游戏。若它需要前置模组，请一并检查前置是否安装齐全。",
        pattern: r"LoaderExceptionModCrash: Caught exception from (?P<name>[^\n(]+?)\s*\((?P<id>[^)]+)\)",
        confidence: 95,
    },
    RuleSpec {
        id: "mod_crash_generic",
        severity: "mod",
        title: "模组 {name} 导致游戏崩溃",
        reason: "游戏在加载模组 {name} 时抛出了未捕获的异常。",
        advice: "请尝试禁用或更新该模组后重新启动游戏；若不确定是哪个，可按最近安装顺序逐个禁用排查。",
        pattern: r"Caught exception from (?P<name>[^\n]+)",
        confidence: 84,
    },
    RuleSpec {
        id: "mod_bootstrap_failed",
        severity: "mod",
        title: "模组 {id} 初始化失败",
        reason: "Forge 在创建模组 {id} 的实例时失败。",
        advice: "请更新模组 {id} 到与当前 Forge / 游戏版本匹配的版本，或先将其从模组列表中移除。",
        pattern: r"Failed to create mod instance\. ModID: (?P<id>[^,\s]+)",
        confidence: 90,
    },
    RuleSpec {
        id: "entrypoint_base_lib_missing",
        severity: "lwjgl",
        title: "基础依赖库缺失，导致模组 {id} 启动失败",
        reason: "模组 {id} 的入口点执行时找不到类 {class}（被抑制的 NoClassDefFoundError）。",
        advice: "根因不是模组本身：游戏缺少 LWJGL 等基础库文件（libraries 不完整），{id} 只是最先撞上它的那个模组。请在实例页点击「重新安装 / 修复游戏」按 SHA1 补齐依赖。",
        pattern: r"Could not execute entrypoint stage '[^']*' due to errors, provided by '(?P<id>[^']+)'(?: at '[^']*')?![\s\S]{0,1200}?NoClassDefFoundError: (?P<class>[\w/$.]+)",
        confidence: 94,
    },
    RuleSpec {
        id: "fabric_entrypoint",
        severity: "mod",
        title: "模组 {id} 的入口点执行失败",
        reason: "Fabric 在执行模组 {id} 提供的入口点（entrypoint）时出错。",
        advice: "请更新或移除模组 {id}，并确认它与当前 Fabric Loader / 游戏版本兼容。",
        pattern: r"Could not execute entrypoint stage '[^']*' due to errors, provided by '(?P<id>[^']+)'(?: at '[^']*')?!",
        confidence: 92,
    },
    RuleSpec {
        id: "mod_config",
        severity: "mod",
        title: "模组 {id} 的配置文件损坏",
        reason: "模组 {id} 在读取配置文件 {file} 时失败。",
        advice: "请在实例文件管理中删除配置文件 {file}（游戏会在下次启动时重新生成默认配置），然后重新启动游戏。",
        pattern: r"Failed loading config file (?P<file>\S+) of type \S+ for modid (?P<id>\S+)",
        confidence: 90,
    },
    RuleSpec {
        id: "mod_mixin_apply",
        severity: "mod",
        title: "模组 {id} 注入（Mixin）失败",
        reason: "模组 {id} 的 Mixin 注入失败，通常意味着它与其他模组或当前环境不兼容。",
        advice: "请更新或移除模组 {id}。这类错误在混用优化类模组（OptiFine / Sodium 等）时很常见。",
        pattern: r"Mixin apply for mod (?P<id>\S+) failed",
        confidence: 88,
    },
    RuleSpec {
        id: "mod_mixin_from",
        severity: "mod",
        title: "模组 {id} 注入（Mixin）失败",
        reason: "来自模组 {id} 的 Mixin 在应用时失败。",
        advice: "请更新或移除模组 {id}，并确认它支持当前的游戏与加载器版本。",
        pattern: r"from mod (?P<id>[^./\s]+)\] from",
        confidence: 78,
    },
    RuleSpec {
        id: "mod_mixin_generic",
        severity: "mod",
        title: "模组注入（Mixin）失败",
        reason: "部分模组的 Mixin 注入失败，通常是模组之间或模组与环境不兼容。",
        advice: "请逐个禁用最近安装/更新过的模组来定位问题。优化类模组（OptiFine、Sodium、Performant 等）最常引发此类崩溃。",
        pattern: r"(?i)Mixin (?:prepare|apply) failed |MixinApplyError|MixinTransformerError|mixin\.injection\.throwables\.",
        confidence: 72,
    },
    RuleSpec {
        id: "mixinbootstrap_missing",
        severity: "mod",
        title: "缺少 MixinBootstrap",
        reason: "日志显示缺少 org.spongepowered.asm.launch.MixinTweaker，Mixin 引导未安装。",
        advice: "请安装 MixinBootstrap，或重新安装/更新 Forge 与模组加载器。",
        pattern: r"ClassNotFoundException: org\.spongepowered\.asm\.launch\.MixinTweaker",
        confidence: 86,
    },
    // ---------------------------------------------------------------- 模组：重复 / 依赖
    RuleSpec {
        id: "duplicate_mod_named",
        severity: "mod",
        title: "模组重复安装：{name}",
        reason: "同一个模组被安装了多次。",
        advice: "请在模组管理或文件管理中删除重复的模组文件，确保每个模组只保留一份。",
        pattern: r"Found a duplicate mod (?P<name>[^\n]+)",
        confidence: 88,
    },
    RuleSpec {
        id: "duplicate_mod",
        severity: "mod",
        title: "模组重复安装",
        reason: "检测到重复的模组文件（DuplicateModsFoundException / Found duplicate mods）。",
        advice: "请检查 mods 目录，删除重复的模组文件后重启游戏。注意某些模组可能同时存在 Forge 与 Fabric 两个版本。",
        pattern: r"(?i)DuplicateModsFoundException|Found duplicate mods|ModResolutionException: Duplicate",
        confidence: 84,
    },
    RuleSpec {
        id: "jpms_duplicate_neoforge",
        severity: "mod",
        title: "重复模块：{src}",
        reason: "模块 {src} 与加载器本体同时提供了 neoforge 模块，通常是某个模组的 alpha/beta 版本打包了重复的 neoforge 库。",
        advice: "把提供 {src} 的模组换成正式版（release）或更新版本；不要删除 neoforge 本体。",
        pattern: r"ResolutionException: Module (?P<src>[^\s]+) reads more than one module named neoforge",
        confidence: 92,
    },
    RuleSpec {
        id: "mod_resolution_missing",
        severity: "mod",
        title: "缺少前置模组：{dst}",
        reason: "模组 {src} 依赖 {dst}，但没有找到它。",
        advice: "请安装 {dst} 后再启动游戏。可在「浏览」页搜索该名称，并注意选择与游戏版本匹配的版本。",
        pattern: r"ModResolutionException: Could not find required mod: (?P<src>[^\n]+?) requires (?P<dst>[^\n]+)",
        confidence: 90,
    },
    RuleSpec {
        id: "mod_resolution_conflict",
        severity: "mod",
        title: "模组冲突：{a} 与 {b}",
        reason: "模组 {a} 与 {b} 互相冲突，无法同时加载。",
        advice: "请二选一保留（或更新到互相兼容的版本），然后重新启动游戏。",
        pattern: r"ModResolutionException: Found conflicting mods: (?P<a>[^\n]+?) conflicts with (?P<b>[^\n]+)",
        confidence: 90,
    },
    RuleSpec {
        id: "forge_missing_deps",
        severity: "mod",
        title: "缺少模组的必需依赖",
        reason: "Forge 报告以下依赖不满足：{deps}",
        advice: "请安装上述依赖模组（注意版本需与当前游戏版本一致），然后重新启动游戏。",
        pattern: r"Missing or unsupported mandatory dependencies:(?P<deps>(?:[\r\n]+\t[^\n]*)+)",
        confidence: 90,
    },
    RuleSpec {
        id: "fabric_incompatible",
        severity: "mod",
        title: "Fabric 检测到模组不兼容",
        reason: "Fabric 阻止了游戏启动：{reason}",
        advice: "请根据上面的提示处理冲突的模组（通常是版本不匹配或缺少前置）。",
        pattern: r"Incompatible mods found!(?P<reason>[\s\S]{0,600}?)(?:[\r\n]+\tat )",
        confidence: 86,
    },
    RuleSpec {
        id: "fabric_formatted",
        severity: "mod",
        title: "Fabric 加载器阻止了启动",
        reason: "Fabric Loader 抛出了 FormattedException，通常意味着模组版本不匹配或缺少前置。",
        advice: "请查看原文或环境摘要中 Fabric 给出的提示，安装缺失的前置或更新版本不符的模组。",
        pattern: r"(?i)net\.fabricmc\.loader\.impl\.FormattedException|Some of your mods are incompatible with the game or each other",
        confidence: 76,
    },
    RuleSpec {
        id: "forge_mod_block",
        severity: "mod",
        title: "模组 {id} 加载失败",
        reason: "Forge 在加载 {id}（{file}）时报错：{reason}",
        advice: "请根据上面的提示处理模组 {id}：通常是缺少它要求的前置模组，或前置版本不够新。安装/更新对应前置后重新启动游戏。",
        pattern: r"-- MOD (?P<id>[^\s]+) --[\s\S]{0,400}?Mod File:\s*(?P<file>[^\n]+)[\s\S]{0,400}?Failure message:\s*(?P<reason>[^\n]+)",
        confidence: 90,
    },
    RuleSpec {
        id: "forge_failure_message",
        severity: "mod",
        title: "加载器给出的错误：{reason}",
        reason: "Forge 在加载某个模组文件时失败。",
        advice: "请根据上面的错误信息处理对应模组（多为版本不匹配或文件损坏）。",
        pattern: r"\s*Failure message:\s*(?P<reason>[^\n]+)",
        confidence: 70,
    },
    RuleSpec {
        id: "javaagent_failed",
        severity: "jvm",
        title: "Java Agent（-javaagent）加载失败",
        reason: "JVM 无法加载启动参数中指定的 Java Agent。",
        advice: "请检查实例设置或全局设置里的 JVM 参数，删除或修正无效的 -javaagent 配置。",
        pattern: r"processing of -javaagent failed|Error opening zip file or JAR manifest missing|ClassNotFoundException: [\w.\-]*[Aa]gent",
        confidence: 85,
    },
    // ---------------------------------------------------------------- 模组：环境类
    RuleSpec {
        id: "mod_files_decompressed",
        severity: "mod",
        title: "Mod 文件被解压",
        reason: "mods 目录里存在被解压成文件夹的 Mod，Forge 拒绝继续加载。",
        advice: "请在文件管理中删除 mods 目录中已解压的 Mod 文件夹，确保每个 Mod 都是完整的 .jar 文件。",
        pattern: r"(?i)The directories below appear to be extracted jar files|Extracted mod jars found, loading will NOT continue",
        confidence: 92,
    },
    RuleSpec {
        id: "mod_name_invalid",
        severity: "mod",
        title: "Mod 文件名包含非法字符",
        reason: "某个 Mod 的文件名（多为中文或特殊符号）导致 Forge 无法为它生成合法的模块名。",
        advice: "请在文件管理中把该 Mod 的文件名改成只包含英文字母、数字、减号和下划线，然后重新启动游戏。",
        pattern: r"Invalid module name: '[^']*' is not a Java identifier",
        confidence: 86,
    },
    RuleSpec {
        id: "too_many_mods",
        severity: "mod",
        title: "模组过多，超出 ID 上限",
        reason: "安装的模组数量超出了旧版 Forge 的方块/物品 ID 上限。",
        advice: "请安装 JEID 等 ID 扩展修复模组，或减少部分大型模组。",
        pattern: r"(?i)maximum id range exceeded",
        confidence: 80,
    },
    RuleSpec {
        id: "night_config",
        severity: "mod",
        title: "Night Config 解析失败",
        reason: "Night Config（Forge 的配置库）读取配置文件时数据不足，通常是配置文件损坏。",
        advice: "请在文件管理中删除出错模组对应的配置文件（config 目录下），或安装 Night Config Fixes 模组。",
        pattern: r"com\.electronwill\.nightconfig\.core\.io\.ParsingException: Not enough data available",
        confidence: 86,
    },
    RuleSpec {
        id: "corrupt_jar",
        severity: "mod",
        title: "Jar 文件损坏",
        reason: "某个 Jar（多为 Mod 或游戏依赖）读取失败，文件可能下载不完整。",
        advice: "若是游戏库损坏，请在实例详情点「安装/修复游戏」；若是 Mod，请删除后重新下载。",
        pattern: r"(?i)java\.util\.zip\.ZipException|Invalid or corrupt jarfile|Caused by: java\.io\.IOException: The file appears corrupted",
        confidence: 72,
    },
    // ---------------------------------------------------------------- Java
    RuleSpec {
        id: "openj9",
        severity: "java_ver",
        title: "使用了不被支持的 OpenJ9 虚拟机",
        reason: "OpenJ9 不是 Minecraft 官方支持的 JVM，很多模组在它上面会崩溃。",
        advice: "请改用启动器内置的 HotSpot / OpenJDK 运行时。",
        pattern: r"(?i)Open J9 is not supported|OpenJ9 is incompatible|\.J9VMInternals\.",
        confidence: 90,
    },
    RuleSpec {
        id: "too_old_java",
        severity: "java_ver",
        title: "Java 版本过低：需要 Java {java}",
        reason: "有 class 文件是用更高版本的 Java 编译的，当前 Java 无法识别。",
        advice: "请确保使用 Java {java} 或更高版本的运行时（可在实例或设置中选择合适的 Java 运行环境）。",
        pattern: r"UnsupportedClassVersionError: [^\n]*? version (?P<major>\d+)\.0",
        confidence: 88,
    },
    RuleSpec {
        id: "need_jdk11",
        severity: "java_ver",
        title: "需要使用 Java 11",
        reason: "某些模组或加载器要求 Java 11 及以上版本。",
        advice: "请在实例或设置中改用 Java 11 或更高版本的运行时后重新启动游戏。",
        pattern: r"no such method: sun\.misc\.Unsafe\.defineAnonymousClass|The requested compatibility level JAVA_11 could not be set|has been compiled by a more recent version of the Java Runtime \(class file version 55\.0\)",
        confidence: 84,
    },
    RuleSpec {
        id: "java_too_high",
        severity: "java_ver",
        title: "Java 版本过高",
        reason: "当前 Java 版本过高，旧版游戏/Forge 与之不兼容。",
        advice: "请改用更低版本的 Java（如 Java 8 或 Java 11）运行旧版游戏。",
        pattern: r"Unable to make protected final java\.lang\.Class java\.lang\.ClassLoader\.defineClass|because module java\.base does not export|NoSuchFieldException: ucp|Unsupported class file major version|ClassNotFoundException: jdk\.nashorn\.api\.scripting|ClassNotFoundException: java\.lang\.invoke\.LambdaMetafactory",
        confidence: 82,
    },
    RuleSpec {
        id: "jdk_not_jre",
        severity: "java_ver",
        title: "使用了不兼容的 JDK 模块环境",
        reason: "日志显示 Java 9+ 模块系统类转换异常，部分旧版游戏与之不兼容。",
        advice: "请改用 JRE 8 或匹配版本的 Java 运行时。",
        pattern: r"ClassCastException: (?:java\.base/jdk|class jdk)",
        confidence: 80,
    },
    RuleSpec {
        id: "modlauncher8",
        severity: "java_ver",
        title: "低版本 Forge 与当前 Java 8 小版本不兼容",
        reason: "旧版 Forge（ModLauncher 8）在 Java 8u321+ 上会因签名校验 API 变更而崩溃。",
        advice: "请升级 Forge 到 36.2.26 或更高版本。",
        pattern: r"NoSuchMethodError: (?:'void )?sun\.security\.util\.ManifestEntryVerifier",
        confidence: 86,
    },
    RuleSpec {
        id: "java_param_invalid",
        severity: "jvm",
        title: "Java 启动参数有误",
        reason: "JVM 无法识别某个启动参数，或内存参数超出允许范围。",
        advice: "请检查实例或全局设置中的 JVM 参数与内存分配：删除无效参数，且最大内存不要超过手机可用内存。",
        pattern: r"Unrecognized option:|Unrecognized VM option|Invalid maximum heap size|Too small maximum heap",
        confidence: 78,
    },
    // ---------------------------------------------------------------- 内存
    RuleSpec {
        id: "out_of_memory",
        severity: "oom",
        title: "内存不足 (OutOfMemoryError)",
        reason: "Java 堆内存或设备可用内存耗尽，游戏无法继续分配内存。",
        advice: "请到「设置 → 游戏」或实例设置里适当调整最大内存（或使用自动分配并探测可用内存），并减少高清材质、光影和大型模组。",
        pattern: r"(?i)java\.lang\.OutOfMemoryError|There is insufficient memory for the Java Runtime Environment|The system is out of physical RAM or swap space|Out of Memory Error|Failed to allocate memory|native memory allocation \(mmap\) failed",
        confidence: 90,
    },
    RuleSpec {
        id: "java_32bit",
        severity: "jvm",
        title: "32 位进程内存空间受限",
        reason: "32 位架构最多只能保留约 1 GB 连续堆内存，无法满足高内存需求。",
        advice: "请降低最大内存分配至 1024 MB 以下，或在支持的设备上使用 64 位（arm64）版本。",
        pattern: r"Could not reserve enough space for 1048576KB object heap|Could not reserve enough space for [0-9]{6,}KB object heap",
        confidence: 82,
    },
    RuleSpec {
        id: "gl_out_of_memory",
        severity: "gl",
        title: "图形内存不足（GL_OUT_OF_MEMORY）",
        reason: "设备图形内存被耗尽，通常由过高分辨率的材质包、光影或过大视距导致。",
        advice: "请降低材质包分辨率、关闭光影或调低渲染距离，并适当减少 Java 堆内存以给图形留出空间。",
        pattern: r"(?i)GL_OUT_OF_MEMORY|Out of memory: allocated|org\.lwjgl\.opengl\.GLException: Out of memory",
        confidence: 76,
    },
    // ---------------------------------------------------------------- 图形 / 渲染器
    RuleSpec {
        id: "opengl_unsupported",
        severity: "gl",
        title: "当前渲染后端不支持所需的 OpenGL 特性",
        reason: "渲染后端报告不支持当前游戏或模组所需的 OpenGL 版本或扩展。",
        advice: "请在「设置 → 渲染器」或实例设置中切换渲染后端（如 MobileGlues / Zink / GL4ES）后重试。",
        pattern: r"(?i)The driver does not appear to support OpenGL|OpenGL is not supported|GLX: Failed to create context",
        confidence: 82,
    },
    RuleSpec {
        id: "graphics_driver",
        severity: "gl",
        title: "OpenGL 上下文 / 像素格式错误",
        reason: "OpenGL 上下文或像素格式创建失败，常见于渲染后端与当前游戏版本不兼容。",
        advice: "请在「设置 → 渲染器」尝试更换其他渲染器后重新启动游戏。",
        pattern: r"(?i)Pixel format not accelerated|Couldn't set pixel format|no matching pixel format|Failed to create GL context|GLFW error before init|net\.minecraftforge\.fml\.client\.SplashProgress|org\.lwjgl\.LWJGLException",
        confidence: 78,
    },
    RuleSpec {
        id: "gl_operation_failure",
        severity: "gl",
        title: "光影 / 材质包导致 OpenGL 错误",
        reason: "出现了 OpenGL 1282 无效操作错误，通常由光影、高清材质或渲染后端兼容问题触发。",
        advice: "请移除当前使用的光影/材质包或降低其分辨率，也可在设置中切换渲染器后重试。",
        pattern: r"1282: Invalid operation|Maybe try a lower ?resolution (?:resourcepack|texturepack)\?",
        confidence: 76,
    },
    // ---------------------------------------------------------------- 加载器 / 本体
    RuleSpec {
        id: "forge_incomplete",
        severity: "mod",
        title: "Forge 安装不完整",
        reason: "找不到 Forge 的启动目标或库文件，Forge 本体可能缺失/损坏。",
        advice: "请在实例详情页重新安装/修复游戏依赖，确保 libraries 目录完整。",
        pattern: r"Cannot find launch target fmlclient|Invalid paths argument, contained no existing paths|Failed to find Minecraft resource version|Could not find net/minecraft/client/Minecraft\.class in classloader",
        confidence: 86,
    },
    RuleSpec {
        id: "optifine_forge",
        severity: "mod",
        title: "OptiFine 与当前 Forge 版本不兼容",
        reason: "OptiFine 与 Forge 版本不匹配，导致类方法签名对不上。",
        advice: "请核对 OptiFine 与 Forge 的对应版本；在现代 MC 版本或手机端更推荐改用 Sodium / Embeddium 等替代优化模组。",
        pattern: r"NoSuchMethodError: (?:'void net\.minecraft\.client\.renderer\.texture\.SpriteContents|'java\.lang\.String com\.mojang\.blaze3d\.systems\.RenderSystem\.getBackendDescription|'void net\.minecraftforge\.client\.gui\.overlay\.ForgeGui\.renderSelectedItemName|'net\.minecraft\.network\.chat\.FormattedText net\.minecraft\.client\.gui\.Font\.ellipsize|'void net\.minecraft\.client\.renderer\.block\.model\.BakedQuad)",
        confidence: 88,
    },
    RuleSpec {
        id: "shaders_mod_conflict",
        severity: "mod",
        title: "Shaders Mod 与 OptiFine 冲突",
        reason: "Shaders Mod 与 OptiFine 同时安装，而 OptiFine 已内置光影功能。",
        advice: "请删除 Shaders Mod，只保留 OptiFine。",
        pattern: r"Shaders Mod detected\. Please remove it, OptiFine has built-in support for shaders\.",
        confidence: 90,
    },
    RuleSpec {
        id: "optifine_world",
        severity: "mod",
        title: "OptiFine 导致世界无法加载",
        reason: "该问题只在特定版本的 OptiFine 上出现，表现为进入世界时崩溃。",
        advice: "请更换 OptiFine 的版本，或暂时移除 OptiFine 改用其他优化模组。",
        pattern: r"NoSuchMethodError: net\.minecraft\.world\.server\.ChunkManager\$ProxyTicketManager\.shouldForceTicks",
        confidence: 76,
    },
    RuleSpec {
        id: "fabric_old_loader",
        severity: "mod",
        title: "Fabric Loader 版本过旧",
        reason: "缺少 FabricMixinTransformerProxy，说明 Fabric Loader 与 Mixin 版本不匹配。",
        advice: "请在实例设置或重新安装中更新 Fabric Loader 到最新版本。",
        pattern: r"NoClassDefFoundError: org/spongepowered/asm/mixin/transformer/FabricMixinTransformerProxy",
        confidence: 82,
    },
    RuleSpec {
        id: "lwjgl_missing",
        severity: "lwjgl",
        title: "本地库（LWJGL / OpenGL）加载失败",
        reason: "无法加载 LWJGL 等本地库，通常是游戏依赖缺失或与当前运行环境不匹配。",
        advice: "请在实例详情页点击「安装/修复游戏」补全依赖库，或检查「设置 → 渲染器 / 插件」。",
        pattern: r"(?i)UnsatisfiedLinkError: Failed to locate library: (?P<name>[^\n]+)|no lwjgl[\w.]* in java\.library\.path|No class found: org/lwjgl|Could not initialize class org\.lwjgl|NoClassDefFoundError: org/lwjgl",
        confidence: 84,
    },
    // ---------------------------------------------------------------- 文件 / 校验
    RuleSpec {
        id: "file_already_exists",
        severity: "mod",
        title: "文件已存在：{file}",
        reason: "某个模组在创建配置文件时发现同名文件/目录已存在。",
        advice: "请在文件管理中按路径删除已存在的同名文件或文件夹，然后重新启动游戏。",
        pattern: r"FileAlreadyExistsException: (?P<file>[^\n]+)",
        confidence: 82,
    },
    RuleSpec {
        id: "file_changed",
        severity: "mod",
        title: "文件校验失败",
        reason: "游戏或模组文件被修改过，签名/SHA1 校验不通过。",
        advice: "请勿手动修改游戏 Jar 或模组文件；建议在实例详情重新修复游戏文件与模组。",
        pattern: r"(?i)SHA1 digest error for (?P<file>[^\n]+)|signer information does not match signer information of other classes in the same package",
        confidence: 82,
    },
    // ---------------------------------------------------------------- JVM 致命错误
    RuleSpec {
        id: "jvm_fatal_error",
        severity: "jvm",
        title: "Java 虚拟机发生致命错误",
        reason: "JVM 底层崩溃并生成了 hs_err_pid 日志（非 Java 层异常）。",
        advice: "这通常与渲染器后端、内存超限或原生库兼容有关。请尝试在设置中切换渲染器、适当降低最大内存分配后重试。",
        pattern: r"# A fatal error has been detected by the Java Runtime Environment|SIGSEGV|EXCEPTION_ACCESS_VIOLATION",
        confidence: 60,
    },
    // ---------------------------------------------------------------- 世界内容
    RuleSpec {
        id: "entity_crash",
        severity: "mod",
        title: "实体 {type} 导致崩溃",
        reason: "游戏在渲染/更新实体 {type}（位置 {loc}）时崩溃。",
        advice: "若是特定实体导致，可在世界中移除它；若无法进入世界，可尝试使用存档备份回档。",
        pattern: r"Entity Type: (?P<type>[^\n]+)[\s\S]{0,800}?Entity's Exact location: (?P<loc>[^\n]+)",
        confidence: 70,
    },
    RuleSpec {
        id: "block_crash",
        severity: "mod",
        title: "方块 {type} 导致崩溃",
        reason: "游戏在渲染/更新方块 {type}（位置 {loc}）时崩溃。",
        advice: "可新建一个世界测试：若新世界正常，则是该方块导致，需要移除它或回档到之前的存档备份。",
        pattern: r"Block: (?P<type>[^\n]+)[\s\S]{0,800}?Block location: (?P<loc>[^\n]+)",
        confidence: 70,
    },
    // ---------------------------------------------------------------- 兜底异常类型
    RuleSpec {
        id: "no_such_method",
        severity: "mod",
        title: "方法缺失：{class}",
        reason: "找不到方法 {class}，通常由模组与游戏/其他模组版本不匹配导致。",
        advice: "请更新相关模组到与当前游戏版本匹配的版本。",
        pattern: r"NoSuchMethodError: (?P<class>[^\n]+)",
        confidence: 58,
    },
    RuleSpec {
        id: "no_class_def",
        severity: "mod",
        title: "类缺失：{class}",
        reason: "运行时找不到类 {class}，通常是缺少前置模组、模组版本不匹配或依赖库损坏。",
        advice: "请安装缺失的前置模组，更新相关模组，或在实例页重新修复游戏依赖库。",
        pattern: r"NoClassDefFoundError: (?P<class>[^\n]+)",
        confidence: 58,
    },
    RuleSpec {
        id: "illegal_access",
        severity: "mod",
        title: "非法访问：{class}",
        reason: "类 {class} 试图访问无权访问的类成员。",
        advice: "请更新相关模组；这类问题常见于旧模组搭配新版本 Java。",
        pattern: r"IllegalAccessError: tried to access class [^\n]+ from class (?P<class>[^\n]+)",
        confidence: 58,
    },
    RuleSpec {
        id: "stack_overflow",
        severity: "mod",
        title: "栈溢出（StackOverflowError）",
        reason: "出现了无限递归调用，常见于模组之间的互相调用循环。",
        advice: "请逐个禁用最近添加的模组来定位；也可能是某个模组的配置异常导致。",
        pattern: r"StackOverflowError",
        confidence: 62,
    },
];

struct CompiledRule {
    spec: &'static RuleSpec,
    re: Regex,
}

static COMPILED: OnceLock<Vec<CompiledRule>> = OnceLock::new();

fn rules() -> &'static [CompiledRule] {
    COMPILED
        .get_or_init(|| {
            RULE_SPECS
                .iter()
                .map(|spec| CompiledRule {
                    spec,
                    re: Regex::new(spec.pattern)
                        .unwrap_or_else(|_| Regex::new(r"[^\s\S]").unwrap()),
                })
                .collect()
        })
        .as_slice()
}

fn fill(tpl: &str, caps: &regex::Captures) -> String {
    let mut out = String::with_capacity(tpl.len());
    let mut rest = tpl;
    while let Some(start) = rest.find('{') {
        let (before, tail) = rest.split_at(start);
        out.push_str(before);
        match tail.find('}') {
            Some(end) => {
                let key = &tail[1..end];
                let value = match key {
                    "java" => caps
                        .name("major")
                        .and_then(|m| m.as_str().parse::<u32>().ok())
                        .map(|v| (v.saturating_sub(44)).to_string())
                        .unwrap_or_default(),
                    _ => caps
                        .name(key)
                        .map(|m| m.as_str().trim().to_string())
                        .unwrap_or_default(),
                };
                let value = value.split_whitespace().collect::<Vec<_>>().join(" ");
                out.push_str(&value);
                rest = &tail[end + 1..];
            }
            None => {
                out.push_str(tail);
                rest = "";
            }
        }
    }
    out.push_str(rest);
    out
}

const STACK_LIMIT: usize = 16;

const KEYWORD_BLACKLIST: &[&str] = &[
    "java", "javax", "sun", "jdk", "com", "org", "net", "io", "nio", "util", "lang", "reflect",
    "zip", "jar", "runtime", "internal", "invoke", "concurrent", "function", "stream", "regex",
    "math", "text", "time", "security", "awt", "image", "beans", "annotation", "crypto", "netty",
    "minecraft", "mojang", "client", "server", "world", "entity", "block", "item", "tile",
    "tileentity", "blockentity", "gui", "render", "renderer", "model", "texture", "font", "sound",
    "chunk", "biome", "biomes", "gen", "worldgen", "nbt", "network", "packet", "recipe", "advancement",
    "inventory", "particle", "physics", "pathfinding", "ai", "monster", "passive", "player", "screen",
    "loading", "resources", "shader", "glsl", "pipeline", "color", "storage", "level", "state",
    "datafixerupper", "fastutil", "unimi", "dsi", "oshi", "platform", "universal", "optifine",
    "fml", "forge", "minecraftforge", "neoforge", "neoforged", "cpw", "modlauncher", "launchwrapper",
    "objectweb", "asm", "event", "eventhandler", "handshake", "modapi", "kcauldron", "fabricmc",
    "fabric", "loader", "game", "knot", "launch", "mixin", "mixins", "spongepowered", "injection",
    "transformer", "transformers", "electronwill", "nightconfig", "mumfrey", "lwjgl", "glfw",
    "stb", "jemalloc", "natives", "library", "libraries", "bootstrap", "kotori", "modernui",
    "blaze3d", "opengl", "vulkan", "graphics", "sdl", "sdl3", "openal", "glfw3",
    "core", "common", "config", "compat", "api", "impl", "lib", "main", "mod", "mods", "helper",
    "util", "utils", "base", "fake", "fakes", "init", "preinit", "preload", "setup", "script",
    "scripts", "handler", "handlers", "events", "listener", "listeners", "manager",
    "registry", "registries", "content", "feature", "modules", "module", "service", "systems",
    "general", "machine", "external", "embedded", "override", "assist", "done", "load", "read",
    "file", "files", "pool", "task", "scheduler", "channel", "plugin", "integration",
    "engine", "top", "dev", "mcp", "srg", "repackage", "github", "gitlab", "microsoft", "google",
    "gson", "guava", "apache", "commons", "logging", "slf4j", "log4j", "jna", "jnidispatch",
];

struct Parsed {
    description: String,
    stacktrace: Vec<String>,
    details: Vec<CrashDetail>,
    mod_lines: Vec<String>,
    keywords: Vec<String>,
}

fn parse(text: &str) -> Parsed {
    let stacktrace = parse_stacktrace(text);
    let keywords = keywords_from_stacktrace(&stacktrace);
    Parsed {
        description: parse_description(text),
        stacktrace,
        details: parse_details(text),
        mod_lines: parse_mod_lines(text),
        keywords,
    }
}

fn parse_description(text: &str) -> String {
    for line in text.lines() {
        let s = line.trim();
        if let Some(v) = s.strip_prefix("Description:") {
            let v = v.trim().replace('\u{a0}', " ");
            if !v.is_empty() && !is_useless_description(&v) {
                return v;
            }
        }
    }
    for line in text.lines() {
        let s = line.trim();
        if s.is_empty() || s.starts_with("at ") || s.starts_with("--") {
            continue;
        }
        if (s.contains("Exception") || s.contains("Error")) && s.contains('.') && !s.starts_with('#') {
            return s.replace('\u{a0}', " ");
        }
    }
    String::new()
}

fn is_useless_description(v: &str) -> bool {
    let l = v.to_lowercase();
    l.contains("loading library")
        || l.contains("initializing game")
        || l.contains("exception in server tick loop")
        || l.contains("rendering screen")
        || l.contains("updating screen events")
        || l.contains("mouseclicked event handler")
}

fn parse_stacktrace(text: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut header_taken = false;
    for line in text.lines() {
        let s = line.trim_end();
        let st = s.trim_start();
        if st.starts_with("at ") {
            if out.len() >= STACK_LIMIT {
                break;
            }
            if !is_noise_frame(st) {
                out.push(st.to_string());
            }
        } else if !header_taken
            && !st.is_empty()
            && (st.contains("Exception") || st.contains("Error"))
            && st.contains('.')
            && !st.starts_with('#')
            && !st.starts_with("--")
        {
            out.push(st.to_string());
            header_taken = true;
        }
    }
    out
}

fn is_noise_frame(frame: &str) -> bool {
    frame.contains("sun.reflect.")
        || frame.contains("jdk.internal.reflect.")
        || frame.contains("java.lang.reflect.")
        || frame.contains("com.google.common.eventbus.")
        || frame.contains("java.base/")
        || frame.contains("net.minecraftforge.eventbus.")
        || frame.contains("java.util.concurrent.")
        || frame.contains("java.lang.Thread.run")
}

fn parse_details(text: &str) -> Vec<CrashDetail> {
    let lines: Vec<&str> = text.lines().collect();
    let start = match lines.iter().position(|l| l.contains("-- System Details --")) {
        Some(i) => i + 1,
        None => return Vec::new(),
    };
    let mut out: Vec<CrashDetail> = Vec::new();
    for line in &lines[start..] {
        let l = line.trim_end();
        if l.trim_start().starts_with("-- ") {
            break;
        }
        let Some(eq) = l.find(':') else { continue };
        let key = l[..eq].trim().trim_start_matches('\t').trim();
        let value = l[eq + 1..].trim();
        if key.is_empty()
            || value.is_empty()
            || key.len() > 40
            || key.contains("Mods")
            || key.contains("Mod List")
            || !key.chars().all(|c| c.is_ascii_alphanumeric() || c == ' ' || c == '-' || c == '/' || c == '(' || c == ')')
        {
            continue;
        }
        if out.iter().any(|d| d.key == key) {
            continue;
        }
        out.push(CrashDetail {
            key: key.to_string(),
            value: value.to_string(),
        });
        if out.len() >= 14 {
            break;
        }
    }

    let priority = [
        "Minecraft Version",
        "Minecraft Version ID",
        "Operating System",
        "Java Version",
        "Java VM Version",
        "Memory",
        "Graphics Card",
        "Processor",
        "Loaded Shaderpack",
        "Current Language",
        "Backend API",
        "Window System",
    ];
    out.sort_by_key(|d| {
        priority
            .iter()
            .position(|p| *p == d.key)
            .unwrap_or(priority.len())
    });

    out
}

fn parse_mod_lines(text: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut in_mod_section = false;
    for line in text.lines() {
        let l = line.trim_end();
        if l.contains("Mod File:") {
            out.push(l.trim_start().to_string());
        }
        if let Some(rest) = l.trim_start().strip_prefix("-- MOD ") {
            if let Some(name) = rest.strip_suffix(" --") {
                out.push(name.trim().to_string());
            }
        }
        if l.contains("Fabric Mods:") || l.contains("Mod List:") {
            in_mod_section = true;
            continue;
        }
        if in_mod_section {
            if l.trim_start().starts_with("-- ") || (!l.starts_with('\t') && !l.trim().is_empty()) {
                if !l.trim().is_empty() && !l.starts_with('\t') {
                    in_mod_section = false;
                    continue;
                }
            }
            let t = l.trim_start();
            if l.starts_with('\t') && t.contains(':') {
                out.push(t.to_string());
            }
        }
    }
    out
}

fn keywords_from_stacktrace(frames: &[String]) -> Vec<String> {
    let mut words: Vec<String> = Vec::new();
    for frame in frames {
        let method_part = frame.trim_start().strip_prefix("at ").unwrap_or(frame).split('(').next().unwrap_or("");
        // 剥掉 Java 9+ / Fabric knot// / ModLauncher 前缀，避免误判为模组关键词
        let method_part = method_part.rsplit('/').next().unwrap_or(method_part).replace('$', ".");
        let segments: Vec<&str> = method_part.split('.').collect();
        let pkg = &segments[..segments.len().saturating_sub(1)];
        for seg in pkg.iter().take(4) {
            let w = seg.trim();
            if w.len() <= 2 || w.starts_with("func_") || w.starts_with("m_") || w.starts_with("field_") {
                continue;
            }
            if KEYWORD_BLACKLIST.contains(&w.to_lowercase().as_str()) {
                continue;
            }
            if w.chars().next().map(|c| c.is_ascii_digit()).unwrap_or(false) {
                continue;
            }
            if !words.iter().any(|x| x == w) {
                words.push(w.to_string());
            }
        }
        if let (Some(s), Some(e)) = (frame.find('{'), frame.find('}')) {
            if s < e {
                for token in frame[s + 1..e].split(',') {
                    let t = token.trim();
                    if let Some(v) = t.strip_prefix("xf:") {
                        if !KEYWORD_BLACKLIST.contains(&v.to_lowercase().as_str())
                            && !words.iter().any(|x| x == v)
                        {
                            words.push(v.to_string());
                        }
                    }
                }
            }
        }
    }
    if words.len() > 10 {
        return Vec::new();
    }
    words
}

fn attribute_mods(keywords: &[String], mod_lines: &[String]) -> Vec<String> {
    let mut hits: Vec<String> = Vec::new();
    for kw in keywords {
        let kw = kw.to_lowercase().replace('_', "");
        if kw.len() < 3 {
            continue;
        }
        for line in mod_lines {
            let l = line.to_lowercase().replace('_', "");
            if !l.contains(&kw) {
                continue;
            }
            if l.contains("minecraft.jar") || l.contains(" forge-") || l.contains(" mixin-") || l.contains("fabricloader") {
                continue;
            }
            if let Some(name) = extract_mod_name(line) {
                if !hits.iter().any(|h| h == &name) {
                    hits.push(name);
                }
            }
            break;
        }
    }
    hits
}

fn extract_mod_name(line: &str) -> Option<String> {
    if line.contains("Mod File:") {
        let after = line.split_once("Mod File:")?.1.trim();
        let name = after
            .split(['/', '\\'])
            .last()
            .unwrap_or(after)
            .trim_end_matches([')', ']', ','])
            .trim()
            .to_string();
        if !name.is_empty() {
            return Some(name);
        }
    }
    if let Some((_, after)) = line.split_once(':') {
        let after = after.trim();
        let mut parts: Vec<&str> = after.split_whitespace().collect();
        if parts.len() > 1 {
            parts.pop();
        }
        let name = parts.join(" ").trim().to_string();
        if !name.is_empty() && name != "-" {
            return Some(name);
        }
    }
    let trimmed = line.trim();
    if !trimmed.is_empty() && !trimmed.contains(':') {
        return Some(trimmed.to_string());
    }
    None
}

fn named_mods(text: &str, rule_id: &str) -> Vec<String> {
    let patterns: &[&str] = match rule_id {
        "mod_crash_forge" => &[r"Caught exception from (?P<v>[^\n(]+?)\s*\((?P<i>[^)]+)\)"],
        "mod_crash_generic" => &[r"Caught exception from (?P<v>[^\n]+)"],
        "mod_bootstrap_failed" => &[r"Failed to create mod instance\. ModID: (?P<v>[^,\s]+)"],
        "fabric_entrypoint" | "entrypoint_base_lib_missing" => &[r"provided by '(?P<v>[^']+)'"],
        "mod_config" => &[r"for modid (?P<v>\S+)"],
        "mod_mixin_apply" => &[r"Mixin apply for mod (?P<v>\S+) failed"],
        "mod_mixin_from" => &[r"from mod (?P<v>[^./\s]+)\] from"],
        "forge_mod_block" => &[r"-- MOD (?P<v>[^\s]+) --"],
        _ => &[],
    };
    let mut out: Vec<String> = Vec::new();
    for p in patterns {
        if let Ok(re) = Regex::new(p) {
            for caps in re.captures_iter(text) {
                if let Some(v) = caps.name("v") {
                    let v = v.as_str().trim().trim_end_matches('.').to_string();
                    if !v.is_empty() && !out.contains(&v) {
                        out.push(v);
                    }
                }
                if let Some(i) = caps.name("i") {
                    let i = i.as_str().trim().to_string();
                    if !i.is_empty() && !out.contains(&i) {
                        out.push(i);
                    }
                }
            }
        }
    }
    out
}

fn hs_err_details(text: &str) -> Vec<CrashDetail> {
    let mut out = Vec::new();
    if !text.contains("hs_err_pid") && !text.contains("# A fatal error has been detected") {
        return out;
    }
    for line in text.lines() {
        let l = line.trim();
        if let Some(v) = l.strip_prefix("Problematic frame:") {
            out.push(CrashDetail {
                key: "问题帧".into(),
                value: v.trim().to_string(),
            });
        }
        if l.contains("-Xmx") {
            if let Some(pos) = l.find("-Xmx") {
                let rest: String = l[pos..].chars().take_while(|c| !c.is_whitespace()).collect();
                out.push(CrashDetail {
                    key: "最大内存参数".into(),
                    value: rest,
                });
            }
        }
    }
    out.truncate(4);
    out
}

/// 纯文本诊断引擎：正则规则集 + 模组归因 + 堆栈反查两级兜底。
pub fn analyze_text(text: &str, exit_code: Option<i32>) -> CrashDiagnosis {
    let parsed = parse(text);

    let mut causes: Vec<CrashCause> = Vec::new();
    for rule in rules() {
        if let Some(caps) = rule.re.captures(text) {
            let m = caps.get(0).map(|m| m.as_str()).unwrap_or("");
            let evidence: String = m.chars().take(240).collect();
            causes.push(CrashCause {
                id: rule.spec.id.to_string(),
                severity: rule.spec.severity.to_string(),
                title: fill(rule.spec.title, &caps),
                reason: fill(rule.spec.reason, &caps),
                advice: fill(rule.spec.advice, &caps),
                evidence,
                confidence: rule.spec.confidence,
            });
        }
    }

    let mut affected: Vec<String> = Vec::new();
    for c in &causes {
        for name in named_mods(text, c.id.as_str()) {
            if !affected.iter().any(|a| a == &name) {
                affected.push(name);
            }
        }
    }
    if affected.is_empty() {
        affected = attribute_mods(&parsed.keywords, &parsed.mod_lines);
    }
    let redundant: Vec<String> = affected
        .iter()
        .filter(|a| affected.iter().any(|b| b != *a && b.contains(a.as_str())))
        .cloned()
        .collect();
    affected.retain(|a| !redundant.contains(a));

    let has_solid_answer = causes.iter().any(|c| c.confidence >= 70);
    if !has_solid_answer {
        if !affected.is_empty() {
            let list = affected.join("、");
            causes.push(CrashCause {
                id: "suspect_mod".into(),
                severity: "mod".into(),
                title: "怀疑是这些模组导致的".into(),
                reason: format!("堆栈信息中出现了与 {} 相关的调用，它可能就是崩溃的元凶。", list),
                advice: format!(
                    "请尝试依次禁用 {}，每禁用一个就启动一次游戏观察是否恢复，以此定位问题模组。",
                    list
                ),
                evidence: parsed.keywords.join(", "),
                confidence: 50,
            });
        } else if !parsed.keywords.is_empty() {
            let list = parsed.keywords.join("、");
            causes.push(CrashCause {
                id: "suspect_keyword".into(),
                severity: "mod".into(),
                title: "未能定位模组，但发现可疑关键词".into(),
                reason: format!("堆栈中出现了关键词 {}，它们通常来自某个模组。", list),
                advice: "如果你知道这些关键词对应哪个模组，可以尝试禁用它；也可以查看下方堆栈与原始报告获取更多线索。".into(),
                evidence: list,
                confidence: 25,
            });
        }
    }

    let mut uniq: Vec<CrashCause> = Vec::new();
    for c in causes {
        if !uniq.iter().any(|u| u.id == c.id) {
            uniq.push(c);
        }
    }
    uniq.sort_by(|a, b| b.confidence.cmp(&a.confidence));
    uniq.truncate(6);

    let (severity, title, reason, advice, confidence) = if let Some(best) = uniq.first() {
        (
            best.severity.clone(),
            best.title.clone(),
            best.reason.clone(),
            best.advice.clone(),
            best.confidence,
        )
    } else {
        (
            "unknown".into(),
            "未能定位崩溃原因".into(),
            "内置规则库没有匹配到已知问题，这可能是个例或较新的崩溃。".into(),
            "建议按以下顺序排查：① 切换渲染器后端或更换 Java 运行时；② 降低内存分配与材质/光影规格；③ 逐个禁用最近安装的模组。若仍无法解决，可使用 AI 诊断或导出诊断报告求助。".into(),
            0,
        )
    };

    let mut details = parsed.details;
    for extra in hs_err_details(text) {
        if !details.iter().any(|d| d.key == extra.key) {
            details.push(extra);
        }
    }

    CrashDiagnosis {
        severity,
        title,
        reason,
        advice,
        excerpt: parsed.description,
        exit_code,
        crash_report: None,
        affected_mods: affected,
        causes: uniq,
        stacktrace: parsed.stacktrace,
        details,
        confidence,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn all_rules_compile() {
        for spec in RULE_SPECS {
            Regex::new(spec.pattern)
                .unwrap_or_else(|e| panic!("规则 {} 的正则非法: {}", spec.id, e));
        }
    }

    #[test]
    fn diagnose_missing_mod() {
        let txt = "ModResolutionException: Could not find required mod: sodium requires fabric-api\n";
        let d = analyze_text(txt, Some(1));
        assert_eq!(d.causes[0].id, "mod_resolution_missing");
        assert!(d.title.contains("fabric-api"));
    }

    #[test]
    fn diagnose_android_renderer_so() {
        let txt = "java.lang.UnsatisfiedLinkError: dlopen failed: library \"libmobileglues.so\" not found";
        let d = analyze_text(txt, Some(1));
        assert_eq!(d.causes[0].id, "android_renderer_so_missing");
        assert_eq!(d.severity, "gl");
    }

    #[test]
    fn diagnose_suspect_mod_fallback() {
        let txt = "java.lang.RuntimeException: boom\n\tat com.example.coolmod.Main.tick(Main.java:10)\n-- System Details --\n\tFabric Mods:\n\t\tcoolmod : Cool Mod 1.0.0\n";
        let d = analyze_text(txt, Some(1));
        assert_eq!(d.causes[0].id, "suspect_mod");
        assert!(d.affected_mods.iter().any(|m| m.contains("Cool Mod")));
    }
}
