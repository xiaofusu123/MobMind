# 疣猪兽优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `hoglin`（疣猪兽）、`zoglin`（僵尸疣猪兽）；原生 Brain 适配（`NativeBrainAdapter`） |
| 维度 | 下界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 16 节） |
| 相关文档 | [组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

疣猪兽与僵尸疣猪兽使用原生 Brain，不是 GoalSelector 生物。优化通过独立的 `NativeBrainAdapter` 实现：

- 适配器在原生 Brain 之外提供只读上下文：Brain 已选目标、当前 Activity，以及繁殖/幼年/僵尸化、害怕猪灵、被拴绳等原版状态；
- 适配器可提供有界的移动叠加；移动叠加是可关闭能力，必须通过原版对照；
- 不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag 接管；保留原生 Brain 的 Activity/Behavior/Memory/Sensor 与目标选择；
- 目标只读；不写 `ATTACK_TARGET` 等记忆；不新增目标或目标传播；
- 保留繁殖、幼年、僵尸化、害怕猪灵、被拴绳，保留僵尸疣猪兽的敌对目标与攻击冷却（成年 40 / 幼年 15 tick）；
- 不把僵尸疣猪兽作为猪灵族协同单位；不做队伍/角色/首领协同，不改变掉落、装备、经验或原版的数值与冷却。

## 2. 原版机制与约束（源码核对）

### 2.1 原生 Brain 的调度位置

- `Hoglin extends Animal implements Enemy, HoglinBase`；`Zoglin extends Monster implements HoglinBase`。两者都在 `customServerAiStep` 中先 `getBrain().tick(...)` 再 `updateActivity`（疣猪兽随后处理僵尸化计时）；GoalSelector 不调度其实际行为。
- 两者 `getTarget()` 都返回 `getTargetFromBrain()`；目标选择、攻击目标写入和传播由 Brain、实体回调与传感器完成。

### 2.2 `Hoglin` 原版机制

- 属性：生命 40、速度 0.3、击退抗性 0.6、攻击击退 1.0、攻击 6，经验 5；幼年攻击 0.5、经验 3（`ageBoundaryReached` 设置）；普通生成 20% 为幼年。
- 活动（`HoglinAi`）：`CORE`、`IDLE`、`FIGHT`、`AVOID`；`updateActivity` 按 `FIGHT → AVOID → IDLE` 选择首个有效活动；`CORE` 为 `LookAtTargetSink(45, 90)` 和 `MoveToTargetSink`。
- `IDLE` 行为：
  - `BecomePassiveIfMemoryPresent(NEAREST_REPELLENT, 200)`：附近存在 `BlockTags.HOGLIN_REPELLENTS` 驱避物时写入 `PACIFIED` 200 tick；
  - `AnimalMakeLove(HOGLIN, 0.6, 2)`；远离 `NEAREST_REPELLENT`（8 格、速度 1.0）；`StartAttacking`；
  - 成人远离 8 格内可见的成年猪灵（速度 0.4）；`BabyFollowAdult` 5–16 格；随机游走 0.4、视线游走与闲置。
- `FIGHT` 行为：`BecomePassiveIfMemoryPresent`、`AnimalMakeLove`、`SetWalkTargetFromAttackTargetIfTargetOutOfReach`、成人 `MeleeAttack(40)`、幼年 `MeleeAttack(15)`、`StopAttackingIfTargetInvalid`；`BREED_TARGET` 存在时用 `EraseMemoryIf` 清除 `ATTACK_TARGET`。
- `AVOID` 行为：以速度 1.3、15 格远离 `AVOID_TARGET`；`wantsToStopFleeing` 为“成人且猪灵不再占多数”时清除 `AVOID_TARGET`。
- 目标：
  - 主动选择 `findNearestValidAttackTarget` 只在非 `PACIFIED`、非繁殖状态时取 `NEAREST_VISIBLE_ATTACKABLE_PLAYER`；
  - `hurtServer` 成功后调用 `HoglinAi.wasHurtBy`：清除 `PACIFIED` 与 `BREED_TARGET`；幼年直接 `retreatFromNearestTarget`；成人 `maybeRetaliate`；
  - `maybeRetaliate` 排除“当前处于 `AVOID` 且攻击者是猪灵”和攻击者为 `HOGLIN` 的情况；其余在 `Sensor.isEntityAttackable` 且目标不比当前目标远 4 格以上时，把 `ATTACK_TARGET` 设为攻击者（200 tick 到期）并 `broadcastAttackTarget` 给附近的成年疣猪兽。
- 害怕猪灵：`IDLE` 中远离最近的可见成年猪灵；成人命中猪灵且对方数量占优时 `HoglinAi.onHitTarget` 改为设置 `AVOID_TARGET` 并广播撤退；`piglinsOutnumberHoglins` 比较可见成年猪灵数与可见成年疣猪兽数 + 1。
- 繁殖与幼年：`AnimalMakeLove`/`BREED_TARGET`；`canFallInLove()` 在 `PACIFIED` 时为 false；`getBreedOffspring` 生成的幼年疣猪兽要求持久存在；幼年跟随成年、幼年受击直接逃跑；喂食成功会使实体要求持久存在（`mobInteract`）。
- 被拴绳：`canBeLeashed()` 为 true。
- 僵尸化：`isConverting()` 要求未免疫、非 noAI、当前位置环境 `PIGLINS_ZOMBIFY` 为真；`timeInOverworld > 300` 时转换为 `zoglin` 并附加 200 tick 反胃；`CONVERSION_TIME = 300`；`ImmuneToZombification`、`TimeInOverworld`、`CannotBeHunted` 持久化。
- 战斗与抛起：`doHurtTarget` 设置 10 tick 攻击动画并调用 `HoglinBase.hurtAndThrowTarget`；`blockedByItem` 时成年的疣猪兽抛起目标；`canBeHunted()` 为“成人且未标记 `CannotBeHunted`”。
- 驱避物：`getWalkTargetValue` 在靠近 `NEAREST_REPELLENT` 时返回 -1；`NEAREST_REPELLENT` 由传感器按水平 8、垂直 4 查找。

### 2.3 `Zoglin` 原版机制

- 属性：生命 40、速度 0.3、击退抗性 0.6、攻击击退 1.0、攻击 6，经验 5；幼年攻击 0.5；普通生成 20% 为幼年；`canBeLeashed()` 为 true。
- 活动由 `makeBrain` 内联定义：`CORE`、`IDLE`、`FIGHT`；默认 `IDLE`；`updateActivity` 选择 `FIGHT → IDLE`。
- `IDLE`：`StartAttacking` 从 `NEAREST_VISIBLE_LIVING_ENTITIES` 中取最近可攻击目标，排除 `ZOGLIN` 与 `CREEPER`，其余要求 `Sensor.isEntityAttackable`；`SetEntityLookTargetSometimes` 与随机游走/视线游走/闲置。
- `FIGHT`：`SetWalkTargetFromAttackTargetIfTargetOutOfReach`、成人 `MeleeAttack(40)`、幼年 `MeleeAttack(15)`、`StopAttackingIfTargetInvalid`。
- 攻击目标：`findNearestValidAttackTarget` 按上述排除规则选最近可攻击实体；`hurtServer` 成功后若攻击者仍可被攻击且不比当前目标远 4 格以上，直接写 `ATTACK_TARGET`（200 tick 到期）并清除 `CANT_REACH_WALK_TARGET_SINCE`。
- 战斗：`doHurtTarget` 设置 10 tick 攻击动画并调用 `HoglinBase.hurtAndThrowTarget`；`blockedByItem` 时非幼年僵尸疣猪兽抛起目标。
- 没有交易、金甲中立、骑乘、打猎、繁殖、猪灵规避或僵尸化逻辑；不是 `AbstractPiglin`，不共享猪灵 Brain。

## 3. 优化内容

### 3.1 `NativeBrainAdapter` 只读上下文

- 按实体/档案注册，仅服务端；完整或降级细节层按架构规则；异常或无法隔离时停用适配器并保持原版。
- 只读读取：`getTarget()`/`getTargetFromBrain()`、`getBrain().getActiveNonCoreActivity()`，以及以下原版记忆和实体状态：
  - 繁殖：`BREED_TARGET`；
  - 驱避/安抚：`PACIFIED`、`NEAREST_REPELLENT`；
  - 恐惧/回避：`AVOID_TARGET`、`NEAREST_VISIBLE_ADULT_PIGLIN`；
  - 战斗：`ATTACK_TARGET`、`HURT_BY`；
  - 个体状态：幼年、僵尸化、被拴绳、乘客、`canBeHunted`。
- 僵尸疣猪兽还只读其 `ATTACK_TARGET`、可攻击目标排除结果与 Activity，不读写猪灵状态。
- 上下文只用于档案判断、观测与安全门控；不写 Memory，不改变目标、活动、行为或传感器。

### 3.2 有界移动叠加（可关闭）

- 档案显式启用且通过原版对照后才叠加；关闭开关立即停止。
- 在原生 Brain tick 与 `MoveControl` 输出之后做有界的位置/速度修正；不替换 `PathNavigation`，不写 `ATTACK_TARGET`、`BREED_TARGET`、`AVOID_TARGET`、`PACIFIED` 等 Brain 记忆，不发起攻击、繁殖、骑乘或僵尸化。
- 修正幅度、作用半径、邻居/目标数和持续时间有上限；不把实体推入危险方块、液体、熔岩或虚空，不跳过安全覆盖；不改变碰撞、击退、抛起和原版导航。
- 暂停/不叠加的门控：幼年、繁殖/求偶、正在僵尸化、被拴绳、`AVOID`（逃跑）期间、骑乘/被骑乘。
- 必须对照 `HoglinAi.onHitTarget`、`HoglinBase.hurtAndThrowTarget`、`blockedByItem` 抛起、繁殖、僵尸化、`AVOID` 与目标选择；无法隔离或对照失败时关闭移动叠加，仅保留只读上下文。

### 3.3 繁殖、幼年、僵尸化、害怕猪灵与被拴绳

- 繁殖：`AnimalMakeLove`、`BREED_TARGET`、`canFallInLove` 与 `PACIFIED` 由原版维护；适配器不写繁殖记忆，移动叠加在繁殖状态禁用。
- 幼年：20% 生成概率、伤害 0.5、成年/幼年攻击间隔 40/15、`BabyFollowAdult` 与幼年受击逃跑由原版维护；适配器不把幼年按成人处理，不启用移动叠加。
- 僵尸化：疣猪兽的 `timeInOverworld`、`isConverting`、300 tick 转换和 200 tick 反胃由原版维护；开始僵尸化后适配器标记为排除并清理上下文，转换完成后清理旧宿主。
- 害怕猪灵：`IDLE` 远离成年猪灵、被命中后数量劣势时撤退、撤离结束条件与 `AVOID_TARGET` 由原版维护；适配器不写 `AVOID_TARGET`，不伪造成员/队伍。
- 被拴绳：`canBeLeashed` 与拴绳状态由原版维护；适配器不解除、不重新绑定，移动叠加在拴绳状态禁用。
- 骑乘组合：猪灵骑疣猪兽属于原版组合，没有已确认到需要修复的 AI 缺陷，保持原版；适配器不建立组合 Brain、骑手-坐骑协同或目标合并，移动叠加在骑乘/被骑乘状态禁用；生成、座位与控制权见 [组合怪物](../composite/composite-mobs.md)。
- 僵尸疣猪兽：目标排除、40/15 tick 攻击间隔、200 tick 攻击目标、抛起由原版维护；适配器不写 `ATTACK_TARGET`，不把其作为猪灵族协同单位。

## 4. 保留项

- 原生 Brain 的 Activity/Behavior/Memory/Sensor、目标选择、`StartAttacking`、`StopAttackingIfTargetInvalid`、目标广播与回避。
- 繁殖/求偶、幼年、`BabyFollowAdult`、20% 幼年生成、幼年伤害 0.5 与经验 3。
- 僵尸化计时、环境判定、`zoglin` 转换、200 tick 反胃和免疫标记。
- 害怕猪灵、`PACIFIED`、`NEAREST_REPELLENT`、`AVOID_TARGET`、被拴绳、猪灵-疣猪兽骑乘组合。
- 攻击：成年 `MeleeAttack(40)`、幼年 `MeleeAttack(15)`、10 tick 攻击动画、`HoglinBase.hurtAndThrowTarget`、`blockedByItem` 抛起、200 tick 攻击目标。
- 僵尸疣猪兽的目标排除（`ZOGLIN`、`CREEPER`）、`hurtServer` 目标写入、40/15 tick 攻击间隔与 10 tick 攻击动画。
- 属性、击退抗性、攻击击退、经验、掉落、装备、拴绳与原版生成规则。
- 猪灵族关系：疣猪兽作为猪灵猎物/规避对象的原版关系只保留，不新增。

## 5. 禁止项

- 不套用 `TacticalBrain`、宿主 Goal 或 Flag 接管；不把原生 Brain 替换成 GoalSelector Brain；不把原生 Brain 生物伪装成 Goal 生物。
- 不替换或改写 Activity/Behavior/Memory/Sensor；不写 `ATTACK_TARGET`、`BREED_TARGET`、`AVOID_TARGET`、`PACIFIED` 等记忆；不调用 `setTarget`；不新增目标或传播。
- 不改变繁殖/幼年/僵尸化/害怕猪灵/被拴绳；不改变僵尸疣猪兽的敌对目标、攻击冷却、抛起、目标写入与目标排除。
- 不改变 40/15 tick 攻击间隔、40 生命、0.5 幼年伤害、10 tick 攻击动画、伤害、速度、击退、经验、掉落或装备。
- 不创建队伍/角色/首领；不共享目标；不把僵尸疣猪兽作为猪灵族协同单位，也不把它与猪灵/猪灵蛮兵建立队伍关系。
- 不把移动叠加实现成新的寻路、目标或 Activity 层；不跨越安全覆盖，不把实体带出可站立区域。
- 不在幼年、繁殖、僵尸化、被拴绳、`AVOID`、骑乘等排除状态下强制移动或写记忆。
- 不写 NBT、不跨维度保留上下文、不修改猪灵的交易/金甲/骑乘规则。

## 6. 适配器约束

- 通用边界见 [怪物 AI 架构](../../architecture/mob-ai.md) 第 16 节，本节只补充疣猪兽组的专用约束。
- 采用独立的 `NativeBrainAdapter`：不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag，不替换原生 Brain 的 Activity/Behavior/Memory/Sensor；目标只读，不写 `ATTACK_TARGET` 等目标记忆，不新增目标或传播。
- 只读接口限于 `getTarget()`/`getTargetFromBrain()`、`getActiveNonCoreActivity()`、只读记忆访问与实体状态读取；不调用 Brain 写 API（`setMemory`、`setMemoryWithExpiry`、`eraseMemory`、`setActiveActivity*`），不调用 `setTarget`。
- 不改变 `customServerAiStep` 的调用顺序；移动叠加仅在 Brain tick 与 `MoveControl` 之后以窄 hook 实现，不替换导航、移动控制或实体回调（`hurtServer`、`doHurtTarget`、`blockedByItem`、`aiStep`、`tick`）。
- 疣猪兽的 `Animal` 繁殖/幼年逻辑与原生 Brain 并存，适配器不得绕过或延迟这些实体回调；僵尸疣猪兽没有繁殖/猪灵规避逻辑，适配器不得补写。
- 同一实体不得同时启用 GoalSelector 宿主接管；死亡、移除、骑乘、僵尸化、离开细节层、维度切换或异常时清理上下文与叠加，并用原版 Brain 继续运行。
- 不使用隐藏成员标记、角色或队伍；不伪造猪灵族关系；不写 NBT、不跨维度；不改变掉落、装备或生成。
- 验收须覆盖只读性（无记忆/目标写入）、原版行为对照（繁殖、幼年、僵尸化、害怕猪灵、被拴绳、攻击/抛起）和适配器关闭/异常回退。

## 7. 验收

- 繁殖：`AnimalMakeLove`、`BREED_TARGET`、`canFallInLove`、`PACIFIED` 与幼年产出同原版；适配器不写繁殖记忆。
- 幼年：20% 生成、伤害 0.5、`BabyFollowAdult`、幼年受击逃跑与 15 tick 攻击间隔同原版；这些状态不叠加移动。
- 僵尸化：300 tick 转换、环境与免疫判定、200 tick 反胃同原版；转换中释放适配器，转换后清理。
- 害怕猪灵/被拴绳：远离成年猪灵、数量劣势撤退、`AVOID_TARGET` 与拴绳状态同原版；适配器不解除、不重绑。
- 僵尸疣猪兽：目标排除 `ZOGLIN`/`CREEPER`、`hurtServer` 写入 200 tick 目标、40/15 tick 攻击间隔、抛起同原版；不被当作猪灵族协同单位。
- 目标：两者目标仍来自 `getTargetFromBrain()`；适配器不调用 `setTarget`，不出现攻击目标记忆写入。
- 战斗：`MeleeAttack(40/15)`、攻击动画 10 tick、`hurtAndThrowTarget`、`blockedByItem` 抛起同原版；移动叠加不改变冷却或攻击时机。
- 团队：不出现角色、队伍、首领、共享目标或隐藏标记。
- 生命周期：关闭开关、死亡、移除、骑乘、僵尸化、离开细节层、维度切换后无上下文与叠加残留；异常回退原版 Brain。
- 只读断言：无 Brain 记忆写入、无 GoalSelector 接管、无 NBT 写入、无目标传播。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.hoglin.Hoglin`、`HoglinAi`、`HoglinBase`、`net.minecraft.world.entity.monster.Zoglin`、`AnimalMakeLove`、`BabyFollowAdult`、`BecomePassiveIfMemoryPresent`、`MeleeAttack`、`Brain`、`Activity`、`MemoryModuleType`。
- Wiki：[Hoglin](https://minecraft.wiki/w/Hoglin)、[Zoglin](https://minecraft.wiki/w/Zoglin)。
