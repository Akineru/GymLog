# 开发历史与重要变更

> 按时间顺序保留对维护有价值的版本变化、技术方案变更与问题修复。逐条原始记录（含当时验证数据、APK 哈希、备份路径）见 `../airead-archive.md`。
> 文中版本号/数据库版本是**当时状态**，当前状态见 `project-status.md`。

## 版本发布总览

| 版本 | versionCode | 主要变化 |
| --- | --- | --- |
| 1.5.1 | 11 | 计时入口统一到训练页；版本说明精简；首次关闭 release optimization（R8 导致启动 `IllegalAccessError`） |
| 1.5.2 | 12 | 月历格子显示训练部位；迷你卡只显示当前动作；计时器后台/锁屏到点震动；保存页删重复照片入口 |
| 1.5.3 | 13 | 组内重量/次数可手动输入；正在训练通知上线；外观/日历配色/通知设置独立页 |
| 1.5.4 | 14 | 配置改版（外观独立页、日历配色、通知设置、数据管理）；测试 65 类 308 例 |
| 1.5.5 / 1.5.6 | 15 / 16 | 逐条见归档 |
| 1.6.0 | 17→19 | 肌群素材彻底替换、我的页统计图表、日历滑切与每日容量、去解释小字、自动本地备份 |
| 1.6.1 | 20 | 统计页新增肌群训练热力图 |
| 1.6.2 | 22 | 哑光陶瓷+淡蓝紫背景全站统一、首页重写、白色磨砂底栏、OPPO Sans 3.0、BrandAccent 钴蓝、删滑动切页与解释小字 |
| 1.6.3 | 23 | 数据集去重（1324→1283）、Room 22→25 三次迁移、动作名双字段、中文别名、动作要点、详情页改版 |
| 1.6.4 | 24 | 热力图搬到训练页+恢复分段、容量 KG 裁切修复、说明弹窗/新增动作弹窗改版、版本号后缀清理 |
| 1.6.5 | 25 | 配重片完善与持久化（Room 25→26、备份 v3、首次反推），commit `a2ef5e7` |
| 1.6.5 | 25 | 肌群训练热力图增加动态肌群名称标注、全局去重与布局优化（2026-11-28） |
| 1.6.5 | 25 | 修复动作详情页「正面/背面」按钮换行问题（2026-11-28） |
| 1.6.6 | 26 | 有氧训练上线（录入/历史/日历/动作详情）、统计页六维雷达全局归一化与点维度看数值、摘要卡改竖排（2026-11-29） |

## 重要技术决策与修复

### 统计页六维雷达改版（1.6.6，2026-11-29）

- 时间范围改为近 7/30/90 天、近一年、所有时间；「所有时间」与紧邻区间比较关闭，雷达与统计卡都不显示上一期。
- 雷达从七维改六维，去掉有氧维度，只统计力量动作；标题右侧下拉切换组数 / 容量 / 时长三种口径。
- **归一化定稿为全局统一**：取本期 + 上期六个维度中的最大值作全图 100%，两期共用同一基准；全为 0 时比例归 0。曾短暂按「每维度独立最大值」实现，产品确认后改回全局口径，两套逻辑不并存（`data/RadarStatsLogic.kt` `axes()`）。
- 网格固定 4 圈（0→100%），不标数字，不再随实际数值动态缩放；实际数值改为点击维度后在图内浮层显示（当前 / 上一期，单位跟随口径）。
- 点击交互不用 `Popup`：在六个标签位置各叠一个 64dp 透明 `clickable` 热区，浮层是图内 `Surface`（0.4 半径处）。早期用 `Canvas` 手势 + 可聚焦 `Popup`，切换时间段/口径后会失效，已废弃。
- 顶部四卡改为训练 / 组数 / 容量 / 时长，标题、数值、变化值竖排三行（窄屏不再把标题挤成竖排）；移除有氧训练卡。
- 验证：`RadarStatsTest` 14 例；全量 105 类 / 596 例 0 失败；模拟器逐维点击 6×3 轮全部命中。

### 有氧训练（1.6.6，2026-11-29）

- 数据：`cardio_records` 表（Room 26→27），29 条有氧动作定稿为持续 12 / 间歇 17（27→28 把类型同步到已升级旧库）；备份格式升 v4、草稿升 v2，均向后兼容。
- 录入：`CardioBlock` 布局对齐力量卡，持续型记时间/距离、间歇型记组数/次数，自动计时可暂停，可标完成。
- 展示：训练历史卡片按 `sortOrder` 混排、日历纯有氧日上色并显示「有氧」、动作详情历史分力量/有氧两段。
- 口径：有氧不计入力量容量/PR、六维雷达与四张统计卡。

### 修复：导出的备份自己导不进来（2026-11-29，未发版）

