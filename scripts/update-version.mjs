#!/usr/bin/env node
/**
 * 统一版本号脚本。
 *
 * 用法：
 *   node scripts/update-version.mjs 0.4.6            # 正式版
 *   node scripts/update-version.mjs 0.4.6-rc1        # 发布候选
 *   node scripts/update-version.mjs 0.4.6-rc1 --dry  # 只预览，不写文件
 *
 * 会同步以下文件（**只有这几个是真的在用的**）：
 *  - package.json                       (前端/脚本版本)
 *  - src-tauri/Cargo.toml               (Rust 包版本)
 *  - src-tauri/Cargo.lock               (锁文件里本包自己的 version；否则下次 cargo 跑完就多一处脏改动)
 *  - android/app/build.gradle.kts       (安卓 versionName / versionCode)
 *  - package-lock.json                  (npm 锁文件)
 *
 * ## versionCode 编码（2026-10-25 改）
 *
 *   AA BB CC DD
 *   │  │  │  └── 通道号段：01–69 alpha / 70–89 beta / 90–98 rc / **99 正式版**
 *   │  │  └───── patch
 *   │  └──────── minor
 *   └─────────── major
 *
 * 为什么正式版用 99 而不是 00：
 *   如果正式版是 `…00`、rc 是 `…01`，那 **rc 的 versionCode 比正式版大** ——
 *   用户装完 rc1 之后，正式版会被系统判定为降级，直接装不上。
 *   反过来（正式 99、rc 01–98）才能保证 `rc1 < rc2 < 正式版 < 下个 rc`。
 *
 * 单调性断言：新 versionCode 必须 > 当前 build.gradle.kts 里的值，否则直接失败。
 *   这条是防「发了个低版本号，包装不上」——Android 的 versionCode 只能升不能降。
 *
 * 已知边界：`0.1.0`（10099）比旧的 `1.8.0`（10800）小，会被断言拦下。
 *   换编码方案后的第一个版本，minor 至少要 ≥ 2（或 major ≥ 1）。
 *
 * ⚠️ 2026-10-25 修：原来还写 `src-tauri/tauri.conf.json`、`app/tauri.properties`
 * 和 `src/views/SettingsView.vue` —— 那三个文件在纯 JNI 改造时都删了。脚本当时是
 * 「文件不存在就跳过」，所以静默没写 versionCode，安卓包会一直沿用旧值 →
 * 覆盖安装被系统拒绝。现在直接改 build.gradle.kts 里的字面量，缺一个就报错。
 */
import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { ANDROID_VERSION_NAME, CHANNEL_MAX, androidVersionCode } from "./android-version.mjs";

const __dirname = dirname(fileURLToPath(import.meta.url));
const root = join(__dirname, "..");

/**
 * 末两位（`DD`）的号段划分。
 *
 *   01–69  alpha（69 个）
 *   70–89  beta （20 个）
 *   90–98  rc   （9 个）
 *     99   正式版
 *
 * 按通道分号段而不是都从 01 起：这样 `alpha < beta < rc < 正式` 的先后关系
 * 天然成立，同时发 alpha 和 rc 也不会撞号。次数用完（比如 rc 超过 29 个）
 * 就该提升 patch 了 —— 那说明这个版本本身该重新规划。
 *
 * ⚠️ 2026-11-05：beta 从 30 个扩到 50 个。0.2.2 的 beta1–30 已经用满，
 * 当时脚本提示「提升 patch」，于是打出了 0.2.3-betaN 的包；但 0.2.2 正式版
 * 还没发过，直接跳 minor 会让用户看到一条断掉的版本线。四个 0.2.3-beta
 * release 已删除，版本线回到 0.2.2，继续用 beta31–beta50。
 * 代价：beta31 的 versionCode（20250）小于已发出去的 0.2.3-beta1（20320），
 * 装过那几个包的人需要卸载重装（或 `adb install -r -d`）——
 * 那四个包已删除，只影响我们自己两台测试机。
 */
const args = process.argv.slice(2);
const dryRun = args.includes("--dry");
/**
 * 显式重置版本号（跳过单调性断言）。
 *
 * 只在「有意识地重开版本序列」时用（例如 1.8.0 → 0.2.0）。
 * 代价：versionCode 变小 → **已装该应用的用户无法覆盖安装**，必须卸载重装
 *（卸载会清掉应用私有目录：设置、账号、插件状态；/sdcard 下的实例数据不受影响）。
 *
 * 默认不给这个开关，就是怕手滑发出一个「谁都装不上」的包。
 */
