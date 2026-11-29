# 项目架构

> 当前架构以源码为准。历史结构调整过程见 `../airead-archive.md`。

## 总体结构

单 Activity（`MainActivity.kt`），自研内存导航 `Screen`（`ui/GymLogApp.kt`，**没有 Navigation Compose**）。依赖方向：界面 ViewModel → Repository → Dao；重量、PR、趋势、日历排序/上色、首页汇总、计时、日类型、配重片换算等纯逻辑集中在 `data/`，单测打这些函数。

```
app/src/main/java/com/example/gymlog/
  MainActivity.kt              主题入口、通知权限申请
  GymLogApplication.kt         手写依赖注入：Room、各 Repository、SessionDraftStore、BackupRepository，注册 MIGRATION_1_2…27_28
  data/                        Entity、Dao、Migration、纯逻辑（CalendarDayColor / DayKind / WeightLogic / PlateLogic / PersonalRecordLogic / TrendLogic 等）
  data/ActiveWorkoutNotifier.kt / WorkoutNotificationService.kt / WorkoutNotificationReceiver.kt / WorkoutNotificationState.kt
                               「正在训练」系统通知（前台服务）
  ui/GymLogApp.kt              导航、五个根页面、日历训练卡片与日类型
  ui/home/                     首页：周/月汇总、当天足迹；HomeTheme.kt 是首页材质 token
  ui/train/                    训练入口（动作库、训练记录）、ActiveWorkoutMiniBar
  ui/session/                  编辑一次训练（SessionEditorViewModel / SessionEditorScreen）
  ui/exercise/                 动作库与示意图、动作详情
  ui/body/                     身体数据（展示/编辑/历史）
  ui/muscle/                   人体底图、遮罩高亮、围度标注
  ui/photo/                    照片墙、详情、编辑器
  ui/stats/ / ui/progress/     趋势图 / 统计入口
  ui/timer/                    独立训练计时器
  ui/settings/                 我的、设置、数据备份、关于、头像裁剪、ReleaseNotes
  ui/calendar/                 月历展开、日类型选择器
  ui/theme/                    主题、部位颜色；CeramicSurface.kt = 全站卡片材质与页面背景
app/src/main/assets/exercises/ 数据集 dataset_v1.json、媒体、素材说明
app/src/main/assets/muscle_masks/{male,female}/{front,back}/  按性别拆分的肌肉遮罩
app/src/test/                  逻辑与迁移测试，不覆盖界面导航
```

1.4/1.4.1/1.4.2 相关界面文件（路由保留兼容）：`ui/settings/BackupDataScreen.kt`（导出/导入与确认）、`ui/timer/TimerHistoryScreen.kt`（已保存计时列表，**无界面入口**，路由保留）、`ui/body/BodyRecordScreen.kt` 的 `BodyRecordHistory`（`internal`，只在身体数据页内切换）、`ui/photo/` 六文件结构、`ui/calendar/DayKindSelector.kt`、`data/CalendarDayColor.kt`。

## 导航结构（Screen）

冷启动是 `Screen.Home`。底部栏只在五个根页面（首页/日历/训练/统计/我的）出现，用 `TabPane` 一直留在组合里：切 tab 不新建 ViewModel，日历选中日期、首页周月选择与列表滚动保留。子页面隐藏底部栏、盖在上面。

- `SessionEditor` 带 `draftKey` 和 `returnTab`。新建 key 是 `new-<uuid>`，编辑已有用 session id；ViewModel key 是 `"${draftKey}-$dataEpoch"`。
- `PickExercise(returnTo)` 回到原 `SessionEditor`，草稿还在；选择器 key 是 `picker-${draftKey}-$dataEpoch`，与训练 tab 动作库 `library-$dataEpoch` 分开。
- `CalendarExpanded` 返回日历；点某天选中它并回日历。
- `Settings` / `BackupData` / `TimerHistory` / `About` / `ReleaseNotes` 带 `from: RootTab`，返回打开时的根页面，不在 tab 间做返回栈。`SettingsHistory` / `BodyHistory` 路由已删。
- `TimerHistory` 保留兼容但无入口；从日历当天已保存计时进 `SavedTimer`，返回日历/原根页面。
- `BodyRecord` / `MuscleMap` 带 `returnTab`。`PhotoWall` → `PhotoDetail(id)` → `PhotoEditor`，归在 `RootTab.Mine`。
- 根页面系统返回退出应用；子页面系统返回等同顶栏返回。对话框/日期选择/下拉/头像裁剪打开时，第一次返回只关这层（页面级 `BackHandler` 在浮层打开时 `enabled = false`）。

