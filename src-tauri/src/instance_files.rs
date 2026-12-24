//! 实例文件完整性检查（支撑 UI 的「补全游戏文件」功能）。
//!
//! # 背景
//!
//! 遇到过两个真实问题：
//! 1. 用户的 26.3 NeoForge 实例只有 `instance.json` + `options.txt`，
//!    界面显示「这里还是空的」、下载页没任务、启动直接黑屏 —— **完全没有补救入口**。
//! 2. `loader_version` 为空时（该游戏版本没有对应版本的加载器），
//!    依赖根本解析不出来，但界面不会告诉用户「是这个原因」。
//!
//! 所以这里提供一个**纯诊断**命令：不下载任何东西，只说清楚
//! 「缺什么、为什么缺、能不能补」。

use serde_json::Value;

/// 检查结果里的一项
#[derive(Debug, Clone, serde::Serialize)]
pub struct MissingItem {
    /// 机器可读的类别：version / libraries / assets / loader / runtime
    pub kind: String,
    /// 人类可读的中文说明
    pub detail: String,
    /// 是否能通过「补全游戏文件」修好
    pub fixable: bool,
}

#[derive(Debug, Clone, serde::Serialize)]
pub struct InstanceFileReport {
    /// 5 个关键项里完整了几个（0-5）
    pub ok: usize,
    pub total: usize,
    pub missing: Vec<MissingItem>,
    /// 缺文件时给用户的一句人话建议
    pub advice: String,
    /// 实例是否具备启动条件（关键项全齐）
    pub can_launch: bool,
}

async fn data_dir() -> Result<std::path::PathBuf, String> {
    let d = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    Ok(std::path::PathBuf::from(d))
}

/// 判断某个游戏版本的 json 是否已下载
fn version_json_present(dir: &std::path::Path, mc_version: &str) -> bool {
    dir.join("versions")
        .join(mc_version)
        .join("version.json")
        .exists()
        || dir
            .join("versions")
            .join(mc_version)
            .join(format!("{mc_version}.json"))
            .exists()
}

/// 数一个目录下的文件数（用于判断 assets/libraries 是否下过）
fn count_files(dir: &std::path::Path) -> usize {
    std::fs::read_dir(dir)
        .map(|rd| rd.flatten().count())
        .unwrap_or(0)
}

/// 按**资源索引**逐对象核对 assets，返回 `(缺失数, 索引里的总数)`；拿不到索引时返回 `None`。
///
/// 为什么不能只判"assets 目录里有没有东西"：26.3 的索引里有几千个对象，
/// 只下到几百个时浅判依旧报「完整」，用户要到启动游戏才崩在贴图加载
/// （`version.rs` 里记过同样的事故：5147 个对象静默漏了 199 个，报"安装完成"）。
/// 判据与下载侧一致（`version.rs` 的跳过逻辑）：**大小必须对得上**，
/// 因为进程被杀留下的半截文件同样不该算数。
fn count_missing_assets(data_dir: &std::path::Path, version_json: &std::path::Path) -> Option<(usize, usize)> {
    let text = std::fs::read_to_string(version_json).ok()?;
    let version: Value = serde_json::from_str(&text).ok()?;
    let index_id = version["assetIndex"]["id"].as_str()?.to_string();
    let index_text =
        std::fs::read_to_string(data_dir.join("assets/indexes").join(format!("{index_id}.json"))).ok()?;
    let index: Value = serde_json::from_str(&index_text).ok()?;
    let objects = index["objects"].as_object()?;

    let objects_dir = data_dir.join("assets/objects");
    let mut missing = 0usize;
    let mut total = 0usize;
    for obj in objects.values() {
        let Some(hash) = obj["hash"].as_str() else {
            continue;
        };
        // ⚠️ 分片目录取 hash 的前两个字节。`&hash[..2]` 在非 ASCII 的 hash
        // （损坏 / 被篡改的索引文件）上会切在 UTF-8 字符中间 → **直接 panic**，
        // 整个「补全游戏文件」命令崩掉且只留下一条无头无尾的日志。
        let Some(shard) = hash.get(..2) else {
            continue;
        };
        total += 1;
        let size = obj["size"].as_u64().unwrap_or(0);
        let path = objects_dir.join(shard).join(hash);
        let ok = std::fs::metadata(&path)
            .map(|m| if size > 0 { m.len() == size } else { m.len() > 0 })
            .unwrap_or(false);
        if !ok {
            missing += 1;
        }
    }
    Some((missing, total))
}

