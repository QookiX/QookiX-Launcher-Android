use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::sync::OnceLock;
use tokio::fs;
use anyhow::{Context, Result};
use crate::models::*;
use crate::version::MinecraftVersion;
use crate::java::{MultiRTManager, JreManager, JREValidator, get_device_arch};
use crate::natives::NativesExtractor;
use crate::jvm_launcher::JvmLauncher;

static GAME_STATUS: OnceLock<Mutex<GameStatus>> = OnceLock::new();

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct QuickPlayTarget {
    pub instance_id: String,
    pub world: Option<String>,
    pub server: Option<String>,
}

static PENDING_QUICK_PLAY: OnceLock<Mutex<Option<QuickPlayTarget>>> = OnceLock::new();

pub fn set_pending_quick_play(instance_id: &str, world: Option<String>, server: Option<String>) {
    let world = world.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
    let server = server.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
    let slot = PENDING_QUICK_PLAY.get_or_init(|| Mutex::new(None));
    if let Ok(mut guard) = slot.lock() {
        *guard = if world.is_some() || server.is_some() {
            Some(QuickPlayTarget {
                instance_id: instance_id.to_string(),
                world,
                server,
            })
        } else {
            None
        };
    }
}

fn take_pending_quick_play(instance_id: &str) -> Option<QuickPlayTarget> {
    let slot = PENDING_QUICK_PLAY.get_or_init(|| Mutex::new(None));
    let mut guard = slot.lock().ok()?;
    let matched = guard.as_ref().map(|t| t.instance_id == instance_id).unwrap_or(false);
    if matched { guard.take() } else { None }
}

fn supports_quick_play(mc_version: &str) -> bool {
    let mut parts = mc_version.split(|c: char| !c.is_ascii_digit()).filter(|s| !s.is_empty());
    let Some(major) = parts.next().and_then(|s| s.parse::<u32>().ok()) else { return false };
    let minor = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(0);
    major > 1 || (major == 1 && minor >= 20)
}

/// 本次启动的时间戳（epoch 秒），用来判断「起来没几秒就退出」。
///
/// ⚠️ 2026-11-07：真机上 1.21.11 点启动后 JVM 窗口都出来了，2 秒后进程
/// 静默退出（没有 tombstone、没有报错），`GameGuard` 又把启动器拉回来 ——
/// 用户只看到「闪一下」，完全不知道发生了什么。这里记下起点，退出时
/// 只要跑得够短就写一个失败标记，下次进启动器时弹出来（含日志路径）。
static LAUNCH_STARTED_AT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// 短于这个秒数就当成「没真正玩起来」。
const EARLY_EXIT_SECS: u64 = 20;

fn now_epoch_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn init_statics() {
    GAME_STATUS.get_or_init(|| Mutex::new(GameStatus {
        is_running: false,
        instance_id: None,
        pid: None,
        exit_code: None,
        error: None,
    }));
}

