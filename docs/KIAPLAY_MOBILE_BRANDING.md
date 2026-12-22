# KiaPlay 手机版交付与名称统一

当前交付使用 `mobile` 模块：手机调试与用户的车机安装 **使用同一个 APK**。`automotive` 是独立 AAOS 变体，不是本车的交付目标。Kia 方控、仪表、音频及车身接线位于 `common` / `shared`，已经包含在 mobile 包中。

主包名保持 `com.kiaplay.mobile.hudtest`，便于覆盖原手机版并保留设置。当前构建版本为 versionCode 55、versionName `0.2.36-hud-test`；桌面名称统一为 **KiaPlay**。

## 公开版图标

公开版使用屏幕与导航箭头组成的矢量图标。Android 7 读取基础图，Android 8 及以上支持自适应图标，Android 13 另有单色图层。旧版商标图形和导出器未随附。

本包保留 USB 三步引导、跳过后默认 USB；0.2.36 在 USB 主按钮下恢复 USB 上网卡 / 现有 Wi-Fi、车机热点两个次要入口。无线需手动选择并连接，默认启动方式仍为 USB。

本次更新范围：

- 默认及全部现有语言的应用名称、设置说明、帮助、错误提示与关于页面。
- Debug 清单的应用标签，移除旧的 `DiPlay HUD Test` 字面标签，统一读取 app_name。
- 前台通知、桌面小组件、浮层标题、电话音频账户显示名。
- 备份/配对网页标题、说明、下载文件名；新增诊断报告写入 Downloads/KiaPlay。
- iAP2 名称、AirPlay 设备显示名、默认制造商/型号、新生成热点的名称前缀、ADB 公钥注释名称。
- 已保存的制造商/型号若恰为旧默认 DiPlay，读取时展示为 KiaPlay；自定义值保持不变。

保留兼容性：

- 已有包名、组件类名、资源 ID、SharedPreferences 名称及键不改名。
- 备份格式标记沿用旧值，旧文件仍能导入。
- 旧报告的 FileProvider 根目录保留；新报告使用新增的 KiaPlay 目录根，不删除旧报告。
- CarPlay 配对身份、设备 ID、序列号、主机名和密钥存储不重建。
- 源站链接保持其真实地址，源代码与许可证中的项目历史不作品牌替换。

这些兼容标识可能仍含旧词，它们不是新界面的显示文案。本次没有重写用户自己的旧报告或自定义热点名称。

构建：

```bash
DIPLAY_AUTH_ASSETS_DIR=<LOCAL_RESOURCE> \
  ./gradlew :mobile:assembleStandaloneDebug
```

认证资产仍在仓库外。交付前检查全部 APK application-label、资源字符串、签名、认证资产一致性以及原生库。验证结果随交付文件提供；安装到手机或车机的动作单独记录，构建成功不等于已安装。