/// 检查一个实例缺哪些关键文件。
///
/// **只读，不下载** —— UI 用它决定要不要显示「补全游戏文件」按钮，
/// 以及告诉用户到底缺什么（避免「点了没反应」或「下完还是黑屏」）。
pub async fn check_instance_files(instance_id: String) -> Result<InstanceFileReport, String> {
    // 诊断：这个命令是启动前的必经一步，卡住会直接表现为「点启动没反应」。
    // 进来和出去各记一行，才能区分「根本没执行」和「执行了但没返回」。
    crate::util::log_line(&format!("[check] check_instance_files 开始: {instance_id}"));
    let result = check_instance_files_inner(instance_id.clone()).await;
    crate::util::log_line(&format!(
        "[check] check_instance_files 结束: {instance_id} → {}",
        if result.is_ok() { "ok" } else { "err" }
    ));
    result
}

async fn check_instance_files_inner(instance_id: String) -> Result<InstanceFileReport, String> {
    crate::fsutil::validate_id(&instance_id, "实例")?;
    let dir = data_dir().await?;
    let inst_dir = crate::settings::instance_dir(&instance_id)
        .await
        .map_err(|e| e.to_string())?;
    let json_path = inst_dir.join("instance.json");
    if !json_path.exists() {
        return Err("实例不存在".to_string());
    }
    let text = std::fs::read_to_string(&json_path).map_err(|e| e.to_string())?;
    let inst: Value = serde_json::from_str(&text).map_err(|e| e.to_string())?;
    let mc_version = inst["mc_version"]
        .as_str()
        .or_else(|| inst["mcVersion"].as_str())
        .unwrap_or("")
        .to_string();
    let loader = inst["loader"]
        .as_str()
        .unwrap_or("vanilla")
        .to_lowercase();
    let loader_version = inst["loader_version"]
        .as_str()
        .or_else(|| inst["loaderVersion"].as_str())
        .unwrap_or("")
        .to_string();

    let mut missing: Vec<MissingItem> = Vec::new();

    // 1) 版本 json 与核心 client jar
    if !version_json_present(&dir, &mc_version)
        || !crate::launch_compat::version_client_jar_present(&dir, &mc_version)
    {
        missing.push(MissingItem {
            kind: "version".into(),
            detail: format!("缺少 {mc_version} 的版本信息或核心 Jar"),
            fixable: true,
        });
    }

    // 2) libraries + 3) assets
    let version_json = dir.join("versions").join(&mc_version).join(format!("{mc_version}.json"));
    let (libs_missing, assets_probe) = {
        let (dir_c, vj_c) = (dir.clone(), version_json.clone());
        tokio::task::spawn_blocking(move || (
            crate::launch_compat::missing_version_libraries_from_json(&dir_c, &vj_c),
            count_missing_assets(&dir_c, &vj_c),
        )).await.unwrap_or((None, None))
    };
    if let Some(n) = libs_missing {
        if n > 0 {
            missing.push(MissingItem { kind: "libraries".into(), detail: format!("缺少 {n} 个游戏依赖库（libraries）"), fixable: true });
        }
    } else if count_files(&dir.join("libraries")) == 0 {
        missing.push(MissingItem { kind: "libraries".into(), detail: "缺少游戏依赖库（libraries）".into(), fixable: true });
    }
    match assets_probe {
        Some((missing_n, total_n)) if missing_n > 0 => missing.push(MissingItem {
            kind: "assets".into(),
            detail: format!("缺少游戏素材（assets）：{missing_n}/{total_n} 个资源对象没下全"),
            fixable: true,
        }),
        Some(_) => {}
        None if count_files(&dir.join("assets")) <= 1 => missing.push(MissingItem {
            kind: "assets".into(), detail: "缺少游戏素材（assets）".into(), fixable: true,
        }),
        None => {}
    }

    // 4) 加载器本体
    if loader != "vanilla" {
        if loader_version.is_empty() {
            // 这是「创建时就选不到版本」的情况，补全也救不回来 —— 单独提示
            let pretty = match loader.as_str() {
                "neoforge" => "NeoForge",
                "forge" => "Forge",
                "fabric" => "Fabric",
                other => other,
            };
            missing.push(MissingItem {
                kind: "loader".into(),
                detail: format!(
                    "{pretty} 版本号为空：{mc_version} 可能还没有对应的 {pretty} 版本，\
                     建议换一个游戏版本或先装原版"
                ),
                fixable: false,
            });
        } else {
            // 必须和 `browse::install_loader` 用同一份路径规则：
            // 早先这里查的是 `jars/<loader>-<版本>.jar`，而安装落盘在
            // `libraries/`，于是装完仍被判成「缺本体」。
            let jar = crate::browse::loader_jar_path(
                &dir.join("libraries"),
                &loader,
                &mc_version,
                &loader_version,
            );
            if !jar.exists() {
                missing.push(MissingItem {
                    kind: "loader".into(),
                    detail: format!("缺少 {loader} {loader_version} 本体"),
                    fixable: true,
                });
            } else if let Some(profile) = crate::loader_install::find_loader_profile_exact(
                &dir.join("versions"),
                &loader,
                &mc_version,
                Some(&loader_version),
            ) {
                // ⚠️ 2026-10-19 真机修（第二处不一致）：
                // profile 存在 ≠ 依赖齐全。`launch.rs` 会把 profile 声明的
                // 每个库都算进 classpath，缺一个就可能导致启动失败；
                // 而这里原来只查「jar 在不在 + profile 在不在」，
                // 于是界面显示「文件完整」，一点启动却因为缺库而失败。
                // 现在把 profile 的库也纳入检查。
                let (ok_paths, lib_missing) = crate::loader_install::profile_library_paths(
                    &profile,
                    &dir.join("libraries"),
                );
                if lib_missing > 0 {
                    missing.push(MissingItem {
                        kind: "loader".into(),
                        detail: format!(
                            "{loader} {loader_version} 的依赖库不全（已就绪 {} / 缺 {}）",
                            ok_paths.len(),
                            lib_missing
                        ),
                        fixable: true,
                    });
                }
            } else {
                // ⚠️ 2026-10-19 真机实测发现：只有 jar、没有 profile 时，
                // 这里判「文件完整」→ 启动时 `launch.rs` 又找不到 profile →
                // 直接回退原版，并打印「未找到加载器 profile，将以原版启动」。
                // 两处判定不一致，用户看到「不缺文件」却玩到原版 MC。
                //
                // 现在把 profile 也纳入检查：缺 profile 同样算可补全的缺失。
                missing.push(MissingItem {
                    kind: "loader".into(),
                    detail: format!(
                        "{loader} {loader_version} 已下载但尚未安装（缺少加载器配置）"
                    ),
                    fixable: true,
                });
            }
        }
    }

    // 5) Java 运行时（按版本精确检查对应主版本档位）
    let required_java = crate::servers::required_java_for_mc(&mc_version);
    if crate::java::MultiRTManager::get_compatible_runtime(required_java).await.ok().flatten().is_none() {
        missing.push(MissingItem { kind: "runtime".into(), detail: format!("缺少 Java {required_java} 运行环境"), fixable: true });
    }

    let total = 5;
    let ok = total - missing.len();
    // 不可修的项（loader 版本号为空）会直接导致启动失败，必须在 advice 里点出来
    let has_blocker = missing.iter().any(|m| !m.fixable);
    let advice = if missing.is_empty() {
        "文件完整，可以直接启动".to_string()
    } else if has_blocker {
        let blocked: Vec<String> = missing
            .iter()
            .filter(|m| !m.fixable)
            .map(|m| m.detail.clone())
            .collect();
        format!(
            "{}。这个问题「补全文件」解决不了，需要换一个游戏版本或加载器。",
            blocked.join("；")
        )
    } else if ok == 0 {
        "实例几乎是空的，点「补全游戏文件」重新下载一遍即可".to_string()
    } else {
        format!("缺 {} 项，点「补全游戏文件」补齐即可", missing.len())
    };

    Ok(InstanceFileReport {
        ok,
        total,
        can_launch: missing.is_empty(),
        missing,
        advice,
    })
}