- 现象：用户用 15:01 构建的包导出备份，再用同一包导入，提示「无法读取这份备份」。
- 根因：预设动作的肌群映射被写两遍（库里一份 + 代码补全一份），导出文件里同一 (动作, 肌群) 重复；导入校验 `MuscleMapLogic.validateLinks` 报 `DUPLICATE_MUSCLE_LINK`。用户文件实测有 191 条重复映射。
- 修复：`BackupRepository.exportedMuscleLinks()` 导出按 (动作, 肌群) 去重（stored 在前，用户对预设动作的改动优先）；`BackupCodec.decode()` 导入端对旧备份的重复映射也去重，并丢弃未知肌群，保证旧文件能读回。
- 验证：把用户真实导出文件用当前源码跑 `decode()` 与 `repository.importSnapshot()` 均成功；新增回归测试 `BackupV4Test.oldBackupWithDuplicateMuscleLinksCanStillBeImported`。全量 105 类 / 592 例 0 失败；`:app:assembleDebug` 通过。
- 用户真实备份含训练数据与头像，未纳入仓库测试资源，回归测试用合成重复数据。
- **模拟器实测通过**（2026-11-29 09:37）：新包装上后，把用户那份带 191 条重复的备份推到模拟器，走「数据管理 → 导入数据 → 选文件 → 确认」，界面提示「已用备份替换当前数据」，数据库从 4 次训练变为 39 次训练 / 8 条身体记录；再走「导出数据」保存新文件，新文件 version 4、39 次训练、8 条身体记录、肌群映射 2188 条且重复 0（旧文件 3364 条 / 重复 191）。导入导出两端均验证正常。

### 训练记录体系（1.5）

- 训练总时长自动计时并写入 `timer_records`，日历手动计时入口移除但旧记录保留；训练/计时器支持滚轮编辑；动作用时写 `exercise_durations`（Room 19）。
- 动作卡支持完成动作收起、组横向编辑、自重组自动体重、保存页照片/备注/日期。
- 总计时用 `elapsedRealtime`，暂停不计入；早期「进程被杀恢复尚未实现」，后由 `SessionDraftStore` JSON 草稿解决。

### 通知与后台计时（1.5.3）

- 从「协程 delay + Vibrator」改为「AlarmManager 双闹钟 + 通知渠道」：协程随界面走后台不准，`Vibrator.vibrate()` 前台才有效。
- 前台服务类型用 `specialUse`，不用 `health`（要传感器权限，本 App 不读传感器）。
- ColorOS 提前投递备用闹钟 → `TimerAlertGate` 复核目标时刻；真机冻结进程 → 倒计时改向上走、系统 Chronometer 渲染。
- `USE_EXACT_ALARM` 权限（系统授予、不可撤销），`POST_NOTIFICATIONS`（API 33+ 首次申请）。

### 数据兼容事故（1.6.0 / 1.6.3）

- **2026-11-02 数据丢失**：用 adb 改数据库只换主库、删 WAL，丢掉未 checkpoint 的近期训练。教训：拉取/推回必须 `gymlog.db` + `-wal` + `-shm` 三件套，先 force-stop；后来加了 `AutoBackupManager` 兜底。
- **Room 22→23 数据集去重**：37 条重复动作改挂到保留动作；`workout_sets`/`exercise_durations` 是 RESTRICT，先 UPDATE 再 DELETE。
- **Room 23→24 孤儿行**：迁移期间 Room 不开启外键，CASCADE 不触发，五张子表残留孤儿（实测 37/74/37/150/91 行）；新增 `purgeOrphanExerciseReferences()`。**教训：迁移里不能指望 CASCADE**。
- **Room 24→25** 再退休 4 条（`版本 3` 与女版示范），1287→1283。
- **Room 25→26**（1.6.5 发版）配重片明细三列，可空 + `PRAGMA` 幂等检查。

### 动作库与素材（1.6.0–1.6.3）

- 肌群素材彻底替换：19 条 `MuscleCatalog`，男女双版、按 `sex` 加载；旧 33 id 全部废弃，不做兼容、不考虑旧备份。
- 数据集动作从 1324→1283（去重），媒体同步删；`RETIRED_TO_KEEPER` 是迁移与备份导入共用的唯一对照表。
- 动作名两套：`name`（原始）/ `originalName`（清洗），界面标题用 `originalOrName()`，搜索排序仍用 `name`。
- 别名由规则表自动生成（633/1283 有别名、1025 条），用户删空后下次启动会被补回（已知取舍）。
- 动作要点运行时生成不落库，用户手写优先；40 个动作模式识别率 ≥90% 有测试守。

### 材质与视觉（1.6.2）

- `LiquidGlassCard` / 磨砂玻璃卡整体移除，改 `CeramicSurface` 哑光陶瓷；`GymLogCard` 内部换材质，60 处调用点零改动；`Theme.kt` 背景透明。
- 深色 hero 卡（`#060B14→#11263F→#234A73` 渐变）全部清除。
- **副作用**：`GymLogCard` 忽略 `containerColor` 参数，导致折叠动作卡完成态绿色从 1.6.2 起一直没显示，1.6.3 后单独修（不走 `GymLogCard`）。
- 字体从系统 `sans-serif-light` 改为打包 OPPO Sans 3.0（Light/Regular/Medium）；解释性小字全站清理，不再加回。
- 品牌色 `ActionOrange` → `BrandAccent(#3B7DF8)`。

### 配重片模式（1.6.5 发版）

