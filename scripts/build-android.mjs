#!/usr/bin/env node
/**
 * 安卓打包（把「顺序」这件容易踩的事固化成一条命令）。
 *
 * 用法：
 *   node scripts/build-android.mjs                     # arm64 debug
 *   node scripts/build-android.mjs x86_64              # 模拟器
 *   node scripts/build-android.mjs arm64 --release     # release 包
 *   node scripts/build-android.mjs arm64 --install     # 打完装到设备（多设备要 --device）
 *   node scripts/build-android.mjs arm64 --install --device 685b26c4
 *
 * ## 为什么需要它
 *
 * 顺序是硬要求：**先编译 Rust → 再拷 .so 进 jniLibs → 最后 gradle 打包**。
 * 顺序颠倒的话 APK 里装的是上一个版本的 .so，表现为「改了没生效」，
 * 而且 `adb install -r` 看不出任何异常。
 *
 * ## 与旧版的区别（2026-10-25）
 *
 * 旧脚本是 Tauri 时代的：要先跑 `npm run build:web-assets` 把 index.html 塞进
 * assets、还要 `touch lib.rs` 逼 `generate_context!` 重跑；NDK 与 adb 路径写死
 * 在某个人的 `C:\Users\...` 里。这些现在**全部不需要**（纯 JNI，没有 WebView、
 * 没有 generate_context!）。现在路径从 `ANDROID_HOME` / `NDK` 推导。
 */
