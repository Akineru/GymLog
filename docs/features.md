# 功能实现说明

> 按功能模块整理当前实现、设计约束、关键文件与已知边界。历史过程见 `../airead-archive.md`，版本变更见 `changelog.md`。

## 训练（SessionEditor）

入口在「训练」页「开始训练」→ `Screen.SessionEditor(sessionId = null, returnTab = Train)`，新建草稿立即启动总计时。

- 顶部统计：总容量 / 动作数 / 组数（动作数算已添加动作，容量/组数只算已完成组）。
- 组编辑横向一行：组号、负重模式下拉、重量、次数、完成勾选（4 种模式，配重片见 `business-rules.md`）。完成整行绿色；长按完成勾删除该组（可删最后一组）。
- 动作卡底部「添加一组 ｜ 向上箭头 ｜ 完成动作」：箭头手动收起（`training_collapse_exercise`），摘要卡右端向下箭头提示可展开；折叠 ID 存在 `collapsedExerciseIds`，去选动作再回来仍保持折叠。
- **全部组勾完收起后卡片变绿**：条件 `sets.isNotEmpty() && sets.all { completed }`（不用先点「完成动作」；点了但还有组没勾不绿）；只有收起态变绿。**踩坑**：1.6.2 陶瓷重构后 `GymLogCard` 忽略 `containerColor`，完成态配色一直没显示——现改自己 `clip + background + border`，非完成态仍走 `ceramicSurface`。
- 「完成动作」记录动作用时并收起卡片，不保存、不结束计时；顶部「完成」进保存页。
- 保存页：时长/容量/组数/部位统计、照片（经 `PhotoWallRepository` 私有存储，不建 sessionId 外键、不进训练备份）、备注、日期可编辑；保存失败保留页面和照片，删除/舍弃需确认。
- 空训练页和已有动作的训练页都有「取消训练/删除训练」入口，复用同一个 `confirmDelete` 确认弹窗；按 `sessionId == null` 选文案（新建=取消训练，已存库=删除训练）。
- 退出编辑器保留 `activeDraft`，训练页底部显示可恢复的缩小卡片（其它根页面不显示）；保存/删除后清掉。
- 底部「锻炼中」迷你卡（`ActiveWorkoutMiniBar`）：圆角 20dp、离底栏 12dp、`ceramicSurface(floatingElevation = 12.dp)` 悬浮投影；支持收起/展开（展开态右箭头收起，收起态右下角胶囊只显示绿点+时长，`Crossfade` 180ms，`rememberSaveable` 保存状态）；点卡片主体进训练，垃圾桶单独响应取消。第二行只显示**当前动作**（第一个 `completedAtMillis == null` 的动作，`ActiveWorkoutLabel.currentExerciseLabel()`），全部完成显示「开始新的动作吧」。定时器运行时第一行右侧显示倒计时/秒表时间（`WorkoutClockLogic.formatClock`）。

### 有氧记录（阶段 2 数据层 + 阶段 5 录入）

同一个 Session 可纯力量、纯有氧或混合；有氧与力量都不是「另一种 Session」。

