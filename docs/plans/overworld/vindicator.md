# 卫道士优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | 非 Johnny `vindicator`；有目标、非巡逻的近战接管；袭击中的开门/破门与组织协同 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md)、[巡逻](../events/patrol.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

卫道士是**原版近战精英**，同时是袭击中的开门/破门单位。MobMind 只优化追击、站位与袭击小队中的角色；不改变斧的伤害、攻击距离、攻击节奏、盾牌禁用、破门时间、开门逻辑或 Johnny 行为。

- 非 Johnny 的卫道士可按个体近战档案接管：有合法目标、不在非袭击巡逻上下文、主手为空或斧（`AxeItem`）；其他主手物品释放回原版。非袭击的林地府邸个体也在满足条件时接管。
- Johnny 保持原版，不接管、不分配角色。
- 袭击中：Brain 在成员有自身目标并进入共享小队的条件下分配 `PRESSURE`/`FLANK`；不要求共同目标。无队长（或队长不存活）时 Brain 释放回原版，让原版旗帜继承运行；有队长但没有角色时仍可个体战斗。
- 袭击中的门行为保持原版：Brain 在袭击木门/铜门上下文释放回原版，由 `VindicatorBreakDoorGoal` 与 `RaiderOpenDoorGoal` 按原优先级竞争；Brain 不另设破门驱动，也不删除原版这两个 Goal。普通/困难下仍可能破门，简单难度不破门。
- 保留近战攻击、躲避 Creaking、门相关机制、队长继承、目标选择与受击警报；巡逻保持原版，不把巡逻队长当袭击指挥官。
- Boids 可用于小队队形、间距和 `FLANK` 的有限侧向偏置；不能替代寻路或独自把人推入不可返回区域；不启用 Retreat。
- 不改变目标选择与传播，Brain 不通过 `setTarget` 共享目标。

## 2. 原版机制与约束（源码核对）

Flag 守护、完整 tick 边界、目标快照/恢复、冷却重置、PathService/ControlBus 与 worker 访问约束按 [怪物 AI 架构](../../architecture/mob-ai.md)。

### 2.1 Goal 清单

`Vindicator.registerGoals()` 先调用 `super.registerGoals()`（`PatrollingMonster` 与 `Raider` 注册巡逻、旗帜、袭击、庆典等 Goal），再加入自身 Goal。