pub async fn launch_game(instance_id: &str, account: Option<&Account>) -> Result<GameStatus> {
    // ⚠️ 排查「-6 双启动」：launch_game 每次进入都在日志留痕。
    // 正常情况一次点击只有一条；出现两条 = 上层有两个触发源。
    crate::util::log_line(&format!("[launcher] === launch_game 被调用 instance={instance_id} pid={}", std::process::id()));
    crate::fsutil::validate_id(instance_id, "实例").map_err(|e| anyhow::anyhow!(e))?;
    init_statics();

    {
        let mut status = crate::util::cell_lock(&GAME_STATUS).unwrap();
        if status.is_running {
            return Err(anyhow::anyhow!("GAME_ALREADY_RUNNING"));
        }
        status.is_running = true;
        status.instance_id = Some(instance_id.to_string());
        status.pid = None;
        status.exit_code = None;
        status.error = None;
    }
    // 领一个启动代际（审计 B11）：后面的关键节点会回来看号还是不是自己的。
    //
    // ⚠️ 必须放在 `GAME_ALREADY_RUNNING` 判断**之后**：以前它在函数第一行，于是
    // 「双击启动」时第二次调用先 `begin()` 再被拦住返回 GAME_ALREADY_RUNNING，
    // 而它已经把**正在跑的那一次**的代际顶掉了 —— 真正的那次启动在中途
    // `ensure()` 失败、报「启动已取消」，用户看到的是「点一下直接启动失败」。
    let gen = crate::launch_gen::begin();
    // 前端靠 launch://state 显示「运行中」并提供「关闭所有实例」
    crate::progress::emit_launch_state(instance_id, "running", 0, None);

    // 记录游戏启动前的工作目录，游戏退出后恢复（见下面的 chdir）

    let mut previous_dir: Option<std::path::PathBuf> = None;

    
    // 版本号要带到**闭包外面**：退出后写「启动失败」标记时 instance 已经出作用域了
    let mut mc_version_for_log = String::new();

    let launch_result = async {
        let data_dir = crate::settings::get_data_dir().await?;
        let instance_dir = crate::settings::instance_dir(instance_id).await?;

        let instance_file = instance_dir.join("instance.json");
        let content = fs::read_to_string(&instance_file).await
            .context("Failed to read instance")?;

        let instance: MinecraftProfile = serde_json::from_str(&content)
            .map_err(|e| anyhow::anyhow!("INSTANCE_CONFIG_CORRUPT: {}", e))?;
        mc_version_for_log = instance.mc_version.clone();

        // 空实例兜底：没装游戏文件就启动，JVM 找不到 client jar 会直接失败 ——
        // 现象是「黑屏 / 秒退」，日志里只有 LWJGL 报错，用户完全看不出是没装。
        if !crate::version::is_version_installed(&instance.mc_version).await {
            return Err(anyhow::anyhow!("INSTANCE_NOT_INSTALLED"));
        }

        let version_info = crate::version::get_version_info(&instance.mc_version).await?;

        let required_java = JREValidator::get_required_version(&version_info).await?;

        crate::progress::emit_launch_progress(
            &format!("正在检查 Java {required_java} 运行时…"),
            20.0,
        );
        let raw_settings = crate::settings::load_raw_settings_sync();
        let mut runtime = match crate::launch_compat::resolve_custom_java_runtime(
            Some(&instance.java_dir),
            raw_text(&raw_settings, &["java_path", "javaPath"]).as_deref(),
            required_java,
        ) {
            Some(rt) => Some(rt),
            None => MultiRTManager::get_compatible_runtime(required_java).await?,
        };
        if runtime.is_none() && crate::jre_bundled::try_install(required_java).await.is_some() {
            runtime = MultiRTManager::get_compatible_runtime(required_java).await?;
        }
        let runtime = match runtime {
            Some(r) => r,
            None => {
                // 先确认这个 Java 版本到底**下得下来**：新版 Minecraft 会要求更新的 Java
                // （例如 26.3 要求 Java 25），而镜像表里没有的版本会一路抛到界面，
                // 用户只看到 `JRE_ARCH_UNSUPPORTED: no JRE for Java 25 on arm64-v8a` 这种内部错误。
                if crate::java::resolve_download_url(required_java, get_device_arch()).is_err() {
                    let supported = crate::java::supported_java_versions()
                        .iter()
                        .map(|v| v.to_string())
                        .collect::<Vec<_>>()
                        .join(" / ");
                    return Err(anyhow::anyhow!(
                        "JAVA_VERSION_UNSUPPORTED: 该版本需要 Java {}，而启动器目前只支持 Java {}。\n\
                         可以在「设置 → 游戏内 → Java 路径」里手动指定一个已安装的 Java {}，\
                         或先在设置里改用其它游戏版本（如 1.20.x / 1.21.x）。",
                        required_java,
                        supported,
                        required_java
                    ));
                }
                tracing::info!("No compatible JRE found, downloading Java {} for {}", required_java, get_device_arch());
                // 体积按镜像表实际 size 显示（8/17/21 约 27~30MB、25 约 38MB），不再写死 27MB。
                let mb = crate::java::download_size_mb(required_java, get_device_arch());
                crate::progress::emit_launch_progress(
                    &format!("未找到 Java {required_java}，正在下载运行时（约 {mb}MB）…"),
                    25.0,
                );
                // JRE 下载很慢，必须把百分比报给悬浮启动卡片，否则用户以为没反应。
                // `install()` 把整体进度分成两段：下载 0..0.7、解压 0.7..1.0，
                // 这里统一映射到启动流程的 25%..65%。
                let last_pct = std::sync::Arc::new(std::sync::atomic::AtomicI32::new(-100));
                let last_pct_for_phase = last_pct.clone();
                JreManager::install(
                    required_java,
                    get_device_arch(),
                    move |p: f32| {
                        let pct = 25.0 + p as f64 * 40.0;
                        let as_int = pct as i32;
                        if as_int - last_pct.load(std::sync::atomic::Ordering::Relaxed) >= 2 {
                            last_pct.store(as_int, std::sync::atomic::Ordering::Relaxed);
                            // 文案用阶段中性的说法：这个回调在「下载中」和
                            // 「解压刚结束（install 收尾报 100%）」两个时刻都会触发，
                            // 写死「正在下载」会在解压阶段显示成假信息。
                            crate::progress::emit_launch_progress("正在准备 Java 运行时…", pct);
                        }
                    },
                    move |phase: &str| {
                        // 解压这几十秒里没有任何百分比可报，至少把文案换对，
                        // 否则用户会以为还卡在下载。
                        last_pct_for_phase.store(63, std::sync::atomic::Ordering::Relaxed);
                        crate::progress::emit_launch_progress(phase, 63.0);
                    },
                )
                .await?
            }
        };

        crate::launch_gen::ensure(&gen)?;
        if !JREValidator::validate(&runtime).await? {
            return Err(anyhow::anyhow!(
                "JRE 校验失败（{}）：{} 下找不到 libjli.so/libjvm.so",
                runtime.name,
                runtime.path
            ));
        }

        let libraries_dir = Path::new(&data_dir).join("libraries");
        let natives_cache_dir = Path::new(&data_dir)
            .join("cache")
            .join("natives")
            .join(instance_id);

        crate::progress::emit_launch_progress("正在解压运行库…", 70.0);
        let natives_dir = NativesExtractor::extract(&libraries_dir, get_device_arch(), &natives_cache_dir).await?;

        // ⚠️ 2026-10-20 真机修：把 MC 自带（且已经解压到缓存里的）LWJGL 原生库删掉。
        //
        // `natives.rs::get_blacklist` 只能挡住**新解压**；之前版本解出来的
        // 官方 3.3.3 `liblwjgl*.so` 会留在 `<data>/natives` 里继续参与加载。
        // 与随包 Pojav 版（配合 `lwjgl-glfw-classes.jar` 的 3.4.0 类）混在一起，
        // 就是那句 `Incompatible Java and native library versions detected`，
        // 紧接着 `GLFW.<clinit>` → `NoClassDefFoundError` → Minecraft has crashed。
        //
        // 每次启动顺手清理一遍（都是小文件，开销可忽略）；删不掉也不影响启动。
        #[cfg(target_os = "android")]
        {
            const LWJGL_SOS: &[&str] = &[
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_openal.so",
                "liblwjgl_stb.so",
                "liblwjgl_tinyfd.so",
                "liblwjgl_nanovg.so",
                "liblwjgl_shaderc.so",
                "liblwjgl_spvc.so",
                "liblwjgl_spng.so",
                "liblwjgl_vma.so",
                "liblwjgl_vulkan.so",
                "liblwjgl_freetype.so",
                "liblwjgl_sdl.so",
            ];
            let mut cleaned = 0usize;
            for name in LWJGL_SOS {
                let p = natives_dir.join(name);
                if p.exists() && std::fs::remove_file(&p).is_ok() {
                    cleaned += 1;
                }
            }
            if cleaned > 0 {
                println!("[launcher] 已清理 {cleaned} 个旧版 LWJGL 原生库（避免版本冲突）");
            }
        }

        // 安卓端真正的基础原生库（liblwjgl / libgl4es / libopenal …）随 APK 分发。
        // 新版本安卓默认不从 APK 解出 .so，这里解析出（必要时从 APK 抽取）一个
        // 能让 JVM `System.loadLibrary` 成功的目录。
        #[cfg(target_os = "android")]
        let apk_native_dir = crate::android_env::resolve_native_lib_dir(&data_dir)
            .await
            .map_err(|e| anyhow::anyhow!("安卓原生库准备失败：{e}"))?;

        // 游戏内 DNS：安卓没有 /etc/resolv.conf，JRE 补丁靠 -Dext.net.resolvPath
        // 读这份文件（不写的话 mod 版本检查之类全部 DNS 超时）。失败不挡启动。
        #[cfg(target_os = "android")]
        if let Err(e) = crate::android_env::ensure_resolv_conf(&data_dir) {
            tracing::warn!("[launcher] resolv.conf 写出失败（游戏内 DNS 将不可用）：{e}");
        }

        // MC 26.3 起清单里是 `org.lwjgl:lwjgl:3.4.3`（窗口层换成 SDL3）——
        // 这时必须换成 3.4.1 组件集，否则 org.lwjgl.sdl 整个包缺失。
        let use_lwjgl341 = needs_lwjgl341(&version_info);
        if use_lwjgl341 {
            tracing::info!("[launcher] 版本要求 LWJGL ≥3.4.1，启用 SDL3 组件集");
        }
        crate::launch_gen::ensure(&gen)?;
        let vendor = load_vendor_jars(&data_dir, runtime.java_version, use_lwjgl341).await?;

        crate::launch_gen::ensure(&gen)?;
        let mut classpath = build_classpath(&version_info, &data_dir, &vendor).await?;

        // ⚠️ 2026-10-19 加：把加载器 profile 的库并入 classpath。
        // 以前 classpath 只来自原版 version_info，装了 Fabric/Forge 也跑原版。
        {
            let versions_dir = Path::new(&data_dir).join("versions");
            let loader_str = loader_name(&instance.loader);
            if loader_str != "vanilla" {
                if let Some(profile) = crate::loader_install::find_loader_profile_exact(
                    &versions_dir,
                    &loader_str,
                    &instance.mc_version,
                    instance.loader_version.as_deref(),
                ) {
                    // ⚠️ 2026-10-25 时序修复：strip 必须在 classpath 合并**之前**。
                    // 原来只在下面构造 jvm/game 参数前才 strip —— 但这段代码上面
                    // 已经把 profile 的 libraries 并进 classpath 了，earlydisplay
                    // 总能混进去，gl4es 上 ElementShader link 失败
                    //（"An error occurred initializing shaders"）卡死启动画面。
                    // 幂等：已清过就什么都不做。
                    crate::loader_install::strip_earlydisplay_library(&profile);
                    let libs_dir = Path::new(&data_dir).join("libraries");
                    let (lib_paths, missing) =
                        crate::loader_install::profile_library_paths(&profile, &libs_dir);
                    if missing > 0 {
                        // 列出到底缺哪个文件：只报数字时，用户（和我们）
                        // 都没法判断是「一个都没下」还是「只差最后一个」。
                        let all = crate::loader_install::profile_library_names(&profile);
                        let have = lib_paths.len();
                        println!(
                            "[launcher] 加载器依赖缺失 {} 个（已就绪 {} / 共 {}）",
                            missing,
                            have,
                            have + missing
                        );
                        for name in all.iter().take(12) {
                            println!("[launcher]   声明: {name}");
                        }
                        crate::util::log_line(&format!(
                            "[launcher] 加载器依赖缺失 {missing} 个（已就绪 {have} / 共 {}），声明={:?}",
                            have + missing,
                            all
                        ));
                    }
                    // ⚠️ 加载器的库必须**顶掉**原版里同 group:artifact 的库。
                    //
                    // 实测（1.21.8 + Fabric 0.20.0）：
                    //   原版带 `org.ow2.asm:asm:9.6`，Fabric 带 `9.11`，
                    //   两份都在 classpath 上 → KnotClient 初始化时直接报
                    //     IllegalStateException: duplicate ASM classes found on classpath
                    //   于是加载器一启动就死，看起来还是「装了没用」。
                    //
                    // 这里的规则：只要加载器 profile 提供了某个 artifact，
                    // 原版那份就从 classpath 里剔除（版本以加载器为准，
                    // 与桌面端 forge/fabric patch 的「子覆盖父」一致）。
                    let ldr_names: Vec<String> = crate::loader_install::profile_library_names(&profile);
                    if !ldr_names.is_empty() {
                        let kept: Vec<&str> = classpath
                            .split(':')
                            .filter(|entry| {
                                // 只对 libraries 下的条目做判断；游戏本体 jar 等一律保留
                                if !entry.contains("/libraries/") {
                                    return true;
                                }
                                !ldr_names
                                    .iter()
                                    .any(|name| {
                                        crate::loader_install::path_matches_maven(entry, name)
                                    })
                            })
                            .collect();
                        classpath = kept.join(":");
                    }
                    for p in lib_paths {
                        classpath.push_str(":");
                        classpath.push_str(&p.to_string_lossy());
                    }
                } else {
                    println!(
                        "[launcher] 未找到 {} 的加载器 profile，将以原版启动（请先补全文件安装加载器）",
                        loader_str
                    );
                }
            }
        }

        let mut jvm_args = build_jvm_args(&instance, &runtime, &vendor);
        let skin_session = match account {
            Some(acc) if acc.account_type == crate::models::AccountType::Yggdrasil => {
                crate::progress::emit_launch_progress("正在验证皮肤站账号并准备 authlib-injector", 18.0);
                let session = crate::yggdrasil::prepare_launch(&acc.uuid, Path::new(&data_dir)).await?;
                jvm_args.extend(session.jvm_args.iter().cloned());
                Some(session)
            }
            other => { if let Some(acc) = other { jvm_args.extend(crate::offline_yggdrasil::prepare_for_account(acc, Path::new(&data_dir)).await); } None }
        };

        // 正版账号：启动前把 refresh_token 换成真正的 Minecraft access token。
        // 换不出来就明确失败 —— 不能拿 refresh token 冒充 access token 骗过启动流程
        // （那样游戏能起来，但一连正版服务器就 401/掉线，用户根本不知道发生了什么）。
        let ms_token = match account {
            Some(acc) if acc.account_type == crate::models::AccountType::Microsoft => Some(
                crate::accounts::minecraft_access_token(acc)
                    .await
                    .map_err(|e| anyhow::anyhow!("正版会话已过期，请重新登录微软账号：{e}"))?,
            ),
            _ => None,
        };
        let game_dir_path = crate::settings::resolve_instance_game_dir(&instance_dir, &instance);
        let game_dir = game_dir_path.to_string_lossy().to_string();
        let quick_play = take_pending_quick_play(instance_id);
        let mut game_args = build_game_args(
            &instance,
            account,
            &data_dir,
            &game_dir,
            ms_token.as_deref(),
            skin_session.as_ref(),
            quick_play.as_ref(),
        )?;

        normalize_options_txt(Path::new(&game_dir));
        crate::instance_files::sanitize_mods_dir_public(&game_dir_path.join("mods"));

        for sub in [
            "logs",
            "crash-reports",
            "saves",
            "resourcepacks",
            "shaderpacks",
            "mods",
            "config",
        ] {
            let _ = fs::create_dir_all(Path::new(&game_dir).join(sub)).await;
        }

        let mut renderer_source = String::new();
        #[allow(unused_mut)]
        let mut renderer = resolve_renderer(Some(&instance), &mut renderer_source);
        crate::util::log_line(&format!(
            "渲染器：{}（{}）",
            renderer_display_name(&renderer),
            renderer_source
        ));
        #[cfg(target_os = "android")]
        if !renderer_available(&data_dir, &apk_native_dir, &renderer) {
            let chosen = renderer.clone();
            renderer = "opengles2".to_string();
            let msg = format!(
                "渲染器「{}」未安装（找不到 {}），本次启动回退到 GL4ES；可在「设置 → 插件」安装",
                chosen,
                renderer_gl_lib(&chosen)
            );
            tracing::warn!("[launcher] {msg}");
            crate::util::log_line(&msg);
            crate::progress::emit_launch_progress(&msg, 20.0);
        }

        #[cfg(target_os = "android")]
        jvm_args.extend(build_android_jvm_args(
            &instance,
            &runtime,
            &data_dir,
            &game_dir,
            &natives_dir.to_string_lossy(),
            &apk_native_dir,
            vendor.lwjgl_natives.as_deref(),
            &vendor.extra_library_dirs,
            &renderer,
        ));

        let loader_str2 = loader_name(&instance.loader);
        let main_class = if loader_str2 != "vanilla" {
            let versions_dir = Path::new(&data_dir).join("versions");
            let profile = crate::loader_install::find_loader_profile_exact(
                &versions_dir,
                &loader_str2,
                &instance.mc_version,
                instance.loader_version.as_deref(),
            );
            if let Some(ref profile_path) = profile {
                crate::loader_install::strip_earlydisplay_library(profile_path);
                let libs_dir = Path::new(&data_dir).join("libraries");
                let ldr_args = crate::loader_install::profile_arguments(
                    profile_path,
                    &libs_dir,
                    &instance.mc_version,
                    ":",
                );
                if !ldr_args.is_empty() {
                    crate::util::log_line(&format!(
                        "[launcher] 加载器参数：jvm {} 条 / game {} 条 / legacy {} 条",
                        ldr_args.jvm.len(),
                        ldr_args.game.len(),
                        ldr_args.legacy.len()
                    ));
                }
                jvm_args.extend(ldr_args.jvm);
                game_args.extend(ldr_args.game);
                crate::launch_compat::merge_legacy_game_args(&mut game_args, &ldr_args.legacy);

                if matches!(loader_str2.as_str(), "forge" | "neoforge")
                    && !crate::loader_install::profile_is_legacy(profile_path)
                {
                    let loader_ver = instance.loader_version.clone().unwrap_or_default();
                    let patch_marker = Path::new(&data_dir)
                        .join("libraries")
                        .join(format!(".qookix-processors-{loader_str2}-{loader_ver}.done"));
                    if !patch_marker.exists() {
                        let msg = format!(
                            "{loader_str2} 需要先跑官方的补丁（processors）才能加载模组，\
                             请到实例设置里重新安装/修复 {loader_str2} 加载器。"
                        );
                        crate::util::log_line(&format!(
                            "[launcher] {msg}（缺少标记 {}）",
                            patch_marker.display()
                        ));
                        return Err(anyhow::anyhow!(msg));
                    }
                }
            }
            match profile.and_then(|p| crate::loader_install::profile_main_class(&p)) {
                Some(m) => m,
                None => {
                    let msg = format!(
                        "{loader_str2} 加载器没装成功：versions/ 下找不到它的 profile。\
                         直接启动会变成原版（所有模组失效），所以先不启动。\
                         请到实例设置里重新安装一次 {loader_str2} 加载器。"
                    );
                    crate::util::log_line(&format!(
                        "[launcher] {msg}（versions_dir={}）",
                        versions_dir.display()
                    ));
                    return Err(anyhow::anyhow!(msg));
                }
            }
        } else {
            version_info
                .main_class
                .clone()
                .unwrap_or_else(|| "net.minecraft.client.main.Main".to_string())
        };

        let mut env_map = HashMap::new();
        env_map.insert("JAVA_HOME".to_string(), runtime.path.clone());
        env_map.insert("HOME".to_string(), game_dir.clone());

        let mut native_search_dirs: Vec<String> = Vec::new();
        if let Some(dir) = &vendor.lwjgl_natives {
            crate::launch_compat::push_unique_dir(
                &mut native_search_dirs,
                &dir.to_string_lossy(),
            );
        }
        for p in &vendor.extra_library_dirs {
            crate::launch_compat::push_unique_dir(&mut native_search_dirs, &p.to_string_lossy());
        }
        crate::launch_compat::push_unique_dir(
            &mut native_search_dirs,
            &natives_dir.to_string_lossy(),
        );
        #[cfg(target_os = "android")]
        {
            crate::launch_compat::push_unique_dir(&mut native_search_dirs, &apk_native_dir);
            if let Some(sys_dir) = crate::android_env::native_lib_dir() {
                crate::launch_compat::push_unique_dir(&mut native_search_dirs, &sys_dir);
            }
        }
        env_map.insert(
            "POJAV_NATIVEDIR".to_string(),
            native_search_dirs.join(":"),
        );
        env_map.insert(
            "QOOKIX_RENDERER".to_string(),
            renderer_c_name(&renderer).to_string(),
        );
        if use_lwjgl341 {
            let sdl3 = vendor
                .extra_library_dirs
                .iter()
                .map(|d| d.join("libSDL3.so"))
                .find(|p| p.exists());
            if let Some(path) = sdl3 {
                env_map.insert(
                    "POJAVEXEC_SDL3".to_string(),
                    path.to_string_lossy().to_string(),
                );
            }
        }
        env_map.insert("FORCE_VSYNC".to_string(), "true".to_string());
        env_map.insert("TMPDIR".to_string(), format!("{}/cache", data_dir.trim_end_matches('/')));

        let gl_file = renderer_gl_lib(&renderer).to_string();
        let renderer_plugin_libs = crate::plugin::renderer_libs_dir(
            &data_dir,
            renderer_plugin_key(&renderer),
        );
        let plugin_libs = renderer_plugin_libs
            .as_ref()
            .map(|p| p.to_string_lossy().to_string())
            .or_else(|| {
                vendor
                    .extra_library_dirs
                    .first()
                    .map(|p| p.to_string_lossy().to_string())
            });
        let native_dir_str = match plugin_libs {
            Some(dir) if Path::new(&dir).join(&gl_file).exists() => dir,
            #[cfg(target_os = "android")]
            _ => apk_native_dir.trim_end_matches('/').to_string(),
            #[cfg(not(target_os = "android"))]
            _ => String::new(),
        };
        env_map.insert(
            "SDL_OPENGL_LIBRARY".to_string(),
            format!("{}/{}", native_dir_str, renderer_gl_lib(&renderer)),
        );
        let mg_dir = if matches!(renderer.as_str(), "libmobileglues.so" | "mobileglues") {
            ensure_mobileglues_dir(&data_dir)
        } else {
            None
        };
        crate::launch_compat::apply_renderer_env(&renderer, &data_dir, &native_dir_str, renderer_plugin_libs.as_ref(), mg_dir, &mut env_map);
        crate::external_renderer::apply_if_active(&data_dir, &renderer, &mut env_map);
        crate::external_plugins::apply_if_active(&data_dir, &mut env_map);

        // TouchController 模组检测：标记环境与本地代理 socket 名，方便 Kotlin 侧联动
        if let Ok(entries) = std::fs::read_dir(game_dir_path.join("mods")) {
            let has_tc = entries.flatten().any(|e| {
                let name = e.file_name().to_string_lossy().to_ascii_lowercase();
                e.path().is_file()
                    && name.ends_with(".jar")
                    && !name.ends_with(".disabled")
                    && name.contains("touchcontroller")
            });
            if has_tc {
                let safe_id: String = instance_id
                    .chars()
                    .filter(|c| c.is_ascii_alphanumeric() || *c == '_' || *c == '-')
                    .collect();
                env_map.insert("QOOKIX_HAS_TOUCHCONTROLLER".to_string(), "1".to_string());
                env_map.insert(
                    "TOUCHCONTROLLER_PROXY_SOCKET".to_string(),
                    format!("qookix_tc_{safe_id}"),
                );
                tracing::info!("[launcher] 检测到 TouchController 模组 (socket=qookix_tc_{safe_id})");
            }
        }

        crate::launch_compat::clear_stale_launch_env();
        for (key, value) in &env_map {
            std::env::set_var(key, value);
        }

        let jre_home = Path::new(&runtime.path);

        // 用原生 dlopen 解析 JRE 内部依赖。System.load 会让 Android 的 ART 提前
        // 执行 Java 8 libawt 的 JNI_OnLoad，此时 ART 找不到 java.awt 类并会终止进程。
        #[cfg(target_os = "android")]
        crate::android_env::preload_jre_libraries(jre_home);

        // 26.3 备注：试过把 libpojavexec 用 RTLD_GLOBAL 提前挂进全局符号表（想兜住
        // `GLFW.<clinit>` 里那两次 native 解析），**实测无效** —— 加载器不接受全局符号，
        // 桥函数与 LibFFI 依旧 UnsatisfiedLinkError，所以这里没有保留那段代码。

        // 悬浮启动卡片靠 launch://progress 显示步骤；这里不要用 launch://log，
        // 前端把任何 launch://log 都当作「启动成功」。
        crate::progress::emit_launch_progress(
            &format!("正在启动 JVM（Java {}）…", runtime.java_version),
            85.0,
        );

        // 记下「真正开始创建 JVM」的时刻：退出时用它判断是不是秒退
        LAUNCH_STARTED_AT.store(now_epoch_secs(), std::sync::atomic::Ordering::Relaxed);

        // ⚠️ 2026-11-07：再落一个「启动中」标记。
        // MC 崩溃时会在 Java 里直接 `System.exit` → 进程当场消失，
        // `JLI_Launch` **不会返回**，下面那段「正常退出」逻辑根本执行不到 ——
        // 所以不能只靠 Rust 自己判断。这个文件由守护进程（`:guard`，另一个进程，
        // 主进程死了它还活着）在发现主进程消失时读走，写成「上次启动失败」。
        if let Some(dir) = crate::settings::data_dir_sync() {
            // 新的一次启动：把上一局留下的「已跑起来」标记清掉，
            // 否则这一局中途崩了会被当成正常退出（见 LaunchMarkers）。
            let _ = std::fs::remove_file(
                std::path::Path::new(&dir).join("game-started.marker"),
            );
            let p = std::path::Path::new(&dir).join("launch-in-progress.json");
            let body = serde_json::json!({
                "instanceId": instance_id,
                // 一起记下版本号：下次弹「上次启动失败」时能直接说清是哪个实例/版本
                "mcVersion": instance.mc_version,
                "at": now_epoch_secs(),
            });
            let _ = std::fs::write(&p, body.to_string());
        }

        // 安卓进程的 stdout 默认丢弃：把 fd 1/2 转到日志文件，并把新增行推给前端日志面板
        #[cfg(target_os = "android")]
        {
            let log_path = Path::new(&data_dir)
                .join("logs")
                .join(format!("launch-{instance_id}.log"));
            crate::android_env::redirect_output(&log_path)
                .with_context(|| format!("无法创建启动日志：{}", log_path.display()))?;
            // log_line 默认只写 install-debug 日志；登记一下让日志页也有一份
            crate::util::set_launch_log(log_path.clone());
            crate::android_env::spawn_log_tail(log_path, instance_id.to_string());

            // 渲染器选择写进启动日志（必须在 redirect_output **之后**，否则进不了文件）：
            // 启动浮层与日志页能直接看到「这次用的是哪个渲染器、为什么是它」，
            // 渲染器健康检查也按这行判断本次实际用的渲染器。
            println!(
                "渲染器：{}（{}｜实例设置={}）",
                renderer_display_name(&renderer),
                renderer_source,
                instance.renderer.as_deref().unwrap_or("<空>")
            );

            // 走老 jar 的分支以前完全无声，26.x 的 glfwPlatformSupported 报错就从这行查起
            println!(
                "[launcher] LWJGL 组件：{}",
                crate::loader_classpath::lwjgl_choice_label(use_lwjgl341)
            );

            // 窗口尺寸决定触摸坐标换算是否准确，出问题时最需要看到它
            for arg in jvm_args.iter().filter(|a| a.starts_with("-Dglfwstub")) {
                println!("[launcher] {arg}");
            }
            // ⚠️ 用 println! 而不是 tracing::info!：tracing 在本项目**没有接到
            // logcat 或启动日志文件**上，写了等于没写（真机排查时踩到）。
            // 这行是排查「classpath 只有 1 条 → MC 主类 LinkageError」的关键证据，
            // 必须落到 launch-<id>.log 里。
            println!(
                "[launcher] classpath 条目 {}，java {} @ {}",
            // （见下方 2026-10-23 的明细日志）
                classpath.matches(':').count() + 1,
                runtime.java_version,
                runtime.path
            );

            // ⚠️ 2026-10-23：把 classpath 明细 + 两个「本体」jar 的存在性落盘。
            //
            // 真机现象：FML 只从 `mods/` 扫到模组，`minecraft` / `neoforge` 全部报
            // `[MISSING]`（→ ModSorter 判依赖失败 → NoSuchElementException → 闪退）。
            // 唯一能定性的是：`1.21.1.jar` 与 `neoforge-…-universal.jar` 到底有没有
            // 进到 classpath。这两行就是为此加的，别删。
            crate::util::log_line(&format!(
                "[launcher] classpath 明细：{}",
                classpath.split(':').collect::<Vec<_>>().join(" | ")
            ));
            for p in classpath.split(':') {
                let name = p.rsplit('/').next().unwrap_or(p);
                if name.ends_with(".jar")
                    && (name.contains("1.21.1")
                        || name.contains("neoforge")
                        || name.contains("client-extra"))
                {
                    crate::util::log_line(&format!(
                        "[launcher] 关键 jar name={name} exists={} path={p}",
                        std::path::Path::new(p).is_file()
                    ));
                }
            }

            // ── 加载器摘要（写进启动日志，2026-10-19 加）──────────────────
            //
            // 排查「加载器装了还是跑原版」时，这三行就够了：
            //   · 用的是哪个加载器、有没有找到 profile
            //   · 最终 mainClass 是不是加载器的（原版是 net.minecraft.client.main.Main）
            //   · 加载器参数有没有真的并进 JVM 参数（Forge ≥1.17 靠 -p 才能起）
            println!(
                "[launcher] 加载器={} profile={} mainClass={}",
                loader_name(&instance.loader),
                crate::loader_install::find_loader_profile_exact(
                    &std::path::Path::new(&data_dir).join("versions"),
                    &loader_name(&instance.loader),
                    &instance.mc_version,
                    instance.loader_version.as_deref(),
                )
                .map(|p| p.file_name().unwrap_or_default().to_string_lossy().to_string())
                .unwrap_or_else(|| "<未找到>".to_string()),
                main_class
            );
            println!(
                "[launcher] JVM 参数 {} 条（含 -p {} 条 / --add-opens {} 条）",
                jvm_args.len(),
                jvm_args.iter().filter(|a| *a == "-p" || *a == "--module-path").count(),
                jvm_args.iter().filter(|a| a.contains("--add-opens")).count()
            );
            // 把 classpath 里的 LWJGL 条目单独打出来：官方 3.3.3 jar 必须**不在**这里，
            // 否则会和 natives 里的 Pojav 原生库版本冲突（LWJGL 那句
            // "Incompatible Java and native library versions detected"）。
            for entry in classpath.split(':') {
                if entry.to_lowercase().contains("lwjgl") {
                    println!("[launcher] classpath 含 LWJGL: {entry}");
                }
            }
            println!(
                "[launcher] version_info.libraries = {}",
                version_info
                    .libraries
                    .as_ref()
                    .map(|l| l.len().to_string())
                    .unwrap_or_else(|| "None".into())
            );
            // 把**完整** JVM 参数列表打到启动日志：排查启动崩溃时这是第一手资料，
            // 比逐条猜测哪个参数有问题快得多。
            for (i, a) in jvm_args.iter().enumerate() {
                if a.len() < 300 {
                    println!("[launcher] jvm_arg[{i}] = {a}");
                }
            }
        }

        // 把**进程的工作目录**切到实例目录。
        //
        // 为什么必须做：游戏里大量相对路径是按「当前工作目录」解析的 ——
        // Minecraft 的 log4j 配置写的是 `logs/latest.log`，安卓应用的默认工作目录是 `/`，
        // 于是日志直接报 `FileNotFoundException: logs/latest.log (No such file or directory)`，
        // 游戏自己的日志/部分资源从此写不出来。
        // 只设 `-Duser.dir` 是不够的：那只是 Java 的一个属性，不改变 OS 层的 CWD。
        // JVM 与游戏都在本进程里，所以这里 chdir 一次就够；游戏退出后再切回去。
        previous_dir = std::env::current_dir().ok();
        if let Err(e) = std::env::set_current_dir(&game_dir) {
            tracing::warn!("切换工作目录到实例目录失败（游戏内相对路径可能异常）：{e}");
        }

        // 26.3：让启动器侧把 SDL 整合准备好（`org.libsdl.app.SDL` 胶水 + 已有 Surface）。
        // 游戏侧 SDL 建窗口时要用它；不做就是 libSDL3 里空指针崩（实测）。
        #[cfg(target_os = "android")]
        if use_lwjgl341 {
            match crate::android_bridge::enable_sdl_integration() {
                Ok(()) => tracing::info!("[launcher] 已请求启用启动器侧 SDL 整合"),
                Err(e) => tracing::warn!("[launcher] 启用启动器侧 SDL 整合失败：{e}"),
            }
        }

        // 在启动 JVM 之前在后台守候：等 JVM 起来后接管 `GL11C.nglGetString`，
        // 把 F3 里那行 `Display: … (厂商串)` 换成我们自己的（详见 gl_brand.rs）。
        // 传 game_dir 是为了让它等 MC 日志里的「原生库已装好」标记再动手 ——
        // 抢在库加载窗口里注册 native 会把 GLFW / MemoryUtil 的初始化撞坏（26.3 实测崩）。
        #[cfg(target_os = "android")]
        if renderer == "opengles2" {
            crate::gl_brand::spawn_installer(&game_dir);
        }

        // ⚠️ 2026-10-19 真机诊断：这两行是判断「JLI_Launch 到底有没有跑起来」
        // 的唯一可靠依据。之前 Fabric 实例的日志里既没有 JVM 自己的输出、
        // 也没有「JVM 已退出」那一行 —— 说明进程是在 JLI_Launch 内部被直接
        // 终结的（而不是它返回了错误码）。有这两行就能区分三种情况：
        //   · 只出现「准备调用」→ 卡在 JLI_Launch 里（原生层崩溃/被 kill）
        //   · 两行都出现 + 退出码 → JVM 正常启停
        //   · 都不出现 → 根本没走到这里
        println!(
            "[launcher] 准备调用 JLI_Launch：mainClass={main_class} argc={}",
            jvm_args.len() + game_args.len() + 3
        );

        // ⚠️ 最后一个取消检查点。代际自检此前只做到 classpath 那一步（约 300 行处），
        // 之后还有 authlib-injector 与正版令牌两次**网络**请求 —— 用户在这几十秒里点
        // 「强制关闭」时，旧流水线会一路跑到 `JLI_Launch`，真的把 JVM 建起来：
        // 界面上游戏已经关了，几秒后却又自己进游戏，`GAME_STATUS` 也早已被复位。
        crate::launch_gen::ensure(&gen)?;

        crate::playtime::mark_session_start(&instance.id).await;

        let launch_outcome = JvmLauncher::launch(
            jre_home,
            &jvm_args,
            &classpath,
            &main_class,
            &game_args,
            &game_dir,
        );

        match &launch_outcome {
            Ok(code) => println!("[launcher] JLI_Launch 返回，退出码 {code}"),
            Err(e) => println!("[launcher] JLI_Launch 失败：{e}"),
        }

        let exit_code = launch_outcome?;

        Ok::<i32, anyhow::Error>(exit_code)
    }.await;

    // 恢复原来的工作目录：启动器和游戏同进程，别把 CWD 留在实例目录里
    if let Some(dir) = previous_dir {
        let _ = std::env::set_current_dir(dir);
    }

    let exit_code = match launch_result {
        Ok(code) => code,
        Err(e) => {
            // 代际失效 = 这一轮被「更新的一次启动」或「强制关闭」掀掉的，不是真失败。
            //
            // ⚠️ 这里**什么都不改、什么都不发**：代际失效意味着控制权已经交出去了 ——
            // 要么 `kill_game` 已经复位状态并推过「exited」，要么用户紧接着点了启动、
            // **新的那一次**正持有 `GAME_STATUS` 与启动日志。旧流水线再写一遍，
            // 会把新那次抹成「未运行」（首页角标消失、悬浮进度被改成「已取消」），
            // 用户于是能再点一次启动，两条准备流水线并行 —— 正是 B11 要防的问题。
            if !crate::launch_gen::is_current(&gen) {
                crate::util::log_line(&format!(
                    "[launcher] 启动已取消（instance={instance_id}）：{e}"
                ));
                return Err(e);
            }
            // 真失败：复位状态 + 落盘诊断。
            let mut status = crate::util::cell_lock(&GAME_STATUS).unwrap();
            status.is_running = false;
            status.error = Some(e.to_string());
            drop(status);
            // 2026-11-07：把「JVM 都没起来」的具体原因落盘。
            // 这个分支不进 launch-<id>.log（那要 redirect_output 之后才写），
            // 只在页面上弹一句「异常退出（退出码 -1）」——用户和我们都没法定位。
            crate::launch_log::record_launch_failure(instance_id, "准备启动（JVM 创建之前）", &e.to_string());
            // ⚠️ 2026-12-10：这个分支原来是「记一笔 + return」，**不写崩溃报告**。
            //
            // `report_crash` 只在下面那条「JVM 正常返回且退出码非 0」的路上被调用，
            // 于是最需要诊断的一类失败 —— JVM 都起不来、Fabric 初始化就抛异常 ——
            // 恰恰既没有崩溃报告，也没有诊断结论。真机复现：给实例塞
            // `-Xms256m -Xmx256m` 让整合包加载时 OOM，日志里 `JLI_Launch 失败：
            // exit code 1`，崩溃页里空空如也，用户只看到「启动失败」四个字。
            //
            // 必须放在 `clear_launch_log()` **之前**：report_crash 要把启动日志
            // 尾部一起写进报告，清完就只剩一个退出码了。
            let _ = crate::crash::report_crash(instance_id, 1).await;
            crate::progress::emit_launch_progress(&format!("启动失败：{e}"), 100.0);
            // ⚠️ 2026-11-07：这里**不能**发 `launch://exit`。
            // 那条事件的含义是「游戏已经退出，JVM 用废了，得换个进程」——
            // 前端收到就重启整个应用。而走到这个分支时 JVM 根本没创建成功
            //（例如 1.8.9 缺 Java 8 运行时），重启只会把错误提示吞掉：
            // 真机表现是「点启动 → 直接回到首页，什么都没有」。
            // 交给命令返回值让 UI 显示具体错误即可。
            crate::progress::emit_launch_state(instance_id, "exited", 0, None);
            #[cfg(target_os = "android")]
            crate::android_env::stop_log_tail();
            crate::util::clear_launch_log();
            return Err(e);
        }
    };

    // ⚠️ 2026-11-07：跑得特别短就退出 = 没真正玩起来（初始化异常 / 缺文件 /
    // 渲染器起不来）。这种情况必须留痕，否则用户只看到「点启动 → 回到启动器」。
    // 写标记文件放在**清 launch_log 之前**，下次进启动器由 Kotlin 弹出提示。
    // 走到这里说明 JVM 是「正常返回」的（玩家自己退出游戏）——
    // 先清掉「启动中」标记，避免守护进程把它误判成崩溃。
    if let Some(dir) = crate::settings::data_dir_sync() {
        let _ = std::fs::remove_file(
            std::path::Path::new(&dir).join("launch-in-progress.json"),
        );
        let _ = std::fs::remove_file(
            std::path::Path::new(&dir).join("game-started.marker"),
        );
    }
    let started_at = LAUNCH_STARTED_AT.load(std::sync::atomic::Ordering::Relaxed);
    if started_at != 0 {
        let elapsed = now_epoch_secs().saturating_sub(started_at);
        if elapsed < EARLY_EXIT_SECS {
            println!(
                "[launcher] 启动后 {elapsed} 秒即退出（退出码 {exit_code}）—— 判定为启动失败"
            );
            crate::util::log_line(&format!(
                "启动后 {elapsed} 秒即退出（退出码 {exit_code}）"
            ));
            if let Some(dir) = crate::settings::data_dir_sync() {
                let marker = std::path::Path::new(&dir).join("last-launch-failure.json");
                let body = serde_json::json!({
                    "instanceId": instance_id,
                    "mcVersion": mc_version_for_log,
                    "code": exit_code,
                    "elapsed": elapsed,
                    "at": now_epoch_secs(),
                });
                if let Err(e) = std::fs::write(&marker, body.to_string()) {
                    println!("[launcher] 写启动失败标记失败：{e}");
                }
            }
        }
    }

    {
        let mut status = crate::util::cell_lock(&GAME_STATUS).unwrap();
        status.is_running = false;
        status.exit_code = Some(exit_code);
    }
    #[cfg(target_os = "android")]
    crate::android_env::stop_log_tail();
    // 游戏进程已退出，之后的 log_line 不该继续写进这次启动的日志
    crate::util::clear_launch_log();
    crate::progress::emit_launch_log(instance_id, "out", &format!("JVM 已退出，退出码 {exit_code}"));
    crate::progress::emit_launch_exit(instance_id, exit_code);
    crate::progress::emit_launch_state(instance_id, "exited", 0, Some(exit_code));

    if exit_code != 0 {
        let _ = crate::crash::report_crash(instance_id, exit_code).await;
    }

    Ok(get_game_status())
}