- 动作实例身份：添加动作时生成 `exerciseDraftId`（UUID），贯穿草稿 `DraftExerciseUi.id` → `workout_sets.exerciseDraftId` → `exercise_durations.exerciseDraftId` → `cardio_records.exerciseDraftId`。同一动作加两次是两个实例，详情按 UUID 分组，不再用 `exerciseId + distinct()` 合并。`sortOrder` 只负责显示顺序。
- 有氧数据独立存 `cardio_records`：名称/类型快照、时长、距离（整数米，可空）、组数/每组次数、备注；**不写** `workout_sets`，**不写** `exercise_durations`，**不进**当天总时长，**不进**力量容量/PR。
- 保存链路：`WorkoutRepository.saveSession()` 在一个事务里 upsert Session → 替换力量组 → 替换有氧 → 替换动作耗时 → 只刷新力量动作的 PR。空力量实例直接丢弃且不产生耗时行；无时长的有氧实例不落库。Session 改期时有氧 `dateEpochDay` 同事务更新。删除 Session 由外键 CASCADE 清三张子表。
- 详情读取：`SessionDetail` 增加 `cardioRecords`；纯力量会话仍按部位分组，含有时有氧的会话按统一 `sortOrder` 排（力量与有氧各带自己的序号，UI 可按序号归并）。
- 编辑已存训练：新记录沿用持久化 UUID；旧记录没有 UUID，编辑保存视为一次新写入（会分配新 UUID），读取旧数据时保持 null。历史力量实例一律按 `STRENGTH` 还原（不看动作库当前类型），有氧实例用 `cardio_records.trackingTypeSnapshot`。
- 草稿 v2（2026-11-29）：写 `session_draft_v2.json`，保存实例 UUID / `sortOrder` / `trackingType` / `bodyCategoryIdSnapshot` 与有氧录入值（时长、整数米距离、组数、每组次数、备注）；v1 旧文件仍可读并自动升级，规则见 `business-rules.md`「草稿与恢复」。草稿⇄编辑态映射集中在 `ui/session/DraftMappers.kt`。
- 备份 v4 已含 `cardioRecords`（见 `docs/database.md` 备份格式）。
- 录入（阶段 5，2026-11-29；卡片布局 2026-11-29 二次对齐）：沿用「添加动作」——选中动作后按冻结的 `trackingType` 决定模板，力量走原力量卡片（一行未改），有氧走 `CardioBlock`：
  - **卡片与力量卡片同构**：缩略图 + 类型标签 + 名称 + 时长摘要 + 删除；下面是表头行 + 一条数据行（序号固定 1），格子样式、行高、圆角与力量组行一致。
  - 表头列：`组 | (暂停键) | 时间 | 距离` 或 `组 | (暂停键) | 时间 | 组数 | 次数`，最右一列是「完成」，和力量的完成勾同位置同图标。
  - **时间自动计时**：动作一添加就开始走，时间格每 0.5 秒刷新；时间格左边的圆形按钮切换暂停 / 继续（暂停后数字停住，再点从该值继续累计）。头部摘要带一个绿点表示正在计时。
  - 勾「完成」会先停表再打勾，行变成和力量组一样的绿底绿边；取消勾不回退已记录的时长。
  - 直接点时间格仍可手动改时长（手改视为重新计时，会先停表）。
  - 时长点开时长滚轮（`DurationWheelDialog`，0–23:59:59），不自己解析 `hh:mm:ss`；距离输入按 km，落库与草稿一律整数米；距离上下箭头一次 0.5 公里，组数 / 次数箭头一次 1。
  - 校验：时长必填且 > 0；距离 / 组数 / 每组次数留空即无记录，填了必须 > 0；0 与负数一律拒绝保存并给出具体提示（`ui/session/CardioInputLogic.kt` 的纯函数，单测直压）。有一条不合法整次训练都不保存，不静默丢弃。
  - 距离精度：最多 3 位小数，`3.521 km = 3521 m` 精确换算，`3.5214` 直接拒绝（不四舍五入、不截断）；换算只用 `BigDecimal`，全链路 `Long` 米，无 `Double`。
  - 同一有氧动作可重复添加，每个实例独立 UUID、独立数值；草稿保存输入框原文，重启后 `3.5210` / 没填完的 `2.` 都原样还原。
  - 有氧实例不生成 `workout_sets` 行，编辑历史时从 `cardio_records` 还原同一套模板；保存页在力量汇总下多一行「有氧 N 项 · 共 X」。
