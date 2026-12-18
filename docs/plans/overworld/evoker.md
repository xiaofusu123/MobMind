# 唤魔者优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `evoker`（唤魔者） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md)、[恼鬼](vex.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

唤魔者是**原版法术单位**，不是普通远程怪。本方案做 AI 优化，范围限定在“怎样使用原版已有能力”：Brain 负责移动、站位与绕障，法术类型、施法计时、冷却与效果全部沿用原版。**Brain 不接管法术执行，也不用自定义计时替换原版法术状态。**

- Brain 负责移动/站位/绕障与避让；施法期间按原版停止导航并注视目标，Brain 不叠加水平移动。
- 法术状态（`spellCastingTickCount`、`nextAttackTickCount`、预热、`currentSpell` 与客户端同步、手臂姿态、声音）由等价驱动和继续运行的原版 `SpellcasterUseSpellGoal` 子类共同保留原版语义。
- 召唤恼鬼、尖牙、羊变红三个法术 Goal 不删除、不重建；它们不设置 Goal Flag，Brain 的 Flag 接管不会停掉它们，法术执行继续由原版完成。
- 不改法术类型/时序/伤害/生成数量/寿命/归属；不改目标选择与受击警报；不分配战斗角色、不共享目标；作为袭击小队成员参与共享移动与支援站位。
- Boids 可用于小队分离、聚合和支援队形，不承担侧翼偏转；不启用 Retreat 或攻击节奏控制。
- 保留避玩家/避 `Creaking`、袭击加入/离开、队长旗帜拾取与继承；不由 Brain 创建或晋升首领。
- `SpellcasterCastingSpellGoal`（MOVE、LOOK）会被 Flag 接管停掉，其停导航、注视和同步清除必须由 `SpellCastingDriver` 补回，否则客户端法术姿态与清除时机将偏离原版。

## 2. 原版机制与约束（源码核对）

Flag 守护、完整 tick 边界、目标快照/恢复、冷却重置与 PathService/ControlBus 约束按 [怪物 AI 架构](../../architecture/mob-ai.md)。

### 2.1 实体与目标选择

- `Evoker extends SpellcasterIllager`；后者继承 `AbstractIllager` → `Raider` → `PatrollingMonster`；`xpReward = 10`。
- 属性：移动速度 0.5、follow range 12、生命 24。
- `Evoker.registerGoals` 的 `targetSelector`：
  - 1：`HurtByTargetGoal(this, Raider.class).setAlertOthers()`。`Raider.class` 表示忽略来自袭击者的伤害来源；`setAlertOthers()` 无参数，受击后把目标同步给附近**同具体类**（唤魔者）、尚无目标且未与攻击者结盟的同类，水平范围取 follow range、垂直 ±10 格。
  - 2：`NearestAttackableTargetGoal<Player>(true).setUnseenMemoryTicks(300)`（需要视线）。
  - 3：`NearestAttackableTargetGoal<AbstractVillager>(false).setUnseenMemoryTicks(300)`（不要求视线）。
  - 3：`NearestAttackableTargetGoal<IronGolem>(false)`（不要求视线，无 unseen memory 覆盖）。
- `AbstractIllager.canAttack` 排除幼年村民；该限制作用于目标确认，必须保留。
- 没有近战、长矛或弩 Goal；战斗由三个法术 Goal 承担。
- `considersEntityAsAlly`：owner 为唤魔者自己的 `Vex` 被视为友方；恼鬼的 owner/目标规则必须保留（见 [vex.md](vex.md)）。

### 2.2 继承的移动 Goal 与 Flag

`registerGoals` 先调用 `super.registerGoals()`，继承以下 Goal：