/// 补全（下载）缺失文件。
///
/// 两步：
/// ① **游戏文件**（version.json / libraries / assets / loader）—— 直接复用
///    `browse::install_game`，它就是「下载游戏本体」的完整实现，不另写一套下载逻辑；
/// ② **Java 运行时** —— `install_game` **不含**这一步，而 `check_instance_files` 会把
///    「缺 Java 运行环境」也算成缺失项（判据是 `runtimes/` 为空）。
///
/// 少了 ② 的后果是真机实测踩到的：补全跑完（游戏文件其实都在，一个字节都没下）、
/// 检查依旧报「已就绪 4/5 · 缺 1 项」，用户永远补不上 —— 也就是「点了补全也补不全」。
/// 实现与服务器托管那条路对齐（见 `servers::ensure_server_jre`）。
pub async fn repair_instance_files(instance_id: String) -> Result<Value, String> {
    crate::fsutil::validate_id(&instance_id, "实例")?;

    // 补全前先清一遍 mods 里的残废文件（真机事故，见 `sanitize_mods_dir` 注释）
    if let Ok(inst_dir) = crate::settings::instance_game_dir(&instance_id).await {
        let (parts, corrupt) = sanitize_mods_dir(&inst_dir.join("mods"));
        if parts + corrupt > 0 {
            crate::util::log_line(&format!(
                "[mods] 清理半成品 {parts} 个、隔离损坏 jar {corrupt} 个"
            ));
        }
    }

    let game = crate::browse::install_game(&instance_id)
        .await
        .map_err(|e| format!("{e:#}"))?;
    let java = ensure_instance_java(&instance_id).await?;
    Ok(serde_json::json!({ "game": game, "java": java }))
}

