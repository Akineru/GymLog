# 当前项目状态

> 以实际源码为准，核对日期 2026-11-29。历史状态见 `../airead-archive.md`，版本变更史见 `changelog.md`。

## 版本与构建

| 项 | 当前值 | 依据 |
| --- | --- | --- |
| versionCode / versionName | **26 / 1.6.6**（已发版 2026-11-29） | `app/build.gradle.kts` |
| 包名 | `com.example.gymlog` | 同上 |
| minSdk / targetSdk / compileSdk | 24 / 37 / 37 | 同上 |
| 数据库文件 | `gymlog.db` | `GymLogApplication.kt` |
| Room 版本 | **28**（27 为有氧阶段 1–2：`trackingType`、实例身份/顺序列、`cardio_records`；28 把定稿的 8 条有氧动作类型同步到旧库） | `GymLogDatabase.kt` `version = 28` |
| 迁移 | 1→2→…→27→28，共 27 个，无 fallbackToDestructiveMigration | `GymLogMigrations.kt` / `GymLogApplication.kt` |
| 备份格式 | `format = gymlog`，**VERSION = 4**（含有氧与实例身份；v1–v3 可导入） | `BackupCodec.kt` |
| 数据集动作 | **1283** 条 | `assets/exercises/dataset_v1.json` |
| 负重模式 | **4 种**：`WEIGHTED` / `BODYWEIGHT` / `BODYWEIGHT_PLUS` / `PLATE`（配重片） | `data/WeightMode.kt` |
| 单测基线 | **105 类 / 596 用例 / 0 失败**（2026-11-29 雷达全局归一化后实测） | `testDebugUnitTest` |

1.6.6（2026-11-29）为有氧版本：Room 26→27→28、备份 v4、草稿 v2、训练中有氧录入、历史与日历支持有氧、动作详情有氧历史、统计页六维雷达。此前 1.6.5 为「配重片模式完善」（Room 25→26、备份 v3、首次进入按重量反推，commit `a2ef5e7`）与热力图标注/布局优化。

## 技术栈

Kotlin 2.2.10，AGP 9.4.1，Compose BOM 2026.02.01，Room 2.8.5 + KSP，core library desugaring。Robolectric 4.17 / sdk 34 / 内存库跑单测。JDK 用本机 Android Studio JBR（OpenJDK 25；Kotlin 回退 JVM target 24 是警告不是失败）。

- 本机 Gradle：`C:\Users\75192\.gradle\wrapper\dists\gradle-9.6.0-bin\42k10rwplmzkhuboz9kdazi7s\gradle-9.6.0\bin\gradle.bat`，配合 `JAVA_HOME="D:\Android studio\jbr"`。
- `gradle/gradle-daemon-jvm.properties` 的 toolchain 25 常因联网下载 Temurin 失败；不要为此改 Gradle 配置。
- release optimization 已关闭（开启会启动即 `IllegalAccessError`）。仓库没有 signingConfig，release 是未签名包；实际安装/分发用 `:app:assembleDebug` 的 debug 包。

## 已实现的主要功能

- 首页：周/月汇总（时长、训练天数、组数、容量）、今日训练、按部位足迹、周历。
- 备份：v4 含力量组/动作耗时/有氧记录与实例身份，v1–v3 旧备份仍可导入（照片墙永不进备份）。
- 训练：一次训练多动作、逐组记录、4 种负重模式（含配重片插片弹窗）、总计时与独立计时器、动作级用时、草稿进程恢复（v2，含实例身份/顺序/类型与分类快照/有氧录入值）、保存页照片/备注/日期。
- 日历：月历按部位容量/特殊日上色、日类型（休息/放纵/偷懒）、展开整月、当天训练卡片与已保存计时。
- 统计/趋势：统计页六维力训雷达（组数/容量/时长，近 7/30/90 天、近一年、所有时间）、训练足迹（容量/做组 PR/极限 PR）、练习频率、训练记录、身体数据曲线、肌群训练热力图（周/月/恢复三段）。
- 动作库：1283 条数据集动作、10/28 分类、中文别名、动作要点自动生成、详情三页（演示/正面/反面）、自定义动作。
- 身体数据：资料、围度、BMI、肌群图。
- 照片墙：网格/详情/编辑（裁剪、旋转、涂鸦、文字、马赛克、模糊），不进备份。
- 我的/设置：头像、偏好、通知设置、外观/日历配色、数据备份与恢复、自动本地备份、清除本地数据。
- 「正在训练」前台服务通知：后台常驻、点通知回草稿、同步组歇/秒表状态。

## 待处理 / 已知问题

- **统计页改版未跑 UI**：六维雷达、时间/口径下拉只有单测与编译保证；本机无 adb 设备，未做真机/模拟器验证。
- **配重片持久化与首次反推未跑 UI**：只有单测与编译保证（初版全流程做过模拟器验证）。
- **自动备份格式已变 v3**：新备份在 1.6.4 旧版 App 上判 `UNSUPPORTED`；这是升格式的必然代价。
- 用户把动作别名删空后，下次启动会被规则别名补回（已知取舍）。
- 月视图三项统计标签仍是「本周训练」，未随周/月切换联动。
- 部分弱化标签与品牌蓝文字对比度未达 WCAG AA（配色取舍）。
- `values-en/strings.xml` 只覆盖应用名、通知、训练偏好等少数文案，未完整英文本地化。
- 部分国产 ROM（一加 ColorOS 实测）会推迟精确闹钟与后台任务，倒计时到点提醒可能不准；代码侧无法绕过。

## 当前重要实现约束

见根目录 `AGENTS.md`「核心开发约束」，以及 `business-rules.md`、`database.md`。核心：只用 Room Migration 升级；备份只加可选字段、旧文件必须可导入；照片墙不进备份；不引入 Navigation Compose；通知不是第二套计时。