| Goal 顺序 | Goal | Flag | 说明 |
| --- | --- | --- | --- |
| 1 | `ObtainRaidLeaderBannerGoal` | MOVE | 袭击中拾取不祥旗帜并成为队长；`canBeLeader()` 继承 `PatrollingMonster` 为 true |
| 3 | `PathfindToRaidGoal` | MOVE | 无目标时前往袭击，并每 20 tick 招募附近袭击者 |
| 4 | `LongDistancePatrolGoal`（`PatrollingMonster`） | MOVE | 巡逻 |
| 4 | `RaiderMoveThroughVillageGoal` | MOVE | 无目标时穿行村庄 |
| 5 | `RaiderCelebration` | MOVE | 袭击失败且无目标时庆祝 |

唤魔者自身加入：

| Goal 顺序 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 0 | `FloatGoal` | JUMP | 由 Core 浮水/游泳复现 |
| 1 | `EvokerCastingSpellGoal` | MOVE, LOOK | 由 `SpellCastingDriver` 等价复现：停导航、注视、结束时清同步法术 ID |
| 2 | `AvoidEntityGoal<>(Player, 8.0, 0.6, 1.0)` | MOVE | 由 ProfileAvoidance 等价复现 |
| 3 | `AvoidEntityGoal<>(Creaking, 8.0, 0.6, 1.0)` | MOVE | 由 ProfileAvoidance 等价复现 |
| 4 | `EvokerSummonSpellGoal` | 无 | 保留运行；Brain 不接管、不重建其计时与效果 |
| 5 | `EvokerAttackSpellGoal` | 无 | 保留运行 |
| 6 | `EvokerWololoSpellGoal` | 无 | 保留运行 |
| 8 | `RandomStrollGoal(0.6)` | MOVE | Brain 无目标时释放；村内 active raid 由共享穿村 Goal 负责，非袭击保持原版 |
| 9 | `LookAtPlayerGoal(Player, 3.0, 1.0)` | LOOK | Brain 无目标时释放；非袭击保持原版 |
| 10 | `LookAtPlayerGoal(Mob, 8.0)` | LOOK | Brain 无目标时释放；非袭击保持原版 |

### 2.3 法术状态机（`SpellcasterIllager`）

- `spellCastingTickCount` 每 tick 在 `customServerAiStep` 中递减；服务端 `isCastingSpell()` 为该值 > 0，客户端读取同步数据 `DATA_SPELL_CASTING_ID`（由 `setIsCastingSpell(spell)` 写入法术 ID）。
- `getArmPose()`：施法中返回 `SPELLCASTING`，庆祝中返回 `CELEBRATING`，否则 `CROSSED`。
- `SpellcasterCastingSpellGoal`（Flag MOVE、LOOK）：`canUse` 为 `getSpellCastingTime() > 0`；`start` 调用 `navigation.stop()`；`stop` 调用 `setIsCastingSpell(NONE)`；`tick` 注视目标。唤魔者重写 `tick`：优先 `getTarget()`，否则 `getWololoTarget()`，使用 `getMaxHeadYRot()`/`getMaxHeadXRot()`。
- `SpellcasterUseSpellGoal`（三个法术 Goal 的基类）**不设置任何 Goal Flag**：
  - `canUse`：目标存在且存活、未在施法、`tickCount >= nextAttackTickCount`。
  - `start`：`attackWarmupDelay = adjustedTickDelay(getCastWarmupTime())`；`spellCastingTickCount = getCastingTime()`；`nextAttackTickCount = tickCount + getCastingInterval()`；播放准备音效并 `setIsCastingSpell(spell)`。
  - 该 Goal 未覆写 `requiresUpdateEveryTick()`（为 false），因此 `adjustedTickDelay` 按 `reducedTickDelay` 向上取整折半：预热 20 → 10 tick、预热 40 → 20 tick。`getCastingTime()` 与 `getCastingInterval()` 不折半。
  - `tick`：`attackWarmupDelay--`；到 0 时执行 `performSpellCasting()` 并播放 `getCastingSoundEvent()`。
- **预热结束（法术生效）早于 `spellCastingTickCount` 归零（施法姿态结束）**，两者是不同计时，不能合并或互换。

三个法术的计时（均为源码常量）：