/// 清理/隔离 mods 目录里的残废文件，返回 `(删掉的 .part 数, 隔离的损坏 jar 数)`。
///
/// ## 为什么需要（真机事故，1.21.1 NeoForge 一个模组都不加载）
///
/// 游戏日志：
/// ```text
/// [EARLYDISPLAY] ERROR DISPLAY
/// Failure details: An unexpected IO error occurred trying to setup the game directory
/// zip END header not found
/// ```
/// 而 `mods/` 里躺着下载中断留下的 `kotlinforforge-5.12.0-all.jar.part`、
/// `vivid_move-…jar.part`，以及可能被截断的 jar。FML 在 setup 阶段扫 mods 目录，
/// 遇到打不开的 zip **直接中止整个加载体系** → 表面上就是「mod 全都没加载」。
///
/// 处理原则：
///  - `.part`：**删掉**（它是半成品，下次补全会重下）；
///  - `*.jar` 末尾 64KB 里找不到 zip 结束签名 `PK\x05\x06` → **改名成 `.corrupt`**
///    （不直接删：留着证据；`.corrupt` 不会被 FML 当模组扫描）。
pub(crate) fn sanitize_mods_dir_public(mods: &std::path::Path) -> (usize, usize) {
    sanitize_mods_dir(mods)
}

