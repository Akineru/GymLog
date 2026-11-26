# 数据库与数据兼容

> 当前 Room 版本 **26**（`GymLogDatabase.kt`），备份格式 **VERSION = 3**（`BackupCodec.kt`），核对日期 2026-11-26。
> **改数据库前必须读本文件**。禁止 destructive migration；只允许 additive/可空字段与向前兼容。

## 当前表结构

`GymLogDatabase`（`version = 26`，`exportSchema = false`，注册在 `GymLogApplication.kt`，无 `fallbackToDestructiveMigration`）：

- `workout_records`：遗留表，仍参与备份，新记录不再写。
- `exercises`：预设/自定义/数据集动作。删除是 `archived = 1`（历史组还指着它），列表查询排除已归档。数据集动作 ID `ds_<原始数字 ID>`，`sourceId` 保留原始数字 ID，`source` 为 `LEGACY` / `CUSTOM` / `EXERCISES_DATASET_ZH`。`name` 是数据集原名（带器械/负重/姿态），`originalName` 是清洗后的动作本体；给人看的标题用 `originalOrName()`，搜索/排序/分组仍用 `name`。`bodyCategoryId` / `equipmentCategoryId` 是稳定分类 ID，`classificationStatus` 为 `DATASET` / `MAPPED` / `AMBIGUOUS` / `UNMAPPED` / `UNMIGRATED`。`priority` / `howTo` / `cues` / `aliases` 由详情编辑维护，`isFavorite`（v21）独立记收藏。
- `exercise_content` / `exercise_media` / `exercise_source_map` / `exercise_muscle_tokens` / `exercise_preset_match_candidate` / `exercise_import_state`：数据集内容、媒体元数据、来源映射、原始肌群词元、预置匹配候选、导入状态。媒体不存 BLOB，1283 张 JPG + 1283 个 GIF 打包在 assets（对应 1283 条动作）。
- `workout_sessions`：一次训练，`dateEpochDay` 是日期，`durationMillis` 是训练总计时（老会话为 0），`createdAt` 是**创建时间**，不表示开始/结束。
- `workout_sets`：一组。`weightMode` 存枚举名，`BODYWEIGHT` 的 `weightKg` 为 null，`BODYWEIGHT_PLUS` 只存增减量（可负）。**配重片明细三列**（v26 加）：`plateBarId` / `plateBarCustomKg` / `platePerSideText`，仅 PLATE 组写值，其它模式 NULL。只保存已勾选完成的组。
- `exercise_durations`：每个动作实例的用时（`sessionId` / `exerciseId` / `exerciseOrder` / `durationMillis` / `createdAt`），不进当天总时长。
- `body_profile`（固定一行：生日/性别/用户名/头像文件名）、`body_measurements`（身高/体重/体脂/腰围/左右臂围等，全可空，任一变化插新行）、`day_notes`、`day_kinds`（`DayKind` 枚举名）、`photo_wall`（元数据，文件在 `filesDir/photo_wall/`，不存 BLOB）、`exercise_muscles`（自定义动作肌群映射）。
- `timer_records` / `timer_laps`：已保存计时与计次；`timer_records.sessionId` 新记录为 null，保留给旧记录/备份兼容。

进行中的秒表**不在 Room**：SharedPreferences `gymlog_timer`（`TrainingTimerStore`），开机次数用 `Settings.Global.BOOT_COUNT` 判断。不进备份、清除数据不擦除。

## 完整迁移链（历史记录，勿删）