| 法术 Goal | 预热 `getCastWarmupTime` | 实际预热 | 施法 `getCastingTime` | 间隔 `getCastingInterval` | 关键条件 |
| --- | --- | --- | --- | --- | --- |
| `EvokerAttackSpellGoal` | 默认 20 | 10 | 40 | 100 | 目标存活；无额外数量条件 |
| `EvokerSummonSpellGoal` | 默认 20 | 10 | 100 | 340 | 目标存活；16 格内恼鬼数满足 `nextInt(8) + 1 > count` |
| `EvokerWololoSpellGoal` | 40 | 20 | 60 | 140 | 无目标、未施法、到 `nextAttackTickCount`、`EventHooks.canEntityGrief` 为真、16×4×16 内有蓝羊 |

### 2.4 法术效果与目标

- **尖牙**（`EvokerAttackSpellGoal`）：目标距离平方 < 9.0（3 格）时，在 1.5 格半径生成 5 个尖牙（预热 0）、在 2.5 格半径生成 8 个尖牙（预热 3）；否则沿目标方向以 `1.25 * (i + 1)` 距离生成 16 个尖牙，预热为 `i`（0–15）。尖牙落点按原版向下寻找可站立的坚固顶面，使用原版 `EvokerFangs` 与 owner；Brain 不修改位置、延迟或数量。
- **召唤恼鬼**（`EvokerSummonSpellGoal`）：`vexCountTargeting` 为 `TargetingConditions.forNonCombat().range(16.0).ignoreLineOfSight().ignoreInvisibilityTesting()`，并配合 `inflate(16.0)` 的包围盒统计恼鬼；每次生成 3 只 `Vex`，位置为自身 `blockPosition` 随机偏移 `-2..+2`（X/Z）、Y +1；调用 `finalizeSpawn(MOB_SUMMONED)`、`setOwner(evoker)`、`setBoundOrigin(blockpos)`、`setLimitedLife(20 * (30 + random.nextInt(90)))`，有队伍时加入唤魔者队伍，并使用 `addFreshEntityWithPassengers`。
- **羊变红**（`EvokerWololoSpellGoal`）：只选择 `inflate(16.0, 4.0, 16.0)` 内的蓝色羊（`TargetingConditions.forNonCombat().range(16.0)` + 颜色谓词），随机选一只；`canContinueToUse` 要求 `wololoTarget != null && attackWarmupDelay > 0`；`stop` 清空 `wololoTarget`；施法时若羊存活则 `setColor(DyeColor.RED)`。
- 法术准备音效为 `EVOKER_PREPARE_ATTACK`/`EVOKER_PREPARE_SUMMON`/`EVOKER_PREPARE_WOLOLO`；施法音效为 `EVOKER_CAST_SPELL`。

### 2.5 实体回调

- `Evoker` 不覆写 `aiStep`；`applyRaidBuffs` 为空。
- `Raider.aiStep`：当 `canJoinRaid()` 且没有当前袭击时，每 20 game tick 尝试加入附近 active raid；目标为玩家或铁傀儡时把 `noActionTime` 清零。`Raider.finalizeSpawn` 设置 `canJoinRaid`（仅自然生成的 `WITCH` 为 false；唤魔者不受此排除）。`Raider.hurtServer` 在 active raid 时更新 bossbar。这些都独立于 Goal Flag，接管后仍会执行。
- `Raider.die` 负责队长移除与袭击移除；`Raider.pickUpItem` 处理不祥旗帜拾取与队长设置。Brain 不改写这些状态。

## 3. 优化内容

### 3.1 通用前置条件

唤魔者档案只在以下条件同时成立时接管：

- 类型为 `evoker`，存活，非 noAI，非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘（袭击波次中由劫掠兽骑乘的唤魔者不接管）；
- 目标存在且合法（`getTarget()` 非空且存活；只读，由原版目标选择产生）；
- 无目标时不进入本 Brain；村庄内由 [袭击方案](../events/raid.md) 的共享穿村 Goal 负责支援跟随，村外由原版 `PathfindToRaidGoal` 负责；
- 以下原版袭击/巡逻移动 Goal 均未运行：`ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal`；它们停止后再按条件接管；
- 处于完整细节层或降级细节层，且法术驱动已通过机制验收。