| 优先级/来源 | Goal | Flag | 接管后是否受影响 | 说明 |
| --- | --- | --- | --- | --- |
| goal 0 | `FloatGoal` | JUMP | 会停 | Core/Water 必须覆盖 |
| goal 1（Raider） | `ObtainRaidLeaderBannerGoal` | MOVE | 会停 | 无队长时寻路拾取不祥旗帜；无队长时释放回原版 |
| goal 1 | `AvoidEntityGoal<>(Creaking, 8.0F, 1.0, 1.2)` | MOVE | 会停 | 8 格内避开 Creaking |
| goal 2 | `VindicatorBreakDoorGoal` | MOVE | 门上下文释放回原版后恢复运行 | 子类显式设置 MOVE；仅 active raid、普通/困难、`random.nextInt(reducedTickDelay(10)) == 0`（1/5）检查、`max(240, 6) = 240` tick；Brain 不复制其进度 |
| goal 3（Raider） | `PathfindToRaidGoal` | MOVE | 会停 | 前往袭击；无目标/无队长时释放回原版 |
| goal 3 | `AbstractIllager.RaiderOpenDoorGoal` | 无 | 不受 Flag 影响 | 仅 active raid；基于导航路径与水平碰撞判断木门并按 `OpenDoorGoal(closeDoor=false)` 开门，不驱动移动 |
| goal 4（PatrollingMonster） | `LongDistancePatrolGoal` | MOVE | 会停 | 巡逻点共享与巡逻移动；巡逻不接管 |
| goal 4 | `Raider.HoldGroundAttackGoal(this, 10.0F)` | MOVE, LOOK | 会停 | 非袭击、正在巡逻、有目标、未 aggressive、最后受击者不是玩家时，向 8 格内 `Raider` 同步目标；巡逻不接管 |
| goal 4（Raider） | `RaiderMoveThroughVillageGoal` | MOVE | 会停 | 袭击中向村庄 POI 移动；无目标/无队长时释放回原版 |
| goal 5（Raider） | `RaiderCelebration` | MOVE | 会停 | 袭击失败庆典；无目标时释放回原版 |
| goal 5 | `MeleeAttackGoal(this, 1.0, false)` | MOVE, LOOK | 会停 | 近战；20 tick 间隔；未看到目标时不重算路径（`followingTargetEvenIfNotSeen=false`） |
| goal 8 | `RandomStrollGoal(0.6)` | MOVE | 会停 | 无目标游走；无目标时释放回原版 |
| goal 9 | `LookAtPlayerGoal(Player.class, 3.0F, 1.0F)` | LOOK | 会停 | 氛围视线；无目标时释放 |
| goal 10 | `LookAtPlayerGoal(Mob.class, 8.0F)` | LOOK | 会停 | 氛围视线；无目标时释放 |
| target 1 | `HurtByTargetGoal(this, Raider.class).setAlertOthers()` | TARGET | 保留 | 受击后选攻击者；`Raider.class` 是被忽略的受击来源，`setAlertOthers()` 没有排除参数，警报附近**同具体类**（`getClass()`，卫道士只警报卫道士），水平范围 follow range、垂直 ±10 |
| target 2 | `NearestAttackableTargetGoal<Player>(..., true)` | TARGET | 保留 | 需要视线 |
| target 3 | `NearestAttackableTargetGoal<AbstractVillager>(..., true)` | TARGET | 保留 | 需要视线；`AbstractIllager.canAttack` 排除幼年村民 |
| target 3 | `NearestAttackableTargetGoal<IronGolem>(..., true)` | TARGET | 保留 | 需要视线 |
| target 4 | `VindicatorJohnnyAttackGoal` | TARGET | 保留 | 仅 `isJohnny` 时启用，攻击所有 `attackable()` 的 `LivingEntity`；需要视线与可达 |

### 2.2 门相关行为

- `VindicatorBreakDoorGoal`：继承 `BreakDoorGoal`，构造参数为 `(this, 6, DOOR_BREAKING_PREDICATE)`，`getDoorBreakTime()` 取 `max(240, 6) = 240 tick`；`DOOR_BREAKING_PREDICATE` 只接受普通或困难；`canUse` 要求 `hasActiveRaid()`、`random.nextInt(reducedTickDelay(10)) == 0`（`reducedTickDelay(10) = 5`，每次检查约 1/5）且原版 `BreakDoorGoal` 条件成立；`canContinueToUse` 要求 `hasActiveRaid()` 且父类继续成立；`start` 会把 `noActionTime` 置 0。子类显式 `setFlags(EnumSet.of(Goal.Flag.MOVE))`；基类 `BreakDoorGoal`/`DoorInteractGoal` 本身没有 Flag。
- 基类 `BreakDoorGoal.canUse` 依赖 `DoorInteractGoal.canUse`：地面导航、`horizontalCollision`、当前导航路径未结束，以及路径接下来两个节点范围内（距离平方 ≤ 2.25）或自身头顶上方的木门/铜门（`DoorBlock.isWoodenDoor` 按 `canOpenByHand` 判定，因此包含铜门）；还要求 `CommonHooks.canEntityDestroy`、门未打开与难度谓词。破坏进度在 `tick` 中递增，音效/挥手以 1/20 概率触发，进度按 `breakTime / 240 * 10` 更新，`breakTime == 240` 时调用 `removeBlock` 并发送门破坏事件。
- `RaiderOpenDoorGoal`：`AbstractIllager.RaiderOpenDoorGoal` 继承 `OpenDoorGoal`，构造为 `super(raider, false)`，`canUse` 额外要求 `hasActiveRaid()`；它没有 Flag，靠**当前导航路径**与 `horizontalCollision` 判断门，`start` 开门、`stop` 关门，不驱动移动。
- `Vindicator.customServerAiStep`：非 noAI 且使用地面导航时，每 tick 设置 `navigation.setCanOpenDoors(level.isRaided(blockPosition()))`。该开关不受 Flag 控制，在 AI/Goal 之后执行，影响寻路能否经过门；Brain 的路径必须尊重它。
- `finalizeSpawn` 一开始会 `setCanOpenDoors(true)`，但随后的 `customServerAiStep` 会在非袭击位置把它设回 false；不能只看生成后的值。

