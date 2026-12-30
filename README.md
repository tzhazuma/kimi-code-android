# Kimi Code for Android（类 DSH 架构移植）

把 Kimi Code（npm 官方包 `@moonshot-ai/kimi-code`，本仓库默认 `2.11.1`）像 **DSH Android** 一样做成**原生 Android APK** 在安卓上运行：

- **内嵌 bionic Node 运行时**：APK `jniLibs` 内置 Node `v26.4.0`（ARM64 ELF 以 `libnode.so` 命名随包解压到 `nativeLibraryDir` 直接执行，满足 Kimi Code `node >= 24.15.0` 要求）。
- **自带完整 bash 用户态与 shell 兼容层**：沿用 DSH 的 Termux bootstrap 前缀解包（APK 自带真实 `bash`、coreutils、`dpkg` shim），兜底 `libbashsh.so` 软链（`bash`/`sh` -> `/system/bin/sh`），另附 `librg.so`（ripgrep）。**Termux 只是可选的后端扩展，不依赖 Termux 也能运行 Kimi Code 本体与工具**。
- **前台 Service 托管 Node 服务**：`KimiService`（`foregroundServiceType="specialUse"`）保活本地 `kimi web` 服务，切换应用不会被回收；退出界面服务仍存活。
- **WebView 加载 Kimi 官方 Web UI**：运行 `libnode.so dist/main.mjs web --host 127.0.0.1 --port <自动选空闲端口> --no-open --json`，解析就绪 JSON 中的 `origin` 和临时 bearer token，WebView 直接打开 `origin + "/#token=" + token` 完成前端自动登录（Kimi Web 前端原生读取 `#token=` fragment）。
- **包名**：`com.azuma.kimicode`，版本 `2.11.1 (21101)`，`minSdk 24 / targetSdk 28`（沿用 DSH 的 targetSdk 28 以保留应用私有目录内二进制 `execve` 能力），`debuggable=true`（便于 `run-as` 部署配置与排查）。所有 `.so` 与原生库均已按 16KB 页大小 `zipalign -P 16` 对齐并用标准 debug 签名。

## 已验证的真机表现（arm64 平板）

- 内嵌 Node 启动自检输出 `NODE_OK v26.4.0 android/arm64`；自带 bash 自检 `BASH_OK aarch64`（`rc=0`）。
- Kimi Web 服务约 2.7 秒启动成功并输出就绪 JSON；WebView 正常进入官方 Web UI。
- 部署用户本地 Kimi 配置和 OAuth 凭证后，在**手机内部**用内嵌 Node 执行 `main.mjs -p "..." -m kimi-code/k3.2-flash`，模型真实返回结果且 `RC=0`（API 与模型链路完整打通）。

## 隐私说明（重要）

- **仓库与本 Release APK 内不含任何 API Key、OAuth token 或用户个人配置**。APK 只打包公开的 npm `@moonshot-ai/kimi-code` 前端/CLI 包与公开的 Node/Termux 运行时库。
- `scripts/configure-device.sh` 在你运行时才从你本机的 `~/.kimi-code/` 读取 `config.toml`、`credentials/`、`oauth/`，直接通过 `adb` 推入手机应用私有目录 `files/.kimi-code/`（权限 `700`/`600`），不落地到本仓库。`config.example.toml` 仅为占位示例。

## 安装

在 Releases 下载 `kimi-code-2.11.1-android.apk`：
```bash
adb install -r kimi-code-2.11.1-android.apk
```
首次冷启动会自动解包运行时库、Kimi bundle 与内置 bash 前缀（约数秒），随后自动打开官方 Web UI（顶部有 SAF Open/Save 等文件入口按钮，启动完成后自动隐藏日志栏）。如只想用 Termux 里的 bash 环境，也可给 App 授予 `com.termux.permission.RUN_COMMAND`。

## 部署你的 API / 模型配置（可选）

确保手机已 `adb connect` 后：
```bash
ADB_SERIAL=192.168.x.x:端口 MODEL=kimi-code/k3.2-flash ./scripts/configure-device.sh
```
默认从 `~/.kimi-code` 读取配置与凭证（可用 `SRC_KIMI_HOME` 指定其他目录），把默认模型设为 `MODEL`（不传则设为 `kimi-code/k3.2-flash`）。之后打开 App 即自动使用该配置与模型。

## 从源码构建

```bash
# 准备 npm 官方包 + Node 运行时库（可用 gh 自动下载公开 DSH Release APK，或指定本地 DSH_APK）
DSH_APK=/path/to/dsh-android.apk ./scripts/prepare-bundles.sh
# 编译并签名（默认用 ~/.android/debug.keystore，可用 KS/KS_PASS/KS_ALIAS 指定）
JAVA_HOME=/opt/homebrew/opt/openjdk@21 GRADLE=/path/to/gradle ./scripts/build.sh
```

## 架构来源与许可

- Kimi Code 本体：公开 npm `@moonshot-ai/kimi-code`（MIT License，仓库 `MoonshotAI/kimi-code`）。
- Android 外壳与运行时思路：参考并复用 DSH Android（`tzhazuma/dsh-android`）的成熟原生 Node + 前台服务 + WebView + Termux 桥接架构（包括 `libbashsh.so`、`librg.so`、Termux bootstrap 与 SAF/TermuxBridge Java 类，包名与业务逻辑已改为 Kimi Code）。