无目标、目标失效或上述条件不成立时 Brain 释放；村内 active raid 由 [共享穿村 Goal](../events/raid.md) 负责支援跟随，非袭击由原版接管。释放不修改任何法术状态。

### 3.2 移动与站位

- **Core**：水域/熔岩/危险方块的生存移动；浮水与游泳复现 `FloatGoal`（JUMP Flag），在施法期间也保持生效。
- **Chase/Position**：使用原版 `PathNavigation`（Native 后端）接近有利施法位置、绕障与保持站位；不分配战斗角色，进入小队支援站位；使用自己的原版目标，不共享目标。
- 普通接近不得进入无可返回路线的区域；目标在不可返回区域时按 [袭击方案](../events/raid.md) 第 4 节处理（边缘射程优先，边缘打不到再允许进入）。
- **施法锁定**：当 `spellCastingTickCount > 0` 时，按原版 `SpellcasterCastingSpellGoal` 的 `start` 语义停止 `PathNavigation` 水平移动并注视目标，Brain 不提交水平移动；施法姿态结束后恢复。Core 的浮水/游泳不受此锁定影响。
- **ProfileAvoidance**：等价复现 `AvoidEntityGoal`：
  - `Player`：检测半径 8 格（包围盒 `inflate(8, 3, 8)`、`TargetingConditions` 距离 8），逃跑点由 `DefaultRandomPos.getPosAway(mob, 16, 7, avoidPos)` 生成，行走速度 0.6，目标在 7 格内时（`distanceToSqr < 49.0`）切换到冲刺速度 1.0；
  - `Creaking`：同样参数与流程。
- **Look**：施法期间严格按 `EvokerCastingSpellGoal` 注视 `getTarget()`，无目标时注视 `getWololoTarget()`，角度使用原版 `getMaxHeadYRot()`/`getMaxHeadXRot()`；Brain 不抢施法视线。非施法期间战斗视线由 Brain 独占，但不得改变施法注视规则。
- Boids 可用于小队分离/聚合/支援队形，不作为第二寻路器、不承担侧翼、不改目标、不能单独把人推入无可返回区域；不启用 Retreat、战斗角色或目标共享。

### 3.3 法术驱动（`SpellCastingDriver`）

- **保留原版 UseSpell Goal**：三个无 Flag 的 `SpellcasterUseSpellGoal` 子类继续运行；`spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell` 由原版字段维护。Brain/驱动不得写入、清零或重置这些字段，也不得复制 `performSpellCasting()`；否则会出现二次施法或提前施法。
- **补回被停掉的 CastingSpell Goal 行为**（禁用 MOVE/LOOK 会让 `EvokerCastingSpellGoal` 被 `stop()`）：
  - 接管瞬间若 `spellCastingTickCount > 0`，`stop()` 已把同步法术 ID 清为 NONE；驱动按 `getCurrentSpell()` 重新调用 `setIsCastingSpell(...)`，恢复客户端法术同步、粒子和手臂姿态。
  - 施法期间每 tick：停止 `PathNavigation` 水平移动；注视 `getTarget()`，无目标时注视 `getWololoTarget()`；角度同原版。
  - `spellCastingTickCount` 归零时调用 `setIsCastingSpell(NONE)`，与 `SpellcasterCastingSpellGoal.stop()` 等价。
  - 驱动只复现上述被停掉的行为，不执行法术效果、不播放准备/施法音效、不修改计时。
