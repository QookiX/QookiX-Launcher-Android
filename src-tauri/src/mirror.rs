//! 下载镜像源预设与连通性测试。
//!
//! 镜像配置保存在 `settings.json` 的 `mirror` / `mirrorCustom` 字段，
//! 每次请求都重新读取设置，切换镜像后立即生效。

use serde_json::{json, Value};

/// 官方源 id（不做任何改写）
pub const OFFICIAL: &str = "official";
/// 自定义镜像 id（使用 `mirror_custom` 里的根地址）
pub const CUSTOM: &str = "custom";

/// 内置镜像根地址。
///
/// 用途只有一个：当用户明明选了「官方源」、而官方接口又慢到不可用时，
/// 把它作为**并行候选**兜底（见 `browse::fetch_list_mirrored`）。
/// 它不代表用户偏好，也不会改设置 —— 只是「多挂一个更快的源」。
pub const BMCLAPI_BASE: &str = "https://bmclapi2.bangbang93.com";

/// Modrinth / CurseForge 的国内中转（社区服务 MCIM）。
///
/// ## 为什么单独有一个
///
/// `BMCLAPI_BASE` 只镜像 **Mojang 官方资源 + 各加载器 maven**，
/// **不含** `cdn.modrinth.com` / `edge.forgecdn.net` ——
/// 而整合包里的模组文件全在这两个 CDN 上。
///
/// 结果就是：国内用户导入整合包时是**直连国外**，几十 KB/s；
/// 而 ZL2 的 `MCIMMirror.kt` 把它们换到 `mod.mcimirror.top`，能到几 MB/s。
/// 用户反馈「导入整合包远慢于 ZL2 / PCL」，根因就在这里。
///
/// ## 为什么放在候选最前
///
/// 国内到 cdn.modrinth.com 的直连速度通常只有中转的百分之几。
/// 中转挂了也不致命：候选列表是「中转 → 官方」，依次尝试，
/// 最坏情况是多一次连接超时，下载本身仍然会走官方源完成。
///
/// ⚠️ 这是**第三方社区服务**，不是官方。要是长期不可用，
/// 把这一条删掉即可（或用「自定义镜像」覆盖）。
pub const MCIM_BASE: &str = "https://mod.mcimirror.top";

/// 能走 MCIM 中转的 CDN 前缀（整域名替换，与 ZL2 的 REPLACE_MIRROR_HOLDERS 一致）。
const MCIM_PREFIXES: [&str; 3] = [
    "https://cdn.modrinth.com/",
    "https://edge.forgecdn.net/",
    "https://mediafilez.forgecdn.net/",
];

/// GitHub release 下载的加速镜像（**前缀式**：`<镜像><官方完整 URL>`）。
///
/// ## 为什么单独一档
///
/// BMCLAPI 那套只镜像 Mojang 资源与各加载器 maven，**不含** `github.com`
/// 的 release 资产；而 JRE 运行时、启动器更新包、插件包全都托管在那里。
/// 国内直连的典型表现不是连不上，而是「连上以后 55KB/s，几分钟后掉到 0.3KB/s」
/// （连接不死、吞吐趋零），所以除了分片并发，还需要能换源。
///
/// 2026-12-18 实测（本机，`Range: bytes=0-0` 取插件清单）：
/// `gh-proxy.org` ≈1.0s、`cors.isteed.cc` ≈1.3s、`ghfast.top` ≈1.4s；
/// 旧的 `gh-proxy.com` / `ghproxy.net` 当时 8s 超时，已从默认列表换下。
/// 镜像站寿命不稳定，用户可在「设置 → 下载」里自行添加前缀式镜像；
/// 自定义镜像按添加顺序排在下面这些内置镜像之前。
///
/// ⚠️ 这些都是**第三方社区服务**，可用性不受我们控制；Auto 模式下候选链最后一条
/// 永远是官方，镜像全挂时最坏只多几次连接超时，下载仍会走官方完成。
pub const GITHUB_MIRRORS: [&str; 3] = [
    "https://ghfast.top/",
    "https://gh-proxy.org/",
    "https://cors.isteed.cc/",
];

/// 自定义 GitHub 镜像数量上限，避免 settings.json 被塞进无限长候选链。
pub const GITHUB_MIRRORS_MAX_CUSTOM: usize = 12;

