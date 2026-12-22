# KiaPlay

[免责声明](DISCLAIMER.md) · [安全与隐私](SECURITY.md) · [贡献说明](CONTRIBUTING.md) · [许可](LICENSE)

本仓库是 DiPlay 的起亚适配项目。车辆配置、仪表和车机固件不同，界面上显示的功能可能不可用。

保留 [GPL 第 3 版](LICENSE)全文。部分界面代码明确采用 [AGPL-3.0-only](docs/licenses/DiAuto-AGPL-3.0.txt)。请按文件声明及[第三方声明](docs/THIRD_PARTY_NOTICES.md)履行署名、源代码提供和其他适用义务。 本仓库不提供认证材料或预编译 APK。历史文档若要求公开附加日志，请以本仓库的安全政策为准。 [来源与改动](NOTICE.md)

基于 DiPlay 的起亚车机定制版，应用 ID 为 `com.kiaplay.mobile`。本仓库是 [DiPlay 上游](https://github.com/shihabal3amri/DiPlay) 的文本源码快照，保留 [GPL-3.0 全文](LICENSE) 和[原始说明](README.original.md)。原说明中的发行链接指向上游。

## 从哪里开始

- `mobile/` 为移动版入口，`automotive/` 为车机版入口。
- `common/` 和 `shared/` 提供界面、连接与协议实现。
- `docs/`、`samples/`、`scripts/` 包含开发说明、示例及辅助工具。

## 本地构建

安装 Gradle 9.5.0，设置 GRADLE_HOME 或将 gradle 加入 PATH。需要 JDK 21 以上、Gradle 守护进程指定的 JDK 25、Android SDK 37 和 NDK 28.2.13676358。首次构建可能需要联网下载依赖。仓库不分发 Wrapper JAR，Unix 启动脚本会在缺少 JAR 时调用本机 Gradle。

```sh
export ANDROID_HOME="$HOME/Android/Sdk"  # 按实际位置修改
./gradlew :mobile:assembleDebug
```

[资源生成器](scripts/Artwork.java)在模块 build 目录生成原创图像和合成测试音。启动图标为 Android 矢量资源。上游文档的截图和发行资源不随源码分发。构建产物不含私有认证材料，编译成功不代表实车投屏或认证已验证。详见[授权与署名](docs/THIRD_PARTY_NOTICES.md)。

CONFIRMED 表示有直接证据，DERIVED 表示依据证据推导，UNKNOWN 表示尚无定论。静态记录不能证明实车运行结果。

English summary — Kia-specific fork of DiPlay. Text-only source snapshot. Install Gradle 9.5.0 locally. Artwork and test audio are generated during the build.
