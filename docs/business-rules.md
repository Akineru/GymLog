# 业务规则

> 具体规则已与当前代码核对（2026-11-26）。历史演变见 `../airead-archive.md`。涉及数据计算的规则集中一处，不要在 UI / ViewModel / Repository 各算一份。

## 重量模式（4 种）

枚举在 `data/WeightMode.kt`，**枚举名不要改**：`WEIGHTED`（普通重量）、`BODYWEIGHT`（自重）、`BODYWEIGHT_PLUS`（负重）、`PLATE`（配重片）。

- `WEIGHTED`：不能为负，加减步长 2.5 kg，最低 0；空值点加号变 2.5。
- `BODYWEIGHT`：不填公斤。有效重量 = 当天及之前最近一条非空体重；没有或 ≤0 按 0。未来记录不影响更早训练；同一天多条取日期和 `createdAt` 更晚且体重非空的那条。`WeightLogic.bodyWeightKg(measurements, epochDay)`。
- `BODYWEIGHT_PLUS`：界面文案「自重负重」。有效重量 = 上面的体重 + 填写的增减；负数表示辅助。普通重量/身高/体重/围度仍不能为负。负的附加重量计入有效重量（可为负），PR 规则是"数字更大更好"（-10 好于 -20）。
- `PLATE`：配重片。总重 = 杆重 + 每侧片重 × 2；`WeightLogic.storedWeightKg(PLATE)` 当普通重量解析，`effectiveKg(PLATE)` 直接用存量，所以容量/PR/统计/趋势都不用改。详见下节。

容量 = Σ 有效公斤 × 次数。有效公斤 ≤0 或次数 ≤0 的组容量为 0，但这些组仍算训练过，计入训练天数和部位。次数加减步长 1、最低 0，空值点加号变 1。展示重量统一「x kg」，调用方先算有效重量，不要在 PR 展示上再加一次体重。`displaySet` 只有一个重量参数，传入的必须已是有效公斤。

## 配重片模式（PLATE）

计算集中在 `data/PlateLogic.kt`：

- 杆 `PlateBar`：奥杆 20 / 女杆 15 / W 杆 10 / 短杆 10 / 无杆 0 / 自定义；短杆和 W 杆同为 10 kg，靠**类型**区分（否则两颗同时高亮）。自定义杆重放 `plateBarCustomKg`，取值统一走 `PlateBar.kgOf(bar, customKg)`。
- 片规格：25 / 20 / 15 / 10 / 5 / 2.5 / 1.25 / 0.5 kg，左右对称，`totalKg(barKg, plates) = barKg + perSideKg(plates) × 2`。
- 持久化（当前实现）：`workout_sets` 的 `plateBarId` / `plateBarCustomKg` / `platePerSideText`（逗号文本，编解码走 `PlateLogic.encodePerSide/decodePerSide`），只对 PLATE 组写，非 PLATE 一律 NULL。`weightKg` 始终是唯一总重。
- 重开已保存训练：`toDraft()` 优先读明细；读不到（旧记录）才回退 `PlateLogic.barForTotal(total)` 按总重反推杆型——总重正好等于某杆型用该杆+空片，对不上落自定义杆并把总重填进去，**保证总重不变**。
- 首次从其它模式切到配重片且该组未插过片：`SessionEditorViewModel.changeMode()` 把已填重量当总重反推杆型（填 60 → 自定义杆 60 · 每侧 0，不再冲成空杆 20）；已插过片则沿用原杆+片。
- UI：组行重量格是只读盒子（点开 `PlateSheet`）；规格按钮 `chunked(4)` 排 4×2（别用 FlowRow，411dp 屏会排成 5+3）；`清空` 只清片不清杆；点杠铃上的片卸下。
- 草稿：`SessionDraftStore` 的 set 快照有 `plateBarId` / `plateBarCustomKg` / `platePerSideKg`（兼容过渡版 `plateBarKg`），全部可选，旧草稿不丢弃。

## 组内输入与组管理