### 2.3 近战与 Johnny

- `MeleeAttackGoal(this, 1.0, false)`：速度修正 1.0；`followingTargetEvenIfNotSeen=false`；攻击间隔 `adjustedTickDelay(20) = 20`（`requiresUpdateEveryTick=true`，不折半）；`canPerformAttack` 要求冷却结束、`isWithinMeleeAttackRange` 与视线；命中调用 `swing(MAIN_HAND)` 与 `doHurtTarget`。
- `MeleeAttackGoal.start` 设置 aggressive、启动路径并把攻击冷却清零；`stop` 在目标不是创造/旁观玩家时清空目标，然后 `setAggressive(false)` 并停止导航。**接管时旧 Goal 的 `stop()` 会清目标并停导航**。
- `Vindicator` 属性：移动速度 0.35、follow range 12、生命 24、攻击伤害 5。`populateDefaultEquipmentSlots` 只在 `getCurrentRaid() == null` 时给铁斧；袭击 `applyRaidBuffs` 给铁斧并可能附魔。`doHurtTarget` 保留斧的盾牌禁用、伤害与音效。
- Johnny：`isJohnny` 由名字等于 `"Johnny"` 的 `setCustomName` 或读档时的 `Johnny` NBT 标签设置；`VindicatorJohnnyAttackGoal` 只在 `isJohnny` 时可用，目标选择器优先级 4，目标是任意 `attackable()` 的 `LivingEntity`，需要视线与可达。`isJohnny` 是包内字段，没有 public getter，判定需要集中登记的只读窄访问器。

### 2.4 袭击与巡逻

- 袭击：`Raid.getLeader(wave)` 是波次队长的权威来源；`Raid.setLeader` 同时设置不祥旗帜与掉落率；`Raider.die` 在 `isPatrolLeader()` 时移除该波队长；`Raider.pickUpItem` + `ObtainRaidLeaderBannerGoal` 完成旗帜继承。详见 [raid.md](../events/raid.md)。
- 袭击中的 `HoldGroundAttackGoal` 不运行（`getCurrentRaid() != null`）；受击警报仍由 targetSelector 提供。
- 巡逻：`PatrollingMonster.LongDistancePatrolGoal`（goal 4，MOVE；速度 0.7、队长 0.595）实现巡逻点广播、16 格同伴范围与 200 tick 失败冷却；`HoldGroundAttackGoal` 实现目标同步。自然巡逻只生成掠夺者；卫道士可通过 `canJoinPatrol` 与邻近队长被纳入巡逻目标同步（`setPatrolTarget` 会把 `patrolling` 置真），因此仍可能处于 `isPatrolling` 状态；袭击中按 active raid 优先处理。`PatrollingMonster.isPatrolling()` 是 protected。
- `Raider.aiStep` 每 20 tick 尝试加入附近袭击；这是非 Goal 回调，不受 Flag 影响。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `vindicator`，非 Johnny（通过集中登记的只读窄访问器读取 `isJohnny`；为真则释放）；
- 存活，非 noAI，非骑乘/被骑乘（袭击中的劫掠兽骑手等骑乘状态由 [组合怪物](../composite/composite-mobs.md) 处理，普通档案不接管），未被拴住，使用地面导航；
- 有合法目标（由原版目标选择器产生）；
- 有目标时才进入本 Brain；村庄内无目标移动由 [袭击方案](../events/raid.md) 的共享穿村 Goal 负责，村外由原版 `PathfindToRaidGoal` 负责；
- **不处于非袭击巡逻上下文**：通过集中登记的只读窄访问器读取 `isPatrolling()` 且不在 active raid；非袭击巡逻中的卫道士保持原版，active raid 时按袭击上下文优先处理（见 [袭击](../events/raid.md)、[巡逻](../events/patrol.md)）；
- 若处于袭击：该波次存在存活的 `Raid.getLeader(wave)`；无队长或队长不存活则释放回原版，让原版旗帜继承运行；
- 不在袭击门上下文：袭击 active、`horizontalCollision`、导航路径到达木门/铜门或头顶有门时释放回原版，由原版开门/破门 Goal 竞争；
- 主手为空或 `AxeItem`（斧类）；剑、弓、弩等其他主手物品释放回原版；攻击始终使用原版 `doHurtTarget`；
- 处于完整或降级细节层，激活半径与活跃上限按架构；
- 非袭击、非巡逻的个体（如林地府邸）在满足上述条件时接管。
- 释放：目标消失、进入非袭击巡逻上下文、进入袭击门上下文、袭击结束或无队长、Johnny 标记出现、离开细节层、死亡/转换/骑乘、被拴住、配置关闭、异常（骑乘组合修复见 [组合怪物](../composite/composite-mobs.md)）。