const allowReset = args.includes("--reset");
const arg = args.find((a) => !a.startsWith("--"));

if (!arg) {
  console.error("用法: node scripts/update-version.mjs <X.Y.Z | X.Y.Z-rcN | X.Y.Z-betaN> [--dry]");
  process.exit(1);
}

const newVersion = arg.replace(/^v/, "");
const m = ANDROID_VERSION_NAME.exec(newVersion);
if (!m) {
  console.error(`版本号格式不对：${newVersion}（要 X.Y.Z 或 X.Y.Z-rc1 / -beta1 / -alpha1）`);
  process.exit(1);
}

const [, majorS, minorS, patchS, channel, preS] = m;
const major = Number(majorS);
const minor = Number(minorS);
const patchNo = Number(patchS);
const pre = channel ? Number(preS) : 0;

if (channel && (pre < 1 || pre > CHANNEL_MAX[channel])) {
  // ⚠️ 2026-11-08（用户明确要求）：号段用完**不要**顺手提升 patch（0.2.2 → 0.2.3），
  // 那属于发布节奏决策。同一个 patch 上改用 rc 号段（70–98）继续，
  // 例如 `0.2.2-rc1`；确实要跨 patch 得先跟用户确认。
  console.error(
    `${channel} 的序号必须在 1–${CHANNEL_MAX[channel]} 之间（收到 ${pre}）。\n` +
      `该通道号段用完了：请在**同一个 patch** 上改用 rc（如 ${major}.${minor}.${patchNo}-rc1），\n` +
      `不要自动升 patch —— 跨 patch 发版要先征得同意。`,
  );
  process.exit(1);
}

// versionCode 是 AA BB CC DD 的十进制拼装，minor / patch 各只有两位。
// 超过 99 会进位到高位（`0.100.0` 会算成 major=1），单调性断言也拦不住 ——
// 结果是往 build.gradle.kts 里写一个「解码出来是别的版本」的 versionCode，
// 一路到打 tag 时被 verify-release-apks.mjs 挡下，等于白推一次 tag。
if (minor > 99 || patch > 99) {
  console.error(
    `minor / patch 必须在 0–99 之间（收到 ${minor}.${patchNo}）。\n` +
      `  versionCode 编码是 AA BB CC DD，minor 与 patch 各占两位；超了会串到更高位，` +
      `解出来的版本号与 versionName 对不上。`,
  );
  process.exit(1);
}

const versionCode = androidVersionCode(major, minor, patchNo, channel, pre);
if (versionCode > 2_147_483_647) {
  console.error(`versionCode=${versionCode} 超出 Android 允许的 int32 上限 2147483647`);
  process.exit(1);
}

// ---- 单调性断言：读当前 versionCode ----
const gradlePath = join(root, "android/app/build.gradle.kts");
if (!existsSync(gradlePath)) {
  console.error("找不到 android/app/build.gradle.kts，无法校验 versionCode 单调性");
  process.exit(1);
}
const gradleContent = readFileSync(gradlePath, "utf8");
const currentCode = Number(
  /^\s*versionCode\s*=\s*(?:.*?\?:\s*)?(\d+)\s*$/m.exec(gradleContent)?.[1] ?? 0,
);
if (!currentCode) {
  console.error("读不到当前 versionCode，拒绝继续（怕写出装不上的包）");
  process.exit(1);
}
if (versionCode <= currentCode) {
  if (!allowReset) {
    console.error(
      `拒绝写入：新 versionCode=${versionCode} 不大于当前值 ${currentCode}。\n` +
        `  Android 只允许 versionCode 递增，否则用户装不上（INSTALL_FAILED_VERSION_DOWNGRADE）。\n` +
        `  换编码方案后的首个版本，minor 需要 ≥ 2（或 major ≥ 1）。\n` +
        `  —— 确实要重开版本序列（接受老用户卸载重装）就加 --reset。`,
    );
    process.exit(1);
  }
  console.warn(
    `⚠️ --reset：versionCode ${currentCode} → ${versionCode}（变小了）。\n` +
      `   已装旧版的用户**无法覆盖安装**，必须卸载重装（会丢私有目录里的设置/账号）。\n` +
      `   发布说明里必须写清这一步。`,
  );
}

