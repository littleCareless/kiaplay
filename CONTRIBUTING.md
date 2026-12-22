# 参与贡献 / Contributing to KiaPlay

感谢参与。一个 PR 只做一件事，评审会快很多。

**快速路径：** 先搜索 → 从目标分支拉分支 → 编码并测试 → 开 PR → 等 CI 与评审。

Issue 和评论可以用你顺手的语言；提交信息与 PR 标题请用**英文**，方便所有人检索。

KiaPlay 是 [DiPlay](https://github.com/shihabal3amri/DiPlay) 的起亚适配项目，目标语境是起亚车机（重点：中国市场 K5 凯酷及同平台 HUMAX 车机）。上游以 BYD 车机为主；移植上游改动时必须改到 Kia/K5/HUMAX 语境，不能把 BYD/DiLink 的结论直接当作起亚实车结论。针对某一车型、车机或固件的改动不得改变其他车机上的行为，必要时按车型/固件门控。

> **分支现状（2026-12-22）：** DiPlay 吸收工作在 `absorb-diplay-p0` 分支上进行，尚未合入 `main`；CI 对 `main`、`absorb-diplay-p0` 的 push 以及所有 PR 触发。与吸收工作相关的 PR 请以 `absorb-diplay-p0` 为目标分支并从其最新提交拉分支；开 PR 前先确认该分支是否已合入 `main`，若已合入则改以 `main` 为准。注意 GitHub 的 Issue 模板只从默认分支生效，合入前模板改动不会立即出现在新建 Issue 页面。

## 1. 动手之前

1. 先搜索本仓库的 [Issues](https://github.com/littleCareless/kiaplay/issues) 与 [开放 PR](https://github.com/littleCareless/kiaplay/pulls)，已有讨论就加入，不要重复开。
2. 连接类问题（USB/蓝牙/Wi-Fi 失败、卡在打开 CarPlay、重连循环、断连、连接相关卡顿）用连接问题表单；其他缺陷用缺陷表单；功能建议与一般问题用功能建议表单。**不要在公开 Issue 里附原始诊断报告或原始日志**（见 [SECURITY.md](SECURITY.md)，此条与上游 DiPlay 的做法不同，以本仓库为准）：只贴脱敏后的关键行、最后提示与发生时间；无法脱敏时写明原因，等维护者给出私密渠道。
3. 大功能或重新设计先开 Issue 讨论。几百行的 PR 可以评审，几千行的通常要拆分。
4. 只在停车状态下测试和复现，不要在行驶过程中操作。上传任何材料前先删除密码与个人信息（[SECURITY.md](SECURITY.md)、[docs/PRIVACY.md](docs/PRIVACY.md)）。

| 主题 | 入口 |
|------|------|
| 构建应用（`mobile`） | [docs/BUILD.md](docs/BUILD.md)、[README.md](README.md) |
| 设置、文案、布局与检查命令 | [AGENTS.md](AGENTS.md) |
| 车机手动验证 | [docs/TESTING.md](docs/TESTING.md) |
| CI（单测、lint、debug 构建） | [`.github/workflows/android.yml`](.github/workflows/android.yml) |
| 来源、署名与许可 | [NOTICE.md](NOTICE.md)、[docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md) |

## 2. 分支与提交

从目标分支（见上文分支现状）的最新提交拉分支，名字如 `fix/wifi-reconnect`、`feat/settings-search` 即可。

- 提交标题说清改了什么，正文说清为什么；`fix:` 之类前缀可用但不强制。
- 关联 Issue 用 `Refs #123`。Issue 要等修复发布并确认后才关闭，请不要写 `Fixes #123`，否则 GitHub 会在合并时自动关闭它。
- 以小范围、可复现的改动提交，说明来源、适用版本和验证方式。仅贡献你有权按相应项目许可发布的内容，保留原始署名和文件许可（见第 5 节）。
- 不要提交：二进制、固件、压缩包、原始抓包、编译输出、APK、私钥、证书容器、令牌、密码、本机签名目录、诊断报告、规划笔记、大图，以及真实设备标识、个人信息、位置和配对数据。样本一律用合成数据。

在干净工作副本运行公开安全检查（Python 3），再检查暂存差异：

```sh
sh scripts/check_public_safe.sh
git diff --cached
```

检查会覆盖未跟踪文件，构建输出请留在另一个副本。自动化不能代替人工复核。安全、隐私或权利问题请按 [SECURITY.md](SECURITY.md) 私下报告，不要开公开 Issue。

## 3. 什么样的改动容易合并

- **检查：** 开 PR 前运行与 CI 相同的命令（见 [AGENTS.md](AGENTS.md)）：

  ```sh
  ./gradlew :shared:testDebugUnitTest :common:testDebugUnitTest :home:testDebugUnitTest \
    :mobile:lintDebug :home:lintDebug :maphost:lintDebug \
    :mobile:assembleDebug :home:assembleDebug :maphost:assembleDebug
  ```

  CI 还会先运行 `python3 scripts/check_public_tree.py` 拒绝公开源码中的凭据类文件。行为改动请补一个「无此改动会失败」的测试；跑不了的检查要在 PR 里写明哪项没跑、为什么。
- **新开关默认关：** 除非是明确的缺陷修复，用户不主动打开就不应看到任何区别。依赖特定车型/车机/固件、实验性或可能破坏声音/视频/连接的功能必须**默认关闭**（或仅对该车机开放），并按 [AGENTS.md](AGENTS.md) 的格式标注实验性后缀；设置文案若涉及重连或下次连接生效，必须写明。
- **文案语言（11 + 3）：** 现有 11 个语言为默认 `values/`（英文）及 `values-ar`、`values-es`、`values-it`、`values-ja`、`values-ko`、`values-ru`、`values-tr`、`values-uk`、`values-zh-rCN`、`values-zh-rTW`；另有法语（`values-fr`）、越南语（`values-vi`）、巴西葡萄牙语（`values-pt-rBR`）3 个语言随吸收工作加入。每个新的 `settings_*` 文案必须同时提供全部语言的翻译（合计 14 个），`SettingsTranslationsTest` 会检查缺失。若你的分支基于 3 个新语言合入之前，合并前请 rebase 并补齐这 3 个语言。无法翻译时在 PR 里说明；机器翻译请标注，等待母语者复核。保留占位符与格式说明符原样，实验性后缀用各语言既有形式，不要自创。
- **设置布局：** 新增或移动设置项、改设置页布局时遵循 [AGENTS.md](AGENTS.md) 的分类、间距与截图要求（紧凑+完整截图、大字体；涉及行对齐时加阿拉伯语 RTL 截图）。
- **构建与清单文件：** Gradle 文件、workflow、脚本、Manifest、权限、依赖的改动要在 PR 描述里说明理由，评审会更严格。
- **证据与实车验证标注：** 写清你跑了什么、在什么车和车机上、哪种连接方式。研究结论保留 CONFIRMED / DERIVED / UNKNOWN 及待验证标记，区分离线观察、推导与实际设备表现。验证范围必须如实标注，三选一并写明细节：
  - **实车已验证**：车型/年款（如 K5 凯酷）、HUMAX 车机型号与软件版本、Android 版本、iPhone 型号与 iOS 版本、连接方式（USB / 车机热点 / Existing Wi-Fi 同局域网 / Wi-Fi Direct 等）、应用版本或提交、停车状态下验证的步骤与结果；
  - **台架/模拟验证**：模拟器、桌面单测或离线分析的范围；
  - **未实车验证**：直接写「未实车验证」即可，这完全可以接受；没跑过的测试不要写成跑过。CI 与单测通过不等于实车验证，上游 BYD 车机上的证据也不等于 Kia/K5/HUMAX 实车证据。

## 4. 开 PR

对目标分支开 PR 并填好模板。保持 **Allow edits by maintainers** 开启，方便维护者在你的分支上做小修复和合并目标分支。

首次贡献的 CI 需要维护者批准后才启动。在同一分支上修复问题并回复评审意见。评审与下一次发布都没有固定时间表。

## 5. 许可与署名（GPL / AGPL）

- 本仓库保留 [GPL 第 3 版](LICENSE)全文；部分界面代码明确采用 [AGPL-3.0-only](docs/licenses/DiAuto-AGPL-3.0.txt)。请按文件声明及[第三方声明](docs/THIRD_PARTY_NOTICES.md)履行署名、源代码提供和其他适用义务。
- 移植上游 DiPlay / xcertplay / DiAuto 代码时保留原作者署名、文件头许可声明与[来源说明](NOTICE.md)，在 PR 里注明上游来源（仓库、PR 或提交）。不要删除或弱化既有署名。
- 引入新的第三方代码、字体、图标或数据时，先确认其许可与 GPL/AGPL 兼容，在 PR 里说明来源与许可，并同步更新 `docs/THIRD_PARTY_NOTICES.md`（含许可全文或链接）。
- 本仓库不提供认证材料或预编译 APK；不要提交任何认证材料、密钥或厂商安装包。