pub async fn kill_game() -> Result<()> {
    init_statics();
    // 让还在准备阶段的流水线尽快退出（审计 B11）
    crate::launch_gen::cancel_current();

    crate::render_bridge::release();
    JvmLauncher::shutdown()?;

    let instance_id = {
        let mut status = crate::util::cell_lock(&GAME_STATUS).unwrap();
        status.is_running = false;
        status.pid = None;
        let id = status.instance_id.clone();
        drop(status);
        id
    };
    if let Some(id) = instance_id {
        crate::progress::emit_launch_state(&id, "exited", 0, None);
    }

    Ok(())
}

pub fn get_game_status() -> GameStatus {
    init_statics();
    crate::util::cell_lock(&GAME_STATUS).unwrap().clone()
}

/// 只动**已知的布尔键**，其它行原样保留（避免把 `key:on` 这种合法枚举误改 ✓）。
fn normalize_options_txt(game_dir: &Path) {
    const BOOL_KEYS: [&str; 8] = [
        "fullscreen",
        "invertYMouse",
        "pauseOnLostFocus",
        "showSubtitles",
        "realmsNotifications",
        "autoJump",
        "enableVsync",
        "fullscreenMode",
    ];
    crate::options_defaults::ensure_options_defaults(game_dir);
    let path = game_dir.join("options.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        return; // 还没有这个文件，正常
    };
    let mut fixed = 0usize;
    let mut out = String::with_capacity(text.len());
    for line in text.lines() {
        let mut handled = false;
        for key in BOOL_KEYS {
            if let Some(rest) = line.strip_prefix(key).and_then(|r| r.strip_prefix(':')) {
                let v = rest.trim();
                let norm = match v.to_ascii_lowercase().as_str() {
                    "on" | "yes" => Some("true"),
                    "off" | "no" => Some("false"),
                    _ => None,
                };
                if let Some(n) = norm {
                    out.push_str(&format!("{key}:{n}\n"));
                } else {
                    out.push_str(line);
                    out.push('\n');
                }
                fixed += 1;
                handled = true;
                break;
            }
        }
        if !handled {
            out.push_str(line);
            out.push('\n');
        }
    }
    if fixed > 0 {
        match std::fs::write(&path, out) {
            Ok(()) => crate::util::log_line(&format!(
                "[launcher] options.txt 已规整（on/off → true/false，共 {fixed} 行）"
            )),
            Err(e) => crate::util::log_line(&format!("[launcher] options.txt 写回失败：{e}")),
        }
    }
}