fn sanitize_mods_dir(mods: &std::path::Path) -> (usize, usize) {
    let Ok(rd) = std::fs::read_dir(mods) else {
        return (0, 0);
    };
    let mut parts = 0usize;
    let mut corrupt = 0usize;
    for entry in rd.flatten() {
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let name = entry.file_name().to_string_lossy().to_string();
        if name.ends_with(".part") || name.ends_with(".part.tmp") {
            if std::fs::remove_file(&path).is_ok() {
                crate::util::log_line(&format!("[mods] 删除半成品 {name}"));
                parts += 1;
            }
            continue;
        }
        if name.to_lowercase().ends_with(".jar") && !zip_ends_ok(&path) {
            let bad = path.with_extension("jar.corrupt");
            if std::fs::rename(&path, &bad).is_ok() {
                crate::util::log_line(&format!("[mods] 隔离损坏 jar（zip 尾部缺失）：{name}"));
                corrupt += 1;
            }
        }
    }
    (parts, corrupt)
}

/// 粗略判断一个 zip/jar 是否完整：末尾 64KB 内必须出现 `PK\x05\x06`（EOCD）。
///
/// 不解析中央目录，只挡「下载被截断」这一类 —— 真机上 `zip END header not found`
/// 就是它，逐字节校验的代价在手机上不值得。
fn zip_ends_ok(path: &std::path::Path) -> bool {
    use std::io::{Read, Seek, SeekFrom};
    let Ok(mut f) = std::fs::File::open(path) else {
        return false;
    };
    let Ok(len) = f.metadata().map(|m| m.len()) else {
        return false;
    };
    let tail = len.min(64 * 1024);
    if f.seek(SeekFrom::Start(len - tail)).is_err() {
        return false;
    }
    let mut buf = vec![0u8; tail as usize];
    if f.read_exact(&mut buf).is_err() {
        return false;
    }
    buf.windows(4).any(|w| w == b"PK\x05\x06")
}

/// 确保该实例有可用的 Java 运行时；没有就下一个（8/17/21 约 27~30MB、25 约 38MB）。
pub(crate) async fn ensure_instance_java(instance_id: &str) -> Result<String, String> {
    use std::sync::atomic::Ordering;

    // ⚠️ 一个操作只能有**一个** `TaskCtx`：`TaskCtx::new` 会分配新的自增 task id
    // （`progress::next_task_id`），而前端的任务条目就是用这个 id 当 key 的。
    // 之前这里建了两个（开始一个、结束一个），前端那条任务永远等不到 done ——
    // 表现就是**进度条永久停在「正在下载 Java 运行时…」**（真机实测）。
    // 下面的 emit_install / emit_install_done 都复用同一个 ctx。
    let inst_dir = crate::settings::instance_dir(instance_id)
        .await
        .map_err(|e| e.to_string())?;
    let text = std::fs::read_to_string(inst_dir.join("instance.json")).map_err(|e| e.to_string())?;
    let inst: Value = serde_json::from_str(&text).map_err(|e| e.to_string())?;
    let mc_version = inst["mc_version"]
        .as_str()
        .or_else(|| inst["mcVersion"].as_str())
        .unwrap_or("")
        .to_string();
    let name = inst["name"].as_str().unwrap_or(instance_id).to_string();
    let required = crate::servers::required_java_for_mc(&mc_version);

    // 已装的能满足就直接用（离线也能走通这条，不会无谓联网）
    if let Ok(Some(rt)) = crate::java::MultiRTManager::get_compatible_runtime(required).await {
        crate::util::log_line(&format!("Java {required} 运行时已就绪：{}", rt.path));
        return Ok(rt.path);
    }

    // 21 的运行时随 APK 内置，能解压就不下载（GitHub 那条线国内实测 55KB/s）
    if let Some(p) = crate::jre_bundled::try_install(required).await { return Ok(p); }

    let arch = crate::java::get_device_arch();
    // 先确认这个版本**下得下来**：镜像表里没有对应包时要直说，
    // 不然用户会以为是自己没装。
    crate::java::resolve_download_url(required, arch).map_err(|e| {
        format!("{mc_version} 需要 Java {required}，但镜像里没有 {arch} 对应的包（{e}）")
    })?;

    crate::util::log_line(&format!("实例 {instance_id} 缺 Java {required} 运行时，开始下载（架构 {arch}）"));
    let ctx = crate::progress::TaskCtx::new(instance_id, &name, "Java 运行时");
    let mb = crate::java::download_size_mb(required, arch);
    crate::progress::emit_install(&ctx, "java", &format!("正在下载 Java {required} 运行时（约 {mb}MB）…"), 0, 1);
    // 每 5% 同时写日志 + 推 UI：JRE 下载慢，只进日志（用户看不到）会让界面停在
    // 「0 / 1」看起来像卡死 —— 这也是「下载这么慢」的直接观感来源。
    let last = std::sync::Arc::new(std::sync::atomic::AtomicI32::new(-100));
    let last_p = last.clone();
    let ui_ctx = ctx.clone();
    let installed = crate::java::JreManager::install(
        required,
        arch,
        move |p: f32| {
            let pct = (p * 100.0).round() as i32;
            if pct - last_p.load(Ordering::Relaxed) >= 5 {
                last_p.store(pct, Ordering::Relaxed);
                let msg = format!("正在下载 Java {required} 运行时 {pct}%");
                crate::util::log_line(&msg);
                crate::progress::emit_install(&ui_ctx, "java", &msg, pct.max(0) as usize, 100);
            }
        },
        |phase| crate::util::log_line(&format!("Java 运行时：{phase}")),
    )
    .await
    .map_err(|e| format!("下载 Java {required} 运行时失败：{e}"))?;

    if !crate::java::JREValidator::validate(&installed)
        .await
        .unwrap_or(false)
    {
        return Err(format!(
            "Java {required} 解压后找不到 libjli.so（可能下载不完整），请重试或换个网络"
        ));
    }
    crate::progress::emit_install_done(&ctx, true, &format!("Java {required} 已就绪"), 1, 1);
    crate::util::log_line(&format!(
        "Java {required} 运行时安装完成：{}",
        installed.path
    ));
    Ok(installed.path)
}

