<div align="center">

<img src="docs/favicon.svg" width="72" height="72" alt="InstaBox Logo">

# InstaBox

**简洁、轻量的非官方 InstaBox Android 客户端**

在手机上随时管理云服务器实例、查看实时资源监控与当月用量花费。

[![Release](https://img.shields.io/github/v/release/xyzxiaoma/instabox-mobile?style=flat-square&label=Release&color=111111)](https://github.com/xyzxiaoma/instabox-mobile/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-15803D?style=flat-square)](https://developer.android.com)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20%C2%B7%20Material%203-262626?style=flat-square)](https://developer.android.com/compose)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-525252?style=flat-square)](https://kotlinlang.org)

[界面预览](#界面预览) · [功能特性](#功能特性) · [下载与安装](#下载与安装) · [操作说明](#操作说明) · [安全与权限](#安全与权限) · [从源码构建](#从源码构建)

</div>

---

## 界面预览

界面基于 Jetpack Compose 与 Material 3 构建，采用极简黑白 Bento 卡片布局。以下截图均采集自 Android 14 模拟器演示环境：

| 云服务器 | 服务器详情 | 花费 | 个人中心 |
| :---: | :---: | :---: | :---: |
| <img src="docs/servers.png" width="210" alt="云服务器"> | <img src="docs/details.png" width="210" alt="服务器详情"> | <img src="docs/cost.png" width="210" alt="花费"> | <img src="docs/profile.png" width="210" alt="个人中心"> |

<details>
<summary>查看登录与设备授权流程截图</summary>
<br>

| 登录入口 | 设备码授权 |
| :---: | :---: |
| <img src="docs/login.png" width="240" alt="登录页"> | <img src="docs/auth.png" width="240" alt="设备授权页"> |

</details>

## 功能特性

- **云服务器管理**
  - 展示所有实例的运行状态、模板与分配规格（vCPU / 内存 / 磁盘 / GPU），主力机自动置顶。
  - 支持直接**启动、唤醒、暂停、恢复、删除**实例，以及调整**空闲自动休眠时间**（5–30 分钟或关闭）。
  - 操作进度独立显示在对应卡片上，单台机器操作期间不影响查看或操作其他实例。
- **实时资源监控**
  - 进入服务器详情页即可查看近 5 分钟的 **CPU / 内存趋势曲线**、**数据盘用量**、**网络收发速率**与**磁盘读写速率**；GPU 实例在存在采样数据时还会展示 **GPU 占用与显存**。
  - 监控数据来自 [InstaBox Metrics API](https://instabox.sh/docs/reference/typescript/metrics)，仅在详情页处于前台且实例运行时每 30 秒自动刷新。
  - 实例处于休眠或关机状态时仅展示窗口内历史采样，**查看详情不会唤醒机器**。
- **用量与花费**
  - 对接 `GET /v1/usage`，集中展示个人空间当月用量费用、套餐包含额度、剩余额度、超额费用及分项明细（处理器、内存、存储、出站流量等）。
  - 账期与统计口径以官方 UTC 时间为准。
- **账号管理与应用内更新**
  - 对接 `GET /v1/me`，展示登录账号、当前空间与套餐等级，支持一键退出本机登录。
  - 内置 GitHub Releases 更新检测，支持应用内下载最新 APK、校验 SHA-256 摘要并调起系统安装器完成升级。

## 下载与安装

### 系统要求

- **Android 8.0（API 26）及以上**

### 安装与首次登录

1. 前往 [**GitHub Releases**](https://github.com/xyzxiaoma/instabox-mobile/releases/latest) 下载最新版本的 `InstaBox-x.x.apk` 并安装。
2. 打开应用，点击 **「使用 InstaBox 登录」**，再点击 **「打开官方授权页」**。
3. 在浏览器中核对设备授权码与登录账号并确认授权。
4. 切回应用，客户端将立即自动校验并完成登录。

后续版本可直接在 **「个人中心 → 检查更新」** 中完成应用内升级。

## 操作说明

### 实例状态与操作对应关系

| 当前状态 | 可执行主操作 | 说明 |
| :--- | :--- | :--- |
| 运行中 | 暂停 | 会弹出二次确认提示；暂停将中断当前连接（macOS 实例不支持暂停） |
| 已休眠（自动） | 唤醒 | 恢复因空闲自动休眠的实例 |
| 已暂停（手动） | 恢复 | 恢复手动暂停的实例 |
| 已关机 | 启动 | 启动已关机的实例 |

### 关键使用说明

- **空闲休眠设置**：点击卡片上的休眠时间可在 5–30 分钟之间调整或关闭自动休眠，是否允许修改由当前账号套餐决定（免费机与 macOS 实例不支持修改）。
- **删除保护机制**：主力机（按 `cloud-main` 名称或固定主力机 ID 识别）不提供删除入口；删除普通实例前需核对机器名称二次确认，且提交前会重新校验目标与当前状态。
- **并发与刷新**：若网络波动导致操作结果未确认，请先下拉/点击刷新确认最新状态，避免重复提交。
- **时间与指标口径**：列表更新时间取自手机本地时间，详情页会将服务端采样时间换算为本地时区；各监控指标按接口可用性展示，数据盘用量可能存在一定滞后。

> [!WARNING]
> **删除服务器不可撤销**：确认删除后将永久移除该服务器实例及其持久化磁盘数据，操作前请务必核对机器名称。

> [!NOTE]
> **关于计费数据**：花费页显示的「用量费用」为额度抵扣前的统计数值，且计费数据可能存在延迟，实际扣款请以 InstaBox 官方账单为准。

## 安全与权限

### 安全设计

- **官方直连**：客户端仅直连 `https://api.instabox.sh/v1`，不经过任何第三方中转服务器；全局禁止明文 HTTP 流量（`usesCleartextTraffic="false"`）及系统自动云备份（`allowBackup="false"`）。
- **本地加密存储**：采用官方设备码授权（Device Flow）与会话自动续期，登录权限与官方 CLI 会话一致；访问令牌与刷新令牌通过 **Android Keystore（AES-GCM）** 加密保存于本机。
- **会话隔离与撤销**：在应用内退出登录仅清除本机凭据与密钥，不会使其他已登录设备下线。请仅在本人信任的设备上授权；如手机遗失，请及时在 InstaBox 账号侧撤销对应授权。
- **更新包校验**：应用内更新仅信任 GitHub 官方域名（`github.com`、`api.github.com`、`*.githubusercontent.com`）的 HTTPS 链接，下载完成后自动校验 Release 提供的 SHA-256 摘要，不匹配即中止安装。

### 申请权限

| 权限 | 用途说明 |
| :--- | :--- |
| `android.permission.INTERNET` | 直连 InstaBox 官方 API，以及查询和下载 GitHub Releases 更新包 |
| `android.permission.REQUEST_INSTALL_PACKAGES` | 应用内下载新版本 APK 并校验通过后，调起系统安装器完成升级 |

## 技术栈与项目结构

项目刻意保持零额外第三方网络/加密依赖，直接基于 Android 原生 `HttpURLConnection` 与 `AndroidKeyStore` 实现，结构清晰精简：

```text
.
├── app/src/main/java/me/cloudmain/boxmanager/
│   ├── MainActivity.kt      # Compose UI、导航与状态管理
│   ├── MachineDetails.kt    # 服务器详情页与实时监控图表
│   ├── Updater.kt           # GitHub Releases 检查、下载与 SHA-256 校验
│   ├── Api.java             # InstaBox API 客户端与令牌自动续期
│   ├── Machine.java         # 实例数据模型与状态流转规则
│   └── Session.java         # Android Keystore (AES-GCM) 凭据加密存储
├── docs/                    # 应用图标与应用界面截图
├── tests/smoke.py           # 一次性模拟器端到端冒烟测试脚本
└── build.sh                 # Release 构建、对齐、签名与校验脚本
```

## 从源码构建

### 环境要求

- **JDK 21**（编译目标兼容 Java 17）
- **Gradle 8.7+**
- **Android SDK 34**（`compileSdk 34` / `targetSdk 34` / `minSdk 26`，含对应版本 `build-tools`）

### 环境变量

| 变量名 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `ANDROID_HOME` | `/opt/android-sdk`（若不存在则回退 `$HOME/sdk`） | Android SDK 根目录 |
| `BUILD_TOOLS` | 自动选择 `$ANDROID_HOME/build-tools` 最新版本 | `zipalign` / `apksigner` / `aapt` 所在目录 |
| `SIGNING_DIR` | `$HOME/box-manager-signing` | 独立签名目录，需包含 `release.p12` 和 `pass`（**勿提交至仓库**） |
| `GRADLE` | 优先 `./gradlew`，否则系统 `gradle` | Gradle 可执行命令 |

### 构建 Release APK

推荐在临时 InstaBox Android 构建环境中执行：

```bash
export SIGNING_DIR=/path/to/signing
bash build.sh
```

脚本会自动完成 `:app:assembleRelease` 编译、`zipalign` 对齐、`apksigner` 签名验证、权限检查并输出 SHA-256 校验值。最终产物位于 `out/InstaBox.apk`。

### 冒烟测试

```bash
python3 tests/smoke.py
```

> [!CAUTION]
> **仅在一次性 Android 模拟器中运行测试脚本**：`tests/smoke.py` 会清除模拟器中本应用的数据，并临时编译安装连接本地回环模拟接口（`127.0.0.1`）的测试版本。测试过程使用独立临时目录，不会影响正式源码与 Release APK 的官方 HTTPS 直连配置。

## 免责声明

本项目为个人开发与使用的**非官方第三方客户端**，与 InstaBox 官方无任何隶属、合作或背书关系。InstaBox 相关名称、标识及服务版权归其各自权利人所有。
