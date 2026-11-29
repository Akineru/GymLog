# GymLog / 练有所迹 — AI Agent 开发指南

> 本项目唯一的 Agent 入口文件。**动手前先读这份**，再按需读 `docs/` 主题文档。
> 本文件只放「每次都需要」的当前状态与开发约束；技术细节按主题在 `docs/`，完整历史在 `airead-archive.md`。
> **冲突规则**：版本/数据库/备份/枚举等当前状态以本文件第 2 节和实际源码为准；历史文档里的旧数字不得当作现状。

## 文档导航（按任务读对应文档）

| 当前任务 | 必读 |
| --- | --- |
| 每次开发开始/结束 | 本文件全文 |
| 改数据库 / 写 Migration / 改备份恢复 | [`docs/database.md`](docs/database.md) |
| 改重量、配重片、PR、草稿、计时、日历上色等计算与状态规则 | [`docs/business-rules.md`](docs/business-rules.md) |
| 改页面、导航、模块结构、主题材质 | [`docs/architecture.md`](docs/architecture.md) |
| 改某个功能（训练/首页/日历/统计/动作库/身体数据/照片墙/通知） | [`docs/features.md`](docs/features.md) 对应小节 |
| 查当前版本号、功能清单、已知问题 | [`docs/project-status.md`](docs/project-status.md) |
| 查版本历史、技术决策、修复过程 | [`docs/changelog.md`](docs/changelog.md) |
| 追溯旧实现、排查历史 Bug、确认旧版本细节 | [`airead-archive.md`](airead-archive.md)（完整原文，平时不要读） |

README 面向 GitHub 公开；本文件与 `docs/` 是内部开发文档，可含本机路径与调试设备信息。

---

## 1. 项目概述

本地离线的 Android 力量训练记录应用。单 Activity，Kotlin + Jetpack Compose + Room，无账号、无网络同步，界面中文。启动器中文「练有所迹」/英文 Traivol，包名 `com.example.gymlog`，数据库 `gymlog.db`。用户用简体中文沟通。版本说明写在 `ui/settings/ReleaseNotes.kt` 的 `ReleaseHistory.notes`，新版本插最上面。

## 2. 当前项目状态（2026-11-29 核对源码）

| 项 | 当前值 |
| --- | --- |
| versionCode / versionName | **26 / 1.6.6**（已发版 2026-11-29） |
| Room 版本 | **28**，迁移链 1→…→28（27 个 Migration；26→27 含有氧阶段 1–2，27→28 把定稿的 8 条有氧动作类型同步到已升级过的旧库） |
| 备份格式 | `format = gymlog`，**VERSION = 4**（含 `cardioRecords`、实例 UUID / `sortOrder` / 分类快照；v1–v3 仍可导入） |
| 草稿格式 | **v2**（`filesDir/session_draft_v2.json`，含实例 UUID / sortOrder / 类型与分类快照 / 有氧录入值）；v1 `session_draft.json` 只读兼容，规则见 `docs/business-rules.md` |
| 负重模式 | **4 种**：`WEIGHTED` / `BODYWEIGHT` / `BODYWEIGHT_PLUS` / `PLATE`（配重片） |
| 数据集动作 | **1283** 条 |
| 单测基线 | **105 类 / 596 用例 / 0 失败**（2026-11-29 雷达全局归一化 + 百分比刻度实测） |
| Git | master，已推送 origin；stash `stash@{0}: On liquid-glass-home: ide-noise` |

1.6.6（2026-11-29）是有氧版本：数据层、草稿 v2、备份 v4、训练中有氧录入（`CardioBlock`）、历史卡片、日历（纯有氧日）、动作详情有氧历史、统计页六维力训雷达（组数/容量/时长、全局统一归一化、点维度看真实数值）全部随该版本发版。

1.6.5 包含 1.6.4 之后的「配重片完善」（插片明细持久化 Room 25→26、备份 v3、首次进入按重量反推，commit `a2ef5e7`）与热力图标注/布局优化。

技术栈：Kotlin 2.2.10，AGP 9.4.1，Compose BOM 2026.02.01，Room 2.8.5 + KSP，minSdk 24 / target 37，core library desugaring，Robolectric 4.17。JDK 用本机 Android Studio JBR（OpenJDK 25）。更多见 `docs/project-status.md`。

