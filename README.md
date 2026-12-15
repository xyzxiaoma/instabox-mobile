# <img src="docs/favicon.svg" width="32" alt=""> InstaBox

个人使用的非官方 InstaBox 安卓客户端，支持 Android 8.0 及以上。申请联网与应用内更新安装权限。

<p>
  <img src="docs/servers.png" width="24%" alt="云服务器">
  <img src="docs/details.png" width="24%" alt="服务器详情">
  <img src="docs/cost.png" width="24%" alt="花费">
  <img src="docs/profile.png" width="24%" alt="个人中心">
</p>

以上为 Android 14 模拟器截图，使用演示数据。界面基于 Jetpack Compose 和 Material 3。

## 功能

- **云服务器** 显示机器状态和资源规格，名为 `cloud-main` 的机器置顶。可直接唤醒、启动、暂停、恢复和修改空闲休眠时间。
- **服务器详情** 点服务器名称查看最近 5 分钟的 CPU 和内存曲线、数据盘用量、网络收发与磁盘读写速率。GPU 机器有采样时还会显示 GPU 占用和显存。数据来自 [InstaBox 监控接口](https://instabox.sh/docs/reference/typescript/metrics)，仅在详情页位于前台且机器运行时每 30 秒刷新。休眠或关机后只显示窗口内的历史采样，查看详情不会唤醒机器。各指标按接口可用性展示，数据盘用量可能滞后。
- **花费** 读取 `GET /v1/usage`。显示个人空间本月用量费用、包含额度、剩余额度、超额费用和分项明细。以官方 UTC 账期为准，计费数据可能滞后。用量费用是额度抵扣前的数值，实际扣款以官方账单为准。
- **个人中心** 读取 `GET /v1/me`，显示账号、空间和套餐，提供 GitHub Releases 自动检查更新（应用内下载、SHA-256 校验并调起系统安装器）与本机退出登录入口。

## 第一次使用

安装 `InstaBox-1.5.apk`，点击“使用 InstaBox 登录”，再点“打开官方授权页”。核对设备码和账号，确认授权后切回应用将立即自动校验并登录。退出会清除本机登录凭据，不会让其他设备退出。

应用直连官方 API，使用设备授权和会话续期。登录权限与官方 CLI 会话相同。凭据由 Android Keystore 中的密钥加密。请只在本人信任的手机上授权。手机丢失时，应在账号侧撤销访问。

## 管理机器

- 列表上的资源是分配规格，更新时间取自手机。详情页会把服务端的采样时间换算成手机当地时间。
- 休眠时点“唤醒”，手动暂停时点“恢复”，关机时点“启动”。运行中点“暂停”会先询问确认，暂停会中断连接。
- 点休眠时间选择 5 到 30 分钟或关闭自动休眠，确认后生效。是否允许由服务端套餐决定。
- 没有删除、关机、改名、重启、执行命令和修改套餐的入口。
- 若操作结果未确认，先刷新查看机器状态，避免重复提交。

## 构建与验证

使用临时 InstaBox Android 模板，在源码目录运行 `bash build.sh`。需要 JDK 21、Gradle 8.7+ 和 Android SDK 34（模板默认位于 `/opt/android-sdk`）。`SIGNING_DIR` 指向独立的签名目录，包含 `release.p12` 和 `pass`，不放在项目中。输出为 `out/InstaBox.apk`。

仅在一次性 Android 模拟器上运行 `python3 tests/smoke.py`。脚本会清除模拟器上本应用的数据，重新安装使用本机模拟接口的测试版本。测试使用独立临时目录，正式 APK 保持直连官方 HTTPS 接口。
