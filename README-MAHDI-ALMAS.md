# MAHDI AI ALMAS

**MAHDI AI ALMAS** is a standalone, side-by-side Android edition of the AI coding-agent workspace, rebuilt with a premium 3D cosmic identity, an auto-approval engine, and a permanent self-hosted updater.

- **Package:** `ai.mahdial` (installs alongside any existing AntiGem/AntiGem Beta build — its data, providers, preferences and folders stay untouched)
- **Version:** `2.0.0-MAHDI-ALMAS` (`versionCode 200`)
- **ABIs:** `arm64-v8a`, `armeabi-v7a` (native runtime is arm64; 32-bit devices can connect in server mode)
- **Copyright:** © 2026 MAHDI AI ALMAS — All rights reserved.

## Highlights

### Premium 3D identity
- Rounded-square obsidian/cosmic-navy launcher icon with golden/cyan rim glow, extruded metallic “M”, emerald → cyan → violet → gold gemstone gradients, bevels, specular highlight, ambient occlusion, orbital ring and sparkles.
- Adaptive icon (background / foreground / monochrome themed icon), legacy mipmaps at all densities, round icons, 512 px store master, matching splash icon and **MAHDI AI ALMAS** wordmark.
- Full visible rebrand across UI strings, notifications, widgets, history, Teams, splash, documents provider and About/copyright rows.

### Auto-Approve (Settings → Chat & navigation → Auto-Approve)
- Master switch: **قبول تلقائي للأوامر والأذونات (Auto-Approve)**.
- Granular toggles: shell commands, file edits, package installs, network access.
- Safety deny-list: `rm -rf /`, `mkfs`, raw `dd` device writes and fork bombs are **never** auto-approved and stay manual.
- Plan reviews (Claude `ExitPlanMode`, dsh plan review, plan markdown) always remain manual.
- Inline status: `✓ تمت الموافقة تلقائياً: <action>`.
- Persistent on-device audit log with clear action.
- Environment flags for local shells/PRoot when enabled: `AND_CODE_AUTO_APPROVE=1`, `MAHDI_AUTO_APPROVE=1`, `CI=true`, `DEBIAN_FRONTEND=noninteractive`, `NPM_CONFIG_YES=true`, `GIT_TERMINAL_PROMPT=0`.

### Permanent self-hosted updater
- APK: `https://github.com/zxcvbnm0099/MAHDI-AI-ALMAS/releases/latest/download/mahdi-ai-almas.apk`
- Manifest: `https://raw.githubusercontent.com/zxcvbnm0099/MAHDI-AI-ALMAS/main/update.json`
- jsDelivr fallback: `https://cdn.jsdelivr.net/gh/zxcvbnm0099/MAHDI-AI-ALMAS@main/update.json`
- Manifest schema: `versionCode`, `versionName`, `appName`, `apkUrl`, `mirrorUrls`, `sha256`, `sizeBytes`, `changelog`, `force`.
- Automatic mirror fallback, SHA-256 verification, download progress and install via PackageInstaller/FileProvider.

## Build

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk \
ANDROID_HOME=/workspace/android-sdk \
sh gradlew :app:assembleRelease \
  -PappId=ai.mahdial -PappName="MAHDI AI ALMAS" \
  --offline --console=plain
```

The signed release APK is written to `app/build/outputs/apk/release/` and copied to `output/MAHDI-AI-ALMAS-v2.0.0-MAHDI-ALMAS.apk`.

## Update manifest

`scripts/publish_mahdi.sh` generates `update.json` from the real `output/mahdi-ai-almas.apk` and `version.json` without changing any remote repository. Publishing assets requires both `--publish` and `MAHDI_PUBLISH_CONFIRM=YES`; the script never creates a repository or pushes a branch. Commit the generated `update.json` through a pull request.

## Verify

```bash
sha256sum output/mahdi-ai-almas.apk
/workspace/aapt2-bin/aapt2 dump badging output/mahdi-ai-almas.apk | head
```

## License / rights

© 2026 MAHDI AI ALMAS — All rights reserved. Based on the open-source AntiGem codebase and its bundled components; their original licenses and attributions remain in place.