/// 规范化单条自定义 GitHub 镜像根地址。
///
/// 只接受前缀式代理的根地址（`<镜像根><完整的 https://github.com/...>`）：
/// - 省略协议时自动补 `https://`；
/// - 去掉尾部 `/` 后统一补一个 `/`；
/// - 拒绝空白/控制字符、超长地址，以及 `github.com` / `*.github.com` 本身
///   （官方通过「下载源 = 官方」或 Auto 链尾访问，不能当前缀镜像拼成 `github.com/https://...`）。
pub fn normalize_github_mirror(raw: &str) -> Option<String> {
    let s = raw.trim();
    if s.is_empty() || s.len() > 200 || s.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return None;
    }
    let with_scheme = if s.starts_with("https://") || s.starts_with("http://") {
        s.to_string()
    } else if !s.contains("://") && s.contains('.') {
        format!("https://{s}")
    } else {
        return None;
    };
    let rest = with_scheme.split_once("://")?.1;
    let host = rest.split('/').next()?.split(':').next().unwrap_or("");
    if host.is_empty() || !host.contains('.') || host.starts_with('.') || host.ends_with('.') {
        return None;
    }
    let lower_host = host.to_ascii_lowercase();
    if lower_host == "github.com" || lower_host.ends_with(".github.com") {
        return None;
    }
    let mut normalized = with_scheme.trim_end_matches('/').to_string();
    normalized.push('/');
    Some(normalized)
}

/// 规范化用户列表：去重、丢弃非法项、限制数量，保持原顺序。
pub fn normalize_github_mirror_list<I: IntoIterator<Item = String>>(items: I) -> Vec<String> {
    let mut out = Vec::new();
    for item in items {
        if out.len() >= GITHUB_MIRRORS_MAX_CUSTOM {
            break;
        }
        if let Some(m) = normalize_github_mirror(&item) {
            if !out.iter().any(|x: &String| x.eq_ignore_ascii_case(&m)) {
                out.push(m);
            }
        }
    }
    out
}

/// 解析 settings 里的自定义镜像原始值（数组，或按行/逗号分隔的字符串）。
fn parse_custom_github_mirrors(raw: Option<&Value>) -> Vec<String> {
    let items: Vec<String> = match raw {
        Some(Value::Array(arr)) => arr
            .iter()
            .filter_map(|v| v.as_str())
            .map(str::to_string)
            .collect(),
        Some(Value::String(s)) => s
            .split(|c| c == '\n' || c == ',')
            .map(str::to_string)
            .collect(),
        _ => Vec::new(),
    };
    normalize_github_mirror_list(items)
}

/// 从原始 settings 键值表读取并规范化自定义镜像（数组或字符串，兼容 camel/snake）。
pub fn custom_github_mirrors_from_map(
    map: &std::collections::HashMap<String, Value>,
) -> Vec<String> {
    parse_custom_github_mirrors(
        map.get("githubMirrors")
            .or_else(|| map.get("github_mirrors")),
    )
}

/// 当前用户自定义的 GitHub 镜像（已规范化，按设置里的顺序）。
pub fn custom_github_mirrors() -> Vec<String> {
    custom_github_mirrors_from_map(&crate::settings::load_raw_settings_sync())
}

/// 当前生效的 GitHub 镜像顺序：自定义优先，随后是内置镜像（去重）。
pub fn github_mirrors() -> Vec<String> {
    let mut out = custom_github_mirrors();
    for m in GITHUB_MIRRORS {
        if !out.iter().any(|x| x.eq_ignore_ascii_case(m)) {
            out.push(m.to_string());
        }
    }
    out
}

/// 给前端展示的 GitHub 镜像信息：内置列表 + 当前自定义列表。
pub fn github_mirrors_info() -> Value {
    json!({
        "builtin": GITHUB_MIRRORS,
        "custom": custom_github_mirrors(),
    })
}

/// GitHub 下载的取源策略（设置项「下载源」，存 `updateSource` / `update_source`）。
///
/// 只管 `github.com` 这一条线（JRE / 更新包 / 插件）。
/// Mojang 那条线由独立的 `mirror` 设置控制，两者不要混用：
/// 选了「BMCLAPI」不代表想让 GitHub 也走镜像，反之亦然。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum GithubSource {
    /// 镜像 → 官方，镜像失败自动回落（默认）
    Auto,
    /// 只走官方，不碰任何第三方代理
    OfficialOnly,
    /// 只走镜像（隐私/网络环境需要时用；镜像全挂时下载会失败，这是预期）
    MirrorOnly,
}

impl GithubSource {
    pub fn from_raw(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().as_str() {
            "github" | "official" => Self::OfficialOnly,
            "mirror" | "mirror_only" | "mirroronly" => Self::MirrorOnly,
            // "auto" / 空串 / 历史遗留的 "bucket"（桌面端字段）一律按自动处理
            _ => Self::Auto,
        }
    }