- 展示（阶段 6，2026-11-29）：
  - 历史卡片按 `sortOrder` 把力量行与有氧行混排（同序号力量在前）；有氧行显示类型、名称、时长，以及距离（公里）或组数 × 每组次数和备注。
  - 纯有氧 Session 不再显示「未添加动作」；选中日期的部位行在无力量容量时显示「有氧」。
  - 纯有氧日算训练日：`DayKindLogic.trainedEpochDays`、`HomePeriod.summarize/trainedEpochDays`、`MineStats.trainingDayCount`、历史页徽章、月历统计都按「有力量组或有有氧」判定。
  - 日历：新增 `CalendarColorCategory.CARDIO`（追加在枚举末尾，平票规则不变）。纯有氧日填有氧色并标「有氧」；混合日仍按力量容量上色，不被有氧改写；休息/放纵/偷懒等显式标记仍优先。
  - 有氧时长**不**并入整场训练时长、力量组数、容量与 PR。
- 未做（后续阶段）：首页「今日动作」列表里的有氧行。

## 首页

`ui/home/HomeTheme.kt`（材质 token）+ `HomeScreen.kt`。三层材质：淡蓝灰底 `#EDF2FC` + 四角色晕 + 天光 → `ceramicSurface` → `frost`（只贴分段器/日期切换/小标签/底栏）。投影只到卡片下沿 6–13dp；深色下 `sheen` 必须 `0x1FFFFFFF`。训练时长 `durationParts()` 拆「数字+单位」，小时为主。

- 周/月汇总（周从周一开始）：时长、训练天数（区间内有组的不同日期数，容量 0 也算）、组数、容量；今日训练汇总卡（时长/组数/容量 + 单场时「查看详情」）；按部位足迹（0 容量部位也显示）。
- 七列日历：选中=实心蓝圆白字，今天=品牌蓝细环+蓝字，练过=圆下 4dp 蓝点，可叠加。
- 底部导航 `RootTabBar`：整条白色磨砂栏 56dp，选中态浅蓝 54×29 圆角底 + 蓝图标蓝文字；内容区按完整栏高让开（旧 `-24dp` 会压住最后一张卡）。滑动切页手势已删除，只保留点按。
- 统计列宽：`STAT_WEIGHT_NARROW=0.8f`（天数/组数）、`STAT_WEIGHT_WIDE=1.4f`（容量），`statValueFontSize()` 按长度降字号，保证 `kg` 不被裁。
- 已知未处理：月视图三项统计标签仍「本周训练」，未跟周/月切换联动。

## 日历

五个根页面之一。月历按部位容量/特殊日上色；默认按选中日所在周显示，月历随 `LazyColumn` 滚动（非 sticky），底部小箭头切换整月/当周。选中日期卡显示日期+部位名（同一行、加粗）+已训练徽章。空日期可写一句话。顶栏只有「今天」和设置，新增训练入口已删。展开整月页格子固定 72dp 周行、显示训练部位文字。当天多条计时汇总为一条「训练总时长」。

## 统计 / 趋势

- 统计页（`ui/progress/ProgressScreen.kt`）数据由 `GymLogApp` 传入的 `sessions`、`measurements` 直接算，不新增 ViewModel：
  - **时间筛选**：近 7 天 / 近 30 天 / 更多（近 90 天 / 近一年 / 所有时间）。有限范围与紧邻的前一个等长区间比较；所有时间不比较（卡片变化值、雷达上一期、图例「上一期」都隐藏）。
  - **四张统计卡**：训练（有力量组的课次）、组数、容量、时长；变化值放在标题右侧。时长只累计力量动作耗时（`exercise_durations`），不含有氧与手动计时器。
  - **六维训练分布雷达**（`ui/stats/RadarChart.kt` + `data/RadarStatsLogic.kt`）：固定六维——胸部/背部/肩部/手臂/腿部/核心，只统计力量动作（`body_cardio` 与未分类不计入）；标题右侧下拉切换口径：组数 / 容量 / 时长。容量与首页同口径（自重按当天体重折算），时长按动作耗时。**全局统一归一化**：取本期 + 上期全部维度中的最大值为全图 100%，两期同一基准（所有时间无上期时只看本期），全为 0 时比例归 0；网格固定 4 圈（0→100%，不标数字）。实际数值点维度标签弹出显示（当前 / 上一期），比例不替代实际值。图下只保留图例（当前 / 上一期）。
  - 统计页不再显示有氧训练卡片；有氧数据仍在训练历史、日历等入口按原口径展示。