- 初版按通用公制自定（fatness-knowledge 库无器材规格，已与用户确认），四个阶段迭代：加模式 → 改名「负重片→配重片」→ 片加宽+W杆+自定义杆 → 片宽回调一档。
- 初版决策「只存总重量、不加字段、不迁移、不改备份」，后被用户要求改为插片明细持久化：Room 25→26 + 备份 v3；`weightKg` 仍是唯一总重，容量/PR 不受影响。
- 持久化与首次反推只有单测/编译保证，**未跑 UI**（初版全流程做过模拟器验证）。

### 热力图动态标注（2026-11-27，未发版）

- 训练页与身体数据页的热力图共用 `MuscleHeatCallouts.forMuscles()`：只按当前 `heatColors.keys`（周/月统计或恢复表）生成名称，未训练肌群不显示；一块肌肉每面一个锚点，不重复。
- 复用现有遮罩质心锚点、相对坐标和引线绘制，给 `MuscleFigure` 加可选 `calloutItems` / `calloutColor` / `fillWidthHeight` / `labelInset` 参数，非热力图调用方行为不变。
- 标签为红色纯文字 + 细红线 + 小红点，无背景/圆角/边框/图标；训练页正背面保持并排同一行（半宽 + 280dp 高 + `COMPACT_LABEL_INSET`），身体数据页热力图单面定高；正面按解剖侧，背面 ≤5 个名称统一右侧、更多时分摊两侧；`spacedLabelY()` 防重叠/防裁切。
- 核查发现当前源码本来就没有「人体图下方的肌群名称图例」，只有标题旁「颜色说明」弹窗（非肌群名称），保持不动。
- 未改统计、配色深浅、恢复判定、遮罩映射、数据库或备份。验证：`compileDebugKotlin` / `assembleDebug` BUILD SUCCESSFUL，单测 90 类 477 例 0 失败（新增 5 例）。
- 2026-11-27 模拟器补测（1344×2992 与 1080×1920）：周/月/恢复三模式切换正常，红色名称（肱二头肌/背阔肌）与高亮区域同侧且红点落在高亮内，未训练肌群无标注；窄屏无裁切/重叠，未发现多余图例或异常空白，logcat 无崩溃。
- 2026-11-27 布局纠偏：按用户参考图把训练页改回正/背面并排同一行，去掉临时加的正/背面小标题；背面标注统一右侧，避免两张图之间拥挤。已重新编译、跑测并安装到模拟器复核。
- 2026-11-28 实机（PJZ110 / Android 16 / 1440×3168）无线调试验证：周/月/恢复三模式正常；发现恢复模式背面 12 个名称全挤右侧时引线交叉，改为 ≤5 个统一右侧、更多时按解剖侧分摊。重新构建、单测 90 类 477 例 0 失败，实机复核周模式仍为参考图样式、恢复模式不再交叉。
- 2026-11-28 二次优化（UI-only）：`MuscleHeatCallouts.plan()` 改为整张图一次分配，同一肌群不再正背面各标一次；按现有统计字段排序，名称最多 10 个、每面最多 5 个。标注改为文字贴近肌肉 + 小圆点 + 极短细线，去掉长横线；人体图仍并排、尺寸不变。训练页与身体数据页共用同一分配。编译/构建成功，单测 90 类 477 例 0 失败（替换 2 例为新断言），实机三模式复核：无重复、无交叉、无裁切。统计/配色/恢复/遮罩映射/数据库未改。
- 2026-11-28 实机细调：`gastrocnemius` 只有整块遮罩、没有 `_l/_r` 区域，原锚点取整块中心会落在两腿之间；`anchorFor()` 增加标注侧参数，无侧别区域时按左/右半边中心取点。热力图名称字号由 10sp 降到 9sp，文字再向外挪，肩颈附近标签上移一点，避免三角肌文字压在肩膀上。实机复核恢复/周模式圆点与文字位置正常。
- 2026-11-28 垂直空间优化：底图实测正面透明边 top 69px / bottom 115px、背面 top 63px / bottom 91px（1024×1536）。`MuscleFigureGeometry` 新增 `FigureCrop` 与 `HEATMAP_CROP(190,55,644,1395)`，底图和全部遮罩绘制改用 `srcOffset/srcSize`，`FigureFrame` 坐标换算同步带裁剪；命中检测、锚点、标注自然跟随，未改遮罩资源或肌群映射。实机恢复/周模式：日期到人体约 13dp、脚底到卡片底约 10dp，正背面等高且顶/底对齐，人体更大，着色与圆点无偏移。单测 90 类 478 例 0 失败。
- 2026-11-28 动作详情页切换条修复：`MuscleFigure` 的 `SwitchSegment` 在半宽卡片里会把「背面」挤成两行；文字加 `softWrap = false`，左右内边距 22dp→14dp。只影响紧凑模式的人体图正/背切换条，编译/构建成功，单测 90 类 478 例 0 失败；实机已安装但手机处于锁屏，未做截图复核。

### 有氧类型调整：三条前后步动作改间歇（2026-11-29）

- `CardioTrackingCatalog`：`ds_3672` 前后步、`ds_3671` 滑雪步、`ds_3638` 推至跑步从 `CARDIO_UNKNOWN` 改为 `CARDIO_INTERVAL`（用户拍板；分类来源仍标 `SUGGESTED`，与其余建议条目同口径）。
- 改后分布（当时）：持续 10 / 间歇 14 / 未确认 5。用户明确保护的五个 UNKNOWN 当时未动；随后按用户要求也全部定稿，见下一条。
- `TrackingTypeTest` +1（三条为间歇 + 未确认总数 5）；全量 `testDebugUnitTest` 103 类 **582** 用例 0 失败。

