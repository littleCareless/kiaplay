# KiaPlay 清理验收记录

日期：2026-11-01。源码：`<LOCAL_RESOURCE>`。
基线：`main@0511381`（`a68bc7e` 后只增加了交接说明和认证资产忽略规则）。
工作分支：`codex/remove-byd`。未合并 `byd-removal-wip`。

## 变更范围

已删除 BYD 仪表/HUD、SOME/IP、高德广播适配、独立 HUD、歌曲与来电的车辆写入、弹窗处理、车辆字段/电瓶/轮速/胎压探测、氛围灯与音乐律动、专用按键映射、专用图标、脚本、Manifest 查询和对应测试。

按用户选择删除物理第二屏地图投屏：Presentation、ADB Activity/Router、DiLink 显示配置、仪表速度表及设置。Kia 的导航距离、转向、路名、ETA 走 VHAL，未依赖这条图像投屏路径。通用主屏地图卡片的虚拟视频流仍保留。

保留并改名通用 TLV 解码器、ADB 工具、蓝牙挂起、导航调度与开关门面。单独保留歌曲与通话解析，避免误伤通用桌面卡片、媒体按键和电话音频路由。Kia/FCE/电话音频开关从旧存储选择性迁移，其余旧车辆键不复制到新存储。

设置删除专用区，保留通用音频和视频控制，导航页显示 Kia 开关；Kia 文案覆盖全部现有语言。

## 核心保留证据

- 四个原有 Kia 测试文件与 `main` 逐字节一致：7 + 16 + 6 + 5 = 34 条。
- Kia 编码、VHAL 读写、属性 ID、罗盘、GPS 方位、NSCC 源码未改；KiaClusterBridge 除通用符号改名与注释外，逻辑与基线一致。
- Kia worker 无条件启动；无 VHAL 时仍走 `[DRY]`，未加回 `available()` 启动门控。
- FCE 保留独立开关；迁移保留原来的关闭状态。
- transport、mfi、location 源码未改；媒体 HID 编号保留，只删除媒体按键辅助映射中的 BYD 专用键。
- 新的软件链路测试使用真实 iAP2 TLV，经 NavigationOutputs 到 Kia，验证无 VHAL 时仍输出 `[DRY] iap2=1 -> mcan=… dist=150m`。

## 最终检查

| 模块 | 条数 | 失败/错误 | 条件跳过 |
|---|---:|---:|---:|
| shared | 1499 | 0 | 1 |
| common | 1432 | 0 | 0 |
| home | 11 | 0 | 0 |

Kia 四组 34 条全部通过。shared 从 1832 条调整为 1499 条：退役功能测试移除、通用解析测试改名保留，另新增 4 条设置迁移测试和 1 条总调度器干跑测试。唯一条件跳过来自主机允许通配地址与指定地址监听端口重叠的测试假设。

mobile、home、maphost 的 Lint 与打包通过；两个 standalone Debug 打包通过。截图使用原生渲染，已检查窄屏、展开布局和 RTL；另单独重跑 3 条截图用例，均通过，日志见 layout-qa.log。

完整 CI 命令同时带上 `DIPLAY_AUTH_ASSETS_DIR`，另外执行两个 `assembleStandaloneDebug`，日志位于交付目录的 `ci.log`。

## APK

| 文件 | 包名 | 版本 |
|---|---|---|
| KiaPlay-phone.apk | com.kiaplay.mobile.hudtest | 0.2.22-hud-test |
| KiaPlay-car.apk | com.kiaplay | 1.2.1 |

两个 APK 均通过签名验证，且包含与仓库外输入逐字节一致的 `<LOCAL_KEYSTORE>`（67 字节）和 `certificate.p7b`（607 字节）。认证资产未入库。DEX 不含旧 Byd/DiLink 类描述符，APK 不含 `byd-hud-icons`。

SHA-256 见 `SHA256SUMS.txt`。截图位于 `screenshots/`；包含窄屏、展开布局及阿拉伯语，字体缩放均为 1.3。

## 验收边界

已完成源码、测试、布局、APK 和认证资产的软件验收。未安装此次 APK 到车辆，也未用 iPhone 重做实际 CarPlay 连接；实车仪表显示、车机权限与 iPhone 连通仍需设备验收。软件测试不等于实车验证。

仓库中的历史文档、上游网站文本、通用兼容性测试样本可能仍出现 BYD 字样；运行时只保留旧偏好存储名称用于迁移，不保留 BYD 输出实现。