- **释放**：原版 `EvokerCastingSpellGoal` 重新接管视觉、注视与清除；该 Goal 的 `canUse` 会按 `spellCastingTickCount > 0` 自动恢复。释放时必须保留 `spellCastingTickCount`、`nextAttackTickCount`、`currentSpell` 与正在进行的预热状态。
- 法术状态枚举（`SpellcasterIllager.IllagerSpell`）与 `spellCastingTickCount` 通过唤魔者专用驱动的最小访问器读取（受保护/包内字段），不把法术类型硬编码到通用核心。

### 3.4 目标与事件

- 只读 `getTarget()` 与 `getWololoTarget()`；不调用 `setTarget` 新增目标或传播目标；不改变 `HurtByTargetGoal` 警报。
- 可在 [袭击方案](../events/raid.md) 的共享小队中承担支援站位/跟随，但不获得战斗角色，也不改写成员自己的目标。
- 目标变化/消失/死亡时，原版 UseSpell Goal 的 `canUse`/`canContinueToUse` 按原语义结束预热；`spellCastingTickCount` 仍按原版递减，不由 Brain 提前清零。
- 保留袭击加入/离开、队长旗帜拾取与继承、bossbar 更新、庆祝与巡逻；这些 Goal 运行时不接管唤魔者。
- 不创建或晋升首领；唤魔者是否成为袭击队长完全由原版拾旗/继承决定，Brain 不写 `patrolLeader`、旗帜或队长标记。

### 3.5 不接管的状态

- 骑乘/被骑乘（例如袭击中骑在劫掠兽上的唤魔者）、被拴住、noAI、死亡/移除、离开细节层：普通档案立即释放；骑乘组合由 [组合怪物](../composite/composite-mobs.md) 的修复规则处理（骑手只保留攻击/施法，不移动坐骑）。
- 无目标时：若处于 active raid 且在村庄内，由袭击共享穿村 Goal 负责支援跟随；非袭击或无共享小队关系时，随机游走、看向玩家、巡逻、前往袭击、庆祝仍保持原版。
- 正在运行的袭击/巡逻移动 Goal：不接管（见 3.1）。

## 4. 保留项

- 原版 `targetSelector` 的目标选择、换目标、受击同类警报与 300 tick unseen memory；`AbstractIllager` 的幼年村民排除。
- 三个法术的预热、施法 tick、间隔、准备/施法音效、尖牙与恼鬼效果、羊变色；恼鬼 owner、bound origin、有限寿命、队伍加入。
- `spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell` 与同步法术 ID；`getArmPose` 的姿态来源。
- `SpellcasterCastingSpellGoal` 的停导航、注视目标/羊与停止时清除同步法术 ID。
- 避玩家 8 格与避 `Creaking` 8 格（行走 0.6、7 格内冲刺 1.0）。
- 袭击加入/离开、队长旗帜拾取与继承、bossbar、庆祝、巡逻、前往袭击、村庄穿行。
- 属性、经验（10）、掉落、生成（含袭击波次）、装备与恼鬼友方关系。
- 目标选择、受击警报与目标传播均按原版；Brain 不新增目标。

## 5. 禁止项

