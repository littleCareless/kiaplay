# KiaPlay 0.2.25：仪表连续推送与 HUMAX 按键修正

主交付仍为 mobile，同一 APK 用于手机和本车车机，包名保持 `com.kiaplay.mobile.hudtest`。

## 仪表问题与修正

0.2.24 的 `KiaClusterBridge` 每 5 个 tick 保活时执行 `stop(); update(guidance)`。`stop()` 本身发送导航关闭、DISP_TYPE=8、距离清零和 TP 空标题，因此每次保活都会先清屏。该行为与实车“显示一阵、清掉、再显示”一致，是源码中可确定的调用错误。

f215 复核后，TBT_SIDE_STREET 是 INT32 枚举，未列入 CarClusterManager 可写集合。KiaPlay 不再向它写入或清空字符串。当前 iAP2 解析器尚未确认目的地字段，自动指引不发送目的地标题。缺少有效 ETA 时跳过本次估算写入，仪表是否保留前值待实车确认。

修正后：

- 保活通过 `update(guidance, force=true)` 重发当前属性，只有明确提供目的地时才重发 TP 文本，全程不发导航关闭或空标题。
- 结束、到达、关闭输出时清空转向距离，仅已发主标题时清空 TP，内容为 `F4 00 00 00`，剩余距离写已知无效标记，ETA 时分归零。时分归零是清理存储值，显示撤下条件待实车验证；未虚构“无效小时”枚举。
- 旧实现第一次 stop 后 active 已为 false，后续 stop 会直接返回，因此所谓补发实际上没有写入。现在只对失败字段最多补发 3 次，成功写过主标题才清标题；一旦有新指引，立即取消旧清屏补发。
- Kia 的失效策略与短暂重规划留有余量：有效导航消息停止更新 120 秒、机动点列表持续为空 8 秒后才由 tick 结束输出。明确 NoRouteSet/Arrived 仍立即结束。这两个时间是应用策略，不是固件规定。
- 诊断增加保活、结束及清屏补发计数。进程彻底被杀后应用定时器不能运行，不能保证在崩溃后自动清除仪表；需要外部守护或车机端超时机制才能提供该保证。

`f22_cluster_push/仪表推送逻辑.md` 描述的是原厂平台类的能力。KiaPlay 自己原先已有 stop 和 TP 空标题；此次问题的核心是错误地在导航保活期间调用 stop，以及补发失效。

## Siri 按键接收

核对本机 CarMainService.apk（SHA256 `438a8110c482fb28bebc965008bf1025ba6748717f9d6be0ac516549dfcef7ee`）及 `f23_global_button/GLOBAL_BUTTON_扫描与投递.md`：

- 固件扫描声明 GLOBAL_BUTTON 的清单接收器并缓存 XML 信息；显式广播投给组件。运行中动态注册 receiver 无法替代这份声明，来回禁用/启用组件也不能保证缓存及时更新。
- 三个接收器改为持续可发现，启动时清除旧版本留下的 disabled 覆盖值。会话、车型及音频模式的判断只控制是否转发，不再切换组件开关。
- 保留发送方 INJECT_EVENTS 限制：实查 CarMainService 自己声明了该权限，因此没有证据把这个权限当作本次根因；静态声明不代表已核验实车授予状态。
- 元数据改为被动接收（skipDefaultAction=false、stopPropagationSince=false）。固件的吞键规则是固定缓存，不能由接收器回调撤销；持续声明独占会影响 App 不在使用时的原车按键。
- 前台/辅助功能收到同一键时，统一进入 HUMAX 路由，修正原先“认为广播会处理，所以直接吞掉原始事件”的路径。按 device/key、当前按下身份及已完成事件的时间戳去重，兼容 downTime 固定为 0；晚到的完整广播也不会再次触发 Siri。
- 诊断分别记录收到广播、无会话忽略、缺失 KeyEvent、输入来源和发送结果，区分“未送达 App”和“送达后未转发”。

限制：前三层控制器或更高优先级接收器仍可能先消费按键；被动接收不能保证与百度原生 VR 独占互斥。手机端的包管理、XML、路由模拟能验证应用调用逻辑，不能证明实车物理按键已投递。安装升级后建议重启车机一次，让厂商服务重建缓存，再按短按/长按分别验证诊断记录。

## 验证

新增调用序列测试记录每次 VHAL/TP 写入，验证保活没有短暂关闭、按需清理与失败重试上限、新路线取消旧补发、过期指引不会被保活恢复、短暂空列表保持指引。

Android 模拟测试以固件使用的 GET_META_DATA 查询验证会话建立前即可发现接收器，验证旧 disabled 值恢复、被动 XML 规则，以及短按/长按和晚到广播的去重。原 Kia 34 项测试保持原文。

最终测试计数、CI 结果、签名和认证资产核验随 APK 交付。没有车机 ADB 连接时，不将这些结果称为实车验证。

构建仍使用仓库外认证资产：

```bash
DIPLAY_AUTH_ASSETS_DIR=<LOCAL_RESOURCE> ./gradlew :mobile:assembleStandaloneDebug
```


## 固件静态证据索引

以下为 REA 返回的静态证据，完整记录保存在交付目录 `REA-evidence.json`；不是实车执行日志。

| 方法 | Evidence ID |
|---|---|
| queryBroadcastReceivers | ev_0678b7becddf49f7847b42009bf890cb16e8698b63f9f805e84eccfeb01e1501 |
| ensureReceiverQueried | ev_8dd9cf4bb967fa42d984f1f235ab2c61e8eb272a8b3e345c1c458bb619576666 |
| broadcastGlobalKey | ev_424c755571c531bc82ca75a7d6423bdc8b1204a0ef93fca4d2c2b60c3ea02c5a |
| KeyReceiverFilterInfo.parseElement | ev_e3f0bf50f1666c8056a5e3489d634efd39f8ddf53dc3aa9a1e740ce923c97a8a |
