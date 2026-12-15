#!/usr/bin/env node
/**
 * 准备随包内置的 Java 21（arm64）运行时资产。
 *
 * 元数据（URL / size / sha256）从 `src-tauri/src/java.rs` 的 `JRE_MIRRORS` 解析，
 * 避免构建脚本与运行期校验各维护一份哈希。已存在且校验通过时直接跳过。
 *
 * 用法：
 *   node scripts/ensure-jre.mjs
 */
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join, resolve } from "node:path";

const ROOT = join(dirname(fileURLToPath(import.meta.url)), "..");

export function readBundledJreSpec(root = ROOT) {
  const source = readFileSync(join(root, "src-tauri", "src", "java.rs"), "utf8");
  const blocks = source.matchAll(/JreMirrorSource\s*\{([\s\S]*?)\}/g);
  for (const match of blocks) {
    const body = match[1];
    const version = /java_version:\s*(\d+)/.exec(body)?.[1];
    const arch = /arch:\s*"([^"]+)"/.exec(body)?.[1];
    if (version !== "21" || arch !== "arm64-v8a") continue;
    const url = /url:\s*"([^"]+)"/.exec(body)?.[1];
    const sha256 = /sha256:\s*"([0-9a-fA-F]{64})"/.exec(body)?.[1]?.toLowerCase();
    const size = Number((/size:\s*([\d_]+)/.exec(body)?.[1] ?? "").replaceAll("_", ""));
    if (!url || !sha256 || !Number.isFinite(size) || size <= 0) {
      throw new Error("java.rs 中 Java 21 arm64 的 JRE_MIRRORS 条目缺少 url/sha256/size");
    }
    return { url, sha256, size };
  }
  throw new Error("java.rs 中找不到 Java 21 / arm64-v8a 的 JRE_MIRRORS 条目");
}

function sha256OfFile(file) {
  return createHash("sha256").update(readFileSync(file)).digest("hex");
}

export async function ensureBundledJre({ root = ROOT, log = console.log } = {}) {
  const spec = readBundledJreSpec(root);
  const targetDir = join(root, "android", "app", "src", "main", "assets", "jre", "jre-21");
  const target = join(targetDir, "jre21-android-arm64.tar.xz");
  mkdirSync(targetDir, { recursive: true });

  const verify = (file) => {
    if (!existsSync(file)) return false;
    const actualSize = readFileSync(file).length;
    if (actualSize !== spec.size) return false;
    return sha256OfFile(file) === spec.sha256;
  };

  if (verify(target)) {
    log(`  JRE 21 arm64 已存在且校验通过：${target}`);
    return target;
  }
  if (existsSync(target)) {
    log("  现有 JRE 资产校验不匹配，重新下载");
    rmSync(target, { force: true });
  }

  log(`  下载 JRE 21 arm64（${(spec.size / 1024 / 1024).toFixed(1)} MB）…`);
  const resp = await fetch(spec.url, { redirect: "follow" });
  if (!resp.ok) throw new Error(`下载 JRE 失败：HTTP ${resp.status} ${spec.url}`);
  const buf = Buffer.from(await resp.arrayBuffer());
  if (buf.length !== spec.size) {
    throw new Error(`JRE 大小不符：期望 ${spec.size}，实际 ${buf.length}`);
  }
  const actualSha = createHash("sha256").update(buf).digest("hex");
  if (actualSha !== spec.sha256) {
    throw new Error(`JRE SHA-256 不符：期望 ${spec.sha256}，实际 ${actualSha}`);
  }
  writeFileSync(target, buf);
  log(`  JRE 21 arm64 已写入并通过校验：${target}`);
  return target;
}

async function main() {
  try {
    await ensureBundledJre();
  } catch (error) {
    console.error(error?.message ?? String(error));
    process.exitCode = 1;
  }
}

const invokedPath = process.argv[1] ? resolve(process.argv[1]) : "";
if (invokedPath === fileURLToPath(import.meta.url)) {
  await main();
}