- 训练足迹：先选动作（顶部选择条：7dp 蓝点 + 完整动作名左对齐 + 部位胶囊；面板布局照动作库）。候选规则 `trendCandidates()`：不输入只列练过的取 20；输入后连没练过的也搜，没练过标「未练过」并切空图。趋势卡：最新值大字 + 「较上次 ±x%」+ 指标开关（容量/做组 PR/极限 PR，左右滑切换）。下接三格统计、练习频率卡（近 12 周，`weeklyActivity()` / `averageGapDays()`）、训练记录卡（一场一行，最好一组标「最佳」，滚动上下渐隐）。
- 身体数据：体重/体脂/BMI 曲线，无围度曲线；体重体脂 >0 才画，BMI 用到该日最近正身高。
- 肌群训练热力图：默认最近 7 天、可切 30 天/恢复三段。同一课次同一肌群只计一次（主练 1、次练 0.5，跨课次累加）。色带 0 灰 / ≤0.5 低 / ≤1.5 一般 / ≤3.5 中 / ≤6.5 高 / 其余峰值。**恢复段**：小肌群窗口 2 天、其余 3 天（不在表里的 id 一律按大肌群），最近只次要角色则窗口/2；`< window` 恢复中（黄 `#FFC63D`）、`<= 14` 已恢复（绿 `#43A047`）、`> 14` 久未训练（灰 `#7C8698`，alpha 必须 0.85）；详情用 `latestSessionStats()` 只留最近一次训练那天的记录。逻辑在 `data/MuscleHeatLogic.kt`，UI 在 `ui/progress/MuscleHeatmapCard.kt`（训练页）与 `ui/body/BodyFigureCard.kt`（身体数据页，复用同一套着色与底部 sheet）。

**动态肌群名称标注（2026-11-27，2026-11-28 二次优化）**：两处热力图只从当前着色数据 `heatColors.keys` 生成标注，周/月按区间统计、恢复按现有恢复表，未训练肌群不显示名字。名称/定位点统一红色（无背景、无容器），复用 `ui/muscle/MuscleFigure.kt` 的 callout 坐标体系：训练页正/背面始终并排同一行（各占半宽、280dp 高，`COMPACT_LABEL_INSET` 收窄标注留白；用 `HEATMAP_CROP` 去掉底图/遮罩共有的透明边，底图、遮罩、高亮、锚点与点击命中共用同一换算）；身体数据页热力图单面 360dp 高。**全局去重**：`MuscleHeatCallouts.plan()` 一次分配整张图的名称，同一个肌群只在正/背其中一面出现；两面可见时按解剖位置偏好选更清晰的一面（三角肌中束/腹外斜肌/内收肌群/前臂优先正面，斜方肌/肱三头肌/臀中肌/小腿三头肌优先背面），只剩一面可见时按遮罩可见面。**数量控制**：按现有 `MuscleHeatStat.score/sessionCount/setCount` 排序，最多显示 10 个、每面最多 5 个，其余通过点击肌肉查看；只影响名称，不影响任何高亮/着色。**轻量标注**：文字贴近对应肌肉并留在外侧，小圆点定位，仅有极短、0.8dp、40% 透明度的辅助线（必要时才画），无长横线/折线；`spacedLabelY()` 防重叠/防裁切。颜色深浅、统计口径、恢复判定、遮罩映射和数据库均未改。验证：单测 90 类 477 例 0 失败；实机 PJZ110（1440×3168）三模式均无重复名称、无长引线交叉、人体图未被挤压。
- 我的页统计图表（`MineChartCard`）：Canvas 自绘按周柱状图，范围 1 月/3 月/1 年/全期（`MineChartPrefsStore` 持久化），三指标 HorizontalPager + chips 联动；时长单位小时/分钟，训练量 KG（≥1 万压缩成 k）/T。

## 动作库