- `SetRow` 两个数值格是 `BasicTextField`：点数值唤起键盘，上下箭头按步长调节，两条路径写同一份字符串状态（`normalKgText` / `extraKgText` / `repsText`）。
- **逐字只过滤不格式化**：`WeightLogic.sanitizeWeightInput(raw, signed)` 只留数字与一个小数点，`BODYWEIGHT_PLUS` 额外允许开头负号；`sanitizeRepsInput` 只留数字最多 4 位。必须保留「22.」中间态，否则逐字格式化会吃掉小数点。
- **确认时才收敛**：失焦或 Done 走 `normalizeWeightInput` / `normalizeRepsInput`，解析不出清空，交给「重量必填」校验，不写 0 / NaN / Infinity。重量 `KeyboardType.Decimal`、次数 `Number`，聚焦 250ms 后 `bringIntoView` 配合 `imePadding()`。
- `defaultModeForExercise`：动作默认模式存 `BODYWEIGHT_PLUS` 时新组仍落 `WEIGHTED`。
- 新动作第一组：优先抄本草稿该动作最后一组，否则抄历史最新一次训练的最后一组（日期、会话创建时间、`setIndex` 取最新）；从没练过为空；组 id 必须新 UUID。同草稿再加组抄上一组。
- 组展示：`sessionSetGridCells` 最多 6 格（2×3），1–6 显示真实数据，>6 前 5 组 + 第 6 格 `…`；数据库不截断。
- 只保存已勾选完成的组；未完成组不落库、只存在草稿。新组继承上一组重量/次数但不继承完成状态；已有训练加载时视为已完成。完成状态由 UI 直接重算，不做增量累加。

## PR 判定

写入前先把每组换成当天有效重量：

- **极限 PR**：所有有效组里有效重量最大的一组，**不看次数**、不用任何公式推算；同为最重取更晚日期。纯自重组（有效重量 0）不参与，避免「极限 PR 0 kg」。
- **做组 PR**：次数达到「做组 PR 最低次数」（默认 6，可设 1–30）的有效组里，比重量→比次数→比日期。门槛存 `TrainingPreferencesStore`（`gymlog_training_prefs` / `working_pr_min_reps`），通过 `workingPrMinRepsProvider` 现读，改完立即生效。
- 两套候选规则集中在 `PersonalRecordLogic.isMaxCandidate / isWorkingCandidate`，仓库写入和趋势曲线 `TrendLogic.runningPrSeries` 共用，不允许各写一套。
- 「刷新成绩」`WorkoutRepository.rebuildAllPersonalRecords()`：先只读算全部新 PR，再在一个事务写回，只写变化的动作；不碰训练记录。App 启动也跑一次，迁移旧规则 PR。
- 只有更高才覆盖；相同成绩保留更晚日期。趋势 PR 曲线只在成绩提高时出现新点，相同成绩换更晚日期不新增点。
- 删除训练后用剩下的组重算受影响动作 PR；保存身体记录后重算全部 PR（自重有效重量变了）。
- **有氧训练不得计入力量容量或 PR**（当前尚未实现有氧功能，这是未来约束）。

## 训练计时与独立计时器

- **训练总计时**：`SystemClock.elapsedRealtime()` 起止差，不依赖 Compose 重组；`SessionEditorViewModel.totalElapsed()` 累加，`pauseTotalTimer()` 冻结、`resumeTotalTimer()` 继续，暂停时间不计入。`finish()` 写入 `finishedDurationMillis` → `saveSession(durationMillis=)` → `workout_sessions.durationMillis`，同时 `TimerRecordRepository.saveSessionDuration()` 写 `timer_records`（id = session id）。VM 在旋转/打开动作选择器/打开独立计时器时不重建。
- **动作用时**：`finishExercise()` 用 `startedAtMillis` 差值写 `exercise_durations`；动作时间独立、可重叠、不进当天总时长。
- **独立计时器**（`WorkoutClock`，倒计时/秒表）：也在 `SessionEditorViewModel`，用单调时钟；默认 120 秒，±30 秒，归零停止并震动一次。与总计时完全分开。切模式/重置/`setTimerDuration` 把 `started` 置 false，`toggleClock` 置 true，暂停/继续/±30s 保留原值。`WorkoutClockUi.started` 只是 UI 状态位，不参与计时计算，不进草稿/Room/备份。
- **总时长与独立计时器的关系**：通知正文第二行显示独立计时器状态，但**各归各，绝不合并**。`WorkoutNotificationClock` 只存「快照显示值 + 单调时钟锚点」，渲染用与 `tickClock()` 相同公式还原（`base ± (now - anchor)`），不是第二套计时。
- **两个易踩坑**：①「显示值是否等于初始值」不能反推 started（开始后 100ms 内暂停、暂停时恰好停在初始值都会误判）→ 用 `started`；②休息倒计时归零后再按 +30 秒会叠加（旧 `adjustTimer` 把 delta 同时加到总时长和剩余）→ `displayMillis <= 0` 视为重新配置，总时长和剩余都从 0 算。
- **通知渲染**：两块时间都用系统 `Chronometer`（`notification_workout_content.xml`），都向上走（`countDown=false`、`base = now - 已走过`，倒计时已走过 = 设定 − 剩余）；暂停/到点改静态文本。不用「App 每秒 notify 一次文本」——后台冻结协程会永久冻结写死的文本。折叠态文案不含秒数（`contentKey` 不每秒变，避免视图重建卡顿）。
- 到点提醒走 AlarmManager + 通知（见 `features.md`「通知与后台运行」）。
- 总时长可被用户用 `setTotalDuration()` 手改（0–86399 秒），无法区分真实计时与手填；未来能量估算若需要开始/结束时刻或暂停总时长，需新增字段。

