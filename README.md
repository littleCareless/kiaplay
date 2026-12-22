# KiaPlay

[免责声明](DISCLAIMER.md) · [安全与隐私](SECURITY.md) · [贡献说明](CONTRIBUTING.md) · [许可](LICENSE)

本仓库是 DiPlay 的起亚适配项目。车辆配置、仪表和车机固件不同，界面上显示的功能可能不可用。

保留 [GPL 第 3 版](LICENSE)全文。部分界面代码明确采用 [AGPL-3.0-only](docs/licenses/DiAuto-AGPL-3.0.txt)。请按文件声明及[第三方声明](docs/THIRD_PARTY_NOTICES.md)履行署名、源代码提供和其他适用义务。 本仓库不提供认证材料或预编译 APK。历史文档若要求公开附加日志，请以本仓库的安全政策为准。 [来源与改动](NOTICE.md)

基于 DiPlay 的起亚车机定制版，应用 ID 为 `com.kiaplay.mobile`。本仓库是 [DiPlay 上游](https://github.com/shihabal3amri/DiPlay) 的文本源码快照，保留 [GPL-3.0 全文](LICENSE) 和[原始说明](README.original.md)。原说明中的发行链接指向上游。

## 从哪里开始

- `mobile/` 为移动版入口，`automotive/` 为车机版入口。
- `common/` 和 `shared/` 提供界面、连接与协议实现。
- `docs/`、`samples/`、`scripts/` 包含开发说明、示例及辅助工具。

## 从 GitHub 构建 APK

准备 JDK 25 和 Android SDK（Platform 37、Build Tools 36.0.0、NDK 28.2.13676358），接受 SDK 许可并将 ANDROID_HOME 指向 SDK。macOS / Linux 需要 curl 和 sha256sum 或 shasum，Windows 使用 PowerShell 和 `gradlew.bat`。首次运行会下载官方 Gradle Wrapper 和 Gradle 9.5.0 并校验 SHA-256，还需访问 Google Maven 和 Maven Central。无需本地 Gradle、私钥或其他工程。

```sh
git clone https://github.com/littleCareless/kiaplay.git
cd kiaplay
./gradlew :mobile:assembleDebug
```

可安装的调试包位于 `mobile/build/outputs/apk/debug/mobile-debug.apk`。调试签名由 Android 构建工具在本机生成。正式发布签名需自行配置。编译不需要外部认证资产，但实际手机投屏仍取决于合法的认证配置、硬件与连接环境。

[资源生成器](scripts/Artwork.java)在模块 build 目录生成原创图像和合成测试音。启动图标为 Android 矢量资源。上游文档的截图和发行资源不随源码分发。构建产物不含私有认证材料，编译成功不代表实车投屏或认证已验证。详见[授权与署名](docs/THIRD_PARTY_NOTICES.md)。

CONFIRMED 表示有直接证据，DERIVED 表示依据证据推导，UNKNOWN 表示尚无定论。静态记录不能证明实车运行结果。

English summary — Kia-specific fork of DiPlay. Text-only source snapshot. The launcher bootstraps Gradle 9.5.0 with SHA-256 verification. Artwork and test audio are generated during the build.