### 有氧分类定稿：29 条全部确定类型（2026-11-29）

- 用户拍板把原五个 UNKNOWN 按运动形态定稿：熊爬、步行高抬膝弓步 → 持续；半膝弯曲（男）、摆动 360、健腹轮跑 → 间歇。加上上一轮三条前后步改间歇，29 条全部定稿。
- 分布：**持续 12 / 间歇 17 / 未确认 0**。`protectedUnknownIds` 保留为空集（规则落点仍在，当前无受保护的 UNKNOWN）；`TrackingType.CARDIO_UNKNOWN` 枚举仍保留，自定义动作与历史记录照常可用。
- 迁移回填同样读 catalog 的最新分类（`ds_3221` 断言改为 `CARDIO_INTERVAL`）；**已经升到 Room 27 的旧库不会被追溯改写**，已有动作行仍是当时的类型。
- `TrackingTypeTest` 两个用例改断言；全量 `testDebugUnitTest` 103 类 **582** 用例 0 失败。

### 统计页布局再调：时间段回到标题行中间（2026-11-29）

- 时间段控件从独占一行改回与「训练分布」标题、「组数」筛选同一行：标题不再 `weight(1f)`，改由时间段占满中间剩余宽度（居中、宽度 86%），行内间距 8dp。
- 纯布局调整。全量 `testDebugUnitTest` 105 类 **592** 用例 0 失败，已打包安装到 `emulator-5554`。

### 统计页布局微调：时间段居中加宽、四个数据卡下移（2026-11-29）

- 时间段控件从「标题 + 时间段 + 组数」那一行里拆出来，单独一行居中、宽度为内容区的 62%；标题行只留「训练分布」和「组数」筛选。
- 四张摘要卡（训练 / 组数 / 容量 / 时长）从页面顶部移到雷达图卡片下方，顺序变为：训练分布（时间段 + 筛选 + 雷达图 + 图例）→ 四张数据卡 → 训练足迹 → 身体数据。
- 纯布局调整，未改数据流与状态；全量 `testDebugUnitTest` 105 类 **592** 用例 0 失败，已打包安装到模拟器（未在模拟器上操作）。

### 统计页布局：时间段移入训练分布卡片（2026-11-29）

- `ui/progress/ProgressScreen.kt`：把原先页面顶部的「近 7 天 / 近 30 天 / 更多」整行时间段控件，移到「训练分布」卡片标题与「组数」筛选之间，改为一个紧凑下拉（列出 `StatsRange` 全部 5 项）。摘要卡与雷达图继续共用同一个 `range` 状态，数据流未变。
- 删除因此不再使用的 `extendedRanges`；`rangeExpanded` 取代原 `moreExpanded`。未加新测试（纯布局移动，无逻辑变化）。
- 全量 `testDebugUnitTest` 105 类 **592** 用例 0 失败。已打包安装到模拟器，未在模拟器上操作验证。

### Room 27→28 + 时间格补零（2026-11-29）

- 用户反馈两点：训练中时间格从空开始、显示 `0:03`；模拟器旧库里健腹轮跑仍显示「未确认有氧」。
- 时间格：`CardioInputLogic.formatDurationCell()` 全部补零并从 0 起显示（`00:00` → `00:01` → `01:05:00`）；格子不再显示「未填写」，颜色区分是否开始计时。
- 类型：新增 `MIGRATION_27_28`，按 id 精确更新 8 条定稿动作的 `trackingType`（只动 `exercises` 这 8 行，不碰记录/自定义动作/历史快照）；DB version 27→28，迁移链注册到 `GymLogApplication`。此前 27 的旧库升级时会执行，所以模拟器上的健腹轮跑会变成「间歇有氧」。
- 7 个老迁移测试的注册链补上 27→28；新增 `Migration27To28Test` 3 例（精确更新、幂等、重复断言定稿值）。
- 全量 `testDebugUnitTest` 104 类 **585** 用例 0 失败。

### 有氧录入卡片二次对齐：布局同力量、自动计时、完成勾（2026-11-29）