console.log(
  `${dryRun ? "[dry] " : ""}${newVersion}  →  versionCode ${currentCode} → ${versionCode}` +
    `（${String(versionCode).padStart(8, "0")}）`,
);

// ---- 逐个更新 ----
function patch(file, replaceFn, alreadyOk) {
  const path = join(root, file);
  if (!existsSync(path)) {
    console.error(`  ✗ 文件不存在：${file}（版本号没写进去，别当成功）`);
    process.exitCode = 1;
    return;
  }
  const content = readFileSync(path, "utf8");
  const next = replaceFn(content);
  if (next !== content) {
    if (!dryRun) writeFileSync(path, next);
    console.log(`  ✓ ${dryRun ? "将更新" : "已更新"} ${file}`);
  } else if (alreadyOk && alreadyOk(content)) {
    console.log(`  = 已是最新 ${file}`);
  } else {
    console.error(`  ✗ 未匹配到版本号：${file}`);
    process.exitCode = 1;
  }
}

// 1. package.json
patch(
  "package.json",
  (c) => {
    const pkg = JSON.parse(c);
    pkg.version = newVersion;
    return JSON.stringify(pkg, null, 2) + "\n";
  },
  (c) => JSON.parse(c).version === newVersion,
);

// 2. Cargo.toml 顶层 [package] version
patch(
  "src-tauri/Cargo.toml",
  (c) => c.replace(/^(version\s*=\s*")[^"]+(")/m, `$1${newVersion}$2`),
  (c) => new RegExp(`^version\\s*=\\s*"${newVersion}"`, "m").test(c),
);

// 3. Cargo.lock：只改本包自己的那条（`name = "qookix-launcher"` 后面的 version）。
//    不改的话 git 工作区会留一个「Cargo.toml 是新版、Cargo.lock 是旧版」的状态，
//    下次任何 cargo 命令都会把它悄悄改回来，混进别的提交里。
patch(
  "src-tauri/Cargo.lock",
  (c) =>
    c.replace(
      /(\r?\nname = "qookix-launcher"\r?\nversion = ")[^"]+(")/,
      `$1${newVersion}$2`,
    ),
  (c) => new RegExp(`\\nname = "qookix-launcher"\\r?\\nversion = "${newVersion}"`).test(c),
);

// 4. 安卓 versionName / versionCode（兼容 `findProperty(...) ?: 默认值` 与纯字面量两种写法）
patch(
  "android/app/build.gradle.kts",
  (c) => {
    const next = c.replace(/^(\s*versionCode\s*=\s*(?:.*?\?:\s*)?)\d+\s*$/m, `$1${versionCode}`);
    return next.replace(/^(\s*versionName\s*=\s*(?:.*?\?:\s*)?)"[^"]*"\s*$/m, `$1"${newVersion}"`);
  },
  (c) =>
    new RegExp(`versionName\\s*=\\s*(?:.*?\\?:\\s*)?"${newVersion}"`).test(c) &&
    new RegExp(`versionCode\\s*=\\s*(?:.*?\\?:\\s*)?${versionCode}\\b`).test(c),
);

// 5. package-lock.json（审计 B43：锁文件里的 version 一直停在旧版，
//    npm ci 会提示清单与锁文件不一致）
patch(
  "package-lock.json",
  (c) => {
    const lock = JSON.parse(c);
    lock.version = newVersion;
    if (lock.packages && lock.packages[""]) lock.packages[""].version = newVersion;
    return JSON.stringify(lock, null, 2) + "\n";
  },
  (c) => {
    const lock = JSON.parse(c);
    return (
      lock.version === newVersion &&
      (!lock.packages || !lock.packages[""] || lock.packages[""].version === newVersion)
    );
  },
);

if (process.exitCode) {
  console.error(`版本号同步未全部成功（安卓 versionCode 目标值=${versionCode}）。`);
} else {
  console.log(`${dryRun ? "[dry] 未写入任何文件。" : "完成。"}（安卓 versionCode=${versionCode}）`);
}
