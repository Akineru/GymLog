# 当前项目状态

> 以实际源码为准，核对日期 2026-11-26。历史状态见 `../airead-archive.md`，版本变更史见 `changelog.md`。

## 版本与构建

| 项 | 当前值 | 依据 |
| --- | --- | --- |
| versionCode / versionName | **24 / 1.6.4**（已发版 2026-11-10） | `app/build.gradle.kts` |
| 包名 | `com.example.gymlog` | 同上 |
| minSdk / targetSdk / compileSdk | 24 / 37 / 37 | 同上 |
| 数据库文件 | `gymlog.db` | `GymLogApplication.kt` |
| Room 版本 | **26** | `GymLogDatabase.kt` `version = 26` |
| 迁移 | 1→2→…→24→25→26，共 25 个，无 fallbackToDestructiveMigration | `GymLogMigrations.kt` / `GymLogApplication.kt` |
| 备份格式 | `format = gymlog`，**VERSION = 3** | `BackupCodec.kt` |
| 数据集动作 | **1283** 条 | `assets/exercises/dataset_v1.json` |
| 负重模式 | **4 种**：`WEIGHTED` / `BODYWEIGHT` / `BODYWEIGHT_PLUS` / `PLATE`（配重片） | `data/WeightMode.kt` |
| 单测基线 | **90 类 / 472 用例 / 0 失败**（2026-11-26 实测） | `testDebugUnitTest` |

**未发版的改动**：1.6.4 之后的「配重片模式完善」（插片明细持久化 Room 25→26、备份 v3、首次进入按重量反推）已提交推送（commit `a2ef5e7`），但**没有升版本号、没有打包、没有新 tag/Release**。versionCode 仍是 24 / 1.6.4。

## 技术栈

Kotlin 2.2.10，AGP 9.4.1，Compose BOM 2026.02.01，Room 2.8.5 + KSP，core library desugaring。Robolectric 4.17 / sdk 34 / 内存库跑单测。JDK 用本机 Android Studio JBR（OpenJDK 25；Kotlin 回退 JVM target 24 是警告不是失败）。

- 本机 Gradle：`C:\Users\75192\.gradle\wrapper\dists\gradle-9.6.0-bin\42k10rwplmzkhuboz9kdazi7s\gradle-9.6.0\bin\gradle.bat`，配合 `JAVA_HOME="D:\Android studio\jbr"`。
- `gradle/gradle-daemon-jvm.properties` 的 toolchain 25 常因联网下载 Temurin 失败；不要为此改 Gradle 配置。
- release optimization 已关闭（开启会启动即 `IllegalAccessError`）。仓库没有 signingConfig，release 是未签名包；实际安装/分发用 `:app:assembleDebug` 的 debug 包。

## 已实现的主要功能

- 首页：周/月汇总（时长、训练天数、组数、容量）、今日训练、按部位足迹、周历。
- 训练：一次训练多动作、逐组记录、4 种负重模式（含配重片插片弹窗）、总计时与独立计时器、动作级用时、草稿进程恢复、保存页照片/备注/日期。
- 日历：月历按部位容量/特殊日上色、日类型（休息/放纵/偷懒）、展开整月、当天训练卡片与已保存计时。
- 统计/趋势：训练足迹（容量/做组 PR/极限 PR）、练习频率、训练记录、身体数据曲线、肌群训练热力图（周/月/恢复三段）。
- 动作库：1283 条数据集动作、10/28 分类、中文别名、动作要点自动生成、详情三页（演示/正面/反面）、自定义动作。
- 身体数据：资料、围度、BMI、肌群图。
- 照片墙：网格/详情/编辑（裁剪、旋转、涂鸦、文字、马赛克、模糊），不进备份。
- 我的/设置：头像、偏好、通知设置、外观/日历配色、数据备份与恢复、自动本地备份、清除本地数据。
- 「正在训练」前台服务通知：后台常驻、点通知回草稿、同步组歇/秒表状态。

## 待处理 / 已知问题

- **配重片持久化与首次反推未跑 UI**：只有单测与编译保证（初版全流程做过模拟器验证）。
- **自动备份格式已变 v3**：新备份在 1.6.4 旧版 App 上判 `UNSUPPORTED`；这是升格式的必然代价。
- 用户把动作别名删空后，下次启动会被规则别名补回（已知取舍）。
- 月视图三项统计标签仍是「本周训练」，未随周/月切换联动。
- 部分弱化标签与品牌蓝文字对比度未达 WCAG AA（配色取舍）。
- `values-en/strings.xml` 只覆盖应用名、通知、训练偏好等少数文案，未完整英文本地化。
- 部分国产 ROM（一加 ColorOS 实测）会推迟精确闹钟与后台任务，倒计时到点提醒可能不准；代码侧无法绕过。

## 当前重要实现约束

见根目录 `AGENTS.md`「核心开发约束」，以及 `business-rules.md`、`database.md`。核心：只用 Room Migration 升级；备份只加可选字段、旧文件必须可导入；照片墙不进备份；不引入 Navigation Compose；通知不是第二套计时。