/// 把本进程的 stdout/stderr 重定向到文件（追加），返回「恢复」闭包。
pub(crate) fn redirect_output_to_file(
    path: &std::path::Path,
    instance_id: &str,
) -> Option<Box<dyn FnOnce()>> {
    #[cfg(unix)]
    {
        use std::os::unix::io::AsRawFd;

        if let Some(parent) = path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        // 每次启动写一个分隔头，方便区分多次运行
        let mut file = match std::fs::OpenOptions::new().create(true).append(true).open(path) {
            Ok(f) => f,
            Err(e) => {
                crate::util::log_line(&format!("[launcher] 无法写 game-stderr.log：{e}"));
                return None;
            }
        };
        use std::io::Write;
        let _ = writeln!(
            file,
            "\n===== {} 启动实例 {} =====",
            chrono::Local::now().format("%Y-%m-%d %H:%M:%S"),
            instance_id
        );
        let fd = file.as_raw_fd();
        let saved_out = unsafe { libc::dup(1) };
        let saved_err = unsafe { libc::dup(2) };
        if saved_out < 0 || saved_err < 0 {
            crate::util::log_line("[launcher] dup 失败，跳过输出重定向");
            return None;
        }
        unsafe {
            libc::dup2(fd, 1);
            libc::dup2(fd, 2);
        }
        // fd 要一直有效到恢复为止，所以不 drop（文件句柄交给闭包之外的生命周期）
        std::mem::forget(file);
        crate::util::log_line(&format!(
            "[launcher] JVM 输出已重定向到 {}",
            path.display()
        ));
        Some(Box::new(move || unsafe {
            libc::dup2(saved_out, 1);
            libc::dup2(saved_err, 2);
            libc::close(saved_out);
            libc::close(saved_err);
        }))
    }
    #[cfg(not(unix))]
    {
        let _ = (path, instance_id);
        None
    }
}

