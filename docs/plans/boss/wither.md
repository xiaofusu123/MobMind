# 凋灵优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | Boss |
| 范围 | `wither`（`EntityType.WITHER`，凋灵；类 `WitherBoss`） |
| 维度 | 主世界、下界、末地（不限制维度；通常由凋灵头颅建造或命令生成） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 17 节） |
| 相关文档 | [末影龙](ender-dragon.md)、[组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

凋灵是三头、两阶段（无敌阶段 / 战斗阶段）、自定义飞行追击与自定义回调射击的首领。它虽然继承 `Monster` 并注册了 GoalSelector，但主头攻击以外的核心战斗——侧头独立目标与发射、无敌阶段、方块破坏、回血、Bossbar 和追踪飞行——都在 `aiStep`、`customServerAiStep` 与 `hurtServer` 中，不受 Goal Flag 控制。**本方案补齐 Boss 覆盖，决定：保持原版，不建立 Brain 档案，不套用 GoalSelector 接管，也不新增 Boss 适配器，不做 AI 优化。**

- 不改变三头目标（`DATA_TARGET_A/B/C`）、主头与侧头攻击、无敌 220 tick、破坏方块、回血、力量阶段、Bossbar、生成、属性、掉落与经验。
- 不新增目标、警报或目标传播；不创建队伍、角色、共享目标；不把凋灵作为团队/角色/首领关系的来源。
- 保留 `HurtByTargetGoal` 与 `NearestAttackableTargetGoal<LivingEntity>`；不接管、不替换目标选择。
- 不注册 MobMind 档案、上下文 Provider、移动包装、路径请求或任何 Boss 专用适配器。

## 2. 原版机制与约束（源码核对）

### 2.1 实体、属性与生成

- `WitherBoss extends Monster implements RangedAttackMob`；`xpReward = 50`。
- `createAttributes()`：生命 300、移动速度 0.6、飞行速度 0.6、follow range 40、护甲 4。
- 构造函数设置 `FlyingMoveControl(this, 10, false)`、`setHealth(getMaxHealth())`；`createNavigation` 返回 `FlyingPathNavigation`（`setCanOpenDoors(false)`、`setCanFloat(true)`）。
- `makeInvulnerable()`：设置 `Invulnerable` 为 220 tick、Bossbar 进度 0、生命降到最大生命的三分之一。`WitherSkullBlock` 用头颅摆放生成 `EntityType.WITHER` 时调用该方法；`Invul` 写入 `ValueOutput`，读档时恢复。
- `checkDespawn`：和平难度且类型不允许在和平中生成时 `discard()`，否则把 `noActionTime` 清零；不按距离自然消失。
- `addEffect` 恒为 false（不吃任何状态效果），并单独免疫 `WITHER` 效果；`canRide`、`canUsePortal` 为 false；`makeStuckInBlock` 为空实现。
- 死亡时 `dropCustomDeathLoot` 额外生成 `NETHER_STAR` 物品实体并设置延长寿命。

### 2.2 GoalSelector 与目标选择

`registerGoals`：

| goal 顺序 | Goal | Flag | 说明 |
| --- | --- | --- | --- |
| 0 | `WitherDoNothingGoal` | MOVE、LOOK、JUMP | 仅在 `getInvulnerableTicks() > 0` 时可用；空 tick |
| 2 | `RangedAttackGoal(this, 1.0, 40, 20.0F)` | MOVE、LOOK | 只能攻击 `getTarget()`（主头）；`requiresUpdateEveryTick` 为 true |
| 5 | `WaterAvoidingRandomFlyingGoal(this, 1.0)` | MOVE | `HoverRandomPos` 8/7 或 `AirAndWaterRandomPos` 8/4/-2 |
| 6 | `LookAtPlayerGoal(this, Player.class, 8.0F)` | LOOK | 无目标时看向玩家 |
| 7 | `RandomLookAroundGoal` | LOOK | 随机环视 |

`targetSelector`：

- goal 1 `HurtByTargetGoal(this)`：受击后把攻击者设为目标；没有排除类型，也没有 `setAlertOthers` 警报。
- goal 2 `NearestAttackableTargetGoal<>(this, LivingEntity.class, 0, false, false, LIVING_ENTITY_SELECTOR)`：随机间隔 0，不要求视线，不要求可达；候选必须不属 `EntityTypeTags.WITHER_FRIENDS` 且 `attackable()`。

`RangedAttackGoal(this, 1.0, 40, 20.0F)` 的间隔最小值与最大值都是 40，因此主头攻击间隔固定为 40 tick；攻击半径 20 格，距离平方不大于 400 且连续 5 tick 有视线时停止导航，否则以速度系数 1.0 追向目标；只有有视线时才调用 `performRangedAttack(target, f1)`。`stop()` 清空目标引用并把 `attackTime` 重置为 -1（丢失剩余冷却）。`EntityTypeTags.WITHER_FRIENDS` 同时被目标选择、伤害判定与侧头候选排除使用。

### 2.3 实体回调（核心战斗）

- **自定义飞行追击**（`aiStep`）：先把 `deltaMovement` 的 Y 分量乘 0.6；服务端读取 `DATA_TARGET_A`（主目标 id）对应的实体；自身低于目标，或未力量化且低于目标上方 5 格时，增加上升分量；水平距离平方大于 9 时，加速向目标水平靠近。水平速度平方大于 0.05 时设置 `YRot`；随后调用 `super.aiStep()`，再接头部转向、粒子和无敌阶段粒子。
- **头部转向**：两个侧头（头 1、2）分别读取 `DATA_TARGET_B/C`，有目标时以最大 40°/tick 俯仰、10°/tick 偏航转向目标眼睛高度，没有目标时偏航回到 `yBodyRot`（10°/tick）。头部 0 是主头，位置为自身中心、Y + 3.0 × 体型；侧头位于 `yBodyRot + 180 * (head - 1)` 方向 1.3 × 体型，Y + 2.2 × 体型。
- **无敌阶段**（`customServerAiStep`）：当 `getInvulnerableTicks() > 0` 时，不执行 `super.customServerAiStep`；每 tick 递减 1，Bossbar 进度设为 `1 - j / 220`；归零时以 7.0 威力、无火焰的 `MOB` 爆炸（`Level.ExplosionInteraction.MOB`）并触发全局事件 1023；无敌期间每 10 tick `heal(10.0F)`。
- **战斗阶段**（`customServerAiStep`）：先执行 `super.customServerAiStep`（目标选择与 Goal），随后：
  - 对侧头 `i = 1、2`，当 `tickCount >= nextHeadUpdate[i - 1]` 时：把下次更新设为 `tickCount + 10 + random(10)`；在 NORMAL/HARD 难度且 `idleHeadUpdates[i - 1]++ > 15` 后，向自身 ±10（X/Z）、±5（Y）的随机点发射一颗危险颅骨并清零计数。
  - 侧头若有 `DATA_TARGET_B/C` 目标：目标存在、`canAttack`、距离平方不大于 900（30 格）且有视线时，向该目标发射，下次更新设为 `tickCount + 40 + random(20)` 并清零空闲计数；否则把该侧头目标清为 0。
  - 侧头若无目标：用 `TARGETING_CONDITIONS`（`forCombat().range(20.0)` + `LIVING_ENTITY_SELECTOR`）在包围盒外扩 `(20, 8, 20)` 内取附近 `LivingEntity`，随机选一只写入侧头目标。
  - 每 tick 把 `DATA_TARGET_A` 同步为 `getTarget()` 的 id（否则 0）。
  - `destroyBlocksTick`：大于 0 时递减；归零且 `EventHooks.canEntityGrief` 允许时，按自身包围盒（半宽 `floor(width / 2 + 1)`，高 `floor(height)`）破坏满足 `canEntityDestroy`、非 `WITHER_IMMUNE` 且 NeoForge `onEntityDestroyBlock` 允许的方块，命中时触发事件 1022。
  - 每 20 tick `heal(1.0F)`；每 tick 把 Bossbar 进度设为 `health / maxHealth`。
- **攻击发射**（`performRangedAttack`）：生成 `WitherSkull`，owner 为自身，方向为目标点减头部位置后归一化，初始位置为对应头部位置；播放事件 1024（非静音时）。主头（head 0）对活体目标的危险概率为 `random.nextFloat() < 0.001F`；侧头锁定目标时 `isDangerous = false`，侧头空闲随机点射击时显式传 `true`。
- **受伤**（`hurtServer`）：`isInvulnerableTo`、`WITHER_IMMUNE_TO` 伤害标签、伤害来源为 `WitherBoss`、无敌 tick 大于 0 且不带 `BYPASSES_INVULNERABILITY` 时均返回 false；`isPowered()` 时 `AbstractArrow` 与 `WindCharge` 直接无效；攻击者类型属于 `WITHER_FRIENDS` 时无效。成功受伤后，若 `destroyBlocksTick <= 0` 则设为 20，并把两个 `idleHeadUpdates` 各加 3，再走 `super.hurtServer`。
- **力量阶段**：`isPowered()` 为 `health <= maxHealth / 2`；影响箭矢/风弹免疫、`aiStep` 的上升条件及金色粒子。

### 2.4 事件与关系

- 没有 owner、队伍、袭击或原版首领继承关系；也不是 `Raider`。
- `WITHER_FRIENDS` 只用于友方豁免（不互相伤害、不被其选为目标），不作为 MobMind 的队伍来源。
- `TARGETING_CONDITIONS` 的 20 格与 `LIVING_ENTITY_SELECTOR` 是原版侧头索敌规则，不产生跨实体目标传播。

## 3. 不优化范围与理由

- **范围**：`wither` 的全部行为保持原版，包括生成、无敌阶段、三头目标、主/侧头攻击、飞行追击、破坏方块、回血、力量阶段、受伤免疫、Bossbar、掉落与经验。
- **理由**：
  - `goalSelector` 只覆盖无敌阶段的空 Goal、主头 `RangedAttackGoal` 和飞行游走/视线；侧头索敌与发射、无敌倒计时、破坏方块、回血、Bossbar 都在 `customServerAiStep`/`hurtServer`，禁用 Flag 停不掉这些行为，反而会停掉主头攻击并丢失 40 tick 冷却。
  - `aiStep` 每 tick 直接修改 `deltaMovement` 追击主目标，与 MoveControl/PathNavigation 是两套移动来源；不重写实体回调就无法满足“单一移动所有者”，而重写回调会改变 Boss 运动与战斗节奏。
  - 三个头分别持有目标数据；侧头以 20 格随机选目标、30 格内锁定，主头固定 40 tick 间隔；只接管主头会破坏三头结构。
  - 无敌 220 tick、生成爆炸、破坏方块、力量阶段、`WITHER_FRIENDS`/`WITHER_IMMUNE_TO` 与 `NETHER_STAR` 掉落属于 Boss 身份与终局产出，不能修改。
  - 原版没有可供 MobMind 协同的首领/队伍关系；不伪造关系，也不把 Boss 当作普通 `Monster` 档案。
- 不启用 Boids、Retreat、队伍、角色、共享目标或新目标传播；不建立 Provider、Profile 或任何 Boss 适配器。

## 4. 保留项

- 生成：头颅建造触发的 `makeInvulnerable`（220 tick、生命降为三分之一、Bossbar 0）、`Invul` 存档、`checkDespawn` 的和平/不自然消失规则。
- Goal：`WitherDoNothingGoal`（MOVE/LOOK/JUMP）、`RangedAttackGoal(1.0, 40, 20.0F)`（MOVE/LOOK、40 tick、20 格、视线、每 tick 更新）、`WaterAvoidingRandomFlyingGoal(1.0)`、`LookAtPlayerGoal(Player, 8.0)`、`RandomLookAroundGoal`。
- 目标选择：`HurtByTargetGoal(this)`、`NearestAttackableTargetGoal<LivingEntity>(..., LIVING_ENTITY_SELECTOR)`、`TARGETING_CONDITIONS` 的 20 格、`WITHER_FRIENDS` 排除。
- 三头目标数据 `DATA_TARGET_A/B/C` 与同步、无敌数据 `DATA_ID_INV`、`getHeadX/Y/Z` 的头部位置与体型缩放。
- `aiStep` 的自定义飞行追击、头部转向角度、粒子；`customServerAiStep` 的侧头 10 + random(10)、40 + random(20)、空闲计数 >15、±10/±5/±10 随机点、30 格与视线、20 格随机索敌、破坏方块 20 tick 与包围盒、回血 1/20 tick、无敌回血 10/10 tick、Bossbar。
- `hurtServer` 的无敌/标签/来源/WindCharge/箭矢/友方判定与破坏方块计时；`isPowered()` 的二分之一生命阈值。
- `WitherSkull` 的发射位置、方向、owner、危险标记（主头 0.1%，侧头锁定目标为 false，侧头空闲点为 true）与事件 1024。
- 属性、经验 50、`NETHER_STAR` 掉落、免疫状态效果、不能骑乘/传送门、`makeStuckInBlock` 空实现。
- 原版目标选择与受击反击；无新增目标、警报或传播。

## 5. 禁止项

- 不建立 Brain 档案，不注册 Profile/Provider，不套用 `TacticalBrain`、宿主 Goal 或 MOVE/LOOK/JUMP Flag 接管，也不新增 Boss 专用适配器。
- 不删除、替换或停用任何原版 Goal；不改写 `WitherDoNothingGoal`、`RangedAttackGoal`、飞行游走/视线 Goal 的参数。
- 不修改 `aiStep`、`customServerAiStep`、`hurtServer`、`makeInvulnerable`、`dropCustomDeathLoot`、`checkDespawn`；不复制其攻击、无敌、破坏方块、回血或 Bossbar 逻辑到 MobMind。
- 不修改三头目标选择与侧头的 20 格随机索敌、30 格锁定、10/40 tick 更新、空闲 15 次计数、±10/±5/±10 随机点、主头 40 tick 间隔与 20 格射程。
- 不修改无敌 220 tick、生成爆炸 7.0、无敌回血 10/10、战斗回血 1/20、破坏方块 20 tick 及其方块判定；不修改 `WITHER_FRIENDS`/`WITHER_IMMUNE_TO`/力量阶段的判定。
- 不修改生命 300、速度/飞行速度 0.6、follow range 40、护甲 4、经验 50、下界之星掉落、抗性、免疫与不能骑乘/传送门。
- 不新增目标、警报或目标传播；不创建队伍、角色或共享目标；不把凋灵纳入 MobMind 的首领/团队/角色层，也不读取其同步数据作为协同依据。
- 不修改 `WitherSkull` 的伤害、爆炸、危险标记或发射时机；不提前/延迟发射。

## 6. 验收

- 不注册凋灵档案；凋灵不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复、路径请求或任何适配器。
- 头颅建造生成：`makeInvulnerable` 设置 220 tick、最大生命三分之一、Bossbar 0；无敌阶段每 10 tick 回血 10，倒计时结束触发 7.0 爆炸与事件 1023，`Invul` 读档恢复。
- 主头：`RangedAttackGoal(1.0, 40, 20.0F)` 保持 40 tick 间隔、20 格与视线门槛；`stop()` 后冷却重置为 -1；`performRangedAttack` 主头 0.1% 危险概率与头部发射位置一致。
- 侧头：目标选择 20 格、30 格锁定与视线、10 + random(10) 更新、40 + random(20) 锁定刷新、空闲计数 >15 的 ±10/±5/±10 随机点与危险标记一致；每 tick 的目标数据同步与 `getTarget()` 一致。
- 受伤：无敌 tick、`WITHER_IMMUNE_TO`、`WitherBoss` 来源、`BYPASSES_INVULNERABILITY`、力量阶段箭矢/风弹免疫、`WITHER_FRIENDS` 豁免与 `super.hurtServer` 结果同原版；破方块计时与回血/破坏行为一致。
- 飞行与目标：`aiStep` 的上升/水平加速/朝向与粒子一致；`HurtByTargetGoal` 与 `NearestAttackableTargetGoal<LivingEntity>`（不要求视线/可达）一致；无新增目标或传播。
- 数值与掉落：生命 300、护甲 4、经验 50、`NETHER_STAR`、免疫状态效果、不能骑乘/传送门；Bossbar 进度与名称同原版。
- 不出现队伍、角色、共享目标、目标传播或任何 MobMind 状态残留；和平难度 `checkDespawn` 行为同原版。

## 7. 参考

- 源码：`net.minecraft.world.entity.boss.wither.WitherBoss`（`WitherDoNothingGoal`、`registerGoals`、`aiStep`、`customServerAiStep`、`hurtServer`、`performRangedAttack`、`makeInvulnerable`、`isPowered`）、`net.minecraft.world.level.block.WitherSkullBlock`、`WitherSkull`、`RangedAttackGoal`、`WaterAvoidingRandomFlyingGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal`、`HurtByTargetGoal`、`NearestAttackableTargetGoal`、`FlyingPathNavigation`、`FlyingMoveControl`、`EntityTypeTags.WITHER_FRIENDS`、`DamageTypeTags.WITHER_IMMUNE_TO`。
- Wiki（交叉核对，行为以源码为准）：[Wither](https://minecraft.wiki/w/Wither)。