    pub fn id(self) -> &'static str {
        match self {
            Self::Auto => "auto",
            Self::OfficialOnly => "github",
            Self::MirrorOnly => "mirror",
        }
    }
}

/// 当前生效的 GitHub 取源策略。
pub fn github_source() -> GithubSource {
    let map = crate::settings::load_raw_settings_sync();
    let raw = map
        .get("updateSource")
        .or_else(|| map.get("update_source"))
        .and_then(|v| v.as_str())
        .unwrap_or("auto");
    GithubSource::from_raw(raw)
}

/// `github.com` 的下载地址展开成候选链；其它域名返回 `None`。
fn github_candidates(url: &str) -> Option<Vec<String>> {
    if !url.starts_with("https://github.com/") {
        return None;
    }
    Some(github_chain(github_source(), url))
}

/// 按策略展开候选链。链尾是否官方决定了「镜像全挂还能不能下」。
///
/// `mirrors` 由调用方传入便于测试；生产路径用 [`github_chain`] 读取
/// 「自定义 → 内置」的当前列表。
fn github_chain_with(policy: GithubSource, mirrors: &[String], url: &str) -> Vec<String> {
    let mut urls: Vec<String> = Vec::new();
    if policy != GithubSource::OfficialOnly {
        urls.extend(mirrors.iter().map(|m| format!("{m}{url}")));
    }
    if policy != GithubSource::MirrorOnly {
        urls.push(url.to_string());
    }
    urls
}

fn github_chain(policy: GithubSource, url: &str) -> Vec<String> {
    github_chain_with(policy, &github_mirrors(), url)
}

/// 官方版本清单地址
pub const OFFICIAL_MANIFEST: &str =
    "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

pub struct MirrorPreset {
    pub id: &'static str,
    pub label: &'static str,
    /// 镜像站根地址；官方源为空串
    pub base: &'static str,
    pub desc: &'static str,
}

/// 内置镜像预设（顺序即前端展示顺序）
pub const PRESETS: &[MirrorPreset] = &[
    MirrorPreset {
        id: OFFICIAL,
        label: "官方源",
        base: "",
        desc: "Mojang / Fabric / Forge 官方地址，海外网络推荐",
    },
    MirrorPreset {
        id: "bmclapi",
        label: "BMCLAPI",
        base: "https://bmclapi2.bangbang93.com",
        desc: "国内公益镜像，覆盖游戏本体、资源文件与依赖库",
    },
];

/// 由设置解析出实际生效的镜像根地址（官方源返回空串）。
pub fn resolve_from(id: &str, custom: &str) -> String {
    if id == CUSTOM {
        return custom.trim().trim_end_matches('/').to_string();
    }
    PRESETS
        .iter()
        .find(|p| p.id == id)
        .map(|p| p.base.to_string())
        .unwrap_or_default()
}

/// 当前生效的镜像根地址（官方源 → **空串**）。
///
/// ⚠️ 2026-10-27：`version.rs` / `servers.rs` 里原来把 `BMCLAPI_BASE` 硬编码进
/// URL 生成，用户在设置里选「官方源」也照样走镜像 —— 真机表现是「我已经改成官方了，
/// 补全时下载链接还是 bmclapi」。
///
/// 约定：返回空串 = 官方源，调用方**不做任何 URL 改写**（不是替换成官方地址，
/// 那样会二次拼接）。读不到设置时按官方处理（`OFFICIAL` 是默认值）。
pub fn current_base() -> String {
    let map = crate::settings::load_raw_settings_sync();
    let id = map
        .get("mirror")
        .and_then(|v| v.as_str())
        .unwrap_or(OFFICIAL);
    let custom = map
        .get("mirrorCustom")
        .or_else(|| map.get("mirror_custom"))
        .and_then(|v| v.as_str())
        .unwrap_or("");
    resolve_from(id, custom)
}

/// 镜像预设列表（供前端渲染）
pub fn presets() -> Value {
    Value::Array(
        PRESETS
            .iter()
            .map(|p| json!({ "id": p.id, "label": p.label, "base": p.base, "desc": p.desc }))
            .collect(),
    )
}

struct Rule {
    /// 官方地址前缀
    prefix: &'static str,
    /// 镜像侧对应的路径前缀（以 `/` 开头）
    target: &'static str,
}

