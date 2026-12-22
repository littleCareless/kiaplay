## Background / 背景
<!-- Why this change exists: the problem, the goal, or a linked issue (Refs #123, not Fixes #123). -->
<!-- 改动的原因：问题、目标或关联 Issue（用 Refs #123，不要用 Fixes #123）。 -->
<!-- Mention the car / head unit / connection mode only when it matters. Porting from upstream DiPlay? Name the source PR or commit. -->
<!-- 仅在相关时写车型/车机/连接方式。从上游 DiPlay 移植时注明来源 PR 或提交。 -->
<!-- Do not paste or attach raw diagnostic reports, raw logs, credentials or personal data; see SECURITY.md. -->
<!-- 不要粘贴或附上原始诊断报告、原始日志、凭据或个人信息，见 SECURITY.md。 -->

## Summary / 改动摘要
<!-- What this pull request changes. One idea per PR. -->
<!-- 本 PR 改了什么。一个 PR 只做一件事。 -->

## How to verify / 验证方式
<!-- Steps beyond CI. UI change: compact + full screenshots with large font scale (plus Arabic RTL if row alignment changed). -->
<!-- CI 之外的验证步骤。UI 改动：紧凑+完整截图、大字体（涉及行对齐时加阿拉伯语 RTL）。 -->
<!-- Vehicle evidence must be labeled honestly — pick one and fill in the details: -->
<!-- 实车证据必须如实标注，三选一并写明细节： -->
<!-- - [ ] 实车已验证 / Verified on a car: 车型/年款（如 K5 凯酷）、HUMAX 车机型号与软件版本、Android 版本、iPhone/iOS、连接方式（USB / 车机热点 / Existing Wi-Fi 同局域网 / Wi-Fi Direct）、应用版本或提交、停车验证步骤与结果 -->
<!-- - [ ] 台架/模拟验证 / Bench or emulator only: 范围 -->
<!-- - [ ] 未实车验证 / Not tested on a car -->
<!-- CI/unit tests passing is not vehicle verification; upstream BYD evidence is not Kia/K5/HUMAX evidence. -->
<!-- CI/单测通过不等于实车验证；上游 BYD 证据不等于 Kia/K5/HUMAX 实车证据。 -->

## Risk notes / 风险说明
<!-- Who sees a difference? Changed defaults (new switches must default off), effects on connection/audio/video, model/firmware limits. Or: None. -->
<!-- 谁会看到区别？默认值变化（新开关必须默认关）、对连接/音频/视频的影响、车型/固件限制。或写：无。 -->

## Checklist / 检查清单
- [ ] I searched the open pull requests and issues; this is not a duplicate / 已搜索开放 PR 与 Issue，非重复
- [ ] Target branch is correct (`absorb-diplay-p0` for DiPlay-absorption work until it merges into `main`) / 目标分支正确（吸收工作在合入 `main` 前以 `absorb-diplay-p0` 为准）
- [ ] The CI check command from AGENTS.md passes, or I say what I could not run / AGENTS.md 的 CI 检查命令已通过，或已说明没跑的项
- [ ] `sh scripts/check_public_safe.sh` passed and I reviewed the actual diff / 已运行公开安全检查并检查实际差异
- [ ] Tests cover the changed behavior, or N/A / 测试覆盖改动行为，或不适用
- [ ] New switches default off; experimental/firmware-specific behavior is gated and labeled, or N/A / 新开关默认关，实验性/固件相关行为已门控并标注，或不适用
- [ ] New `settings_*` strings are translated for all 11 existing locales plus fr/vi/pt-rBR (14 total), or I say what is missing / 新 `settings_*` 文案已补齐现有 11 个语言及 fr/vi/pt-rBR（共 14 个），或已说明缺失
- [ ] Settings/strings/reconnect rules in AGENTS.md are followed, or N/A / 已遵循 AGENTS.md 的设置、文案与重连规则，或不适用
- [ ] Licensing: I can publish this under the applicable license (GPL-3.0 / AGPL-3.0-only where marked); upstream attribution and file headers are preserved; new third-party material is declared in docs/THIRD_PARTY_NOTICES.md, or N/A / 许可：可按相应许可发布（GPL-3.0 / 标注处 AGPL-3.0-only），已保留上游署名与文件头，新第三方材料已在 docs/THIRD_PARTY_NOTICES.md 声明，或不适用
- [ ] No binaries, firmware, captures, keys, secrets, hotspot passwords, device identifiers or personal data in the diff, description or attachments (SECURITY.md) / 差异、描述与附件中无二进制、固件、抓包、密钥、机密、热点密码、设备标识或个人信息（见 SECURITY.md）