## 草稿与恢复

`SessionDraftStore`（`data/SessionDraftStore.kt`）写 `filesDir/session_draft.json`，`schemaVersion = 1`，不是 Room 表、不进备份。

- 快照含：draftKey、sessionId、dateEpochDay、note、totalElapsedMillis、timerRunning、savedAtEpochMillis、finishing、finishedDurationMillis、photoId、动作/组（id、负重模式、重量文本、次数、完成状态、动作计时）及配重片可选键。
- 写入临时文件 + `fsync` + rename；350ms 防抖 + 每 5 秒检查点；保存/舍弃/删除时清空。
- 恢复：Activity SavedState 恢复 activeDraft/screen；VM 冷启动读快照，经 `WorkoutRepository.findExercise` 重取动作，按 `savedAtEpochMillis` 补齐进程死亡期间计时；照片只存 photoId 再异步解码。
- **兼容**：新增字段全部可选，旧草稿缺键走默认值；`schemaVersion` 未升，因此没有「升版即丢草稿」的问题。`mode` 仍是原值，旧草稿不会被误判成配重片。
- 独立计时器**不进草稿**，进程被杀随 App 归零。

## 日历上色与日类型

- `CalendarDayColorLogic`（`data/CalendarDayColor.kt`），小日历与展开月历共用 `paintsFor`。普通训练日按合并后部位大类容量最高者上色（胸/背/肩/腿/臂/其他，其他色 `#90A4AE`），并列按枚举顺序；特殊日盖过：偷懒 `#FFEB3B`、放纵 `#EC407A`、休息 `#D8DDE3`。无组无标记不上色；容量在 Kotlin 用有效重量算，不是 SQL SUM；零容量有组仍占位。
- 同一天训练卡片与动作按部位分组、按容量降序，容量相同保持原先后。
- `DayKind`：`TRAINING` / `REST` / `INDULGE` / `LAZY`，解析与切换在 `DayKindLogic`。选择器只提供休息/放纵/偷懒；有组时训练日由数据推断。格子短标记 `Zzz` / `吃吃吃` / `躺平`。`day_kinds` 进备份键 `dayKinds`（可选）。
- 展开月历格子在数字下方显示训练部位（`data/CalendarDayParts.kt`），复用 `CalendarColorCategory` 归并；按容量降序、最多 3 个 + 省略号，字符预算折叠（还有后续限 4 字符、末位限 5 字符）。日类型标记与部位文字同显。

## 动作库与收藏排序

- 排序：练过的不同训练次数多在前，然后更近、然后名字。展示名是 `originalOrName()`（搜「界面显示动作名」见 `features.md`）。
- 浏览：左侧部位 `BodyCategoryRail`、上方器械 `EquipmentCategoryBar`；搜索匹配中文名/英文名/别名并保留筛选。**切换分类或器械后网格必须回顶**（`LaunchedEffect(state.bodyPart.id, state.equipmentType.id, topRequest)` + `scrollToItem(0)`，点击回调 `topRequest++`）；不要在点击回调用 `animateScrollToItem`（异步刷新会覆盖），也不要注册 `onDoubleTap`（单击变慢）。分类栏只注册单击，`rememberUpdatedState` 读状态，`pointerInput` key 只留 `part.id`。
- 动作详情三页共用一个 `ExerciseDetailViewModel`，ID 由导航参数固定，不串数据；等宽三段标签 + 下划线指示条 + `HorizontalPager`，指示条用 `currentPageOffsetFraction` 插值跟手。历史按 `exerciseId` 精确 JOIN，不按名称；容量走 `WeightLogic.effectiveKg × reps`；次数不一致显示「4 组 · 10/10/8/7 次」。
- `priority` 由收藏统一管理（收藏=10、取消=0，同一条 UPDATE 落库），0–10 合法，0 维持原排序；前台不显示也不可编辑。`howTo` / `cues` 是纯文本 Editors，空表示未维护；`aliases` 逗号分隔走 `ExerciseAliases.parse`。写入只走 `ExerciseRepository.updateTrainingFields`，不碰名称/分类/肌群映射。
- 别名由 `DatasetExerciseAliases`（动作族/器械/器械×动作三张表）+ `DatasetExerciseAliasSeeder`（只填空别名、不覆盖用户值、幂等）生成，当前 633/1283 有别名共 1025 条。