### 3.2 Brain 行为

- **Core**：水/熔岩/危险方块、视线、ProfileAvoidance（Creaking 8 格）。
- **Chase / DIRECT 或角色约束**：
  - 使用 Native 路径跟随；近战接近按原版语义；
  - 未看到目标时不重算路径（`followingTargetEvenIfNotSeen=false`，只走完已开始的路径）；
  - 普通接近不得进入无可返回路线的区域；目标在不可返回区域时按 [袭击方案](../events/raid.md) 第 4 节处理（边缘射程优先，边缘打不到再允许进入）；
  - 袭击战斗角色：`PRESSURE`/`FLANK`；`FLANK` 由 Boids 侧向偏置或经过安全验证的侧翼位置实现，不使用未校验的绝对侧向坐标；
  - 不做无授权的包抄；不共享目标；不把队长目标写给成员。
- **Attack（MeleeDriver 等价原版 `MeleeAttackGoal`）**：
  - 20 tick 间隔、近战距离、视线；使用原版 `doHurtTarget` 与挥击，保留斧的盾牌禁用、伤害与音效；
  - 接管时若正在攻击/冷却，取消并按完整 20 tick 重新计时，不能提前攻击；
  - `MeleeAttackGoal.stop()` 清目标（创造/旁观玩家除外）、置 aggressive 为 false、停导航的副作用，按架构做目标快照/恢复与保守冷却重置；不覆盖目标选择器刚选出的新目标。
- **门**：
  - `VindicatorBreakDoorGoal` 与 `RaiderOpenDoorGoal` 都保留；Brain 不自行复制任一 Goal，见 3.3；
  - 原版破门 Goal 启动时会抢占 MOVE 并让当前 `MeleeAttackGoal.stop()` 清空导航，使无 Flag 的 `RaiderOpenDoorGoal` 无法启动；1/5 检查失败时则开门 Goal 先启动；
  - Brain 在袭击门上下文（袭击激活、水平碰撞、导航路径到达木门/铜门或头顶有门）释放回原版，恢复上述原版竞争；离开门上下文后重新接管；
  - 尊重 `customServerAiStep` 的 `navigation.canOpenDoors = isRaided(...)` 设置；不因 Brain 常开。
- **目标**：只读 `getTarget()`；目标变化时取消路径/攻击/角色。
- **袭击协同**：见 [raid.md](../events/raid.md)；角色只改 Tactic，不改目标；无角色时仍可个体战斗。
- **受击警报**：targetSelector 保留；`HurtByTargetGoal` 警报附近同具体类卫道士。
- **不接管巡逻**：保持原版巡逻点同步和 `HoldGroundAttackGoal`。

### 3.3 破门与开门的保留方式（袭击门上下文释放）