1283 条数据集动作 + 自定义动作，10/28 分类。搜索匹配中文名/英文名/别名并保留筛选；`ExerciseCatalogQuery.refinement` 留作二级器械（当前无字段，不能靠名字猜）。列表只写肌群名称，点进详情画人体图。无映射显示「未配置肌群」，不猜。

- 动作详情「历史记录」页（`ui/exercise/ExerciseDetailScreen.kt`）：力量历史来自 `workout_sets`（`ExerciseHistoryLogic`），有氧历史来自 `cardio_records`（`CardioRecordDao.observeForExercise` → `WorkoutRepository.observeCardioForExercise`，独立一条 Flow）。两段各自带小标题「有氧记录 / 力量组」，都有才同时显示；两段都空才显示「还没有记录」。有氧行显示类型、日期、时长、距离或组数×每组次数、备注。纯有氧动作不再出现「有氧练过但历史为空」。

- 媒体：1283 张 180×180 JPG + 1283 个 GIF 打包 assets（对应 1283 条动作），`ExerciseMediaRepository` 优先读 `filesDir/exercise_media` 本地覆盖，否则 assets；失败回退 `ExerciseDiagram` / “暂无动作演示”。GIF 用 `Movie` 可见时循环，不在后台播放。署名 `© Gym visual — https://gymvisual.com/` 与 `exercise_art_credit` 不能删。
- 详情头部是 `GymLogCard(shape = panel)` 名片（GIF 196dp、白底），别名 `FlowRow` 胶囊，PR 两栏，肌群整卡左图右文；三页「动作演示/正面/反面」。
- 动作要点**运行时生成不落库**：`ExerciseGuideBuilder.buildHowTo`（清洗 `exercise_content.instructionStepsZh`）+ `buildCues`（`ExerciseGuideRules` 40 个模式，四段：发力/姿态与幅度/节奏与呼吸/常见错误，器械再追加一句）。用户手写 `howTo`/`cues` 永远优先。识别不出按 `bodyCategoryId` 给部位级通用版；`ExerciseGuideTest` 守识别率 ≥90%。
- 新增自定义动作弹窗（`AddExerciseDialog`）：名称/部位/器械/肌群/训练类型一屏放得下，器械和肌群用 `PickerRow` + 子对话框；`onConfirm` 写死 `WeightMode.WEIGHTED` 作为默认（训练时每组仍可切），训练类型可选力量/持续有氧/间歇有氧/未确认有氧。
- 已有动作可在详情编辑里修改训练类型；只影响以后添加的动作实例。数据集重导入不会覆盖用户改过的类型。训练草稿在 `addExercise()` 时冻结类型，进程恢复与保存均不再读取动作库当前类型覆盖。
- 别名编辑是卡片列表（`AliasEditor`/`AliasCard`/`AliasAddTile`）；`clickable` 会被补 48dp 热区，叉和加号用 `pointerInput + detectTapGestures` 自己补无障碍。

## 身体数据与肌群图

- 身体数据展示/编辑/历史：生日、性别、身高、体重、体脂、围度（胸/腰/臀/左右臂/小臂/腿/小腿）；单侧旧 `armCm` 已删，不再输入也不在历史显示；腰围只在围度页维护。BMI 现算，无围度曲线。
- 肌群图：`MuscleCatalog` 19 条稳定 id，男女双版素材在 `assets/muscle_masks/{male,female}/{front,back}/`（1024×1536），`MuscleSex` + `MuscleAssetLoader` + `MuscleAssetCache.forSex(sex)`，`MuscleFigure` 必须传 sex。旧 33 肌群 id（如 `trapezius_upper`、`soleus`、`forearm_flexors`）全部废弃，不要恢复 `AnatomySvg.kt` / `muscle_manifest.json` / `unsupported` 降级 UI。
- 身体数据页人体图可在「身体数据」（画围度）与「肌群训练热力图」间切换；热力图模式三段（周/月/恢复），点右上角圆圈切正/背面，圈在右上角、三段在图下方。宽屏下围度标注与人体图共用同一 `MuscleFigureGeometry` frame。

