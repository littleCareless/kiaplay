# HUMAX 全景覆盖后的画面恢复

当前手机版 0.2.34（53）加入全景生命周期恢复。保留本会话已有的 Kia 图标、USB 引导、方控和仪表改动，不按旧报告的过时分支信息 stash 或覆盖工作区。

- 动态监听厂商 `ACTION_CAM_STARTED` / `ACTION_CAM_STOPED`（固件确为 STOPED），同时观察并读取全局 `android.extension.car.CAMERA_IS_STARTED` 及短名称 `CAMERA_IS_STARTED`（完整名称优先）。厂商进程可能跨 UID，直接使用 exported 接收器；这些事件仅作 UI 恢复提示，不授权车辆写入。没有该全局项或事件的设备不执行额外的 resume 恢复。
- 在会话日志初始化后记录进程 PID、保留会话状态、每次全局项读取、全景转换。诊断导出增加最近三个会话的 SVM transitions 段，包含 surface 与首帧记录；既有历史进程退出信息用于判断 LMK。
- 退出后先等待 400ms。有效且可见的现有 Surface 也会重挂，并主动请求画面；不依赖 surfaceCreated。失效时按 200/400/800/1600/3200ms 有限重试。新全景进入、销毁或退出会话使旧任务失效；500ms 内成功重挂去重。已观察到该协议的设备在 onResume 做同样的延迟兜底。
- 冷启动若全景仍开启，推迟启动/接管 CarPlay，等待全景结束或全局观察通知。没有新增持久化导航/全景标记。
- 源码已有异常后的 codec 释放、参考链重置和关键帧请求，不能再叠加另一套解码器重建线程。现沿用原串行 worker，给 CodecException 加五次退避上限，不睡眠阻塞 surface detach；首帧成功或显式请求刷新后重置退避。
- 显示分类增加视频输出模式（自动/TextureView/SurfaceView），十一种语言。默认保留原自动策略；保存只标记下次连接重建，不强制断开正在运行的会话。偏好可备份。大字体窄屏、宽屏及 RTL 截图保存在构建报告 svm-display-ui。

恢复日志中的 `picture refresh requested` 只表示已请求；TextureView 的真实更新回调才记录 `SVM picture refreshed elapsedMs=...`。SurfaceView 可结合实际画面、已有渲染计数和首帧日志判断，不能将请求当作已经显示。

进程是否被 LMK 回收由车机内存压力和系统策略决定，本补丁不承诺阻止 LMK。进程退出后的 iPhone 重新握手也不能保证一秒完成。实车验收仍需在连接中的 CarPlay 下连续进出全景五次，核对退出/重挂/实际出帧及进程退出日志；软件测试不能替代这一步。