- `CardioBlock` 改成与力量卡片同构：缩略图 + 类型 + 名称 + 时长摘要 + 删除，下面表头行 + 一条数据行（序号固定 1）。表头为 `组 | (暂停键) | 时间 | 距离` 或 `组 | (暂停键) | 时间 | 组数 | 次数`，最右一列是「完成」，位置与图标同力量组行。格子样式、行高、圆角、完成后绿底绿边全部对齐力量卡片。
- **自动计时**：有氧动作一添加即开始；`CardioBlock` 用 `LaunchedEffect(cardio.timerRunning)` 每 500ms 刷新显示（停表后循环自然结束，不空转）。时间格左边新增圆形暂停 / 继续按钮，头部摘要带绿点表示正在计时。
- 新增 `DraftCardioUi.timerRunning` / `timerStartedAtElapsed` / `completed`；`CardioInputLogic` 新增纯函数 `displayedMillis()` / `settle()` / `resume()` / `formatDurationCell()`。`durationMillis` 只存已结算值，正在走的一段现场推算。
- VM 新增 `toggleCardioTimer()` 与 `toggleCardioCompleted()`；`setCardioDuration()` 手改时长时先停表；`addExercise()` 有氧实例带 `timerRunning = true`；`saveFinal()` 存盘前统一结算，写库与界面显示同一个值。
- 草稿：写盘时先结算（`toSnapshot(sortOrder, nowElapsed)`），恢复后一律暂停；`DraftCardioSnapshot` 新增可选 `completed` 键，缺键按未完成。
- 验证：`testDebugUnitTest` 103 类 **581** 用例 0 失败（真跑）。新增 `CardioInputTest` +5（计时累加、暂停后不走、继续接着走、时钟回拨不出负数、时间格格式）、`DraftRestoreTest` +2（完成勾含旧草稿缺键、计时写盘结算 + 恢复为暂停）、`SessionDraftV2Test` +1（`completed` 真实落盘往返与缺键）。
- 未做真机 / 模拟器复核（按用户要求，等外观与功能验收后再完整测试）。

### 有氧功能阶段 1（2026-11-29）

- 新增 `TrackingType`（STRENGTH / CARDIO_CONTINUOUS / CARDIO_INTERVAL / CARDIO_UNKNOWN）与 `RecordTemplate` 单点分发。
- `exercises.trackingType` 随 Room 26→27 加入；29 条有氧动作按 `CardioTrackingCatalog` 回填，五个用户确认的 UNKNOWN 固定保护；数据集导入不覆盖用户改过的类型。
- 自定义动作创建与动作详情编辑可选训练类型；训练草稿在添加动作时冻结类型，后续改动作库类型不覆盖已有实例。
- 验证：`compileDebugKotlin` 成功，`testDebugUnitTest` 94 类 491 用例 0 失败（强制重跑）。尚未进入阶段 2。

### 有氧功能阶段 2（2026-11-29）

- 新增 `CardioRecordEntity` / `CardioRecordDao`：有氧实例独立存 `cardio_records`（名称与类型快照、实例 UUID、日期、时长、整数米距离、组数、每组次数、备注、顺序），`sessionId` CASCADE、`exerciseId` RESTRICT。
- `workout_sets` 加 `exerciseDraftId` / `sortOrder`；`exercise_durations` 加 `exerciseDraftId` / `bodyCategoryIdSnapshot` / `sortOrder`。迁移内 `sortOrder` 回填原 `exerciseOrder`，UUID 与分类快照对旧行保持 null。
- Room 26→27 在同一版本内扩展：三张表加列 + 新建 `cardio_records` 与四个索引，全部带 `PRAGMA table_info` / `IF NOT EXISTS`，可重复执行；未升版本号、无 destructive。
- `saveSession()` 重写：一个事务内 Session → 力量组 → 有氧 → 动作耗时；空力量实例双层过滤且不留孤儿耗时；有氧日期跟随 Session（改期同步）；仅力量刷新 PR。`toDetail()` 改为按实例 UUID 分组（旧行退回 `exerciseId + exerciseOrder`），同一动作重复添加保持独立；含有时有氧的会话按统一 `sortOrder` 排序。
- 编辑已存训练：新记录沿用 UUID，有氧实例可从 `cardio_records` 还原；旧记录编辑保存作为新写入分配 UUID。
- `BackupDao` 清库/导入先清 `cardio_records`（RESTRICT 前置），避免「清除数据」被外键挡住；备份格式仍是 v3，尚不包含有氧（阶段 5）。
- 验证：`testDebugUnitTest` 95 类 501 用例 0 失败（真跑，非 UP-TO-DATE），新增 `CardioSessionDataTest`（8 例）与 `Migration26To27Test` 两例（列/回填/索引/外键/幂等）；完整 v12→v27 链路测试通过说明 Room 校验接受新 schema。

### 有氧阶段 2 补充核查（2026-11-29）

- **`sortOrder` 回填不会覆盖已有值**：`MIGRATION_26_27` 里两处回填都嵌在「列不存在 → 才 `ALTER TABLE`」分支内，列已存在时整段跳过，重复迁移不会把应用层写入的顺序改回 `exerciseOrder`。未改实现，只补测试 `Migration26To27Test.repeatMigrationKeepsEditedSortOrder`（首次迁移后手改 `sortOrder`，再迁移一次，值保持不变）。
- **动作删除与有氧历史外键**：动作库删除入口（`ExerciseRepository.deleteExercise`）是**归档**（`archived = 1`），不是硬删，所以 `cardio_records.exerciseId` 的 RESTRICT 不会触发，历史有氧与训练记录全部保留，也不会抛外键异常；确认文案已写明「已经记下的训练记录会保留」。未改实现，只补测试 `CardioSessionDataTest.deletingExerciseWithCardioHistoryArchivesOnly`（归档后动作行在、有氧记录在、详情可读）与 `hardDeletingReferencedExerciseIsRejected`（绕过归档硬删会被外键拒绝，守护未来改动）。
- 验证：`testDebugUnitTest` 95 类 **504** 用例 0 失败（真跑），新增 3 例。