## 3. 架构概览

依赖方向：界面 ViewModel → Repository → Dao；纯逻辑集中在 `data/`（WeightLogic / PlateLogic / PersonalRecordLogic / CalendarDayColor / TrendLogic 等）。

- `GymLogApplication.kt`：手写依赖注入 + 注册全部 Migration + 启动导入数据集并重算 PR。
- `ui/GymLogApp.kt`：自研内存导航 `Screen`，五个根页面用 `TabPane` 常驻；**没有 Navigation Compose**。
- `ui/session/`（SessionEditorViewModel/Screen）：编辑一次训练；`data/SessionDraftStore.kt`：JSON 草稿（进程死亡恢复）。
- `data/ActiveWorkoutNotifier.kt` + `WorkoutNotificationService.kt`：正在训练前台服务通知，只是计时状态的只读消费方。
- `ui/theme/CeramicSurface.kt`：全站唯一页面背景 `appMeshBackground()` 与卡片材质 `ceramicSurface()`。

完整文件地图、导航细节、dataEpoch 规则见 `docs/architecture.md`。

## 4. 核心开发约束（不可违反）

1. **数据库**：升级只用 Room `Migration`，禁止 `fallbackToDestructiveMigration`，禁止为改表卸载/清空用户数据。改库前读 `docs/database.md`。
2. **备份**：只加可选字段，旧文件必须能导入；照片墙**永不进**备份。当前 `VERSION = 4`，v1–v3 缺键安全降级（类型回落 STRENGTH、实例 UUID/分类快照保持 null、`sortOrder` 回落 `exerciseOrder`、有氧为空）；v4 在旧版 App 上判 `UNSUPPORTED` 是必然代价。
3. **导航**：不引入 Navigation Compose；`Screen` 是 `GymLogApp.kt` 的内存状态。
4. **清除数据**：用户点「清除本地数据」是唯一允许清训练库表的路径，保留两步确认；**不清**照片墙文件与行。
5. **通知**：不是第二套计时；不得在通知/服务里另起计时。清理只在 `activeDraft` 清空时（保存成功/舍弃/删除），保存失败不清理。
6. **素材**：数据集缩略图/GIF 版权归 Gym visual（180×180 授权），备用示意图 Bryl Lim / Everkinetic（CC BY-SA 4.0）；人体底图/肌肉遮罩不要重画、不要改 `muscleId`，署名字符串 `exercise_art_credit` 不能删。
7. **计算集中**：重量/容量/PR/日历配色/配重片换算各自只保留一套实现，不放 UI/ViewModel/Repository 各算一份。
8. **暂不做**：训练流程内自动组间休息计时、记组复制、估算 1RM、热身组、训练计划占位页。训练页「训练计时器」是用户手动启动的独立工具（含倒计时/秒表），一直存在，不要删也不要当"未做功能"去重做。
9. **文案**：动作别名/怎么做/细节一律中文；详情页不加解释性小字（用户明确不喜欢）；英文资源只覆盖少数文案，不要整份翻译。业务文案不要随启动器改名改掉。

## 5. 数据库修改要求

- 当前 Room **28**；加列一律 additive、可空或带默认值；不删表、不重建含用户数据的表。
- `MIGRATION_25_26` 加 `workout_sets` 配重片三列，带 `PRAGMA table_info` 存在性检查、可重复执行。
- `MIGRATION_26_27` 含三部分且都幂等：`exercises.trackingType`、组/时长表的实例身份与顺序列、`cardio_records` 新表；后续有氧阶段继续在该迁移内补列，不新增版本号。
- **迁移里不能指望 CASCADE**：Room 迁移期间不开启外键，删 `exercises` 行必须自己清五张子表（历史事故见 `docs/database.md`）。
- 改版本号后，7 个显式列迁移的测试要补最新 Migration，否则报找不到迁移。
- 直接 adb 改数据库必须含 `gymlog.db` + `-wal` + `-shm` 三件套并先 force-stop（2026-11-02 因只换主库丢过数据）。
- 完整迁移链、备份格式与兼容规则见 `docs/database.md`。