// ==================== 共享文件：占用统计与清理 ====================
//
// 游戏本体（`versions/` `libraries/` `assets/` `runtimes/`）是**全局共享**的，
// 不放在实例目录里 —— 好处是多个实例共用一份，坏处是用户完全看不见它：
//   - 「文件」页只显示实例目录，刚建的实例里只有一个 `instance.json`，
//     看着像"什么都没下"（真机反馈过）；
//   - 删掉实例**不会**回收这些文件，几百 MB 会一直留着。
// 下面三个命令分别解决："占了多少" / "能不能清" / "清掉"。

/// 递归统计目录字节数（读不到就记 0，不让统计本身报错）。
fn dir_bytes(path: &std::path::Path) -> u64 {
    let Ok(rd) = std::fs::read_dir(path) else {
        return 0;
    };
    let mut total = 0u64;
    for entry in rd.flatten() {
        let Ok(meta) = entry.metadata() else { continue };
        if meta.is_dir() {
            total += dir_bytes(&entry.path());
        } else {
            total += meta.len();
        }
    }
    total
}

/// 所有实例的 `(实例 id, MC 版本)`，用于判断"这套文件还有没有别人在用"。
/// 枚举 `实例名 → MC 版本`（入参是**已解析好的实例根目录**）。
/// ⚠️ 不能自己从 data_dir 拼：游戏目录改到外部存储后内部目录里一个实例都没有，
/// 界面就会显示「Java 8 · 0 B」「共 0 个实例在用这些共享文件」（真机走查 B-14）。
fn instances_versions(instances_root: &std::path::Path) -> Vec<(String, String)> {
    let mut out = Vec::new();
    let Ok(rd) = std::fs::read_dir(instances_root) else {
        return out;
    };
    for entry in rd.flatten() {
        let id = entry.file_name().to_string_lossy().to_string();
        let Ok(text) = std::fs::read_to_string(entry.path().join("instance.json")) else {
            continue;
        };
        let Ok(v) = serde_json::from_str::<Value>(&text) else {
            continue;
        };
        let mc = v["mc_version"]
            .as_str()
            .or_else(|| v["mcVersion"].as_str())
            .unwrap_or("")
            .to_string();
        out.push((id, mc));
    }
    out
}