import { execFileSync } from "node:child_process";
import { copyFileSync, existsSync, mkdirSync, readdirSync, statSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { ensureBundledJre } from "./ensure-jre.mjs";

// 仓库根从脚本自身位置推导，不依赖 process.cwd()：
// 在 `android/` 或任何子目录里执行 `node ../scripts/build-android.mjs` 时，
// 旧写法会把 `src-tauri` 拼到错误的地方，第 1 步就报「找不到 Cargo.toml」。
const ROOT = join(dirname(fileURLToPath(import.meta.url)), "..");
const RUST_DIR = join(ROOT, "src-tauri");
const ANDROID_DIR = join(ROOT, "android");

const ABIS = {
  arm64: { rust: "aarch64-linux-android", cc: "aarch64-linux-android", jni: "arm64-v8a", gradle: "Arm64" },
  x86_64: { rust: "x86_64-linux-android", cc: "x86_64-linux-android", jni: "x86_64", gradle: "X86_64" },
  arm: { rust: "armv7-linux-androideabi", cc: "armv7a-linux-androideabi", jni: "armeabi-v7a", gradle: "Arm" },
};

const argv = process.argv.slice(2);
const isRelease = argv.includes("--release");
const shouldInstall = argv.includes("--install");
/** 只跑第 1 步（Rust 编译），跳过 .so 同步与 gradle —— 改 Rust 时迭代用。 */
const rustOnly = argv.includes("--rust-only");
/** 明确允许 release 使用 debug 签名（仅本地验证包；默认缺正式密钥直接失败）。 */
const allowDebugSigning = argv.includes("--allow-debug-signing");
/** 本地离线调试可跳过内置 JRE 资产准备（正式发布包必须带）。 */
const skipJre = argv.includes("--skip-jre");

/** 带值的长选项：它们的**值**也不以 `--` 开头，找 ABI 时必须跳过。 */
const deviceIdx = argv.indexOf("--device");
const device = deviceIdx >= 0 ? argv[deviceIdx + 1] : null;
if (deviceIdx >= 0 && (!device || device.startsWith("--"))) {
  console.error("--device 后面要跟设备序列号（先用 adb devices 看当前连着哪些）");
  process.exit(1);
}
// 不加这段过滤的话，`--install --device 685b26c4`（省略 ABI 用默认 arm64）会把
// 序列号当成 ABI，报「未知 ABI: 685b26c4」。
const abiName =
  argv.find((a, i) => !a.startsWith("--") && !(deviceIdx >= 0 && i === deviceIdx + 1)) ?? "arm64";
const abi = ABIS[abiName];
if (!abi) {
  console.error(`未知 ABI: ${abiName}（可选：${Object.keys(ABIS).join(" / ")}）`);
  process.exit(1);
}

const SDK =
  process.env.ANDROID_HOME ||
  process.env.ANDROID_SDK_ROOT ||
  (process.env.LOCALAPPDATA ? join(process.env.LOCALAPPDATA, "Android", "Sdk") : "");
const HOST = { win32: "windows-x86_64", darwin: "darwin-x86_64" }[process.platform] ?? "linux-x86_64";

/** 找 NDK 里版本号最大的那个（不写死 r27c）。 */
function ndkBin() {
  if (process.env.NDK) return join(process.env.NDK, "toolchains", "llvm", "prebuilt", HOST, "bin");
  const ndkRoot = join(SDK, "ndk");
  if (!existsSync(ndkRoot)) {
    throw new Error("找不到 NDK：设置 ANDROID_HOME 或 NDK 环境变量");
  }
  const newest = readdirSync(ndkRoot).sort((a, b) => a.localeCompare(b, undefined, { numeric: true })).pop();
  return join(ndkRoot, newest, "toolchains", "llvm", "prebuilt", HOST, "bin");
}

function step(title) {
  console.log(`\n=== ${title} ===`);
}

/**
 * Windows 上必须走 shell（`.cmd` / `.bat` 不能被 execFileSync 直接执行），
 * 代价是 Node 把「命令 + 参数」用空格拼起来、**不加引号** —— 仓库路径里带空格时
 * （`C:\Users\Zhang San\...`），APK 路径会被拆成两段，adb 报 Unknown option /
 * cannot open，看上去像安装失败。含空白的参数这里自己补上引号。
 */
function run(cmd, args, opts = {}) {
  const shell = process.platform === "win32";
  const finalArgs = shell ? args.map((a) => (/\s/.test(a) ? `"${a}"` : a)) : args;
  execFileSync(cmd, finalArgs, { stdio: "inherit", shell, ...opts });
}

const bin = ndkBin();

/**
 * NDK 里该 ABI 的 clang 包装脚本。
 *
 * Windows 上必须取 `.cmd`（另一个同名文件是给 MSYS 用的 shell 脚本，
 * execFileSync 跑不起来）；按名字升序取第一个 = 该 NDK 提供的最低 API level
 *（r27 上是 21）。比 minSdk(24) 更保守：低 API 目标不会引入新版符号，链接更安全。
 */
function clangFor(prefix) {
  const suffix = process.platform === "win32" ? ".cmd" : "";
  const candidates = readdirSync(bin)
    .filter((f) => f.startsWith(prefix) && f.endsWith(`-clang${suffix}`) && !f.includes("++"))
    .sort((a, b) => a.localeCompare(b, undefined, { numeric: true }));
  if (!candidates.length) throw new Error(`NDK 里找不到 ${prefix}*-clang${suffix}`);
  return join(bin, candidates[0]);
}

step(`1/3 编译 Rust（${abi.rust}，${isRelease ? "release" : "debug"}）`);
const cc = clangFor(abi.cc);
const env = {
  ...process.env,
  [`CC_${abi.rust.replace(/-/g, "_")}`]: cc,
  // ⚠️ Windows 上 cc 的结尾是 `-clang.cmd`，旧写法只同意 `-clang$`，替换不生效，
  // CXX_ 就被指到了 C 编译器上（一旦有 C++ 源码，报的是一堆看不懂的语法错）。
  [`CXX_${abi.rust.replace(/-/g, "_")}`]: cc.replace(/(-clang)(\.(?:cmd|exe))?$/, "-clang++$2"),
  [`AR_${abi.rust.replace(/-/g, "_")}`]: join(bin, process.platform === "win32" ? "llvm-ar.exe" : "llvm-ar"),
  // 链接器必须显式指向 NDK clang wrapper：不能依赖被 .gitignore 忽略的本机 .cargo/config.toml
  [`CARGO_TARGET_${abi.rust.toUpperCase().replace(/-/g, "_")}_LINKER`]: cc,
  // 16KB 页对齐：本地也需要（CI 由 release.yml 的 CARGO_TARGET_*_RUSTFLAGS 提供）
  [`CARGO_TARGET_${abi.rust.toUpperCase().replace(/-/g, "_")}_RUSTFLAGS`]:
    "-C link-arg=-Wl,-z,max-page-size=16384",
};
run("cargo", ["build", "--target", abi.rust, ...(isRelease ? ["--release"] : [])], { cwd: RUST_DIR, env });

if (rustOnly) {
  console.log("\n--rust-only：Rust 编译完成，跳过 .so 同步与 gradle。");
  process.exit(0);
}

step("2/3 同步 .so 到 jniLibs");
const profile = isRelease ? "release" : "debug";
const so = join(RUST_DIR, "target", abi.rust, profile, "libqookix_lib.so");
if (!existsSync(so)) throw new Error(`没有产出 ${so}`);
const dest = join(ANDROID_DIR, "app", "src", "main", "jniLibs", abi.jni, "libqookix_lib.so");
// 仓库里只有 arm64-v8a / x86_64 两个目录，打 arm(armeabi-v7a) 时 copyFileSync 会
// 直接 ENOENT；目录不存在就建出来，别让「少个空目录」看起来像编译失败。
mkdirSync(dirname(dest), { recursive: true });
copyFileSync(so, dest);
console.log(`  ${(statSync(dest).size / 1024 / 1024).toFixed(1)} MB → ${abi.jni}/libqookix_lib.so`);

if (isRelease && !allowDebugSigning && !process.env.QOOKIX_KEYSTORE) {
  console.error(
    "release 构建缺少正式签名环境变量（QOOKIX_KEYSTORE / QOOKIX_KEYSTORE_PASSWORD / QOOKIX_KEY_ALIAS / QOOKIX_KEY_PASSWORD）。\n" +
      "如仅本地验证，请显式加 --allow-debug-signing（产物为 debug 签名，无法覆盖正式包）。",
  );
  process.exit(1);
}

if (!skipJre) {
  step("准备内置 Java 21 运行时");
  await ensureBundledJre({ log: (line) => console.log(line) });
} else {
  console.log("\n--skip-jre：跳过内置 JRE 资产检查（仅用于本地调试）");
}

step(`3/3 gradle assemble${abi.gradle}${isRelease ? "Release" : "Debug"}`);
run(
  process.platform === "win32" ? ".\\gradlew.bat" : "./gradlew",
  [
    `:app:assemble${abi.gradle}${isRelease ? "Release" : "Debug"}`,
    ...(isRelease && allowDebugSigning ? ["-PallowDebugSigning=true"] : []),
    "--no-daemon",
  ],
  { cwd: ANDROID_DIR, shell: process.platform === "win32" },
);

const apkDir = join(ANDROID_DIR, "app", "build", "outputs", "apk", abiName, profile);
// 目录里可能同时躺着上一版留下的 APK（AGP 在输出多于一个产物时会带版本号后缀）。
// 取修改时间最新的那个，否则 `--install` 有可能把旧包推到设备上，而日志一切正常。
const apk = existsSync(apkDir)
  ? (readdirSync(apkDir)
      .filter((f) => f.endsWith(".apk") && !f.endsWith("-unsigned.apk"))
      .map((f) => ({ f, at: statSync(join(apkDir, f)).mtimeMs }))
      .sort((a, b) => b.at - a.at)[0]?.f ?? null)
  : null;
// gradle 退出码为 0 不代表产物在约定位置：flavor 名或 AGP 的输出目录一变，
// 这里就会「什么都没找到但脚本照常成功」，正是本脚本最想消灭的那种假成功。
if (!apk) {
  throw new Error(
    `gradle 跑完了，但 ${apkDir} 里没有 APK\n` +
      `  （flavor 名 / 输出目录约定变了？别把「没产物」当成功）`,
  );
}
console.log(`  ${join(apkDir, apk)}`);

if (shouldInstall) {
  step("安装到设备");
  const adb = join(SDK, "platform-tools", process.platform === "win32" ? "adb.exe" : "adb");

  // ⚠️ 2026-10-28：多设备时必须显式指定。
  //
  // 踩过的坑：同时连着真机和模拟器时，`adb install` 会报
  // "more than one device/emulator" 然后失败 —— 但脚本当时没把退出码
  // 当回事，输出看起来一切正常。结果一整天的改动全装到了模拟器上，
  // 真机还停在旧版本，而人和脚本都以为装好了。
  //
  // 现在：多台设备且没给 --device 就直接报错，并把设备列出来。
  const listed = execFileSync(adb, ["devices"], { encoding: "utf8" });
  const serials = listed
    .split("\n")
    .slice(1)
    .map((l) => l.trim())
    .filter((l) => /\tdevice$/.test(l))
    .map((l) => l.split("\t")[0]);

  if (!device && serials.length > 1) {
    throw new Error(
      `检测到 ${serials.length} 台设备：${serials.join(", ")}\n` +
        `  请用 --device <serial> 指定要装哪台，例如：\n` +
        `  node scripts/build-android.mjs ${abiName} --install --device ${serials[0]}`,
    );
  }
  if (device && !serials.includes(device)) {
    throw new Error(`--device ${device} 不在已连接设备里（当前：${serials.join(", ") || "无"}）`);
  }

  const target = device ? ["-s", device] : [];
  run(adb, [...target, "install", "-r", join(apkDir, apk)]);
  // 装完再确认一次版本，避免「Success 但其实装到别的机器」
  //
  // ⚠️ 包名要跟着变体走：debug 变体的 applicationId 带 `.dev` 后缀
  // （build.gradle.kts 的 applicationIdSuffix）。写死 `com.zhayi.qookix`
  // 会去读**旧的 release 包**，于是「装好并显示版本」其实验证的是另一个应用。
  const pkg = isRelease ? "com.zhayi.qookix" : "com.zhayi.qookix.dev";
  try {
    const ver = execFileSync(adb, [...target, "shell", "dumpsys", "package", pkg], {
      encoding: "utf8",
    })
      .split("\n")
      .find((l) => l.includes("versionName="));
    if (ver) console.log(`  已安装：${ver.trim()}`);
  } catch {
    // 查不到就算了，不影响主流程
  }
} else {
  step("跳过安装（加 --install 可自动装）");
}

console.log("\n完成。");