- 不删除、替换或停用三个 `SpellcasterUseSpellGoal` 子类；不复制 `performSpellCasting()` 或准备/施法音效。
- 不写、不清零、不重置 `spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell`；不缩短或提前任何法术计时。
- 不改变法术类型、尖牙伤害/延迟/位置/数量、恼鬼数量/寿命/归属/队伍、羊变色概率/颜色与目标条件。
- 不改变 `targetSelector` 与 `HurtByTargetGoal` 警报；不新增目标、不传播目标、不把队长目标写给其他实体。
- 不分配战斗角色、不共享目标、不做目标传播；可参与袭击小队共享移动、支援站位和 Boids 支援队形，但不承担 `FLANK`；不启用 Retreat 或攻击节奏控制；不把唤魔者塞进弩/近战/长矛档案。
- 施法期间不叠加水平导航移动；不把法术预热的折半规则改成其他值；不合并预热与施法姿态计时。
- 释放时不清除施法状态、不停止正在进行的预热/施法；不留下旧宿主、旧路径或旧驱动状态。
- 不创建或晋升首领；不改变袭击波次、旗帜继承、掉落、装备、属性、生成。
- 不把实体类型、法术类型或事件名硬编码进 Brain/寻路/团队核心；差异通过档案、Provider 与专用驱动表达。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 施法姿态/注视/同步 | `SpellcasterCastingSpellGoal`（MOVE, LOOK） | `SpellCastingDriver` 复现停导航、注视 target/wololo、结束时清同步 ID；接管时恢复 `currentSpell` 同步 | 手臂姿态、粒子、法术同步与清除时机一致 |
| 法术预热/施法 tick/间隔 | `SpellcasterUseSpellGoal`（无 Flag） | 保留运行，不接管计时与执行 | 预热折半、施法 tick、间隔与音效一致 |
| 尖牙 | `EvokerAttackSpellGoal` | 保留；Brain 不改位置/延迟/数量 | 距离 < 3 时 5+8，否则 16；预热 0/3 与 0–15 |
| 召唤恼鬼 | `EvokerSummonSpellGoal` | 保留 | 16 格计数、3 只、owner/bound origin/寿命/队伍 |
| 羊变红 | `EvokerWololoSpellGoal` | 保留 | 蓝羊范围、RED、wololo 目标清理 |
| 避让 | `AvoidEntityGoal`（Player/Creaking） | ProfileAvoidance | 8 格、0.6/1.0、7 格内冲刺 |
| 目标选择 | `targetSelector` | 保留 | 受击同类警报、玩家/村民/铁傀儡、300 tick、幼年村民排除 |
| 浮水/游泳 | `FloatGoal`（JUMP） | Core 复现 | 水中不溺水；施法期间仍生效 |
| 游走/视线 | `RandomStrollGoal`/`LookAtPlayerGoal` | Brain 无目标时释放；村内 active raid 由共享穿村 Goal 负责 | 非袭击无目标行为不变；袭击小队跟随生效 |
| 袭击/巡逻移动 | `ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal` | 运行时不接管；停止后按条件接管 | 拾旗/队长/前往袭击/村庄/庆祝/巡逻不变 |
| 共享穿村路线与支援跟随 | 原版无目标随机穿村；MobMind 共享路线 + 独立 MOVE Goal | 本 Brain 无目标时不接管；村内由袭击方案跟随，村外保留原版；有目标时进入支援站位 | 无目标仍跟随；不改目标；不阻塞旗帜/招募/庆典 |
| Boids 支援队形 | 原版无；`MovementOverlay` | 仅做分离/聚合/对齐，有限转向，不替代路径 | 不脱离小队；不卡门/不进入陷阱；不承担 `FLANK` |
| 袭击加入与 bossbar | `Raider.aiStep`/`Raider.hurtServer` | 保留 | 加入/离开、血条更新 |
| 恼鬼 owner/目标 | `Evoker.considersEntityAsAlly`/`Vex` | 保留 | 与 [vex.md](vex.md) 一起验证目标复制不被破坏 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 属性 | 速度 0.5 / follow range 12 / 生命 24 | 原版 `Evoker.createAttributes` |
| 避让半径/速度 | 8 格 / 0.6 行走 / 1.0 冲刺（7 格内） | 玩家与 `Creaking` 同参数；逃跑点 `getPosAway(16, 7)` |
| 法术预热 | 20 / 20 / 40（实际 10 / 10 / 20） | 尖牙 / 恼鬼 / 羊；`adjustedTickDelay` 折半向上取整 |
| 施法 tick | 40 / 100 / 60 | `getCastingTime()`；不折半 |
| 法术间隔 | 100 / 340 / 140 | `nextAttackTickCount = tickCount + getCastingInterval()` |
| 恼鬼计数条件 | 16 格内 `nextInt(8) + 1 > count` | `TargetingConditions` 16 格、忽略视线与隐身测试、包围盒 `inflate(16)` |
| 恼鬼数量 | 3 只 | 每次施法；偏移 `-2..+2`、Y +1 |
| 恼鬼寿命 | 600–2380 tick | `20 * (30 + random.nextInt(90))` |
| 羊范围 | `inflate(16, 4, 16)` | 仅蓝羊；变红 |
| 尖牙近距阈值 | 距离平方 < 9.0 | 5+8 或 16 的分支 |
| 激活半径 | 16 / 32 / 32+滞回 | 完整/降级/释放 |
| 施法期间导航 | 停止 | Brain 不叠加水平移动 |
| 战斗角色 / 侧翼 / 目标共享 / Retreat | 关闭 | 支援移动可参与；无战斗角色、无 `FLANK`、无目标共享 |
| Boids | 队形/间距 | 仅在小队关系中启用；不由 Boids 决定目标或进入区域 |

