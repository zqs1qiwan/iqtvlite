# IQTV Lite 正式签名与 GitHub 手动发版指南

本文档面向仓库维护者，说明如何生成固定签名密钥（Keystore）、在 GitHub Secrets 中配置，以及如何手动触发正式生产包（`tv.iqtvlite.app`）与 GitHub Release 发布。

> **重要提醒**：Android 对同一包名（`tv.iqtvlite.app`）的覆盖安装及应用内自动更新要求签名证书完全一致。  
> 若更换新证书发布新版本，已安装旧证书版本（如 `v0.1.0` 使用原证书）的设备需先卸载重装一次；确定并长期保留同一套正式密钥后，后续所有更新均可直接覆盖安装。

---

## 1. 生成自定义 Keystore（一次即可）

在已安装 JDK（包含 `keytool`）的电脑本地执行：

```powershell
keytool -genkeypair -v -keystore iqtvlite-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias iqtvlite
```

- 按提示设置密钥库密码与密钥密码并妥善离线备份 `.jks` 文件与口令。
- **切勿**将 `.jks` / `.keystore` 文件或任何明文密码提交到 Git 仓库。

将生成的证书转为无换行单行 Base64 字符串（Windows PowerShell 示例，直接复制到剪贴板）：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("iqtvlite-release.jks")) | Set-Clipboard
```

---

## 2. 在 GitHub 配置 Repository Secrets

打开仓库页面 → **`Settings`** → 左侧栏 **`Secrets and variables`** → **`Actions`** → **`Repository secrets`** → 点击 **`New repository secret`**，新建以下 **4 个**密钥（必须全部配置，否则无法构建并发布正式签名包）：

| Secret 名称 | 说明 |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | 上一步导出的 `.jks` / `.keystore` 单行 Base64 内容 |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore 密钥库密码（`storepass`） |
| `RELEASE_KEY_ALIAS` | 生成密钥时指定的 `-alias` 别名（例如 `iqtvlite`） |
| `RELEASE_KEY_PASSWORD` | 该别名的密钥密码（若与密钥库密码相同，填写一致即可） |

> 注：[.github/workflows/apk.yml](../.github/workflows/apk.yml) 同时向下兼容 `VALIDATION_KEYSTORE_*` 与 `ANDROID_SIGNING_*` 命名，优先读取 `RELEASE_KEYSTORE_*`。

---

## 3. 手动触发构建与发版

通过 PR 合入 `main`，等 PR 的 Rust 和 Android 检查通过。PR 正文用 `Refs #编号` 关联问题，让待发布的问题保持开启。正式 APK 发布后，核对版本、签名、两个下载入口及校验和，再在 Issue 回复发布链接并关闭。

打开仓库 **`Actions`** → 选择 **`IQTV Lite Build & Release`** → 点击 **`Run workflow`**：

- **`release_version`**：正式版本名称，例如 `0.1.1`（发布 Release 时会自动加 `v` 前缀生成 `v0.1.1`）。
- **`release_version_code`**：递增整型版本号，例如 `101`。
- **`build_release_apk`**：保持勾选（构建 `tv.iqtvlite.app` 正式包并上传至工作流产物 `iqtvlite-release-apk`）。
- **`publish_github_release`**：
  - 不勾选：仅运行单测、静态检查并生成工作流内可下载的正式签名 APK，适合发版前验证。
  - 勾选：从 `main` 发布。工作流校验包名、版本、上一版正式 APK 的签名和递增版本号，再发布带 `SHA256SUMS.txt` 的版本化 Release，并更新 `latest` 滚动入口。发布使用本次工作流构建并校验的 APK，已存在的版本标签会阻止发布。

---

## 4. 老安卓（Legacy）通道发布

老安卓版（Android 4.2 ~ 6.0）是**独立通道**，包名 `tv.iqtvlite.legacy`，与主线 `tv.iqtvlite.app` 不是同一个应用：

| 项目 | 主线通道 | Legacy 通道 |
| --- | --- | --- |
| workflow | `apk.yml`（`IQTV Lite Build & Release`） | `apk-legacy.yml`（`IQTV Lite Legacy ...`） |
| 包名 | `tv.iqtvlite.app` | `tv.iqtvlite.legacy` |
| 版本号 | `0.3.4` | `0.3.4-legacy` |
| Release tag | `v0.3.4` + 滚动 `latest` | `v0.3.4-legacy` + 滚动 `legacy-latest` |
| 资产前缀 | `IQTV-Lite-v0.3.4.apk` / `-arm64-v8a` / `-armeabi-v7a` / `-latest.apk` | `IQTV-Lite-android4-legacy-*.apk` |

发版步骤：**Actions** → **`IQTV Lite Legacy (Android 4.2+) Build & Release`** → **`Run workflow`**：

- `release_version`：`0.3.4-legacy`（不带 `-legacy` 会自动补上，带 `v` 会自动去掉）。
- `release_version_code`：留空即按版本号推导（`0.3.4` → `304`），需要自定义再填。
- `publish_github_release`：勾选后只写入 legacy 通道的 `v<ver>-legacy` 与 `legacy-latest` 两个 Release，`make_latest=false`，不会抢主线的 `/releases/latest` 指针。

**铁律**：legacy 资产不得挂到主线 `v*` / `latest` Release 上，主线资产也不得挂到 legacy Release 上。两边应用内更新各自只认自己通道的 tag 与资产名（主线 `UpdateChecker` 会拒绝含 `legacy` / `android4` / ABI 拆分标记的资产；legacy `LegacyUpdater` 只扫 `-legacy` 结尾的 tag）。发布后用下面的命令确认没有串道：

```bash
# 主线 latest：不应出现 android4-legacy 资产（输出为空即干净）
curl -s https://api.github.com/repos/zqs1qiwan/iqtvlite/releases/latest \
  | grep -o '"name": "[^"]*android4-legacy[^"]*"' || echo "mainline clean"

# legacy 通道：只应有两个 android4-legacy 资产
curl -s https://api.github.com/repos/zqs1qiwan/iqtvlite/releases/tags/legacy-latest \
  | grep -o '"name": "[^"]*\.apk"' | sort -u
```

老安卓滚动下载直链：`https://github.com/zqs1qiwan/iqtvlite/releases/download/legacy-latest/IQTV-Lite-android4-legacy-latest.apk`。