async fn build_classpath(
    version_info: &MinecraftVersion,
    data_dir: &str,
    vendor: &VendorJars,
) -> Result<String> {
    let mut classpath = Vec::new();

    let version_jar = Path::new(data_dir)
        .join("versions")
        .join(&version_info.id)
        .join(format!("{}.jar", version_info.id));
    classpath.push(version_jar.to_string_lossy().to_string());

    if let Some(libraries) = &version_info.libraries {
        for lib in libraries {
            // 桌面版 LWJGL 在安卓上没得用（不带 arm64 natives），全部剔除，
            // 由下面的 Pojav 版顶替。
            // groupId 有**两种历史命名**：老版本（≤1.12，1.8.9）是 `org.lwjgl.lwjgl`，
            // 新版本是 `org.lwjgl` —— 只写后者时，1.8.9 的 Mojang LWJGL2 类会抢在
            // 补丁版前面进 classpath，native 符号对不上直接
            // `UnsatisfiedLinkError: DefaultSysImplementation.getPointerSize`（实测）。
            if lib.name.starts_with("org.lwjgl:") || lib.name.starts_with("org.lwjgl.lwjgl:") {
                continue;
            }
            // ⚠️ 2026-10-23 更正：earlydisplay 真正的位置是 **boot 层模块路径 `-p`**，
            // 不是 classpath。真机崩溃栈里是
            //   `MC-BOOTSTRAP/fml_earlydisplay@4.0.44/…DisplayWindow.updateModuleReads`
            // 配合启动日志 `JVM 参数 38 条（含 -p 1 条）` 就能看出来。
            // 所以**真正的过滤在 `loader_install::profile_arguments`**（它处理 `-p`）。
            // 这里保留一份过滤只是防止同一个 jar 既上模块路径又上 classpath（多一份冗余），
            // 不要指望它解决问题 —— 之前就是在这里空转，浪费了一轮排查。
            if lib.name.contains("fancymodloader:earlydisplay") {
                crate::util::log_line("[launcher] classpath 里跳过 earlydisplay（真正的过滤在 -p 上）");
                continue;
            }
            if let Some(rules) = &lib.rules {
                if !crate::launch_compat::rule_allows_android(rules) {
                    continue;
                }
            }
            if let Some(downloads) = &lib.downloads {
                if let Some(artifact) = &downloads.artifact {
                    let lib_path = Path::new(data_dir)
                        .join("libraries")
                        .join(&artifact.path);
                    classpath.push(lib_path.to_string_lossy().to_string());
                }
            }
        }
    }

    // 安卓版 LWJGL（官方 LWJGL 全部类 + 安卓改写 glfw stub / 渲染桥）：
    // 放在最后也不会被顶掉，因为 org.lwjgl:* 已经在上面的循环里被剔除。
    // Caciocavallo 不放这里，它必须走 bootclasspath（见 build_jvm_args）。
    //
    // 两套二选一（见 load_vendor_jars）：老版本用随包的单体 GLFW jar；
    // MC 26.3+ 用 3.4.1 组件集（那把 SDL3 窗口层补上）。
    for jar in &vendor.lwjgl_jars {
        classpath.push(jar.to_string_lossy().to_string());
    }

    Ok(classpath.join(":"))
}

/// 安卓适配 jar 的落盘路径（非安卓平台为空结构，逻辑只有一处 cfg）。
struct VendorJars {
    /// classpath 上的 LWJGL 条目。
    lwjgl_jars: Vec<std::path::PathBuf>,
    /// LWJGL 3.4.1 的 natives 目录（`-Dorg.lwjgl.librarypath`）；
    /// 走老 GLFW 单体 jar 时为 None。
    lwjgl_natives: Option<std::path::PathBuf>,
    /// 还要额外加进 `java.library.path` 的目录（插件里的 SDL3 / spirv-cross 等）。
    /// 放在**最前面**：同名库要让插件的版本先被找到（否则又会退回 APK 里那份，
    /// 出现两个 SDL3 副本那个经典坑）。
    extra_library_dirs: Vec<std::path::PathBuf>,
    cacio: Vec<std::path::PathBuf>,
}

/// 版本 JSON 要求的 LWJGL 版本是否 ≥ 3.4.1。
///
/// 判定依据是版本 JSON 自己的 `org.lwjgl:lwjgl:<ver>` 依赖（**不硬编码 MC 版本号**），
/// 与 Amethyst/Pojav 的做法一致：把版本号压成整数比较（3.4.1 → 341）。
/// 26.3 的清单里写的是 `org.lwjgl:lwjgl:3.4.3` → 343 ≥ 341 ✓。
fn needs_lwjgl341(version_info: &MinecraftVersion) -> bool {
    let Some(libs) = &version_info.libraries else {
        return false;
    };
    libs.iter()
        .filter_map(|lib| lib.name.strip_prefix("org.lwjgl:lwjgl:"))
        .filter_map(|rest| rest.split(':').next())
        .any(|ver| crate::launch_compat::semver_ge(ver, (3, 4, 1)))
}

async fn load_vendor_jars(
    data_dir: &str,
    java_version: i32,
    use_lwjgl341: bool,
) -> Result<VendorJars> {
    #[cfg(target_os = "android")]
    {
        let vendor = crate::android_env::ensure_vendor_jars(data_dir, java_version)
            .await
            .map_err(|e| anyhow::anyhow!("释放安卓适配 jar 失败：{e}"))?;

        // 两套 LWJGL 不能同时上 classpath：混版本会出现
        // `[LWJGL] Incompatible Java and native library versions detected`，
        // 而且到底哪个类被加载取决于顺序，极难排查。所以按版本二选一。
        //
        // 注意：**渲染器 / 驱动插件的库路径与 LWJGL 版本无关** —— 老版本（1.18/1.21）
        // 一样能装 MobileGlues 渲染器插件。所以 extra_library_dirs 在两条分支里都要带上，
        // 只有 classpath 是二选一的。
        let plugin = crate::plugin::resolved_component_paths(data_dir);
        let plugin_has_classpath = !plugin.classpath.is_empty();
        let (lwjgl_jars, lwjgl_natives, extra_library_dirs) = if use_lwjgl341 {
            // 插件优先：用户可以单独更新组件（比如换一份适配新 MC 的 SDL3），
            // 不必等启动器重新发版。没装插件时回退到随包内置的那套。
            if plugin_has_classpath {
                tracing::info!(
                    "[launcher] LWJGL 3.4.1 组件来自插件：{} 个 jar",
                    plugin.classpath.len()
                );
                (plugin.classpath, plugin.lightgl_dir, plugin.library_dirs)
            } else {
                let comp = crate::android_env::ensure_lwjgl341(data_dir)
                    .await
                    .map_err(|e| anyhow::anyhow!("释放 LWJGL 3.4.1 组件失败：{e}"))?;
                (comp.jars, Some(comp.natives_dir), plugin.library_dirs)
            }
        } else {
            (vec![vendor.lwjgl], None, plugin.library_dirs)
        };

        Ok(VendorJars {
            lwjgl_jars,
            lwjgl_natives,
            extra_library_dirs,
            cacio: vendor.cacio,
        })
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (data_dir, java_version, use_lwjgl341);
        Ok(VendorJars {
            lwjgl_jars: Vec::new(),
            lwjgl_natives: None,
            extra_library_dirs: Vec::new(),
            cacio: Vec::new(),
        })
    }
}

/// 读取某个实例的启动日志（**磁盘上的那份**）。
///
/// 前端日志面板平时显示的是内存里收到的 `launch://log` 事件流；可游戏一旦崩溃，
/// 整个进程会被带走，重启后内存里的日志就没了 —— 于是「日志」页永远显示
/// 「暂无日志」，偏偏在最需要它的时候。<br>
/// 这里直接读磁盘：优先启动器那份（包含启动步骤与早期报错，例如
/// `JRE 校验失败`、`找不到 libjli.so` 这类在游戏启动前就失败的情况），
/// 如果游戏真的跑起来过，再附上 Minecraft 自己的 `logs/latest.log`。
/// 日志最多读多少字节（从**尾部**读）。
///
/// 以前是 `read_to_string` 整个读进来 —— `latest.log` 上到几百 MB 在手机上很常见，
/// 一次就把内存打满。崩溃现场都在最后，前面几百 MB 的早期输出没有读的必要。
const LOG_TAIL_MAX: u64 = 2 * 1024 * 1024;

/// 只读文件**尾部**最多 `max_bytes`，截断时在开头标注。
fn read_tail(path: &Path, max_bytes: u64) -> std::io::Result<String> {
    use std::io::{Read, Seek, SeekFrom};
    let mut f = std::fs::File::open(path)?;
    let len = f.metadata()?.len();
    let truncated = len > max_bytes;
    if truncated {
        f.seek(SeekFrom::Start(len - max_bytes))?;
    }
    let mut buf = Vec::new();
    f.read_to_end(&mut buf)?;
    let mut text = String::from_utf8_lossy(&buf).into_owned();
    if truncated {
        // 截断点多半落在某一行中间，把那半行丢掉
        if let Some(idx) = text.find('\n') {
            text.drain(..=idx);
        }
        text = format!("…（文件较大，仅显示最后 {} KB）\n{text}", max_bytes / 1024);
    }
    Ok(text)
}