- 原版条件：`VindicatorBreakDoorGoal` 仅在 `hasActiveRaid()`、普通或困难、`random.nextInt(reducedTickDelay(10)) == 0`（1/5）且 `BreakDoorGoal` 条件成立时启动；`BreakDoorGoal` 的 240 tick、破坏进度、音效/事件/移除和 `DoorBlock.isWoodenDoor` 门判定全部保持原版。`RaiderOpenDoorGoal` 无 Flag，袭击中按导航路径和水平碰撞打开门。
- 原版竞争：破门 Goal 带 MOVE。启动时它接管 MOVE，原 MOVE 持有者（战斗中的 `MeleeAttackGoal`）被 `stop()`，后者调用 `navigation.stop()` 清空路径，导致依赖路径的无 Flag 开门 Goal 当 tick 无法启动；若 1/5 检查失败，开门 Goal 启动并开门。
- Brain 处理：`MOVE/LOOK` 被禁用后，原 `MeleeAttackGoal` 不再运行；如果 Brain 自己维护破门进度，无 Flag 的 `RaiderOpenDoorGoal` 会在 goal 更新阶段先于 Brain 宿主执行，并持续开门，破门便永远无法累积进度。因此 Brain 不注册自己的破门驱动，而是在实际袭击门上下文释放回原版（`isInRaidDoorContext` 复现 `DoorInteractGoal.canUse` 的门/路径/水平碰撞判断）。
- 释放后两个原版 Goal 重新竞争：普通/困难下可能按 1/5 成功破门，也可能先开门；简单难度和非袭击场景不破门。Brain 不修改袭击条件、难度谓词、门类型、1/5 概率、240 tick 或 `navigation.canOpenDoors`。

### 3.4 Johnny 与巡逻

- Johnny：保持原版目标选择/攻击行为；不进入 Brain，不分配角色，不修改 `VindicatorJohnnyAttackGoal`。
- 巡逻：保持原版；`LongDistancePatrolGoal` 的巡逻点同步、`HoldGroundAttackGoal` 的目标同步与速度差异都由原版处理；不把巡逻队长当袭击指挥官。
- 非袭击、非巡逻的林地府邸个体可按 3.1 接管，不使用袭击角色层。

## 4. 保留项

- 原版 `targetSelector` 的目标选择、换目标、受击警报与 Johnny 目标；`HurtByTargetGoal` 的同类警报（按原版范围与条件）。
- `MeleeAttackGoal(1.0, false)` 的 20 tick 间隔、1.0 速度、近战距离与视线要求、`doHurtTarget`、斧的盾牌禁用、挥击/音效。
- 属性（速度 0.35、follow range 12、生命 24、攻击伤害 5）、装备/附魔、掉落、生成。
- `VindicatorBreakDoorGoal` 的袭击条件、普通/困难、1/5 检查、240 tick、破坏进度/音效/事件；基类 `BreakDoorGoal` 的 240 tick 最小值。
- `RaiderOpenDoorGoal` 的无 Flag 运行、导航路径/碰撞依赖与开门逻辑；`customServerAiStep` 的 `isRaided` 导航开关；`finalizeSpawn` 的初始 `setCanOpenDoors(true)` 及其后的原版覆盖。
- 袭击队长与旗帜继承：`Raid.getLeader(wave)`、`Raider.isCaptain()`、`Raider.die`、`Raider.pickUpItem`、`ObtainRaidLeaderBannerGoal`。
- 袭击行军、找村民、庆典（`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`）与 `Raider.aiStep` 的袭击加入。
- 巡逻：`LongDistancePatrolGoal` 的巡逻点共享、16 格同伴、200 tick 失败冷却与速度差异；`HoldGroundAttackGoal` 的目标同步。
- 躲 Creaking、`FloatGoal`、`RandomStrollGoal`、`LookAtPlayerGoal` 的原有行为；无目标时释放回原版。
- Johnny 模式与其目标选择。

## 5. 禁止项

