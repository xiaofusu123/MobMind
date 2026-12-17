# 猪灵优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `piglin`（猪灵）、`piglin_brute`（猪灵蛮兵）；原生 Brain 适配（`NativeBrainAdapter`） |
| 维度 | 下界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 16 节） |
| 相关文档 | [组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

猪灵与猪灵蛮兵使用原生 Brain，不是 GoalSelector 生物。优化通过独立的 `NativeBrainAdapter` 实现：

- 适配器在原生 Brain 之外提供只读上下文：Brain 已选目标、当前 Activity，以及交易/以物易物、打猎、骑乘、愤怒等原版上下文状态；
- 适配器可提供有界的移动叠加；移动叠加是可关闭能力，必须通过原版对照；
- 不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag 接管；保留原生 Brain 的 Activity/Behavior/Memory/Sensor 与目标选择；
- 目标只读；不写 `ATTACK_TARGET` 等记忆；不新增目标或目标传播；
- 保留交易/以物易物、金甲中立、长矛/弩/近战、打猎疣猪兽、幼年骑乘、僵尸化、愤怒/通用愤怒；
- 不做队伍/角色/首领协同，不改变掉落、装备、经验或原版的数值与冷却。

## 2. 原版机制与约束（源码核对）

### 2.1 原生 Brain 的调度位置

- `Piglin`、`PiglinBrute` 均继承 `AbstractPiglin`。`Piglin.customServerAiStep` 先 `getBrain().tick(...)`，再 `PiglinAi.updateActivity`；`PiglinBrute.customServerAiStep` 先 brain tick，再 `PiglinBruteAi.updateActivity` 和活动音效；两者随后调用 `AbstractPiglin.customServerAiStep` 处理僵尸化计时。GoalSelector 不调度这两类的实际行为。
- `AbstractPiglin.getTarget()` 返回 `getTargetFromBrain()`。目标选择、换目标和愤怒传播由 Brain 与传感器完成。
- 僵尸化也在此路径：`AbstractPiglin.isConverting()` 要求未免疫、非 noAI、当前位置环境 `PIGLINS_ZOMBIFY` 为真；`timeInOverworld > 300` 时调用 `finishConversion` 转换为 `zombified_piglin`（`Piglin` 先取消欣赏并掉出背包，转换后附加 200 tick 反胃）。

### 2.2 `Piglin` 原版机制

- 属性：生命 16、速度 0.35、攻击 5，经验 5；幼年尺寸减半并带 `0.2`（`ADD_MULTIPLIED_BASE`）的速度修饰符 `minecraft:baby`；普通生成 20% 为幼年（`STRUCTURE` 生成不随机幼年）。
- 活动（`PiglinAi`）：`CORE`、`IDLE`、`ADMIRE_ITEM`、`FIGHT`、`CELEBRATE`、`AVOID`、`RIDE`；`updateActivity` 按 `ADMIRE_ITEM → FIGHT → AVOID → CELEBRATE → RIDE → IDLE` 选择首个有效活动，`CORE` 为核心活动。
- 目标选择 `findNearestValidAttackTarget`：
  - 6 格内可见僵尸化生物（僵尸猪灵/僵尸疣猪兽）时返回空；
  - `ANGRY_AT` 指向且可攻击（忽略视线）时选它；
  - 有 `UNIVERSAL_ANGER` 时选 `NEAREST_VISIBLE_ATTACKABLE_PLAYER`；
  - 之后依次是 `NEAREST_VISIBLE_NEMESIS`（凋灵骷髅/凋灵），以及未被金甲保护的 `NEAREST_TARGETABLE_PLAYER_NOT_WEARING_GOLD`（还要通过 `Sensor.isEntityAttackable`）。
  - `StartAttacking` 注册在 `IDLE`/`CELEBRATE`，只对成人生效；`StopAttackingIfTargetInvalid` 与 `EraseMemoryIf(isNearZombified, ATTACK_TARGET)` 负责中止与清除。
- 战斗：
  - 长矛行为 `SpearApproach(1.0, 10.0)`、`SpearAttack(1.0, 1.0, 10.0, 2.0)`、`SpearRetreat(1.0)`；仅主手带 `kinetic_weapon` 时生效；蓄力使用原版 `startUsingItem`，目标进入 2 格内后撤；后撤距离 9–11 格，后撤时长上限 100 tick。
  - 弩：`CrossbowAttack`，持弩时 `BackUpIfTooClose(5, 0.75)`；近战 `MeleeAttack(20)`。
  - 武器选择：`canUseNonMeleeWeapon` 接受猪灵可用弩标签与 `kinetic_weapon`；成人偏好 `PIGLIN_PREFERRED_WEAPONS`；生成时 50% 为弩，否则 1/10 为金矛、其余为金剑。幼年 `getPreferredWeaponType()` 返回 `null`。
- 交易/以物易物：
  - `BARTERING_ITEM = GOLD_INGOT`；玩家交互时 `canAdmire` 要求成人、尚未在欣赏、`ADMIRING_DISABLED` 未生效且物品为猪灵货币；`holdInOffhand` 后写 `ADMIRING_ITEM` 119 tick。
  - `ADMIRE_ITEM` 活动包含 `GoToWantedItem`（9 格内）、9 格过远停止、200 tick 无法到达停止；`StopHoldingItemIfNoLongerAdmiring` 在欣赏结束后调用 `stopHoldingOffHandItem(..., true)`，抛掷 `PIGLIN_BARTERING` 战利品表产出。
  - 被玩家攻击后 `ADMIRING_DISABLED` 持续 400 tick。
  - 金甲中立由 `PiglinAi.isWearingSafeArmor` 与 `PiglinSpecificSensor` 的 `NEAREST_TARGETABLE_PLAYER_NOT_WEARING_GOLD` 维护。
- 打猎疣猪兽：`StartHuntingHoglin` 要求附近有可猎杀成年疣猪兽、无 `ANGRY_AT`、无 `HUNTED_RECENTLY`、自身成人、可见成年猪灵中无人最近狩猎；`canHunt() = !cannotHunt`；`HUNTED_RECENTLY` 持续 30–120 秒；`RememberIfHoglinWasKilled` 在目标死亡时刷新该记忆；`broadcastAngerTarget` 向附近成人猪灵传播。
- 幼年骑乘：`RIDE_START_INTERVAL`（10–40 秒）把 `NEAREST_VISIBLE_BABY_HOGLIN` 复制为 `RIDE_TARGET`，`RIDE_DURATION` 10–30 秒；`RIDE` 活动用 `Mount`/`DismountOrSkipMounting`；`Piglin.startRiding` 在载具为疣猪兽时取最上层乘客；`updateActivity` 在没有 `RIDE_TARGET` 且乘客为幼年猪灵/幼年疣猪兽时停止骑乘。
- 回避：`CORE` 的 `avoidZombified` 将可见僵尸化生物复制为 `AVOID_TARGET` 5–7 秒；`babyAvoidNemesis` 让幼年回避可见梦魇；`AVOID` 活动以 12 格为期望距离后退，并在 `wantsToStopFleeing` 为真时清除 `AVOID_TARGET`；结束条件以僵尸化是否仍可见、猪灵与疣猪兽数量比较决定。
- 愤怒/通用愤怒：
  - `hurtServer` 成功后调用 `PiglinAi.wasHurtBy`；成人按 `maybeRetaliate` 设置 600 tick 的 `ANGRY_AT` 并 `broadcastAngerTarget` 给附近成人猪灵；玩家攻击且开启 `UNIVERSAL_ANGER` 游戏规则时改选最近可攻击玩家并 `broadcastUniversalAnger`；`UNIVERSAL_ANGER` 记忆 600 tick。
  - `ANGRY_AT` 的持续时间为 600 tick；`angerNearbyPiglins` 的激怒范围为 16 格；`AVOID` 激活时不报复。
  - 幼年被攻击时 `AVOID_TARGET` 100 tick，并在可攻击时广播愤怒。
- 状态数据：`DATA_BABY_ID`、`cannotHunt`、背包、装备、欣赏/骑乘/愤怒等同步或 Brain 记忆均由原版维护；`finishConversion` 取消欣赏并掉出背包。

### 2.3 `PiglinBrute` 原版机制

- 属性：生命 50、速度 0.35、攻击 7、follow range 12，经验 20；默认主手金斧。
- 活动（`PiglinBruteAi`）：`CORE`、`IDLE`、`FIGHT`；`updateActivity` 选择 `FIGHT → IDLE`；生成时写入 `HOME` 记忆，`IDLE` 含 `StrollToPoi`/`StrollAroundPoi` 游走。
- 目标：`findNearestValidAttackTarget` 依次取 `ANGRY_AT`（可攻击、忽略视线）、`NEAREST_VISIBLE_ATTACKABLE_PLAYER`、`NEAREST_VISIBLE_NEMESIS`；`StartAttacking` 在 `IDLE`；近战 `MeleeAttack(20)`。
- 只拾取金斧（重写 `wantsToPickUp`，仅 `GOLDEN_AXE` 返回真）；`canHunt()` 为 false，不打猎。
- 没有交易、欣赏金锭、骑乘、弩/长矛行为，也没有对应记忆（如 `ADMIRING_ITEM`、`RIDE_TARGET`、`HUNTED_RECENTLY`）。
- 受击 `hurtServer` 成功后调用 `PiglinBruteAi.wasHurtBy`，经 `PiglinAi.maybeRetaliate` 设置 `ANGRY_AT` 600 tick；该路径按原版向附近成年猪灵广播愤怒；僵尸化与 `AbstractPiglin` 一致。
- 蛮兵不使用交易、欣赏、骑乘、打猎；MobMind 不为蛮兵与猪灵建立队伍、角色或额外目标关系。

## 3. 优化内容

### 3.1 `NativeBrainAdapter` 只读上下文

- 按实体/档案注册，仅服务端；完整或降级细节层按架构规则；异常或无法隔离时停用适配器并保持原版。
- 只读读取：`getTarget()`/`getTargetFromBrain()`、`getBrain().getActiveNonCoreActivity()`，以及以下原版记忆和实体状态：
  - 交易：`ADMIRING_ITEM`、`ADMIRING_DISABLED`、副手物品；
  - 打猎：`HUNTED_RECENTLY`、`NEAREST_VISIBLE_HUNTABLE_HOGLIN`；
  - 骑乘：`RIDE_TARGET`、乘客关系；
  - 愤怒：`ANGRY_AT`、`UNIVERSAL_ANGER`、`AVOID_TARGET`、`HURT_BY`；
  - 个体状态：幼年、僵尸化、被拴绳、noAI、死亡/移除。
- 上下文只用于档案判断、观测与安全门控；不写 Memory，不改变目标、活动、行为或传感器。
- 蛮兵同样只读其 `ANGRY_AT`、`HOME`、近战目标与 Activity；不补写猪灵的 `HUNTED_RECENTLY`/`RIDE_TARGET`。

### 3.2 有界移动叠加（可关闭）

- 档案显式启用且通过原版对照后才叠加；关闭开关立即停止。
- 在原生 Brain tick 与 `MoveControl` 输出之后做有界的位置/速度修正；不替换 `PathNavigation`，不写 `ATTACK_TARGET`、`WALK_TARGET`、`SPEAR_*` 等 Brain 记忆，不发起攻击、使用物品、交易、打猎或骑乘。
- 修正幅度、作用半径、邻居/目标数和持续时间有上限；不把实体推入危险方块、液体、熔岩或虚空，不跳过安全覆盖；不改变碰撞、击退和原版导航。
- 暂停/不叠加的门控：幼年、骑乘/被骑乘、被拴绳、正在僵尸化；当前 Activity 为 `ADMIRE_ITEM`/`CELEBRATE`/`AVOID`/`RIDE`；正在使用物品（长矛蓄力、弩射击）。
- 若无法隔离原生 Brain 或对照失败，关闭移动叠加，仅保留只读上下文；不得以其他方式接管移动。

### 3.3 幼年、骑乘、僵尸化等状态

- 幼年：`Piglin.setBaby` 维护 `DATA_BABY_ID` 与 `SPEED_MODIFIER_BABY`；尺寸、幼年武器偏好、骑乘与回避由原版 Brain 维护。适配器不把幼年按成人处理，不启用移动叠加。
- 骑乘：`Mount`、`DismountOrSkipMounting`、`Piglin.startRiding` 与 `RIDE` 活动由原版维护；适配器不修改乘客关系，不在骑乘/被骑乘时叠加移动。猪灵骑疣猪兽属于原版组合，没有已确认到需要修复的 AI 缺陷，保持原版；适配器不建立组合 Brain、骑手-坐骑协同或目标合并，生成、座位与控制权见 [组合怪物](../composite/composite-mobs.md)。
- 僵尸化：`AbstractPiglin.customServerAiStep` 的 `timeInOverworld`、`isConverting`、`finishConversion` 由原版维护；开始僵尸化后适配器标记为排除并清理上下文，转换完成后清理旧宿主。
- 蛮兵没有幼年、交易、欣赏、骑乘和打猎状态；其 `HOME` 游走、金斧装备与僵尸化由原版维护。

## 4. 保留项

- 原生 Brain 的 Activity/Behavior/Memory/Sensor、目标选择链、`StartAttacking`、`StopAttackingIfTargetInvalid` 与传感器记忆。
- 交易/以物易物、欣赏金锭、119 tick 欣赏、200 tick 不可达、400 tick 受击禁用、`PIGLIN_BARTERING` 战利品、副手/背包/掉落规则。
- 金甲中立与 `NEAREST_TARGETABLE_PLAYER_NOT_WEARING_GOLD` 原版目标规则。
- 长矛 `SpearApproach`/`SpearAttack`/`SpearRetreat` 的接近阈值 10 格、蓄力与 2 格后撤、后撤 9–11 格与 100 tick；弩 `CrossbowAttack` 与 `BackUpIfTooClose`；`MeleeAttack(20)`。
- 打猎疣猪兽的条件、30–120 秒 `HUNTED_RECENTLY`、`RememberIfHoglinWasKilled` 与目标传播。
- 幼年骑乘幼年疣猪兽、`RIDE_TARGET`、`Mount`/`DismountOrSkipMounting`、叠乘、速度修饰符与尺寸；猪灵-疣猪兽骑乘组合保持原版（无本次修复项）。
- 僵尸化计时、环境判定、200 tick 反胃、背包掉落和转换后清理。
- 愤怒/通用愤怒：`ANGRY_AT` 600 tick、`UNIVERSAL_ANGER` 游戏规则与记忆、`angerNearbyPiglins`、`broadcastAngerTarget`/`broadcastUniversalAnger`、幼年与回避规则。
- `PiglinBrute` 的 `HOME` 游走、只拾取金斧、不打猎/不交易/不骑乘、`MeleeAttack(20)`，以及受击后按原版向附近成年猪灵广播愤怒。
- 掉落、装备、经验、伤害、速度、生命、击退、敌对判定等全部原版数值。

## 5. 禁止项

- 不套用 `TacticalBrain`、宿主 Goal 或 Flag 接管；不把原生 Brain 替换成 GoalSelector Brain；不把原生 Brain 生物伪装成 Goal 生物。
- 不替换或改写 Activity/Behavior/Memory/Sensor；不写 `ATTACK_TARGET`、`ANGRY_AT`、`UNIVERSAL_ANGER`、`ADMIRING_ITEM`、`HUNTED_RECENTLY`、`RIDE_TARGET` 等记忆；不调用 `setTarget`；不新增目标或传播。
- 不改变交易/以物易物、金甲中立、长矛/弩/近战、打猎、幼年骑乘、僵尸化、愤怒/通用愤怒、掉落、装备与经验。
- 不创建队伍/角色/首领；不把猪灵或蛮兵当作掠夺者/卫兵协同单位；不共享目标。
- 不主动把中立猪灵激怒，不改变攻击时机/冷却/伤害/距离/速度，不修改玩家金甲规则。
- 不在幼年、骑乘、僵尸化等排除状态下强制移动或写记忆。
- 不把移动叠加实现成新的寻路、目标或 Activity 层；不跨越安全覆盖，不把实体带出可站立区域。
- 不读写背包/副手/交易数据；不向 NBT 持久化适配器状态，不跨维度保留上下文。

## 6. 适配器约束

- 通用边界见 [怪物 AI 架构](../../architecture/mob-ai.md) 第 16 节，本节只补充猪灵组的专用约束。
- 采用独立的 `NativeBrainAdapter`：不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag，不替换原生 Brain 的 Activity/Behavior/Memory/Sensor；目标只读，不写 `ATTACK_TARGET` 等目标记忆，不新增目标或传播。
- 只读接口限于 `getTarget()`/`getTargetFromBrain()`、`getActiveNonCoreActivity()`、只读记忆访问与实体状态读取；不调用 Brain 写 API（`setMemory`、`setMemoryWithExpiry`、`eraseMemory`、`setActiveActivity*`），不调用 `setTarget`。
- 不改变 `customServerAiStep` 的调用顺序；移动叠加仅在 Brain tick 与 `MoveControl` 之后以窄 hook 实现，不替换导航、移动控制、外观/音效或客户端同步。
- 同一实体不得同时启用 GoalSelector 宿主接管；不与 `TacticalBrain` 复用 Flag 保护逻辑。死亡、移除、骑乘、僵尸化、离开细节层、维度切换或异常时清理上下文与叠加，并用原版 Brain 继续运行。
- 不使用隐藏成员标记、角色或队伍；不伪造猪灵族关系；不写 NBT、不跨维度；不改变贸易、装备、掉落、僵尸化或愤怒。
- 验收须覆盖只读性（无记忆/目标写入）、原版行为对照（交易、打猎、骑乘、僵尸化、愤怒、战斗时序）和适配器关闭/异常回退。

## 7. 验收

- 目标：猪灵/蛮兵目标仍来自 `getTargetFromBrain()`；玩家/金甲/僵尸化/梦魇规则一致；适配器不调用 `setTarget`，不出现攻击目标记忆写入。
- Activity：猪灵 `ADMIRE_ITEM → FIGHT → AVOID → CELEBRATE → RIDE → IDLE`、蛮兵 `FIGHT → IDLE` 与原版一致；适配器不新增、不抢占活动。
- 交易：金锭交互、119 tick 欣赏、200 tick 不可达、400 tick 受击禁用、以物易物产出与掉落同原版；适配器不读写背包/副手。
- 战斗：长矛 10 格接近、2 格后撤、9–11 格后撤选点、100 tick 上限；弩 `BackUpIfTooClose`、`MeleeAttack(20)` 同原版；攻击频率不高于原版，移动叠加不改变冷却或攻击时机。
- 打猎：30–120 秒间隔、可猎杀判定、目标传播同原版。
- 幼年/骑乘/僵尸化：`DATA_BABY_ID` 与速度修饰符、骑乘叠乘与下车、300 tick 僵尸化、200 tick 反胃和背包掉落同原版；这些状态不叠加移动。
- 愤怒：`ANGRY_AT` 600 tick、`UNIVERSAL_ANGER`、`angerNearbyPiglins` 与广播规则同原版；适配器不新增传播。
- 蛮兵：只拾取金斧、`HOME` 游走、不打猎/不交易/不骑乘、`MeleeAttack(20)` 与受击愤怒广播同原版。
- 团队：不出现角色、队伍、首领、共享目标或隐藏标记。
- 生命周期：关闭开关、死亡、移除、骑乘、僵尸化、离开细节层、维度切换后无上下文与叠加残留；异常回退原版 Brain。
- 只读断言：无 Brain 记忆写入、无 GoalSelector 接管、无 NBT 写入、无目标传播。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.piglin.Piglin`、`PiglinBrute`、`AbstractPiglin`、`PiglinAi`、`PiglinBruteAi`、`StartHuntingHoglin`、`RememberIfHoglinWasKilled`、`StopHoldingItemIfNoLongerAdmiring`、`PiglinSpecificSensor`、`PiglinBruteSpecificSensor`、`SpearApproach`、`SpearAttack`、`SpearRetreat`、`Brain`、`Activity`、`MemoryModuleType`。
- Wiki：[Piglin](https://minecraft.wiki/w/Piglin)、[Piglin Brute](https://minecraft.wiki/w/Piglin_Brute)。
