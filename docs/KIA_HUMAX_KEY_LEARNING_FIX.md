# KiaPlay 0.2.29：HUMAX 语音方控学习链路修复

交付仍为 mobile APK，手机与本车车机使用同一包，包名 `com.kiaplay.mobile.hudtest`，versionCode 48。

## 确认的应用问题

旧版有两条彼此独立的路径：设置页/无障碍服务负责学习按键，`HumaxWheelKeys` 接收厂商 `GLOBAL_BUTTON` 广播后直接执行 CarPlay 指令。广播从未交给学习页。

- 未连接 CarPlay 时，接收器在“无会话”判断处返回，因此进入学习也收不到事件。
- 已连接且开启 HUMAX 方控时，无障碍入口先调用 HUMAX 运行时路由，231 语音键可能先被当作 Siri 指令处理，学习逻辑没有机会执行。

在小米安装的 0.2.28-hud-test 上，用临时 instrumentation 调用真实学习按钮，随后向真实 `HumaxVoiceKeyReceiver.onReceive()` 回放包含 Parcelable KeyEvent 的 231 DOWN/UP：按钮仍显示“现在请按下用于 Siri 的方向盘按键…”，未录入新键位。原手机键位在测试后恢复。

这是手机进程内的真实 APK 回放，不是 HUMAX 物理按键、系统权限检查或厂商服务投递的实车验证。小米不允许 ADB shell 发送受保护的 GLOBAL_BUTTON 广播，所以没有把 shell 广播失败算作车机接收失败。

## 修复

增加统一的前台学习入口 `WheelKeyLearning`，广播、设置窗口和无障碍事件先进入学习，再决定是否作为 CarPlay 指令处理。学习广播不再要求车型探测、已连接 iPhone 或已开启无障碍服务；设置中的 Siri 功能开关、通话保护、键位冲突检查和 10 秒超时仍生效。

保存或拒绝键位后，同一次按压的重复、长按、松手及晚到的广播副本继续由学习入口收尾，避免学习时意外唤起 Siri。后续的新按压恢复正常路由，兼容厂商 downTime 固定为 0 的事件。

诊断新增 `learning` 事件计数，并在会话过滤前记录 `Humax broadcast received key=… scan=…`。该计数包含学习按压的收尾/去重事件，不等于成功学习次数。缺失 KeyEvent 单独记录。

接收器 XML、发送方权限和被动分发策略本次没有变更。停用原车语音 APK 不保证 CarMainService 一定向 KiaPlay 投递事件。

## 复测与判断

安装 0.2.29 后重启一次车机，以刷新 HUMAX 的接收器缓存。在“设置 → 车辆 → 方向盘按键”打开 Siri 功能，点 Siri 键位学习，再按一次方向盘语音键；可先不连接 iPhone。

- 若学成 231/扫描码，说明广播到学习页的链路已通。连接 CarPlay 再验证 Siri 唤起。
- 若仍等待，按短按、长按分别测试后导出诊断。`broadcasts=0` 表示本次进程尚未收到广播，不能继续归因于学习保存；应检查厂商扫描缓存、前级控制器消费、发送权限与用户范围。
- 若有 `received key=231` 而未学习，结合 `learning`、通话状态及冲突提示检查应用侧处理。

完整 CI、最终 APK 校验及修复版小米回放结果随交付目录保存。车机物理投递仍须由实车复测确认。

## 本次验证结果

- 完整 CI：BUILD SUCCESSFUL（8 分 54 秒）。shared 1536 项（1 项跳过）、common 1470 项、home 11 项，合计 3017 项，失败与错误均为 0。
- 新增广播学习回归 10 项；相关学习/路由/窗口测试合计 58 项通过。
- 带认证资产的 standalone mobile 打包成功，签名与 0.2.28 相同，16 个原生库、认证资产和 Kia 车辆图标保持一致。
- 小米已覆盖安装 0.2.29-hud-test / versionCode 48。相同 instrumentation 回放，旧版 learnt_231=false、新版 learnt_231=true，按钮更新为 Siri 按键 231/0。测试调用发生在真实 Android 应用进程内，不经过系统广播发送权限检查与 HUMAX 服务。
- 测试后已恢复手机原键位、删除临时测试组件，并将 APK 放入手机 Download；回读 SHA256 与本地相同。
- 本地 APK：KiaPlay-mobile-0.2.29.apk；SHA256：`e33db866f1f90c0ded08b0e8d8557a2211de0fa7174b8739453483ed95daa052`。
- 当前没有挂载 TEST U 盘，本轮未写入 U 盘；没有连接实车 ADB，实体按键投递与 Siri 实车行为仍待复测。