## 6. 测试与构建

- 单测：`:app:testDebugUnitTest`（Robolectric / sdk 34 / 内存 Room，不覆盖界面导航）。基线 105 类 / 596 用例全通过。
- 命令行 Gradle（wrapper 下载失败时用本机已解压版）：
  `JAVA_HOME="D:\Android studio\jbr" C:\Users\75192\.gradle\wrapper\dists\gradle-9.6.0-bin\42k10rwplmzkhuboz9kdazi7s\gradle-9.6.0\bin\gradle.bat`
- Release：`:app:assembleRelease --no-daemon --max-workers=1`；**release optimization 已关闭**（开启会启动即 `IllegalAccessError`）。仓库无 signingConfig，release 未签名；安装/分发用 `:app:assembleDebug` 的 debug 包。
- 发版顺序：改版本号 → ReleaseNotes + `ReleaseHistoryTest` 首条断言 → README 版本 → 文档 → `testDebugUnitTest` → `assembleDebug` → 提交 + tag + push → `gh release create` → `adb install -r`。
- 推送：环境默认代理 14562 访问 GitHub 会 SSL 握手失败，本机 7897 可用。不改全局配置，用：
  `env -u https_proxy -u HTTPS_PROXY -u http_proxy -u HTTP_PROXY GIT_TERMINAL_PROMPT=0 git -c http.proxy=http://127.0.0.1:7897 -c https.proxy=http://127.0.0.1:7897 push origin master`
- `Robolectric` 临时路径把「类名+方法名」拼进去，方法名太长超 Windows 260 字符会报 `SQLiteCantOpenDatabaseException`；迁移测试的方法名和库名要短。

## 7. 工作流程

**开发前**
1. 读本文件，确认当前状态与约束；按第「文档导航」表读对应主题文档。
2. `git status` 记录已有修改，区分「用户既有工作」与「本次改动」，不覆盖、不清 workspace、不动 stash。
3. 核对实际源码版本/数据库/备份，不以历史记录推断；判断是否需要迁移/备份变更，先设计向前兼容方案。

**开发中**
1. 局部改动优先，不重写现有模块；纯逻辑放 `data/` 并配单测。
2. 兼容优先：旧数据库、旧备份、旧草稿必须能读；新增字段用默认值/可选键。
3. 权限按需申请；前台服务满足 5 秒契约；长驻协程读外部状态一律 `rememberUpdatedState`。
4. 有氧训练不得计入力量容量/PR（未来功能约束）。

**开发后**
1. 跑 `:app:testDebugUnitTest` 记录用例数/失败数；改了迁移跑迁移测试，改了备份跑往返测试。
2. 需要时跑 `:app:assembleDebug` / `compileDebugKotlin`；明确区分「编译通过」「单测通过」「模拟器验证」「真机验证」。
3. **必须同步更新文档**（见第 8 节）——这是任务的完成条件，不是可选收尾；文档没更新就不算开发完成，不要先交付给用户。
4. 输出改动清单、验证范围、未验证项；未经授权不打包外发、不提交推送、不发布。

## 8. 文档更新规则

- **硬性要求**：任何功能新增、Bug 修复或架构/数据/规则变更后，**必须在同一轮开发内同步更新文档**，不能留到"下次再说"。文档更新是开发任务的一部分，与代码一起交付；未完成文档更新的任务视为未完成。
- 改完代码按实际实现更新文档，保证第 2 节当前状态与源码一致。
- 新功能：在 `docs/features.md` 记设计/实现/关键位置/验证结果；版本性成果追加 `docs/changelog.md`。
- 修 Bug：在 `docs/changelog.md` 记问题、原因、方案、测试。
- 架构/数据库/业务规则/规范变化：同步更新本文件对应小节与 `docs/` 对应文档，标注生效日期。
- 历史记录只追加或修正明显错误，不重写、不删减；过时规则标注「已废弃/被 X 替代」，不要伪装成当前规则。
- 同一条当前规则只留一个权威位置，其它处用相对路径引用，不重复复制。
- 历史原文归档在 `airead-archive.md`，不要求每次读取；不要往归档里写当前规则。
- 文件名统一 `AGENTS.md`，不再使用 `airead.md`。