/// 版本目录（`<data>/versions/<mc_version>`）；`mc_version` 不合法时返回 `None`。
///
/// `mc_version` 来自 `instance.json`（用户可手工编辑，整合包/导入也能写进去），
/// 而 `cleanup_instance_shared` 会**递归删除**这个目录。`mc_version` 为
/// `/sdcard/...`（`join` 遇到绝对路径会直接替换掉前半段）或 `".."` 时，
/// 一次「清理共享文件」就会删到版本目录之外 —— 所有拼接点统一走这里。
fn safe_version_dir(
    data_root: &std::path::Path,
    mc_version: &str,
) -> Option<std::path::PathBuf> {
    if crate::fsutil::validate_id(mc_version, "版本").is_err() {
        return None;
    }
    Some(data_root.join("versions").join(mc_version))
}

/// 共享文件占用：版本目录与 Java 运行时可归属到具体实例；`libraries/` `assets/`
/// 是跨版本共享池，只报总量（没法说"这 194MB 是某个实例的"）。
pub async fn shared_game_usage(instance_id: String) -> Result<Value, String> {
    crate::fsutil::validate_id(&instance_id, "实例")?;
    let dir = data_dir().await?;
    // 实例可能落在用户自定义的游戏目录（外部存储），必须走 instances_root()
    let inst_root = crate::settings::instances_root().await.map_err(|e| e.to_string())?;
    let all = instances_versions(&inst_root);
    let mc_version = all
        .iter()
        .find(|(id, _)| id == &instance_id)
        .map(|(_, mc)| mc.clone())
        .unwrap_or_default();
    let required = crate::servers::required_java_for_mc(&mc_version);
    Ok(serde_json::json!({
        "mcVersion": mc_version,
        "versionBytes": safe_version_dir(&dir, &mc_version)
            .as_deref()
            .map(dir_bytes)
            .unwrap_or(0),
        "javaVersion": required,
        "javaBytes": dir_bytes(&dir.join("runtimes").join(format!("JRE-{required}"))),
        "librariesBytes": dir_bytes(&dir.join("libraries")),
        "assetsBytes": dir_bytes(&dir.join("assets")),
        "instancesTotal": all.len(),
    }))
}

/// 删实例前先算：这套共享文件能不能顺带清掉。
/// 判据是"还有没有别的实例在用同一个 MC 版本 / 同一个 Java 大版本"。
pub async fn plan_instance_cleanup(instance_id: String) -> Result<Value, String> {
    crate::fsutil::validate_id(&instance_id, "实例")?;
    let dir = data_dir().await?;
    let inst_root = crate::settings::instances_root().await.map_err(|e| e.to_string())?;
    let all = instances_versions(&inst_root);
    let mc_version = all
        .iter()
        .find(|(id, _)| id == &instance_id)
        .map(|(_, mc)| mc.clone())
        .unwrap_or_default();
    let required = crate::servers::required_java_for_mc(&mc_version);
    let others_same_version = all
        .iter()
        .filter(|(id, mc)| id != &instance_id && !mc.is_empty() && mc == &mc_version)
        .count();
    let others_same_java = all
        .iter()
        .filter(|(id, mc)| {
            id != &instance_id
                && !mc.is_empty()
                && crate::servers::required_java_for_mc(mc) == required
        })
        .count();

    let version_bytes = safe_version_dir(&dir, &mc_version)
        .as_deref()
        .map(dir_bytes)
        .unwrap_or(0);
    let java_bytes = dir_bytes(&dir.join("runtimes").join(format!("JRE-{required}")));
    let can_version = others_same_version == 0 && version_bytes > 0;
    let can_java = others_same_java == 0 && java_bytes > 0;
    Ok(serde_json::json!({
        "mcVersion": mc_version,
        "javaVersion": required,
        "versionBytes": version_bytes,
        "javaBytes": java_bytes,
        // 只把"确定能清的"算进可释放空间，避免给用户一个虚高的数字
        "totalBytes": (if can_version { version_bytes } else { 0 })
            + (if can_java { java_bytes } else { 0 }),
        "othersSameVersion": others_same_version,
        "othersSameJava": others_same_java,
        "canCleanVersion": can_version,
        "canCleanJava": can_java,
    }))
}