| 版本 | 变化 |
| --- | --- |
| 1→2 | 旧的「一天一条」`workout_records` 迁成动作 + 训练会话 + 逐组，补 `weightMode` / `exerciseOrder` |
| 2→3 | `body_profile`（生日）、`body_measurements`（身高、体重、体脂） |
| 3→4 | 动作上的做组 PR、极限 PR 列 |
| 4→5 | `exercises.archived`，默认 0 |
| 5→6 | 腰围 `waistCm`、臂围 `armCm`，可空 |
| 6→7 | `day_notes`：主键 `dateEpochDay`，一句 `message` |
| 7→8 | `exercise_muscles`：只存自定义动作的肌群映射，主键 `(exerciseId, muscleId)`，级联删除 |
| 8→9 | `body_profile` 重建，增加可空 `gender`，旧生日保留 |
| 9→10 | `timer_records` / `timer_laps`，计次外键级联删除 |
| 10→11 | `body_profile.displayName` / `avatarFileName`，可空 |
| 11→12 | 围度列：左右臂、左右小臂、胸围、臀围、左右腿围、左右小腿；`waistCm` 和旧 `armCm` 不动 |
| 12→13 | 数据集数据层：`exercises` 加 `nameEn` / `source` / `sourceId` / `equipmentDetail` / `bodyPartDetail`；新增内容、媒体、来源映射、原始肌群词元、匹配候选、导入状态表 |
| 13→14 | 分类体系：`exercises` 加 `bodyCategoryId` / `equipmentCategoryId` / `classificationStatus` / `classificationVersion` 和索引；`ExerciseClassificationMigrator` 逐行补齐 |
| 14→15 | `day_kinds`：主键 `dateEpochDay`，`kind` 存枚举名 |
| 15→16 | `photo_wall`：照片墙元数据；原图/编辑图在私有目录，不存 BLOB |
| 16→17 | 物理删除 `body_measurements.armCm`：重建表保留其他数据；旧单侧臂围数据不再存在，`armCm` 导入时忽略 |
| 17→18 | `workout_sessions.durationMillis`：训练总时长，老会话默认 0 |
| 18→19 | `exercise_durations`：每次训练每动作的用时，不进当天总时长 |
| 19→20 | `exercises` 加 `priority`（INTEGER NOT NULL DEFAULT 0）、`howTo` / `cues`（TEXT 可空），只加列 |
| 20→21 | `isFavorite` 收藏状态；`priority` 从 0–100 缩放为 0–10（1–10 不变、11–100 除十取整）；1.6.0 后收藏=10、取消=0 |
| 21→22 | `exercises.originalName`（TEXT NOT NULL DEFAULT ''），按 `ExerciseNameCleaner` 逐行回填；数据集动作清洗，其余原样等于 `name` |
| 22→23 | 数据集去重：删 37 条重复动作并改挂训练组/用时（`RETIRED_TO_KEEPER` 对照表）；`workout_sets` / `exercise_durations` 是 RESTRICT，必须先 UPDATE 改挂再 DELETE |
| 23→24 | 补清五张子表（`exercise_content` / `exercise_media` / `exercise_source_map` / `exercise_muscle_tokens` / `exercise_muscles`）的孤儿行 |
| 24→25 | 再退休 4 条（`版本 3` 与女版示范），记录数 1287→1283；抽出 `retireDatasetExercises()` 幂等复用 |
| 25→26 | `workout_sets` 加配重片三列（`plateBarId` TEXT / `plateBarCustomKg` REAL / `platePerSideText` TEXT），全可空，带 `PRAGMA table_info` 存在性检查，可重复执行；旧组不回填、不重算 PR |

## 迁移规范与踩过的坑