/// 前缀越长越靠前，避免被更短的通用前缀抢先匹配
const RULES: &[Rule] = &[
    Rule {
        prefix: OFFICIAL_MANIFEST,
        target: "/mc/game/version_manifest_v2.json",
    },
    Rule {
        prefix: "https://piston-meta.mojang.com/mc/assets/",
        target: "/mc/assets/",
    },
    Rule {
        prefix: "https://piston-meta.mojang.com/mc/game/",
        target: "/mc/game/",
    },
    Rule {
        prefix: "https://piston-meta.mojang.com/v1/packages/",
        target: "/v1/packages/",
    },
    Rule {
        prefix: "https://piston-meta.mojang.com/",
        target: "/",
    },
    Rule {
        prefix: "https://launchermeta.mojang.com/mc/",
        target: "/mc/",
    },
    Rule {
        prefix: "https://launchermeta.mojang.com/v1/packages/",
        target: "/v1/packages/",
    },
    Rule {
        prefix: "https://piston-data.mojang.com/",
        target: "/",
    },
    Rule {
        prefix: "https://launcher.mojang.com/",
        target: "/",
    },
    Rule {
        prefix: "https://files.minecraftforge.net/maven/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://maven.neoforged.net/releases/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://maven.neoforged.net/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://maven.minecraftforge.net/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://maven.quiltmc.org/repository/release/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://maven.fabricmc.net/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://libraries.minecraft.net/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://repo1.maven.org/maven2/",
        target: "/maven/",
    },
    Rule {
        prefix: "https://resources.download.minecraft.net/",
        target: "/assets/",
    },
    Rule {
        prefix: "https://meta.fabricmc.net/",
        target: "/fabric-meta/",
    },
];

/// 把单个官方地址改写到镜像；无法识别或官方源时原样返回。
/// 无状态，可在下载线程中安全复用。
pub fn map(base: &str, url: &str) -> String {
    if base.is_empty() || url.is_empty() {
        return url.to_string();
    }
    for r in RULES {
        if let Some(rest) = url.strip_prefix(r.prefix) {
            return format!("{}{}{}", base, r.target, rest);
        }
    }
    url.to_string()
}

/// 一次下载的候选地址列表（按顺序尝试）。
///
/// 顺序：镜像（用户选了才有）→ 官方 → BMCLAPI 兜底 → Maven Central 兜底。
///
/// ## 为什么要有后两个兜底
///
/// 真机实测（默认「官方源」）：
/// * `maven.neoforged.net` 一条请求都出不去 → NeoForge installer 的 31 个依赖
///   全部失败，加载器永远装不完（界面停在「正在安装加载器…」）。
/// * 就算 BMCLAPI 能连，它也没有 `noexception` / `guava:20.0` 这类第三方包 →
///   installer 报 `These libraries failed to download` 后直接失败退出。
///
/// 这两类地址的包在 Maven Central 上都有，所以最后再挂一条 Central。
pub fn candidate_urls(mirror_base: &str, url: &str) -> Vec<String> {
    // ⓪ GitHub release：走前缀代理链（见 GITHUB_MIRRORS），与 mirror_base 无关 ——
    //    BMCLAPI 不镜像这个域名，用户选什么源都匹配不到规则。
    if let Some(urls) = github_candidates(url) {
        return urls;
    }

    let mut urls: Vec<String> = Vec::new();

    // ① Modrinth / CurseForge → MCIM 中转（**放最前**，国内直连这两个 CDN 只有几十 KB/s）。
    //
    // 这一条和我们自己的 mirror_base 无关：BMCLAPI 本来就不镜像这两个域名，
    // 即使用户选了「BMCLAPI」，map() 也匹配不到，最终还是会直连。
    // 中转失败会回退到下面的官方 URL，所以不会让下载失败。
    for prefix in MCIM_PREFIXES {
        if let Some(rest) = url.strip_prefix(prefix) {
            urls.push(format!("{MCIM_BASE}/{rest}"));
            break;
        }
    }

    if !mirror_base.is_empty() {
        let mapped = map(mirror_base, url);
        if mapped != url {
            urls.push(mapped);
        }
    }
    urls.push(url.to_string());
    if mirror_base.is_empty() {
        let mapped = map(BMCLAPI_BASE, url);
        if mapped != url {
            urls.push(mapped);
        }
    }
    for prefix in [
        "https://maven.neoforged.net/releases/",
        "https://maven.minecraftforge.net/",
    ] {
        if let Some(rest) = url.strip_prefix(prefix) {
            urls.push(format!("https://repo1.maven.org/maven2/{rest}"));
            break;
        }
    }
    urls
}