### 有氧功能阶段 3：训练草稿 v2（2026-11-29）

- 草稿升级到 **v2**：新文件 `session_draft_v2.json`（`schemaVersion = 2`），v1 文件 `session_draft.json` 保留只读兼容。v2 优先；无可用 v2 时读 v1。
- 每个动作实例保存 `id`（= `exerciseDraftId`）、`sortOrder`、`trackingType`、`bodyCategoryIdSnapshot`，有氧实例另存 `cardio{ durationMillis, distanceMeters, rounds, repsPerRound, note }`。距离全程整数米，读写不做 km 换算。
- v1 → v2：`sortOrder` 用数组下标补、缺 `trackingType` 按 `STRENGTH`、分类快照与有氧字段保持 null（不伪造）；v1 的有氧实例只有实例时长。
- 写入临时文件 + fsync + rename 后**读回校验**；通过才把同一 `draftKey` 的 v1 改名归档（`session_draft.v1.archived.json`），失败则保留 v1。
- **冲突**：v1 与 v2 `draftKey` 不同 = 两场不同训练，冷启动弹窗让用户选一份（不按时间戳自动取舍），放弃的一份改名 `*.discarded.json` 留档；同 `draftKey` 直接归档 v1。对话框在 `GymLogApp.kt`。
- **损坏**：v2 解析失败原文件保留、退回 v1；下次写入前改名 `session_draft_v2.corrupt.json`，不直接覆盖。
- 类型冻结：恢复只认快照 `trackingType`；删除实例后重新添加才读动作库最新类型。编辑已有 Session 时力量实例固定按 `STRENGTH` 还原（修复了此前读动作库当前类型、可能把历史力量数据当成有氧的问题）。
- 新增 `ui/session/DraftMappers.kt`：草稿快照 ⇄ 编辑态的唯一映射，便于单测。
- 验证：`testDebugUnitTest` 97 类 **519** 用例 0 失败（真跑），新增 `SessionDraftV2Test`（9 例）、`DraftRestoreTest`（6 例）。覆盖 v1 迁移、力量/有氧/混合往返、整数米、损坏回退、冲突裁决、同草稿归档、类型冻结、分类快照不伪造、重复实例独立。

### 有氧阶段 3 补充核查：无组的历史耗时行（2026-11-29）

- 核查「`exercise_durations` 有行、同 session 没有 `workout_sets`」的旧数据：1.5 起的 `saveFinal()` 只把「至少勾选一组」的动作交给 `saveSession()`，耗时也只按同一份列表写，所以正常保存路径不会产生这种数据；唯一来源是旧版 `saveSession()` 里「组」与「耗时」是两次独立事务（1.6.5 及以前，无 `withTransaction`），保存过程中进程被杀或第二次写入失败会留下「组已替换、耗时未替换」的中间态。v27 起四点写入包在同一事务，不会再产生。
- 确认当前行为：`toDetail()` 只按组组装实例 ⇒ 这类耗时不会回到编辑态；`saveSession()` 先按 sessionId 清空耗时再插 ⇒ 编辑并保存该 Session 会把它删掉（历史耗时会静默丢失，只影响动作用时/未来的七维时长统计）。
- 新增守护测试 `LegacyOrphanDurationTest`（6 例）。修复见下一条。

### 修复：编辑保存不再删除旧的无组耗时行（2026-11-29）

- `WorkoutRepository.saveSession()` 新增 `orphanDurationRows()`：在事务内、`replaceSession()` **之前**读旧 `workout_sets` 与 `exercise_durations`，挑出「保存前就没有对应力量组」的行，与本次新写的耗时行一起写回。判定规则与 `toDetail()` 的实例匹配完全一致（`exerciseDraftId` 优先，旧行退回 `exerciseId + exerciseOrder`），不猜 UUID。
- 保留行字段原样不动（id / `exerciseId` / `exerciseOrder` / `durationMillis` / `createdAt` / `exerciseDraftId=null` / `bodyCategoryIdSnapshot=null` / `sortOrder`），不重算时长、不改分类、不造组、不当有氧。
- 用户主动删除的正常动作（保存前有组）仍会被删；新建训练、空力量实例不产生耗时；正常替换与混合训练行为不变。
- 验证：`testDebugUnitTest` 98 类 **525** 用例 0 失败（真跑），`LegacyOrphanDurationTest` 6 例覆盖保留、字段不变、主动删除仍删、空实例无耗时、正常往返、混合训练。
- 主键冲突核查（未改代码）：新耗时行 `id = "<sessionId>-<exerciseDraftId>"`（后缀是 36 位 UUID），旧行 `id = "<sessionId>-<exerciseOrder>"`（后缀是整数序号），两种形态不可能相等；`orphanDurationRows()` 的 `row.id in newIds` 只是防御分支。补 2 例测试（旧 Session 编辑时新增动作后新旧行并存、ID 规则不可能碰撞），总用例 527。

### 有氧功能阶段 4：备份 v4（2026-11-29）