- **迁移里不能指望 CASCADE**：Room 迁移期间不开启外键约束。删 `exercises` 行必须自己清五张子表（见 23→24 的教训；实测删 37 条后子表残留 37/74/37/150/91 行孤儿）。`purgeOrphanExerciseReferences()` 是共用清理函数。
- 保留动作不在库里的极端情况**不删**，避免孤儿训练组；PR 不用手写，启动时 `rebuildAllPersonalRecords()` 按新归属重算。
- 加列一律 additive、可空或带默认值；不删表、不重建含用户数据的表（16→17 物理删 `armCm`、22→23 退休数据集动作是已记录的历史决策）。
- **Robolectric 临时目录**会把「测试类名 + 方法名」拼进去，方法名太长超 Windows 260 字符会报 `SQLiteCantOpenDatabaseException`；迁移测试的方法名和库名要短。
- 改版本号后，**所有显式列出迁移链的迁移测试都要补上最新 Migration**（当前 7 个：`BodyMeasurementMigrationTest`、`DayKindMigrationTest`、`ExerciseCatalogFullMigrationTest`、`GirthSaveTest`、`PhotoWallMigrationTest`、`ProfileMigrationTest`、`TimerMigrationTest`），否则报找不到迁移。
- **直接用 adb 改 app 数据库是高危操作**：拉取/推回必须包含 `gymlog.db` + `-wal` + `-shm` 三件套，先 force-stop。只换主库、删 WAL 会丢掉未 checkpoint 的近期训练记录（2026-11-02 已因此丢过一次数据）。app 有自动本地备份兜底。

## 备份格式（VERSION 3）

`BackupCodec`：`format = gymlog`，`VERSION = 3`。JSON 含 exercises、sessions、sets、profile、measurements、legacyRecords、dayNotes、**dayKinds**、exerciseMuscles、timerRecords、timerLaps、**exerciseDurations**、头像 JPEG，以及 v3 新增的配重片键。**不含照片墙**。

- 版本兼容：**v1** 没有计时/头像键（计时保持 null、头像 `Unspecified`，导入时不清库里已有计时/头像）；**v2** 没有配重片键（缺键=无明细、重量不变）；**v3** 新增 sets 里的 `plateBarId` / `plateBarCustomKg` / `platePerSideKg` 数组（可选）。旧备份缺 `armCm` 之外的字段同样安全降级：`dayNotes` / `dayKinds` / `exerciseMuscles` 用 `optJSONArray` 缺键当空列表，`durationMillis` / `exerciseDurations` 缺省 0/空，围度/性别/用户名缺键为空，分类字段缺省 `UNMIGRATED` / 0。
- **反向不兼容**：新备份在 1.6.4 旧版 App 上判 `UNSUPPORTED`；自动本地备份也变 v3，只有新版本能读。
- 头像：Base64 JPEG，2MB 以内、宽高 1–4096、JPEG 文件头，裁剪输出 512×512，只存 `filesDir/profile/avatar.jpg`。
- 导入前 `validate()`：重复 id、组外键、重复/未知肌群、指向不存在动作、非法性别、重复/非法日类型、计时与计次对不上，失败则整库不替换。导入是整库替换、不是合并；取消或文件读不了当前数据不动；成功后再补数据集种子、重算 PR、`dataEpoch++`。若补种或头像写入失败，事务中恢复旧快照**及完整数据集表**，失败不吞掉。走系统选择器，无存储权限，读取上限 20MB。
- 导入会清掉并重写 `day_kinds`（快照没有则为空）；自定义动作肌群映射写回，预设以代码为准；照片墙不受导入影响。
- **清除本地数据**：设置里两步确认 → 协调器锁内 `clearAll` → 补数据集种子 → 重算 PR → `dataEpoch++`。清表顺序：组、会话、肌群映射、动作、动作内容/媒体/来源映射/原始词元、匹配候选、导入状态、身体记录、资料、遗留记录、日期备注、日类型、计次、计时记录。**不清** `photo_wall`、头像文件、照片墙文件和进行中的秒表偏好。
- 外观 SharedPreferences `gymlog_appearance`、通知偏好 `gymlog_notifications`、日历配色 `gymlog_calendar_colors` 都不进备份。
- 自动本地备份（`AutoBackupManager`）：冷启动异步触发，距上次 >6 小时才备份，JSON 复用 `BackupCodec`，写 `files/auto_backups/` 保留最近 3 份。数据管理页可立即备份/点条目恢复（走 `importSnapshot` 自带回滚）。坑：`list()` 解析快照头不能截断 JSON（用正则从文件头 2KB 提取 `exportedAt`）。
