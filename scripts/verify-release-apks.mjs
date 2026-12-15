import { execFileSync } from "node:child_process";
import { ANDROID_VERSION_NAME, CHANNEL_MAX, androidVersionCode } from "./android-version.mjs";

const EXPECTED_PACKAGE = "com.zhayi.qookix";

function normalizeSha256(value) {
  return String(value ?? "").replaceAll(":", "").trim().toLowerCase();
}

function verifyReleaseApks(tag, aapt, apksigner, expectedCertSha256, apks) {
  const usage = "用法: node scripts/verify-release-apks.mjs <vX.Y.Z[-betaN]> <aapt> <apksigner> <expected-cert-sha256> <arm64.apk> <x86_64.apk>";
  const versionName = tag?.startsWith("v") ? tag.slice(1) : "";
  const version = ANDROID_VERSION_NAME.exec(versionName);
  const expectedCert = normalizeSha256(expectedCertSha256);
  if (!version || !aapt || !apksigner || !/^[0-9a-f]{64}$/.test(expectedCert) ||
      apks.length !== 2 || apks[0] === apks[1] || apks.some((p) => p.endsWith("-unsigned.apk"))) {
    throw new Error(usage);
  }

  const [, majorText, minorText, patchText, channel, preText] = version;
  const [major, minor, patch] = [majorText, minorText, patchText].map(Number);
  const pre = channel ? Number(preText) : 0;
  const versionCode = androidVersionCode(major, minor, patch, channel, pre);
  if (minor > 99 || patch > 99 || (channel && (pre < 1 || pre > CHANNEL_MAX[channel])) ||
      !Number.isInteger(versionCode) || versionCode < 1 || versionCode > 2_147_483_647) {
    throw new Error(`${tag} 无法编码为有效的 Android versionCode`);
  }

  const expectedAbis = ["arm64-v8a", "x86_64"];
  // 两个 APK 都必须匹配同一预期版本、包名与 ABI，并用与发布 keystore 一致的证书签名。
  for (let i = 0; i < apks.length; i++) {
    const apk = apks[i];
    const badging = execFileSync(aapt, ["dump", "badging", apk], { encoding: "utf8" });
    const pkg = badging.split(/\r?\n/).find((line) => line.startsWith("package: ")) ?? "";
    const actualName = /\bversionName='([^']*)'/.exec(pkg)?.[1];
    const actualCode = /\bversionCode='([1-9]\d*)'/.exec(pkg)?.[1];
    const actualPackage = /\bname='([^']+)'/.exec(pkg)?.[1];
    if (actualName !== versionName || actualCode !== String(versionCode)) {
      throw new Error(`${apk}: versionName=${actualName ?? "缺失"}, versionCode=${actualCode ?? "缺失或无效"}；${tag} 要求 versionName=${versionName}, versionCode=${versionCode}`);
    }
    if (actualPackage !== EXPECTED_PACKAGE) {
      throw new Error(`${apk}: 包名为 ${actualPackage ?? "缺失"}，release 必须是 ${EXPECTED_PACKAGE}（不能是 .dev）`);
    }
    const nativeCode = badging.split(/\r?\n/).find((line) => line.startsWith("native-code:")) ?? "";
    if (!nativeCode.includes(`'${expectedAbis[i]}'`)) {
      throw new Error(`${apk}: native-code 不包含期望 ABI ${expectedAbis[i]}：${nativeCode}`);
    }
    const certOut = execFileSync(apksigner, ["verify", "--print-certs", apk], { encoding: "utf8" });
    const certLine = certOut.split(/\r?\n/).find((line) => line.includes("certificate SHA-256 digest")) ?? "";
    const actualCert = normalizeSha256(/:([0-9a-fA-F]{64})/.exec(certLine)?.[1] ?? /:\s*([0-9a-fA-F]{64})/.exec(certLine)?.[1] ?? "");
    if (actualCert !== expectedCert) {
      throw new Error(`${apk}: 签名证书 SHA-256=${actualCert || "缺失"}，期望 ${expectedCert}`);
    }
    console.log(`${apk}: versionName=${versionName}, versionCode=${versionCode}, package=${actualPackage}, abi=${expectedAbis[i]}, cert=${actualCert}`);
  }
}

const [tag, aapt, apksigner, expectedCertSha256, ...apks] = process.argv.slice(2);
try {
  verifyReleaseApks(tag, aapt, apksigner, expectedCertSha256, apks);
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