pub async fn read_instance_log(instance_id: &str) -> anyhow::Result<String> {
    let data_dir = crate::settings::get_data_dir().await?;
    let id = instance_id.to_string();
    // 纯同步文件 IO、而且可能读几百 MB —— 必须挪出 tokio worker
    tokio::task::spawn_blocking(move || read_instance_log_sync(&id, &data_dir))
        .await
        .context("日志读取任务失败")?
}

/// **导出（分享）实例日志**。
///
/// 为什么需要：日志目录在游戏目录里，默认是 `/storage/emulated/0/Android/data/<包名>/…`，
/// 而 **Android 11+ 单独屏蔽了 `Android/data`** —— 文件管理器（哪怕有「所有文件访问」）进不去、
/// 电脑 MTP 也看不到。实测表现就是 MT 报「该文件被设置了私有权限」，玩家根本没法把日志发出来。
/// 打包 zip 后走系统分享（FileProvider 的 `cache-path`）是唯一稳定的出路。
pub async fn export_instance_logs(instance_id: &str) -> anyhow::Result<()> {
    crate::fsutil::validate_id(instance_id, "实例").map_err(anyhow::Error::msg)?;
    let data = PathBuf::from(crate::settings::get_data_dir().await?);
    let root = crate::settings::instances_root_sync().context("实例目录还没准备好")?;
    let instance = Path::new(&root).join(instance_id);
    let id = instance_id.to_string();
    let archive = tokio::task::spawn_blocking(move || crate::log_export::build(&data, &instance, &id))
        .await.context("打包日志任务失败")??;
    crate::android_bridge::share_file(&archive.to_string_lossy(), "application/zip");
    Ok(())
}

fn read_instance_log_sync(instance_id: &str, data_dir: &str) -> anyhow::Result<String> {
    let launcher_log = Path::new(data_dir)
        .join("logs")
        .join(format!("launch-{instance_id}.log"));
    // 实例根可能被用户改到外部（见 settings::game_root），这里走同步版。
    let game_log = match crate::settings::instances_root_sync() {
        Some(root) => Path::new(&root)
            .join(instance_id)
            .join("logs")
            .join("latest.log"),
        None => std::path::PathBuf::new(),
    };

    let mut out = String::new();
    let mut found = false;

    if let Ok(text) = read_tail(&launcher_log, LOG_TAIL_MAX) {
        // 文件本身只有本次会话（启动时归档旧会话），标签里写明，避免误读成历史累积。
        out.push_str("===== 启动器日志（本次会话）=====\n");
        out.push_str(&text);
        found = true;
    }
    if let Ok(text) = read_tail(&game_log, LOG_TAIL_MAX) {
        if found {
            out.push_str("\n\n");
        }
        out.push_str(&format!("===== 游戏日志（{}）=====\n", game_log.display()));
        out.push_str(&text);
        found = true;
    }

    if !found {
        out.push_str("暂无日志：这个实例还没有启动过，或日志文件已被清理。");
    }
    Ok(out)
}
/// 全局渲染后端：`opengles2`（GL4ES，默认）或 `vulkan_zink`（Zink + Turnip）。
///
/// 这个设置和「按钮大小 / 鼠标速度」那些放一起，存在安卓侧 SharedPreferences，
/// 由「设置 → 游戏内 → 渲染器」写入，这里经原生桥读出来。
///
/// 任何一步失败都回退到 GL4ES —— 那条路径在所有设备上都能跑，
/// 而 Zink 需要 Adreno + Vulkan，选错就是黑屏，所以宁可保守。
fn renderer_setting() -> String {
    let Ok(json) = crate::android_bridge::read_pojav_prefs() else {
        return "opengles2".to_string();
    };
    let Ok(v) = serde_json::from_str::<serde_json::Value>(&json) else {
        return "opengles2".to_string();
    };
    normalize_renderer(
        v.get("renderer").and_then(|r| r.as_str()).unwrap_or("opengles2"),
    )
}

/// 把渲染器「键」规范化成内部用的后端名。
///
/// MobileGlues 返回的是**库文件名**：`libpojavexec` 对未知渲染器名会按 `.so` dlopen，
/// 这也是 FCL/Zalith 接入 MG 的同一机制（渲染器列表直接给 .so 文件名）。
pub(crate) fn normalize_renderer(key: &str) -> String {
    match key {
        "vulkan_zink" => "vulkan_zink".to_string(),
        "mobileglues" | "libmobileglues.so" => "libmobileglues.so".to_string(),
        _ => "opengles2".to_string(),
    }
}

/// 按 MC 版本挑默认渲染器（版本解析与规则见 `renderer_pick`）。
/// 这里再导出，是为了让 `renderer_health` 等调用方路径不变。
pub(crate) use crate::renderer_pick::auto_renderer_for;

/// 本次启动实际使用的渲染器（内部后端名）。
///
/// 优先级：**实例设置 → 全局设置**。
/// - 实例是具体键（`opengles2` / `mobileglues` / `vulkan_zink`）→ 用它；
/// - 实例是 `auto`（或缺省）→ 按 MC 版本推断，见 [`auto_renderer_for`]；
/// - 实例是 `global` → 读「设置 → 游戏内 → 渲染器」。
///
/// `source` 回填成一句人话，用于写进启动日志（用户能在启动浮层里看到为什么是它）。
pub(crate) fn resolve_renderer(
    instance: Option<&crate::models::MinecraftProfile>,
    source: &mut String,
) -> String {
    let key = instance
        .and_then(|i| i.renderer.as_deref())
        .unwrap_or("auto");
    let mc_version = instance.map(|i| i.mc_version.clone()).unwrap_or_default();

    match key {
        // 跟随全局
        "global" => {
            *source = "本实例设置为「跟随全局」".to_string();
            renderer_setting()
        }
        // 按版本自动
        "auto" | "" => {
            let picked = auto_renderer_for(&mc_version);
            *source = format!(
                "按版本自动（MC {} → {}）",
                if mc_version.is_empty() { "未知" } else { mc_version.as_str() },
                renderer_display_name(picked)
            );
            normalize_renderer(picked)
        }
        // 显式指定
        other => {
            let picked = normalize_renderer(other);
            // 2026-11-07：1.21+ 手选 GL4ES 会在「进世界」时崩
            //（`Can't map buffer, opengl error 0`，GL4ES 不支持 glMapBufferRange）。
            // 自动模式不会给出这种组合，所以这里只提醒，不擅自改用户的选择。
            *source = if picked == "opengles2"
                && crate::renderer_pick::needs_mobileglues(&mc_version)
            {
                "本实例指定（⚠️ MC 1.21+ 需要 MobileGlues：GL4ES 进世界会崩在 glMapBufferRange）"
                    .to_string()
            } else {
                "本实例指定".to_string()
            };
            picked
        }
    }
}

/// 给日志用的渲染器显示名。
pub(crate) fn renderer_display_name(internal: &str) -> &'static str {
    match internal {
        "libmobileglues.so" | "mobileglues" => "MobileGlues",
        "vulkan_zink" => "Zink + Turnip",
        _ => "GL4ES",
    }
}
/// 渲染后端 → 它对应的 OpenGL 实现库文件名。
///
/// 只有一处真相：`-Dorg.lwjgl.opengl.libname`（LWJGL 侧）与
/// `SDL_OPENGL_LIBRARY`（SDL 窗口层侧）**必须指向同一个库**，
/// 否则 MC 26.3 会以 `BackendCreationException: glGetError mismatch` 拒绝 OpenGL 后端。
fn renderer_gl_lib(renderer: &str) -> &'static str {
    match renderer {
        // Zink：Mesa 的「OpenGL on Vulkan」
        "vulkan_zink" => "libOSMesa.so",
        // MobileGlues：闭源第三方装载器给的库名直接就是文件名
        "libmobileglues.so" => "libmobileglues.so",
        // GL4ES（默认）：OpenGL → GLES 翻译层，兼容性最好
        _ => "libgl4es_114.so",
    }
}

/// 渲染器库是否可得：随包目录（APK 解出的 natives）或渲染器插件目录任一存在即可。
#[cfg(target_os = "android")]
fn renderer_available(data_dir: &str, bundled_dir: &str, renderer: &str) -> bool {
    let gl_file = renderer_gl_lib(renderer);
    if Path::new(bundled_dir).join(gl_file).exists() {
        return true;
    }
    crate::plugin::renderer_libs_dir(data_dir, renderer_plugin_key(renderer))
        .map(|d| d.join(gl_file).exists())
        .unwrap_or(false)
}

/// 给 MobileGlues 准备可写的配置目录，返回给 `MG_DIR_PATH` 用的路径。
///
/// 目录里那份 `config.json` 只在**不存在**时写：以后用户自己调过参数不会被覆盖。
fn ensure_mobileglues_dir(data_dir: &str) -> Option<String> {
    let dir = std::path::Path::new(data_dir).join("mobileglues");
    if let Err(e) = std::fs::create_dir_all(&dir) {
        tracing::warn!("[launcher] 创建 MobileGlues 目录失败：{e}");
        return None;
    }

    let config = dir.join("config.json");
    if !config.exists() {
        // 关键项：
        //  - maxGlslCacheSize（0 = 不缓存，世界里边走边翻译着色器，帧率会崩）
        //  - **enableNoError = 1**：这才是 MG 的「忽略 shader/program 错误」开关
        //    （源码里是 `config_get_int("enableNoError")` → `NoErrorConfig` 0..3，
        //      1 = Level1 → `IgnoreErrorLevel::Partial`、2 = Level2 → Full；
        //      日志里打印的 `ignoreError` 只是**最终值**，不是配置键）。
        //    MG 官方 V1.3.5 的 release note 写明「运行 MC 26.3-snapshot-3 及以后必须启用它」：
        //    不开的话 MC 26.3 的地形着色器会因 MG 的 GLSL 翻译问题
        //    （实测 `'_uniform' : undeclared identifier`）编译失败，MC 直接判定
        //    「Failed to load required shader programs」崩掉。
        const CONFIG: &str = r#"{
  "maxGlslCacheSize": 32,
  "enableExtTimerQuery": true,
  "enableExtDirectStateAccess": true,
  "enableExtComputeShader": false,
  "enableAngle": 0,
  "enableNoError": 2,
  "angleDepthClearFixMode": 0,
  "customGLVersion": "4.0.0",
  "fsr1Setting": 0,
  "hideMGEnvLevel": 0
}
"#;
        if let Err(e) = std::fs::write(&config, CONFIG) {
            tracing::warn!("[launcher] 写入 MobileGlues 配置失败：{e}");
        }
    } else if let Err(e) = upgrade_mobileglues_ignore_error(&config) {
        tracing::warn!("[launcher] 升级 MobileGlues 配置失败：{e}");
    }

    Some(dir.to_string_lossy().to_string())
}

/// 老配置里没有 `enableNoError`（= 不忽略任何错误）—— 26.3 必须开启才不崩，
/// 所以这里就地升级（保留用户其它设置）。
fn upgrade_mobileglues_ignore_error(config: &std::path::Path) -> Result<(), String> {
    let text = std::fs::read_to_string(config).map_err(|e| e.to_string())?;
    let mut value: serde_json::Value = serde_json::from_str(&text).map_err(|e| e.to_string())?;
    // MG 的开关是 `enableNoError`（0..3；1=Partial、2=Full）。
    // 日志里那个 `ignoreError = %i` 是**最终值**，不是配置键 —— 这点踩过坑。
    let current = value
        .get("enableNoError")
        .and_then(|v| v.as_i64())
        .unwrap_or(0);
    if current >= 2 {
        return Ok(());
    }
    value["enableNoError"] = serde_json::json!(2);
    std::fs::write(
        config,
        serde_json::to_string_pretty(&value).map_err(|e| e.to_string())?,
    )
    .map_err(|e| e.to_string())?;
    tracing::info!("[launcher] 已把 MobileGlues 的 enableNoError 升到 2（26.3 需要）");
    Ok(())
}