- 不把 Johnny 当普通卫道士接管、不分配角色、不删除或改写 `VindicatorJohnnyAttackGoal`。
- 不给无存活队长时的 Brain 分配战斗角色；不让队长替成员选目标；不要求成员共享目标，不把目标写入其他成员。
- 不把巡逻队长当袭击指挥官；非袭击巡逻中的卫道士不接管；不在非袭击巡逻上下文使用袭击角色层。
- 不改变近战伤害、攻击距离/冷却、斧的盾牌禁用、移动速度、装备附魔、掉落；不使用非原版攻击路径替代 `doHurtTarget`。
- 不改变破门的袭击条件、难度、1/5 检查、240 tick、门类型或开门逻辑；不在 Brain 内复制、改写或加速门 Goal；不在非袭击位置常开 `canOpenDoors`。
- 不在袭击门上下文用 Brain 直接控制替代原版门 Goal；门上下文释放回原版，让两个原版 Goal 保持原有优先级与 Flag 竞争。
- 不修改袭击队长身份、旗帜继承或 `Raid` 状态；不干预 `Raider.aiStep`、`Raider.die`、`Raider.pickUpItem`。
- 不给主手非斧/非空的个体（剑、弓、弩、其他模组武器等）做近战接管；不修改目标选择规则；不调用 `setTarget` 新增目标或传播目标。
- 不把 Boids 用作第二寻路器、目标传播或不安全的直接侧向坐标；不允许它单独进入无可返回区域；不启用 Retreat；Brain 不通过 `setTarget` 共享目标；不新增袭击小队/编队以外的目标共享。
- 不写 NBT、不做同步、不创建/晋升首领、不在 worker 访问世界/实体/注册表；不硬编码怪物类型到 Brain/寻路/团队核心。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 近战攻击 | `MeleeAttackGoal(1.0, false)` | MeleeDriver 等价复现；20 tick；未看到目标不重算路径 | 攻击节奏/伤害/距离/斧盾牌禁用一致；不更快 |
| 躲 Creaking | `AvoidEntityGoal` | ProfileAvoidance | 8 格内规避；速度 1.0/1.2 |
| 袭击破门 | `VindicatorBreakDoorGoal`（子类 MOVE Flag） | 门上下文释放回原版；仅袭击 + 普通/困难；1/5 检查；240 tick；Brain 不复制进度 | 与原版对照一致；不提前、不常开；不再被开门 Goal 永久压制 |
| 袭击开门 | `RaiderOpenDoorGoal`（无 Flag）+ `customServerAiStep` 的导航开关 | 保留原版 Goal；门上下文释放后与破门 Goal 竞争 | 袭击中能按原版开门/穿过门；普通/困难仍可能先破门 |
| 导航开门开关 | `customServerAiStep` | 保留；尊重 `isRaided` | 非袭击位置不常开 |
| 浮水 | `FloatGoal` | Core/Water | 不溺水 |
| 受击警报 | `HurtByTargetGoal` | 保留；同具体类 | 受击后附近同类警报仍触发 |
| 袭击队长继承 | `ObtainRaidLeaderBannerGoal` + `Raider.pickUpItem` | 无队长时释放；原版处理；新队长重新识别 | 原版继承正常 |
| 袭击行军/找村民/庆典 | `PathfindToRaidGoal` 等 | 无目标/无队长时释放 | 原版行为不变 |
| 巡逻 | `LongDistancePatrolGoal` / `HoldGroundAttackGoal` | 巡逻不接管 | 原版行为不变 |
| Johnny | `VindicatorJohnnyAttackGoal` | 不接管；targetSelector 保留 | 原版 Johnny 行为不变 |
| 目标选择 | targetSelector | 保留；不新增 | 玩家/村民/铁傀儡/幼年村民排除规则不变 |
| 攻击/释放状态 | `MeleeAttackGoal.stop()` | 目标快照/恢复；冷却重置 | 接管不丢目标、不提前攻击 |
| 主手武器 | 空手或 `AxeItem` 判据 | 空手或斧接管；其他物品释放 | 非斧武器不被接管 |
| 袭击小队/战斗角色 | 小队编队 + Brain 战斗角色（不要求共同目标） | 角色可用 `PRESSURE`/`FLANK`；`FLANK` 用 Boids 或安全侧翼路径 | 只缩小站位策略；不写目标；Boids 负责队形/侧翼偏转 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 近战攻击间隔 | 20 tick | 原版 `MeleeAttackGoal`；不可调低 |
| 近战速度修正 | 1.0 | 原版 |
| 属性 | 移动速度 0.35、follow range 12、生命 24、攻击伤害 5 | 原版 |
| 破门时间 | 240 tick（`max(240, 6)`） | 原版最小值；不可调低 |
| 破门难度 | 普通/困难 | 原版 `DOOR_BREAKING_PREDICATE` |
| 破门检查 | `random.nextInt(reducedTickDelay(10)) == 0`，即 1/5 | 原版 `VindicatorBreakDoorGoal`；不是 1/10 |
| 袭击开门导航开关 | `navigation.setCanOpenDoors(level.isRaided(blockPosition()))` | `customServerAiStep` 每 tick 设置，不受 Flag 控制 |
| 躲 Creaking | 8 格触发；<7 格 sprint 1.2；行走 1.0 | 原版 `AvoidEntityGoal` |
| 角色更新/最短保持 | 20 / 40 tick | 仅袭击组织协同 |
| 队伍上限 | 6 | 仅袭击组织协同 |
| Boids 侧翼/队形 | 档案开启 + 小队关系；强度/邻居上限按架构 | 有限转向；不替代导航；不直接进入无可返回区域 |
| 主手武器 | 空或 `AxeItem` | 其他主手物品释放回原版 |
| Johnny 识别 | `isJohnny`（名字 `"Johnny"` 或 NBT `"Johnny"`） | 集中登记的只读窄访问器 |
| 巡逻同伴/失败冷却 | 16 格 / 200 tick | 原版 `LongDistancePatrolGoal`；巡逻不接管 |
| 激活半径 | 16 / 32 / 32+滞回 | 完整/降级/释放，按架构 |