/// 版本清单地址
pub fn manifest_url(base: &str) -> String {
    if base.is_empty() {
        OFFICIAL_MANIFEST.to_string()
    } else {
        format!("{base}/mc/game/version_manifest_v2.json")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const GH: &str = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre25/jre25-android-arm64.tar.xz";

    fn default_mirrors() -> Vec<String> {
        GITHUB_MIRRORS.iter().map(|m| m.to_string()).collect()
    }

    #[test]
    fn github_url_expands_to_mirrors_then_official() {
        let urls = github_chain_with(GithubSource::Auto, &default_mirrors(), GH);
        assert_eq!(urls.len(), GITHUB_MIRRORS.len() + 1);
        for (i, m) in GITHUB_MIRRORS.iter().enumerate() {
            assert_eq!(urls[i], format!("{m}{GH}"));
        }
        // 最后一条必须是官方地址，镜像全挂时还能下
        assert_eq!(urls.last().unwrap(), GH);
    }

    #[test]
    fn github_chain_ignores_mirror_setting() {
        // BMCLAPI 不镜像 github.com：选 BMCLAPI 不该改变 GitHub 候选链
        let urls = candidate_urls("", GH);
        assert!(urls.iter().all(|u| !u.contains("bmclapi")));
        assert!(urls.iter().any(|u| u == GH));
    }

    #[test]
    fn github_chain_respects_download_source() {
        let mirrors = default_mirrors();
        // 仅官方：链上只有官方地址
        assert_eq!(
            github_chain_with(GithubSource::OfficialOnly, &mirrors, GH),
            vec![GH.to_string()]
        );
        // 仅镜像：不再挂官方兜底（镜像全挂时下载会失败，这是用户选择的语义）
        let mirror_only = github_chain_with(GithubSource::MirrorOnly, &mirrors, GH);
        assert_eq!(mirror_only.len(), GITHUB_MIRRORS.len());
        assert!(mirror_only.iter().all(|u| u != GH));
        // 历史遗留值 / 乱填的值一律按自动，别变成「一个候选都没有」
        assert_eq!(GithubSource::from_raw("bucket"), GithubSource::Auto);
        assert_eq!(GithubSource::from_raw(""), GithubSource::Auto);
        assert_eq!(GithubSource::from_raw("GITHUB"), GithubSource::OfficialOnly);
    }

    #[test]
    fn custom_github_mirrors_are_normalized_and_ordered() {
        let parsed = parse_custom_github_mirrors(Some(&json!([
            "https://my.mirror.example",
            " custom.example.com ",
            "https://my.mirror.example/",
            "https://github.com",
            "ftp://bad.example",
            "https://api.github.com",
            "not a url",
            ""
        ])));
        assert_eq!(
            parsed,
            vec![
                "https://my.mirror.example/".to_string(),
                "https://custom.example.com/".to_string()
            ]
        );
        // 自定义排在默认镜像之前，且与内置重复的项不重复出现
        let mut mirrors = parsed;
        mirrors.extend(default_mirrors());
        let urls = github_chain_with(GithubSource::Auto, &mirrors, GH);
        assert_eq!(urls[0], format!("https://my.mirror.example/{GH}"));
        assert_eq!(urls[1], format!("https://custom.example.com/{GH}"));
        assert_eq!(urls[urls.len() - 1], GH);
    }

    #[test]
    fn custom_github_mirror_list_is_capped_and_deduped() {
        let many: Vec<String> = (0..30).map(|i| format!("https://m{i}.example/")).collect();
        let parsed = parse_custom_github_mirrors(Some(&json!(many)));
        assert_eq!(parsed.len(), GITHUB_MIRRORS_MAX_CUSTOM);
        let dup = normalize_github_mirror_list(vec![
            "https://a.example/".to_string(),
            "https://A.EXAMPLE".to_string(),
        ]);
        assert_eq!(dup, vec!["https://a.example/".to_string()]);
    }

    #[test]
    fn mojang_url_does_not_get_github_prefixes() {
        let urls = candidate_urls("", OFFICIAL_MANIFEST);
        assert!(!urls.iter().any(|u| u.starts_with("https://ghfast.top/")));
        // 官方地址仍在链上（默认源会再挂一条 BMCLAPI 兜底，所以不是最后一条）
        assert!(urls.iter().any(|u| u == OFFICIAL_MANIFEST));
    }

    #[test]
    fn forgecdn_urls_use_mcim_first_then_official() {
        let edge = "https://edge.forgecdn.net/files/4672/226/test.jar";
        let media = "https://mediafilez.forgecdn.net/files/4672/226/test.jar";
        let expected_mcim = "https://mod.mcimirror.top/files/4672/226/test.jar";
        let u1 = candidate_urls("", edge);
        assert_eq!(u1[0], expected_mcim);
        assert_eq!(u1[1], edge);
        let u2 = candidate_urls("", media);
        assert_eq!(u2[0], expected_mcim);
        assert_eq!(u2[1], media);
    }
}