/// 渲染后端 → **C 层**（libpojavexec）认的逻辑名。
///
/// C 层是 `strncmp("opengles", renderer, 8)` 选桥接表：GL4ES 与 MobileGlues
/// 都必须以 `opengles` 开头。之前给 MG 直接传 `.so` 文件名 `libmobileglues.so`，
/// 结果**一个分支都不匹配**、`config_renderer` 保持 0，`br_init()` 在空桥接表上
/// 直接崩（1.18.2 + MG 实测）。
///
/// 注意这和 `-Dorg.lwjgl.opengl.libname`（真实文件名）是两回事，不能混用。
fn renderer_c_name(renderer: &str) -> &'static str {
    match renderer {
        "vulkan_zink" => "vulkan_zink",
        "libmobileglues.so" => "opengles_mobileglues",
        _ => "opengles2",
    }
}

/// 渲染后端 → 插件清单里 `renderers` 用的键。
///
/// 用**设置页的取值**当键（`opengles2` / `mobileglues` / `vulkan_zink`），而不是
/// `.so` 文件名 —— 这样清单作者不用关心我们内部把 MG 映射成哪个文件名。
fn renderer_plugin_key(renderer: &str) -> &'static str {
    match renderer {
        "vulkan_zink" => "vulkan_zink",
        "libmobileglues.so" => "mobileglues",
        _ => "opengles2",
    }
}

/// 从设置文件里取整数项（兼容 snake_case 与 camelCase 两种键名）。
fn raw_i64(raw: &std::collections::HashMap<String, serde_json::Value>, keys: &[&str]) -> Option<i64> {
    keys.iter()
        .find_map(|k| raw.get(*k).and_then(|v| v.as_i64()))
}

/// 从设置文件里取文本项（兼容两种键名）。
fn raw_text(
    raw: &std::collections::HashMap<String, serde_json::Value>,
    keys: &[&str],
) -> Option<String> {
    keys.iter()
        .find_map(|k| raw.get(*k).and_then(|v| v.as_str()).map(|s| s.to_string()))
}

/// 解析实际使用的 `-Xmx` / `-Xms`（单位 MB）。
///
/// 三级取值（实例模式 → 全局模式 → 设备物理内存）由
/// [`crate::launch_compat::pick_memory_limits`] 统一决定，这里只负责把设置读出来：
/// 以前这里写死判断 `memory_mode == "manual"`，而设置页写的值是 **`custom`** ——
/// 全局「自定义内存」从未生效过。
fn resolve_memory_limits(
    instance: &MinecraftProfile,
    raw: &std::collections::HashMap<String, serde_json::Value>,
) -> (i32, i32) {
    let global_mode = raw_text(raw, &["memory_mode", "memoryMode"]).unwrap_or_default();
    crate::launch_compat::pick_memory_limits(
        instance.memory_mode.as_deref(),
        instance.max_memory_mb,
        &global_mode,
        raw_i64(raw, &["max_memory_mb", "maxMemoryMb"]).map(|v| v as i32),
        raw_i64(raw, &["min_memory_mb", "minMemoryMb"]).map(|v| v as i32),
        crate::launch_compat::read_device_ram_mb(),
    )
}
fn build_jvm_args(instance: &MinecraftProfile, runtime: &Runtime, vendor: &VendorJars) -> Vec<String> {
    let mut args = Vec::new();

    // 设置文件只读一次（load_raw_settings_sync 是同步磁盘读，别在热路径里反复调）
    let raw = crate::settings::load_raw_settings_sync();

    let (max_mem, min_mem) = resolve_memory_limits(instance, &raw);
    args.push(format!("-Xmx{}M", max_mem));
    args.push(format!("-Xms{}M", min_mem));

    if let Some(global_jvm_args) = raw_text(&raw, &["jvm_args", "jvmArgs"]) {
        if !global_jvm_args.trim().is_empty() {
            args.extend(crate::launch_compat::split_shell_args(&global_jvm_args));
        }
    }

    const ENABLE_CACIOCAVALLO: bool = false;

    let (width, height) = instance.resolution.unwrap_or((854, 480));
    if !ENABLE_CACIOCAVALLO {
        args.push("-Djava.awt.headless=true".to_string());
        if runtime.java_version <= 8 {
            if let Some(hack) = vendor.cacio.iter().find(|p| {
                p.file_name().and_then(|n| n.to_str()) == Some("ResConfHack.jar")
            }) {
                args.push(format!("-Xbootclasspath/p:{}", hack.display()));
            }
        }
        if let Some(custom_args) = &instance.java_args {
            args.extend(crate::launch_compat::split_shell_args(custom_args));
        }
        return args;
    }

    if runtime.java_version == 8 {
        args.push("-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit".to_string());
        args.push(
            "-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment".to_string(),
        );
    } else {
        args.push("-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit".to_string());
        args.push(
            "-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment"
                .to_string(),
        );
        args.push(
            "-Djava.system.class.loader=com.github.caciocavallosilano.cacio.ctc.CTCPreloadClassLoader"
                .to_string(),
        );
        for flag in [
            "--add-exports=java.desktop/java.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt.image=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
            "--add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt.event=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt.datatransfer=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.font=ALL-UNNAMED",
            "--add-exports=java.base/sun.security.action=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.font=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.java2d=ALL-UNNAMED",
            "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
            "--add-opens=java.base/java.net=ALL-UNNAMED",
        ] {
            args.push(flag.to_string());
        }
    }

    args.push("-Djava.awt.headless=false".to_string());
    args.push(format!("-Dcacio.managed.screensize={width}x{height}"));
    args.push("-Dcacio.font.fontmanager=sun.awt.X11FontManager".to_string());
    args.push("-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler".to_string());
    args.push("-Dswing.defaultlaf=javax.swing.plaf.metal.MetalLookAndFeel".to_string());

    // 关键：Caciocavallo 必须挂在引导类路径上。
    // `-Djava.system.class.loader` 指定的 CTCPreloadClassLoader 由引导加载器解析，
    // 只放进 -cp 会报 ClassNotFoundException / JVM_FindClassFromBootLoader。
    if !vendor.cacio.is_empty() {
        let joined = vendor
            .cacio
            .iter()
            .map(|p| p.to_string_lossy().to_string())
            .collect::<Vec<_>>()
            .join(":");
        let kind = if runtime.java_version == 8 { "p" } else { "a" };
        args.push(format!("-Xbootclasspath/{kind}:{joined}"));
    }

    if let Some(custom_args) = &instance.java_args {
        args.extend(custom_args.split_whitespace().map(|s| s.to_string()));
    }

    args
}