## 8. 验收

- 近战完整周期/伤害/距离/斧盾牌禁用与原版一致；接管中途不提前攻击。
- `MeleeAttackGoal.stop()` 清目标（创造/旁观玩家除外）后恢复既有目标（若仍合法且未被新目标替换）。
- 袭击中：普通/困难在门上下文释放回原版后按原版破门（1/5 检查，240 tick）；可能先开门；简单不破门；非袭击不破门；Brain 不改变门类型或概率。
- 袭击中开门：`RaiderOpenDoorGoal` 仍能按原版开门；`navigation.canOpenDoors` 按 `isRaided` 生效；非袭击位置不随 Brain 常开。
- Brain 不阻止破门 Goal 或开门 Goal；门上下文释放后两个原版 Goal 按原优先级竞争；不出现永久只开门、门被卡住或无法破门。
- 受击警报仍触发附近同类卫道士；不新增目标传播。
- 袭击有队长且成员有目标：角色可用 `PRESSURE`/`FLANK`；无队长时释放以允许原版旗帜继承；目标不同的成员仍可在同一共享小队中，按自身目标使用角色；无目标成员由袭击共享移动 Goal 负责。
- 巡逻中的卫道士保持原版，不被接管；巡逻队长不触发袭击角色层。
- Johnny 保持原版；不进入普通档案或角色层。
- 非袭击、非巡逻的林地府邸卫道士可按 3.1 接管；空手/斧可接管，其他主手物品释放。
- 释放无残留；躲 Creaking、浮水正常。
- 不改变袭击加入/离开、袭击队长身份、掉落与附魔；不写 NBT、不做同步。
- Boids 只用于小队队形和 `FLANK` 的有限侧向偏转，不出现 `setTarget` 目标共享；不启用 Retreat。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.illager.Vindicator`、`AbstractIllager`、`Raider`、`Raid`、`PatrollingMonster`、`MeleeAttackGoal`、`BreakDoorGoal`、`DoorInteractGoal`、`OpenDoorGoal`、`HoldGroundAttackGoal`、`HurtByTargetGoal`、`Goal`。
- Wiki（交叉核对，行为以源码为准）：[Vindicator](https://minecraft.wiki/w/Vindicator)、[卫道士（中文 Wiki，行为 → 袭击）](https://zh.minecraft.wiki/w/%E5%8D%AB%E9%81%93%E5%A3%AB#%E8%A2%AD%E5%87%BB_2)、[Raid](https://minecraft.wiki/w/Raid)、[Patrol](https://minecraft.wiki/w/Patrol)。