## 8. 验收

- 三个法术的预热（10/10/20）、施法 tick（40/100/60）、间隔（100/340/140）与音效和同场景原版一致；不提前、不重复。
- 尖牙在 3 格内生成 5+8 个（预热 0/3）、3 格外生成 16 个（预热 0–15）；位置、owner、伤害与原版一致。
- 恼鬼的 16 格数量条件、3 只生成、owner、bound origin、600–2380 tick 寿命、队伍加入与目标规则不变；与 [vex.md](vex.md) 的 owner/目标复制一起通过。
- 蓝羊范围、随机选择、变红与 `EventHooks.canEntityGrief` 门控不变。
- 接管瞬间正在施法的唤魔者：客户端法术同步/粒子、手臂姿态、准备/施法音效不丢失；`spellCastingTickCount` 按 tick 递减，`nextAttackTickCount` 不被清/改，`attackWarmupDelay` 不重置。
- 施法期间停止水平导航并注视 target（无 target 时 wololo target）；Core 浮水/游泳仍生效；施法结束后恢复移动；Brain 不叠加水平移动。
- 有目标的唤魔者按自身目标留在小队支援站位；无目标时由袭击共享移动 Goal 跟随，不进入 Brain；不共享目标、不分配战斗角色；`Retreat` 关闭。
- 目标选择：受击警报只同步给同具体类唤魔者；玩家（视线，300 tick）、村民（无视线，300 tick）、铁傀儡（无视线）与幼年村民排除保持原版；Brain 不调用 `setTarget` 发起新选择。
- 避玩家/避 `Creaking` 的 8 格触发、逃跑点、0.6/1.0 速度与 7 格内冲刺保持原版。
- 袭击/巡逻移动 Goal 运行时不接管；拾旗/队长/前往袭击/村庄穿行/庆祝/巡逻与 `Raider.aiStep` 加入袭击、bossbar 无回归；不出现战斗角色、共享目标、目标传播、`FLANK` 或首领创建；共享移动与 Boids 队形按袭击方案执行。
- 骑乘劫掠兽的唤魔者、被拴住/死亡/离开细节层的唤魔者立即释放；释放不清法术状态、不留下旧宿主/旧路径。
- 无目标时 Brain 释放；在 active raid 村庄内由共享穿村 Goal 负责支援跟随；非袭击时随机游走与看向玩家行为不变。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.illager.Evoker`（`EvokerCastingSpellGoal`、`EvokerSummonSpellGoal`、`EvokerAttackSpellGoal`、`EvokerWololoSpellGoal`）、`SpellcasterIllager`（`SpellcasterCastingSpellGoal`、`SpellcasterUseSpellGoal`）、`AbstractIllager`、`Raider`、`PatrollingMonster`、`Vex`、`EvokerFangs`、`AvoidEntityGoal`、`RandomStrollGoal`、`LookAtPlayerGoal`、`HurtByTargetGoal`、`GoalSelector`。
- Wiki（交叉核对，行为以源码为准）：[Evoker](https://minecraft.wiki/w/Evoker)、[Raid](https://minecraft.wiki/w/Raid)、[Vex](https://minecraft.wiki/w/Vex)。