/// 安卓端必须追加的 JVM 参数（对照 PojavLauncher 的 `JREUtils.getJavaArgs`）。
/// 这些参数少一个都可能表现为「JVM 起来了但游戏立刻崩」，所以尽量照抄：
/// 关键几项是 `java.library.path`（找到 liblwjgl/libgl4es）、`org.lwjgl.opengl.libname`
/// （走 GL4ES 把 OpenGL 翻成 GLES）、以及 `glfwstub.*`（安卓窗口尺寸）。
#[cfg(target_os = "android")]
fn build_android_jvm_args(
    instance: &MinecraftProfile,
    runtime: &Runtime,
    data_dir: &str,
    game_dir: &str,
    natives_dir: &str,
    native_lib_dir: &str,
    lwjgl_natives: Option<&std::path::Path>,
    extra_library_dirs: &[std::path::PathBuf],
    renderer: &str,
) -> Vec<String> {
    let mut args = Vec::new();
    let sys_native_dir = crate::android_env::native_lib_dir();

    let mut library_parts: Vec<String> = Vec::new();
    if let Some(dir) = lwjgl_natives {
        crate::launch_compat::push_unique_dir(&mut library_parts, &dir.to_string_lossy());
    }
    for p in extra_library_dirs {
        crate::launch_compat::push_unique_dir(&mut library_parts, &p.to_string_lossy());
    }
    crate::launch_compat::push_unique_dir(&mut library_parts, natives_dir);
    crate::launch_compat::push_unique_dir(&mut library_parts, native_lib_dir);
    if let Some(sys_dir) = sys_native_dir.as_deref() {
        crate::launch_compat::push_unique_dir(&mut library_parts, sys_dir);
    }
    args.push(format!("-Djava.library.path={}", library_parts.join(":")));

    // LWJGL 3.4.1 组件集（MC 26.3+）：它带来的 liblwjgl.so / liblwjgl_opengl.so 是
    // **3.4.1 版**，而 APK 的 jniLibs 里那份 liblwjgl.so 是老 GLFW 版 ——
    // 两者符号不同，混用就是 LWJGL 那句
    // `Incompatible Java and native library versions detected`。
    // 用 `org.lwjgl.librarypath` 单独把 LWJGL 的库搜索路径指过去，
    // 老路径（None）时行为完全不变。
    if let Some(dir) = lwjgl_natives {
        args.push(format!("-Dorg.lwjgl.librarypath={}", dir.display()));
    } else if !native_lib_dir.is_empty() {
        // ⚠️ 2026-10-20 真机修：**老 LWJGL 路径也要显式指定**。
        //
        // 之前这里什么都不设，LWJGL 就去 `java.library.path` 里挨个找
        // `liblwjgl.so` —— 而那个列表里还躺着 `natives_dir`（MC 官方 3.3.3 的
        // 原生库解压缓存）。一旦先命中 3.3.3，与随包 Pojav 版 jar（3.4.0 的类）
        // 对不上，就是真机实测到的：
        //   [LWJGL] [ERROR] Incompatible Java and native library versions detected.
        //   GLFW.<clinit> → NoClassDefFoundError → Minecraft has crashed!
        // 26.3 之所以没事，正是因为它走了上面那条 `Some(dir)` 分支。
        //
        // `native_lib_dir` 是 APK 里那份与 jar 配套的 Pojav 版 so，指死它即可。
        args.push(format!("-Dorg.lwjgl.librarypath={native_lib_dir}"));
    }

    // JNA：随包那份 jniLibs/libjnidispatch.so 曾是 6.1.6（老版本用的），而 MC 26.3 的
    // jna.jar 要求 native 版本 7.0.4 —— `com.sun.jna.Version` 里 VERSION=5.17.0 是 jar
    // 自己的版本，VERSION_NATIVE=7.0.4 才是它要的 native。混用会直接
    //   java.lang.Error: There is an incompatible JNA native library installed
    //   Expected: 7.0.4 / Found: 6.1.6
    // 于是 oshi 全线失败（崩溃报告里 processor / memory / Graphics card 全是 ~~ERROR~~）。
    // 现在 jniLibs 里换成了 JNA 5.17.0 的 Android native（与 `src-tauri/jna/<abi>/`
    // 服务端那份同一来源，内含 7.0.4），所以这里照旧把 JNA 指向 `files/natives` 即可。
    // 曾试过 `-Djna.nosys=true` 让 JNA 用 jar 自带的那份：更糟 —— 我们给 JVM 设了
    // `-Dos.name=Linux`，JNA 会按桌面 Linux 挑 glibc 版本，报
    // `dlopen failed: library "libc.so.6" not found`。别再走那条路。
    args.push(format!("-Djna.boot.library.path={native_lib_dir}"));
    args.push(format!("-Djava.home={}", runtime.path));
    args.push(format!(
        "-Djava.io.tmpdir={}/cache",
        data_dir.trim_end_matches('/')
    ));
    args.push(format!("-Duser.home={game_dir}"));
    args.push(format!("-Duser.dir={game_dir}"));
    args.push("-Dos.name=Linux".to_string());
    args.push(format!(
        "-Dos.version={}",
        crate::android_env::android_release()
    ));

    // 渲染后端决定 LWJGL 去加载哪个 OpenGL 实现（与 env 里的 SDL_OPENGL_LIBRARY 同源，
    // 见 renderer_gl_lib）。
    //
    // 必须和主流程用**同一套解析**：这里若直接读全局设置，实例级选择就形同虚设
    // —— 实测表现是「实例设了 GL4ES，游戏还是加载 libmobileglues.so」。
    let gl_libname = renderer_gl_lib(renderer);
    args.push(format!("-Dorg.lwjgl.opengl.libname={gl_libname}"));
    args.push("-Dorg.lwjgl.vulkan.libname=libvulkan.so".to_string());
    // freetype 必须跟**这一套 LWJGL 的 Java 类**配套：`native_lib_dir`（APK 里抽出来的
    // `files/natives`）躺着的是随包老版 `libfreetype.so`，而 3.4.1 组件集里另有一份配套的。
    // 指错就会重现本函数开头那个坑 —— `Incompatible Java and native library versions
    // detected`（那一条注释讲的是 `java.library.path` 的顺序，而这个属性**绕过**了它）。
    // 组件集里没有这份时退回老路径，老版本（无 3.4.1 natives）行为完全不变。
    let component_freetype = lwjgl_natives.and_then(|dir| {
        let p = dir.join("libfreetype.so");
        p.exists().then_some(p)
    });
    if let Some(p) = component_freetype {
        args.push(format!("-Dorg.lwjgl.freetype.libname={}", p.display()));
    } else if !native_lib_dir.is_empty() {
        args.push(format!(
            "-Dorg.lwjgl.freetype.libname={native_lib_dir}/libfreetype.so"
        ));
    }

    // MC 26.3 的 NativeLibrariesBootstrap 会在启动时强加载 spvc（着色器翻译）。
    // LWJGL 的 spvc 模块默认按 `libspirv-cross.so` 找 —— 我们随包的是
    // spirv-cross 官方 c-shared 构建（`libspirv-cross-c-shared.so`），所以要把
    // 库名显式告诉它，否则启动就 `UnsatisfiedLinkError: Loading library spvc`。
    if lwjgl_natives.is_some() {
        args.push("-Dorg.lwjgl.spvc.libname=spirv-cross-c-shared".to_string());
    }

    // 安卓 GLFW stub 的窗口尺寸**必须等于 Surface 的实际像素尺寸**。
    // 触摸坐标是 Surface 像素：若游戏以为窗口是 1280x720 而 Surface 是 2424x1080，
    // 所有点击都会被换算到错误位置（画面正常但按钮点不动）。
    // Surface 尺寸由 GameActivity 在 surfaceChanged 时同步过来；
    // 尚未同步（例如桌面端调用路径）时退回实例配置的分辨率。
    let (width, height) = crate::android_env::surface_size()
        .or(instance.resolution)
        .unwrap_or((1280, 720));
    args.push(format!("-Dglfwstub.windowWidth={width}"));
    args.push(format!("-Dglfwstub.windowHeight={height}"));
    args.push("-Dglfwstub.initEgl=false".to_string());

    // 优先用 APK 抽取后的稳定目录。Android 的安装目录可能有 `=`，
    // HotSpot 会将其视作 -agentpath 的选项分隔符。
    if let Some(agent_path) = crate::launch_compat::find_agent_path(
        &[native_lib_dir, sys_native_dir.as_deref().unwrap_or("")],
        "libthreaddump.so",
    ) {
        args.push(format!("-agentpath:{}", agent_path.display()));
    }

    args.push("-Dlog4j2.formatMsgNoLookups=true".to_string());
    args.push("-Dfml.earlyprogresswindow=false".to_string());
    args.push("-Dloader.disable_forked_guis=true".to_string());
    // 安卓没有 jspawnhelper，POSIX_SPAWN 会让 ProcessBuilder 直接失败
    args.push("-Djdk.lang.Process.launchMechanism=FORK".to_string());
    // Sodium 的 PreLaunchChecks（LWJGL 版本串）由该开关把门（BugChecks.ISSUE_2561）。
    // 2026-10-24 实测：随包 Pojav LWJGL 的版本串已满足 3.3.3，本来就能过；
    // 设 false 是抄 ZalithLauncher2 的做法 —— 用户装 LWJGL 3.4.1 组件包玩 1.21.1 时
    // 版本串对不上，这条能保住 Sodium 不中止。（PostLaunch 的 POJAV_RENDERER 检测
    // 不受它管，那个靠 QOOKIX_RENDERER 改名解决，见 env_map。）
    args.push("-Dsodium.checks.issue2561=false".to_string());
    // Pojav 系 JRE 的 DNS 补丁读该属性找 resolv.conf（安卓没有 /etc/resolv.conf）。
    // 不设的话游戏内所有 DNS 解析超时 —— 之前日志里 163 个 mod 的版本检查全部
    // HTTP connect timed out 就是这个原因。
    args.push(format!(
        "-Dext.net.resolvPath={}/resolv.conf",
        data_dir.trim_end_matches('/')
    ));
    args.push(format!(
        "-XX:ActiveProcessorCount={}",
        std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(4)
    ));

    args
}

/// 资源索引的 id **不等于**游戏版本号。
///
/// 例如 **1.18.2 的资源索引 id 就是 `1.18`**（Mojang 在同一小版本系列里复用同一份索引），
/// 启动器下载到的文件也是 `assets/indexes/1.18.json`。
/// 而以前这里直接传 `instance.mc_version`（"1.18.2"），游戏于是去找
/// `assets/indexes/1.18.2.json` —— 永远找不到（日志里那三条报错的来源）。
/// 正确做法是读版本 JSON 里的 `assetIndex.id`。
/// 把 [crate::models::Loader] 转成后端通用的小写名（"vanilla" / "fabric" …）。
///
/// `browse.rs` 里已有同义的 `loader_to_str`，但它不是 pub；
/// 这里启动路径只需要一个轻量映射，避免为了复用到处改可见性。
fn loader_name(loader: &crate::models::Loader) -> String {
    match loader {
        crate::models::Loader::Vanilla => "vanilla".to_string(),
        crate::models::Loader::Fabric => "fabric".to_string(),
        crate::models::Loader::Quilt => "quilt".to_string(),
        crate::models::Loader::Forge => "forge".to_string(),
        crate::models::Loader::NeoForge => "neoforge".to_string(),
        crate::models::Loader::OptiFine => "optifine".to_string(),
    }
}

fn asset_index_id(instance: &MinecraftProfile, data_dir: &str) -> String {
    let json_file = Path::new(data_dir)
        .join("versions")
        .join(&instance.mc_version)
        .join(format!("{}.json", instance.mc_version));
    if let Ok(text) = std::fs::read_to_string(&json_file) {
        if let Ok(v) = serde_json::from_str::<serde_json::Value>(&text) {
            if let Some(id) = v
                .get("assetIndex")
                .and_then(|a| a.get("id"))
                .and_then(|s| s.as_str())
            {
                return id.to_string();
            }
        }
    }
    // 读不到版本 JSON 就退回版本号：至少不会比修复前更差
    instance.mc_version.clone()
}
fn build_game_args(
    instance: &MinecraftProfile,
    account: Option<&Account>,
    data_dir: &str,
    game_dir: &str,
    ms_access_token: Option<&str>,
    skin_session: Option<&crate::yggdrasil::LaunchSession>,
    quick_play: Option<&QuickPlayTarget>,
) -> Result<Vec<String>> {
    let mut args = Vec::new();

    let (username, uuid, access_token, user_type) = match account {
        Some(acc) if acc.account_type == crate::models::AccountType::Yggdrasil => {
            let session = skin_session.context("皮肤站会话缺失，请重新登录")?;
            (
                session.username.clone(),
                session.profile_id.simple().to_string(),
                session.access_token.clone(),
                "mojang",
            )
        }
        Some(acc) => {
            let (token, kind) = match acc.account_type {
                crate::models::AccountType::Microsoft => (
                    ms_access_token
                        .filter(|t| !t.is_empty())
                        .ok_or_else(|| {
                            anyhow::anyhow!("正版会话已过期，请重新登录微软账号后再启动")
                        })?
                        .to_string(),
                    "msa",
                ),
                _ => ("0".to_string(), "legacy"),
            };
            (acc.username.clone(), acc.uuid.clone(), token, kind)
        }
        None => (
            "Steve".to_string(),
            "00000000-0000-0000-0000-000000000000".to_string(),
            "0".to_string(),
            "legacy",
        ),
    };

    args.push("--username".to_string());
    args.push(username);
    args.push("--uuid".to_string());
    args.push(uuid);
    args.push("--accessToken".to_string());
    args.push(access_token);
    args.push("--userType".to_string());
    args.push(user_type.to_string());
    args.push("--userProperties".to_string());
    args.push("{}".to_string());
    args.push("--version".to_string());
    args.push(instance.mc_version.clone());
    args.push("--gameDir".to_string());
    args.push(game_dir.to_string());
    let assets_dir = Path::new(data_dir).join("assets");
    args.push("--assetsDir".to_string());
    args.push(assets_dir.to_string_lossy().to_string());
    args.push("--assetIndex".to_string());
    args.push(asset_index_id(instance, data_dir));

    if let Some((w, h)) = instance.resolution {
        args.push("--width".to_string());
        args.push(w.to_string());
        args.push("--height".to_string());
        args.push(h.to_string());
    }

    if let Some(qp) = quick_play {
        if let Some(world) = &qp.world {
            if supports_quick_play(&instance.mc_version) {
                args.push("--quickPlaySingleplayer".to_string());
                args.push(world.clone());
            } else {
                crate::util::log_line(&format!(
                    "[launch] MC {} 不支持 --quickPlaySingleplayer，已按普通启动",
                    instance.mc_version
                ));
            }
        } else if let Some(server) = &qp.server {
            if supports_quick_play(&instance.mc_version) {
                args.push("--quickPlayMultiplayer".to_string());
                args.push(server.clone());
            } else {
                let mut parts = server.splitn(2, ':');
                let host = parts.next().unwrap_or("").trim();
                if !host.is_empty() {
                    args.push("--server".to_string());
                    args.push(host.to_string());
                    if let Some(port) = parts.next().map(str::trim).filter(|p| !p.is_empty()) {
                        args.push("--port".to_string());
                        args.push(port.to_string());
                    }
                }
            }
        }
    }

    if let Some(custom_args) = &instance.game_args {
        args.extend(crate::launch_compat::split_shell_args(custom_args));
    }

    let raw = crate::settings::load_raw_settings_sync();
    if let Some(global_game_args) = raw_text(&raw, &["game_args", "gameArgs"]) {
        if !global_game_args.trim().is_empty() {
            args.extend(crate::launch_compat::split_shell_args(&global_game_args));
        }
    }

    Ok(args)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn supports_quick_play_checks_mc_version() {
        assert!(supports_quick_play("1.20"));
        assert!(supports_quick_play("1.20.1"));
        assert!(supports_quick_play("1.21.1"));
        assert!(supports_quick_play("26.3"));
        assert!(!supports_quick_play("1.19.4"));
        assert!(!supports_quick_play("1.12.2"));
        assert!(!supports_quick_play("1.8.9"));
    }

    #[test]
    fn pending_quick_play_is_consumed_once_for_matching_instance() {
        set_pending_quick_play("inst-a", Some("New World".to_string()), None);
        assert_eq!(take_pending_quick_play("inst-b"), None);
        let got = take_pending_quick_play("inst-a");
        assert_eq!(
            got,
            Some(QuickPlayTarget {
                instance_id: "inst-a".to_string(),
                world: Some("New World".to_string()),
                server: None,
            })
        );
        assert_eq!(take_pending_quick_play("inst-a"), None);
    }
}