## 照片墙

入口「我的」。网格按月筛选、相册/相机添加（相机经 `FileProvider`、`@xml/photo_file_paths`）；详情改日期/备注/删除；编辑支持裁剪/旋转/涂鸦/文字/马赛克/模糊。

- **不进备份**；导入训练备份、清除本地数据都不删 `photo_wall` 行与文件。
- 相对路径必须经 `PhotoPaths.isSafe`；展示优先 edited 否则 original；不要把用户照片写进日志或交接文档。
- `ui/photo/` 职责：`PhotoWallViewModel`（编排+状态）、`PhotoWallScreen`（网格+详情）、`PhotoEditorScreen`（页面编排）、`PhotoEditorCanvas`（手势路由）、`PhotoCanvasMath`（坐标换算，有单测）、`PhotoDialogs`（共用对话框）、`BitmapHistory`（撤销/重做，5 步）。

## 通知与后台运行

- **正在训练通知**：静音低重要性前台服务，退后台仍在，点通知回同一草稿；只有 `sessionId == null` 的新草稿挂通知。三种状态 RUNNING / PAUSED / FINISHING。渠道 `workout_active` id 9420，`specialUse` 类型；5 秒契约 `fulfillForegroundStart()`。进程回收后重开按草稿快照复原并重建通知。用户划掉（Android 14+）不立即重发；权限被拒时服务照常但抽屉看不到，`MainActivity.onResume` 在训练中授予权限后 `refresh()` 补投。
- 倒计时向上走（1.5.3 定稿）：真机 OnePlus PJZ110 / Android 16 实测切后台 2 秒被 `OplusHansManager` 冻结，`OplusAlarmAdjustment` 把所有闹钟推 `+2d23h59m`，`PARTIAL_WAKE_LOCK` 也拦不住；App 侧无法在零点改通知，故改成只增不减的 `已歇 x / 目标`，超时显示 `01:04 / 00:30` 而非负数。服务里不再有定时任务/闹钟/唤醒锁。
- 去重两层：`signature`（结构变化，清划掉标记）与 `contentKey`（含渲染文本，只避免重复投递）；每秒文本变化不能清划掉标记。
- 到点提醒：`TimerAlarmScheduler.scheduleCountdown()` 双闹钟（`setAlarmClock` + `setExactAndAllowWhileIdle`，请求码 9401/9402/9404）；`TimerAlarmReceiver` 静态注册、`exported=false`、3 秒去重；`TimerAlerts.alert()` 发 `timer_finished` 通知（id 9401，震动 `[0,600,400,600]`），权限被拒退回 `Vibrator`。**后台震动只能靠通知渠道**。自然归零不能 cancel 系统闹钟。
- 通知设置：`NotificationSettingsStore`（`gymlog_notifications` / `countdown_alerts_enabled`，默认开）只控制独立倒计时到点提醒；关闭取消主备闹钟和已投递通知。ColorOS 会**提前**投递备用闹钟（实测 03:00 的组歇 02:31 弹），用 `TimerAlertGate.evaluate()` 复核目标时刻，提前则补排不提醒（`TimerAlertGateTest` 6 例）。
- 已知边界：国产 ROM 限制后台唤醒只能引导用户加白名单；重启后闹钟丢失（无 `BOOT_COMPLETED` receiver）；Doze 下省电/飞行模式仍可能不准。

## 外观与图标

`AppearanceStore`（跟随系统/浅色/深色 + 壁纸配色），关掉壁纸配色用 A 蓝 `#2563EB`。日历配色 `CalendarColorStore`（`gymlog_calendar_colors`，三种模式 VIVID/SOFT/CUSTOM，不进备份），日期数字按背景 luminance 切换深/白字。启动器中文「练有所迹」/英文 Traivol；桌面若还是旧图是启动器缓存，需卸装。详情页不加解释性小字（用户明确不喜欢）。
