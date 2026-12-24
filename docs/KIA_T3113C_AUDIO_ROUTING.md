# T3113C 声道与音量组适配

依据 hm-protocol-docs 提交 `fd3e654` 的声道/音量组文档（DL3N 固件 230717 静态证据）。
**以下路由表尚未实车验证**；代码与诊断行中一律标注 expected。

## 路由表：Usage → Context → bus → 音量组

| 通道 | Android usage | Context | bus | 音量组 |
|---|---|---|---|---|
| 媒体 MEDIA | 1 (`USAGE_MEDIA`) | 1 | bus0 | 组 0 |
| 导航 NAVIGATION | 12 (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`) | 2 | bus1 | 组 1 |
| 语音助手 ASSISTANT | 16 (`USAGE_ASSISTANT`) | 3 | bus2 | 组 6 |
| 铃声 RINGTONE | 6 (`USAGE_NOTIFICATION_RINGTONE`) | 4 | bus3 | 组 9 |
| 通话 PHONE | 2 (`USAGE_VOICE_COMMUNICATION`) | 5 | bus4 | 组 2 |
| 通知（非 CarPlay 通道，仅记录） | 5 | 7 | bus6 | 组 0 |

代码中的事实源是 `shared/.../media/T3113cAudioRouting.kt`，单测钉住全部数值。

## 旋钮选组机制（为什么只设 usage 不够）

- 音量旋钮选哪个组，看的是**音频焦点请求携带的标签**：系统以 `setGainSource` 写
  `audio.current.source`。只给 AudioTrack 设 usage、不发带标签的焦点请求，不保证旋钮落到对应组。
- 无有效标签时落模式 0，旋钮普通加减被挡。
- 不要把 `STREAM_MUSIC` 当组 0：legacy stream attributes 不带 usage 标签。
- CarPlay 没有专属 LAS/模式/音量组，靠上述五通道标签区分。
- 导航组 1 与语音组 6 的非正目标会被系统归一到 1；这是系统行为，应用不写组音量。

## 本次适配

1. **Humax 平台忽略 legacy stream override**：媒体/导航声道设置里选了 legacy stream 时，
   T3113C 上仍走 usage 路由（track 本体、焦点 attributes、导航提示焦点 attributes 一致），
   避免丢标签。非 Humax 平台行为不变（BYD 等仍可用 legacy stream）。
2. **导航提示焦点在 Humax 默认开**：`navigation_prompt_audio_focus` 未设置过时，Humax 默认
   true、其他平台保持 false；用户显式开关过的一律尊重。导航提示由此在 duckAudio 期间持有
   带 usage 12 标签的可 duck 临时焦点请求，旋钮应落导航组 1。
3. **诊断行追加期望路由**：Humax 上焦点请求与导航提示焦点的 report 行末尾追加
   `expectedRoute=usage=… context=… bus=… volumeGroup=… (expected, unverified on car)`，
   便于实车对账。通话通道在诊断中仍显示 `CALL`（脱敏纪律）。

## 实车验证步骤（未验证，待执行）

停车、低音量，逐轨对照：旋钮实际调节的组、音量弹窗显示、诊断 report 的 expectedRoute 行。

1. 媒体播放中转旋钮：应调组 0，弹窗为媒体音量；report 行 `channel=MEDIA … volumeGroup=0`。
2. 导航播报期间（duck 窗口内）转旋钮：应调组 1 而非媒体组；播报结束后旋钮回组 0；
   report 行含 `navigation prompt focus requested … usage=12 … volumeGroup=1`。
3. Siri/语音助手说话期间转旋钮：应调组 6。
4. 来电铃声期间转旋钮：应调组 9；通话中转旋钮：应调组 2（report 行 `channel=CALL`）。
5. 把媒体/导航声道设置改成某个 legacy stream 后重连：Humax 上行为应与 usage 路由一致
   （旋钮选组不变），report 的 track route 应为 `route=usage`。
6. 关闭「导航提示音频焦点」开关后重连：导航播报不再发焦点请求（report 无对应行），
   旋钮在播报期间的表现记录下来与开启时对照。

任一步与期望不符时，保留完整诊断 report（已脱敏）并记录固件版本，再回头修正路由表或机制假设。