- `BackupCodec.VERSION = 4`，`GymLogSnapshot` 新增 `cardioRecords`（默认空列表）。新增键：`exercises.trackingType`、`sets.exerciseDraftId` / `sortOrder`、`exerciseDurations.exerciseDraftId` / `bodyCategoryIdSnapshot` / `sortOrder`、整表 `cardioRecords`（含名称/类型快照、整数米距离、组数、每组次数、备注）。
- 兼容：`decode` 仍接受 `version in 1..4`。v1–v3 缺键降级——`trackingType` → `STRENGTH`、实例 UUID 与分类快照 → null、`sortOrder` → `exerciseOrder`、`cardioRecords` → 空。v4 在旧版 App 上判 `UNSUPPORTED`（必然代价）。
- `GymLogSnapshot.validate()` 新增有氧段：id 非空唯一、`sessionId` / `exerciseId` 必须存在、`exerciseDraftId` 非空。数值边界按录入侧口径：`durationMillis` 必须 > 0，`distanceMeters` / `rounds` / `repsPerRound` 允许 null，非 null 必须 > 0（0 ≠ null，不自动转换）；校验仍在事务之前，失败不动机上数据。
- `BackupDao` 新增 `allCardioRecords()` / `insertCardioRecords()`，`replaceAll()` 在 Session 之后写有氧（清表顺序仍是先有氧再动作，避开 RESTRICT）。
- `BackupRepository.exportSnapshot()` 导出有氧；`RetiredDatasetExercises.withoutRetiredDatasetExercises()` 把旧备份里有氧记录的动作引用一并改挂/丢弃。
- 验证：`testDebugUnitTest` 99 类 **537** 用例 0 失败（真跑），`BackupV4Test` 共 10 例：v4 往返（含有氧全字段与实例身份）、v3 导入降级 + 清空有氧、未知版本拒绝、有氧外键坏数据拒绝且不动机上数据、导入替换旧有氧行；有氧数值边界 5 例（时长 0/负数拒绝、距离/组数/次数为 null 通过、距离与组数次数 0/负数拒绝、0 不被当 null、非法导入后库不变）。

### 有氧功能阶段 5：训练中有氧录入（2026-11-29）

- 「添加动作」选中动作后按冻结的 `trackingType` 分发：力量走原 `ExerciseBlock`（一行未改），有氧走新的 `CardioBlock`（`ui/session/SessionEditorScreen.kt`）。
- `CardioBlock`：时长点开复用 `DurationWheelDialog`（0–23:59:59）；持续型显示距离（km，可小数）+ 备注；间歇 / 未确认型显示组数 + 每组次数 + 备注。删除沿用同一个确认弹窗。
- 新增 `ui/session/CardioInputLogic.kt`（纯函数）：km 文本 ⇄ 整数米（BigDecimal 四舍五入，避免浮点误差）、计数解析、按模板校验。规则：时长必填 > 0；距离 / 组数 / 每组次数留空 = 无记录，填了必须 > 0；0 与负数拒绝并给字段级提示，绝不把 0 当 null。
- `SessionEditorViewModel`：新增 `updateCardio` / `setCardioDuration` / `onCardioDistanceChange` / `onCardioRoundsChange` / `onCardioRepsChange` / `onCardioNoteChange`；`DraftCardioUi` 增加三个输入原文（`distanceText` / `roundsText` / `repsPerRoundText`），由数值反推、随草稿持久化，恢复后输入框与保存前一致。保存前逐条校验，任一不合法整次不保存；模板之外的残留输入不落库。
- `saveFinal()` 有氧段由「静默跳过无时长实例」改为「先校验再保存」；`addExercise()` 不再给有氧实例造空组行。
- `WorkoutRepository.saveSession()` 收紧为与备份校验同口径：距离 / 组数 / 每组次数非 null 时必须 > 0（`BAD_CARDIO_DISTANCE` / `BAD_CARDIO_ROUNDS` / `BAD_CARDIO_REPS`）。
- 保存页：力量汇总下增加一行「有氧 N 项 · 共 X」；错误码补 `NO_TRAINING_CONTENT` / `BAD_CARDIO_*` 的中文提示。
- 验证：`testDebugUnitTest` 100 类 **548** 用例 0 失败（真跑），新增 `CardioInputTest`（8 例：时长 0/null/负数拒绝、距离空通过而 0/负数拒绝、组数次数同规则、隐藏字段忽略、0 不转 null、km⇄米换算与格式、力量模板不校验）、`DraftRestoreTest` +2（输入原文往返、空输入往返）、`CardioSessionDataTest` +1（距离/组数/次数 0 或负数写入被拒、null 正常入库）。