/// 清掉该实例独占的共享文件（版本目录 / 没人再用的 JRE）。
/// 只删 plan 里判定为"没人用"的那些；删不动也不报错（最多是没释放空间）。
pub async fn cleanup_instance_shared(instance_id: String) -> Result<Value, String> {
    crate::fsutil::validate_id(&instance_id, "实例")?;
    let plan = plan_instance_cleanup(instance_id.clone()).await?;
    let dir = data_dir().await?;
    let mut freed = 0u64;

    if plan["canCleanVersion"].as_bool().unwrap_or(false) {
        let mc = plan["mcVersion"].as_str().unwrap_or("");
        // 只删「确实是 versions/ 下一层子目录」的目标（见 safe_version_dir）。
        if let Some(path) = safe_version_dir(&dir, mc) {
            let n = dir_bytes(&path);
            if std::fs::remove_dir_all(&path).is_ok() {
                freed += n;
                crate::util::log_line(&format!("清理共享文件：删除版本 {mc}（{} 字节）", n));
            }
        }
    }
    if plan["canCleanJava"].as_bool().unwrap_or(false) {
        let jv = plan["javaVersion"].as_i64().unwrap_or(0);
        if jv > 0 {
            let path = dir.join("runtimes").join(format!("JRE-{jv}"));
            let n = dir_bytes(&path);
            if std::fs::remove_dir_all(&path).is_ok() {
                freed += n;
                crate::util::log_line(&format!("清理共享文件：删除 JRE-{jv}（{} 字节）", n));
            }
        }
    }
    Ok(serde_json::json!({ "freedBytes": freed }))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// `versions/<mc_version>` 会被递归删除：非法版本号（绝对路径 / `..`）必须解析不出来。
    #[test]
    fn safe_version_dir_rejects_traversal() {
        let root = std::path::Path::new("/data/files");
        assert_eq!(
            safe_version_dir(root, "1.21.1"),
            Some(root.join("versions").join("1.21.1"))
        );
        for bad in ["", ".", "..", "/sdcard", "../../x", "a/b", "a\\b"] {
            assert!(safe_version_dir(root, bad).is_none(), "{bad:?} 不应通过");
        }
    }

    /// 损坏的 assets 索引里 hash 不是 ASCII 时，`&hash[..2]` 曾会切在 UTF-8 字符中间 panic。
    #[test]
    fn count_missing_assets_ignores_non_ascii_hash_without_panicking() {
        let dir = std::env::temp_dir().join("qookix_missing_assets_test");
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("versions/1.21.1")).unwrap();
        std::fs::create_dir_all(dir.join("assets/indexes")).unwrap();
        std::fs::write(
            dir.join("versions/1.21.1/1.21.1.json"),
            r#"{"assetIndex":{"id":"5"}}"#,
        )
        .unwrap();
        // "aé" 的第 2 个字节落在 'é' 中间；"ab" 是正常缺文件的对象。
        std::fs::write(
            dir.join("assets/indexes/5.json"),
            r#"{"objects":{"bad":{"hash":"aé","size":1},"ok":{"hash":"ab","size":2}}}"#,
        )
        .unwrap();

        let version_json = dir.join("versions/1.21.1/1.21.1.json");
        let (missing, total) = count_missing_assets(&dir, &version_json).unwrap();
        assert_eq!(total, 1, "非 ASCII 的 hash 应被跳过而不是 panic");
        assert_eq!(missing, 1);

        let _ = std::fs::remove_dir_all(&dir);
    }
}