## dataEpoch 与 ViewModel key

导入或清除数据后 `BackupRepository.dataEpoch` 加一。身体数据、两条趋势、动作库、训练编辑、「我的」的 ViewModel 都把 `dataEpoch` 放进 key，从而丢掉过期草稿；「我的」key 是 `mine-$dataEpoch`。`DataTransferViewModel` 在数据备份页用**固定 key** `data-transfer`，不要加 `dataEpoch`（否则导入成功提示会丢）。首页 ViewModel 只记周/月和选中日，不放 `dataEpoch`。计时器 ViewModel 是进程内单例，秒表不跟 `dataEpoch` 走。照片墙 ViewModel 不绑 `dataEpoch`（清除/导入不动照片墙）。

## 核心数据流

- **训练保存**：`SessionEditorViewModel.saveFinal()` → `WorkoutRepository.saveSession(...)` → 事务内 upsert session + 删旧 set + 插新 set → 写 `exercise_durations` → `TimerRecordRepository.saveSessionDuration()` 写 `timer_records` → `refreshPersonalRecords()`。
- **启动**：`GymLogApplication.onCreate` → `ExerciseCatalogImporter.importIfNeeded()` → `rebuildAllPersonalRecords()` → 自动本地备份（距上次 >6 小时）。
- **导入/导出/清除**：共用 `ExerciseCatalogCoordinator` 的一把 `Mutex`；`importIfNeeded()` 自己取锁，`BackupRepository.importSnapshot()` 和 `clearLocalData()` 取同一锁并调 `importIfNeededLocked()`，不能在锁内再调公开入口。
- **日历配色与热力图**：`data/CalendarDayColor.kt`（小日历与月历共用 `paintsFor`）、`data/MuscleHeatLogic.kt`（热力图/恢复判定）；两者口径不可各写一套。

## 前台服务与计时器

「正在训练」通知与独立计时器**各归各**，绝不合并成一套时间：

- `ActiveWorkoutNotifier`（唯一出口，持有状态）+ `WorkoutNotificationService`（前台服务，只让通知活着）+ `WorkoutNotificationReceiver`（只接收划掉通知）。状态只存「发布瞬间累计时长 + 单调时钟」，运行中交给系统 Chronometer 走；两块时间都向上走（`countDown=false`、`base = now - 已走过`），自绘 `notification_workout_content.xml` + `DecoratedCustomViewStyle`。
- 只有 `sessionId == null` 的新草稿挂通知；清理只在 `activeDraft` 被清空时（保存成功/舍弃/删除）。
- 前台服务类型 `specialUse`（不用 `health`，因为不读传感器）；渠道 `workout_active`（IMPORTANCE_LOW）id 9420；满足 5 秒契约（`fulfillForegroundStart()` 先挂占位通知再撤）。
- 独立计时器的到点提醒走 AlarmManager 双闹钟 + `timer_finished` 通知渠道 id 9401；与 `workout_active` 完全隔离。具体修复与国产 ROM 边界见 `features.md`「通知与后台运行」。
- 进行中的秒表**不在 Room**：SharedPreferences `gymlog_timer`，由 `TrainingTimerStore` 读写；开机次数用 `Settings.Global.BOOT_COUNT` 判断重启后收成 `PAUSED`。

## 主题与材质（1.6.2 起）

`ui/theme/CeramicSurface.kt` 是全站唯一材质来源：`Modifier.appMeshBackground()`（页面背景，根节点画一次）+ `Modifier.ceramicSurface(shape)`（卡片材质）。`GymLogCard` 内部调 `ceramicSurface()`，60 处调用点零改动。`Theme.kt` 的 `background`/`surface` 设为 `Color.Transparent`，新增页面不要再用 `colorScheme.background` 画不透明底。品牌色 `BrandAccent(#3B7DF8)`、`BrandBlue`、`#4380F5` 三者都是蓝但不同值，别混用。字体 OPPO Sans 3.0（Light/Regular/Medium 三档打包在 `res/font/`），Medium 是最粗可选。