### 有氧功能阶段 5 补充验收：精度、重复实例、草稿原文、类型冻结（2026-11-29）
- **距离精度收紧**：`CardioInputLogic.parseDistance()` 返回四态（空 / 非数字 / 精度超限 / 米），换算用 `BigDecimal.movePointRight(3)` + `longValueExact()`，**超过 3 位有效小数直接拒绝**（`DistanceResult.TooPrecise` → 提示「距离最多 3 位小数」），不再 `setScale(0, HALF_UP)` 四舍五入。`3.521 → 3521`、`3.5210 → 3521` 通过，`3.5214 / 3.5219 / 0.0005` 拒绝。全程无 `Double`：UI → VM → 草稿 → `SessionCardioDraft` → `cardio_records` 都是 `Long` 米。
- 输入层 `sanitizeDistanceInput()` 只保留数字、小数点与负号（负号必须保留，否则 `-1` 会被悄悄改成 `1`，绕过「负数拒绝」）。
- **草稿保存输入原文**：`DraftCardioSnapshot` 新增可选键 `distanceText` / `roundsText` / `repsPerRoundText`，写入用 `putNullable`，读取缺键为 null。恢复时原文优先、缺键才按数值反推，所以 `3.5210`、`2.`、空输入都能原样回来。草稿 `schemaVersion` 仍是 2，旧文件不受影响。
- 验证：`testDebugUnitTest` 100 类 **556** 用例 0 失败（真跑）。新增：`CardioInputTest` +3（3 位精确/第 4 位拒绝、输入字符过滤含负号、未填完状态）、`DraftRestoreTest` +2（同动作两个有氧实例互不影响、类型冻结跨动作库改类型）、`CardioSessionDataTest` +1（同一有氧动作添加两次：独立 UUID、独立数值、改一个不动另一个、按 sortOrder 展示）、`SessionDraftV2Test` +1（原文经真实 JSON 落盘再读回）。

### 有氧功能阶段 7：统计页、雷达图与动作详情有氧历史（2026-11-29）

- 统计页（`ui/progress/ProgressScreen.kt`）新增两张卡片，数据由 `GymLogApp` 传入的 `sessions` 计算，不新建 ViewModel：
  - **训练分布雷达**：`data/RadarStatsLogic.kt` 聚合七维（六部位组数 + 有氧累计时长），本周 vs 上一完整周；`ui/stats/RadarChart.kt` 用 Canvas 画三层网格 + 双多边形 + 轴标签，`RadarLegend` 列每维数值。每轴单独归一化，避免组数与毫秒量级差导致有氧永远顶格。
  - **有氧训练**：`data/CardioStatsLogic.kt` 汇总本周/本月次数与累计时长（有距离时加累计公里）。
- 隔离口径：有氧只读 `cardio_records.durationMillis`，不读 `workout_sessions.durationMillis`、不读 `timer_records`；六维只读 `workout_sets`，`body_cardio` 与未分类不入维。
- 动作详情「历史记录」支持有氧：`CardioRecordDao.observeForExercise()` → `WorkoutRepository.observeCardioForExercise()` 单独一条 Flow，`ExerciseDetailViewModel.cardioHistory` 暴露；历史页分「有氧记录 / 力量组」两段，`CardioHistoryCard` 显示类型、日期、时长、距离或组数×次数、备注。以前有氧动作历史恒为空的问题解决。
- 验证：`testDebugUnitTest` 103 类 **573** 用例 0 失败（真跑），`:app:assembleDebug` 通过。新增 `RadarStatsTest`（6 例：六维按组数、有氧只算时长、历史 body_cardio 不入维、周期隔离与归一化、全零退圆心、分类映射）、`CardioStatsTest`（4 例：周一起算与上一周、范围过滤、Session 总时长不重复计入、空区间）、`ExerciseCardioHistoryTest`（按动作过滤且日期倒序、无记录返回空）。

### 有氧功能阶段 6：历史、日历与训练日（2026-11-29）

- 历史卡片（`GymLogApp.kt` 的 `SessionCard`）按 `sortOrder` 把力量行与有氧行归并混排（同序号力量在前），新增 `SessionCardioRow`：类型标签、名称快照、时长、距离（公里）或组数 × 每组次数、备注。纯有氧 Session 不再落到「未添加动作」占位。
- 训练日口径统一为「有力量组或有有氧记录」：`DayKindLogic.trainedEpochDays`、`HomePeriod.summarize/trainedEpochDays`、`MineStats.trainingDayCount`、历史页训练徽章、选中日期部位行（无力量容量时显示「有氧」）全部同口径。
- 日历：`CalendarColorCategory` 追加 `CARDIO`（`#4DB6AC`，放枚举末尾，平票规则不变）。`paintsFor` 对无力量容量但有有氧的日子给 `Training(CARDIO)`；混合日仍按力量容量上色；显式休息/放纵/偷懒仍优先。`CalendarDayPartsLogic.labelsFor` 给纯有氧日补「有氧」标签；配色设置与图例同步新增该项。
- 月历统计（`CalendarMonthOverview`）的训练次数把纯有氧日算进来，组数/容量仍只来自力量。
- 有氧时长不并入整场训练时长、力量组数、容量、PR。
- 验证：`testDebugUnitTest` 100 类 **562** 用例 0 失败（真跑），`:app:assembleDebug` 通过。新增 6 例：`DayKindLogicTest`（纯有氧日算训练日、显式标记优先）、`CalendarDayColorTest` +3（纯有氧日有氧色、混合日仍是力量色、特殊标记覆盖）、`CalendarDayPartsTest`（纯有氧日标「有氧」）、`HomePeriodTest`（纯有氧算训练日但不加组数/容量/时长）。

### 文档体系（2026-11-26）

- `airead.md`（2159 行）→ `AGENTS.md`，加当前状态/规范/导航/过时对照。
- `AGENTS.md` 再拆分为入口 + `docs/` 六份主题文档 + `airead-archive.md` 完整归档；原文零删减。
