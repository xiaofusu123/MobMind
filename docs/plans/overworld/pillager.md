# 掠夺者优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `pillager`；有目标、持弩、非巡逻的战斗接管，以及袭击小队中的战斗角色与编队 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md)、[巡逻](../events/patrol.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

掠夺者是原版**弩远程单位**，同时也是有原版组织行为的袭击成员。MobMind 不把它变成“没有队长就不会战斗”，也不把巡逻队长当袭击指挥官。

- 有合法目标、主手持 `PILLAGER_USABLE_CROSSBOWS` 标签内弩、且不在非袭击巡逻上下文的个体掠夺者（包括前哨站等袭击外个体）可进入战斗接管；与袭击重叠时按袭击上下文优先。
- 巡逻中的掠夺者保持原版：原版 `LongDistancePatrolGoal` 与 `HoldGroundAttackGoal` 已经实现巡逻移动/目标警报，MobMind 不重复实现。
- 袭击中在共享穿村移动与小队编队下参与战斗角色；角色只允许 `HOLD_RANGE`，不分配 `FLANK` 或 `PRESSURE`，不改目标。角色不再要求共同攻击目标；无队长（或队长不存活）时 Brain 仍释放回原版，让原版旗帜继承运行；有队长但没有角色时仍可个体战斗。
- 接管时必须保留：弩装填/射击/冷却、箭矢/烟花/药箭弹道、8 格攻击半径、受击警报、躲 Creaking、袭击队长旗帜继承与队长判断。
- 不接管巡逻行军/庆典等原版上下文；村庄内无目标时的共享穿村移动由 [袭击方案](../events/raid.md) 的独立 Goal 处理，不归本 Brain 档案接管。
- Boids 可作为小队内的有限队形与间距转向力（不含 `FLANK`，不改目标），不能独自把人推入不可返回区域；不启用 Retreat。
- 不改变目标选择与传播，Brain 不通过 `setTarget` 共享目标。

## 2. 原版机制与约束（源码核对）

Flag 守护、完整 tick 边界、目标快照/恢复、冷却重置、PathService/ControlBus 与 worker 访问约束按 [怪物 AI 架构](../../architecture/mob-ai.md)。

### 2.1 Goal 清单

`Pillager.registerGoals()` 先调用 `super.registerGoals()`（`PatrollingMonster` 与 `Raider` 注册巡逻、旗帜、袭击、庆典等 Goal），再加入自身 Goal。`PatrollingMonster.isPatrolling()` 是 protected，读取需集中登记的只读窄访问器。

| 优先级/来源 | Goal | Flag | 接管后是否受影响 | 说明 |
| --- | --- | --- | --- | --- |
| goal 0 | `FloatGoal` | JUMP | 会停 | Core/Water 必须覆盖 |
| goal 1（Raider） | `ObtainRaidLeaderBannerGoal` | MOVE | 会停 | 无队长时寻路拾取不祥旗帜；无队长时释放回原版，让原版继承运行 |
| goal 1 | `AvoidEntityGoal<>(Creaking, 8.0F, 1.0, 1.2)` | MOVE | 会停 | 8 格内避开 Creaking |
| goal 2 | `Raider.HoldGroundAttackGoal(this, 10.0F)` | MOVE, LOOK | 会停 | 仅当 `getCurrentRaid() == null`、正在巡逻、有目标、未 aggressive、最后受击者不是玩家时：停止导航并把 8 格内 `Raider` 的目标设为自身目标；巡逻不接管 |
| goal 3（Raider） | `PathfindToRaidGoal` | MOVE | 会停 | 村外前往袭击并招募；本 Brain 只在有目标时接管，村内无目标移动由袭击共享 Goal 处理 |
| goal 3 | `RangedCrossbowAttackGoal<>(this, 1.0, 8.0F)` | MOVE, LOOK | 会停 | 弩攻击；由 CrossbowDriver 等价复现 |
| goal 4（PatrollingMonster） | `LongDistancePatrolGoal` | MOVE | 会停 | 巡逻点共享与巡逻移动；巡逻不接管 |
| goal 4（Raider） | `RaiderMoveThroughVillageGoal` | MOVE | 会停 | 原版袭中随机穿村；Brain 无目标时不接管，村内共享路线由袭击方案的新 Goal 协调 |
| goal 5（Raider） | `RaiderCelebration` | MOVE | 会停 | 袭击失败庆典；无目标时释放回原版 |
| goal 8 | `RandomStrollGoal(0.6)` | MOVE | 会停 | 无目标游走；无目标时释放回原版 |
| goal 9 | `LookAtPlayerGoal(Player.class, 15.0F, 1.0F)` | LOOK | 会停 | 氛围视线；无目标时释放 |
| goal 10 | `LookAtPlayerGoal(Mob.class, 15.0F)` | LOOK | 会停 | 氛围视线；无目标时释放 |
| target 1 | `HurtByTargetGoal(this, Raider.class).setAlertOthers()` | TARGET | 保留 | 受击后选攻击者；`Raider.class` 是被忽略的受击来源，`setAlertOthers()` 没有排除参数，警报附近**同具体类**（`getClass()`，掠夺者只警报掠夺者），水平范围 follow range、垂直 ±10 |
| target 2 | `NearestAttackableTargetGoal<Player>(..., true)` | TARGET | 保留 | 需要视线 |
| target 3 | `NearestAttackableTargetGoal<AbstractVillager>(..., false)` | TARGET | 保留 | 不要求视线 |
| target 3 | `NearestAttackableTargetGoal<IronGolem>(..., true)` | TARGET | 保留 | 需要视线 |

`Raider` 的 `RaiderMoveThroughVillageGoal` 只在 `hasActiveRaid()`、未结束、有合适 POI 且目标为 null 时运行；`RaiderCelebration` 只在目标为 null 且袭击结果为失败时运行；`ObtainRaidLeaderBannerGoal` 在袭击中当前波次没有存活队长时寻路拾取不祥旗帜。它们属于原版行为；本 Brain 无目标时不接管，村内共享路线由 [袭击方案](../events/raid.md) 的独立移动 Goal 协调，不能顶掉村外招募或旗帜继承。

### 2.2 弩攻击（`RangedCrossbowAttackGoal`）

- 构造参数：速度 1.0、攻击半径 8 格（半径平方 64）。
- `canUse`：目标存活且 `isHolding` 弩；`canContinueToUse`：目标仍有效且（`canUse` 或导航未结束）且仍持弩。弩的 `isHolding` 判据是 `CrossbowItem`；`Pillager.canUseNonMeleeWeapon` 的弩可用判据是 NeoForge 标签 `PILLAGER_USABLE_CROSSBOWS`（原版内容来自弩类工具标签）。两者须同时成立。
- 每 tick（`requiresUpdateEveryTick=true`）：
  - 维护 `seeTime`：有视线 +1，无视线 -1；视线状态翻转（`hasLineOfSight` 与 `seeTime > 0` 不一致）时重置为 0。
  - 令 `flag2 = (distanceSq > 8² || seeTime < 5) && attackDelay == 0`。`flag2` 为真时递减 `updatePathDelay`，到 0 时 `navigation.moveTo(target, canRun ? 1.0 : 0.5)` 并把 `updatePathDelay` 设为 `PATHFINDING_DELAY_RANGE` 的随机值（1–2 秒）；否则 `updatePathDelay = 0` 且 `navigation.stop()`。因此 `attackDelay != 0` 时即使超出 8 格也会停走。
  - 始终以 30/30 看向目标。
  - 状态机：`UNCHARGED` 时，若 `!flag2` 则 `startUsingItem(持弩手)`、进入 `CHARGING` 并 `setChargingCrossbow(true)`；`CHARGING` 时，若不再使用物品则回到 `UNCHARGED`，否则在使用 tick ≥ `CrossbowItem.getChargeDuration(itemstack, mob)` 时 `releaseUsingItem()`、进入 `CHARGED`、`attackDelay = 20 + rand(20)`、`setChargingCrossbow(false)`；`CHARGED` 时递减 `attackDelay`，到 0 进入 `READY_TO_ATTACK`；`READY_TO_ATTACK` 且有视线时调用 `performRangedAttack(target, 1.0F)` 并回到 `UNCHARGED`。
  - `canRun()` 仅在 `UNCHARGED` 时为真；移动速度因此是 1.0 或 0.5。
- `stop()`：`setAggressive(false)`、`setTarget(null)`、`seeTime = 0`；若正在使用物品则 `stopUsingItem()`、`setChargingCrossbow(false)` 并清空使用物品的 `CHARGED_PROJECTILES` 组件。**接管时会触发清目标和清装填的副作用**。
- `Pillager.performRangedAttack` 调用 `performCrossbowAttack(this, 1.6F)`，保留弹药类型（箭、药箭、烟花等）、弹道与附魔效果；Brain 不重新实现。
- `Pillager.canUseNonMeleeWeapon` 允许 `PILLAGER_USABLE_CROSSBOWS` 标签内的弩；空手、弩损坏或非弩时不满足战斗前置。

### 2.3 巡逻与袭击的原版行为

- 巡逻：`PatrollingMonster.LongDistancePatrolGoal`（goal 4，MOVE；速度 0.7、队长 0.595）实现巡逻点共享、16 格同伴范围和 200 tick 导航失败冷却；`Raider.HoldGroundAttackGoal` 实现 8 格内目标同步；`Raider.isCaptain()` 需要不祥旗帜 + `isPatrolLeader()`。巡逻上下文不接管，见 [patrol.md](../events/patrol.md)。
- 袭击：`Raid.getLeader(wave)` 是真正的波次队长权威来源；`Raid.setLeader` 同时设置不祥旗帜与掉落率；`Raider.die` 在 `isPatrolLeader()` 时移除该波队长；旗帜拾取由 `Raider.pickUpItem` + `ObtainRaidLeaderBannerGoal` 完成。详见 [raid.md](../events/raid.md)。
- 袭击中的 `HoldGroundAttackGoal` 不运行（`getCurrentRaid() != null`）；因此袭击内的目标传播主要依靠 targetSelector 的受击警报，而不是该 Goal。
- `Raider.aiStep` 每 20 tick 尝试加入附近的袭击（`canJoinRaid`、`getRaidAt`）；这是非 Goal 回调，不随 Flag 禁用，接管时不得干预。
- `Raider.canJoinPatrol()` 在 `hasActiveRaid()` 时返回 false；巡逻与袭击队伍可能重叠，巡逻队长与波次袭击队长不是同一权威来源。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `pillager`，存活，非 noAI，非骑乘/被骑乘（骑乘状态由 [组合怪物](../composite/composite-mobs.md) 处理，普通档案不接管），未被拴住；
- 主手持 `PILLAGER_USABLE_CROSSBOWS` 标签内的弩（同时满足原版 `CrossbowItem` 判据）；空手、弩损坏或非弩则释放；
- **不处于非袭击巡逻上下文**：通过**集中登记的只读窄访问器**读取 `PatrollingMonster.isPatrolling()` 且不在 active raid；非袭击巡逻中的掠夺者完全保持原版，active raid 时按袭击上下文优先处理（见 [袭击](../events/raid.md)、[巡逻](../events/patrol.md)）；
- 有合法目标（由原版目标选择器产生）；
- 若处于袭击：该波次存在存活的 `Raid.getLeader(wave)`；无队长或队长不存活则释放回原版，让原版旗帜继承/队长继承正常运行；
- 无目标时不进入本 Brain；村庄内由 [袭击方案](../events/raid.md) 的共享穿村 Goal 负责移动，村外由原版 `PathfindToRaidGoal` 负责；
- 处于完整或降级细节层，激活半径与活跃上限按架构；
- 不在非袭击巡逻、有目标、持弩的个体掠夺者（包括前哨站等袭击外个体）同样满足上述条件时可接管；
- 不处于袭击且不在巡逻的个体不使用袭击角色层，只做个体战斗。

**释放**：目标消失、失去弩、进入非袭击巡逻上下文、袭击结束或无队长、离开细节层、死亡/转换/骑乘、被拴住、配置关闭、异常（骑乘组合修复见 [组合怪物](../composite/composite-mobs.md)）。

### 3.2 Brain 行为

- **Core**：水/熔岩/危险方块、视线、ProfileAvoidance（Creaking 8 格）。
- **Chase / HOLD_RANGE**：
  - 目标在 8 格内、有视线且满足原版移动门槛时按原版停走；不在 8 格内或视线不足（`seeTime < 5`）时绕障接近/重整；
  - 移动条件保持原版语义（距离、`seeTime`、`attackDelay`）；保持距离是移动目的，不改变 `RangedCrossbowAttackGoal` 的 8 格攻击半径；
  - 路径由 PathService/Native 计算并由 `PathNavigation` 跟随；普通接近不得进入无可返回路线的区域，目标在不可返回区域时按 [袭击方案](../events/raid.md) 第 4 节的“边缘射程优先、边缘不可命中再进入”处理；
  - 不做 `FLANK`；不共享目标；战斗角色只出现在 3.3；
- **Attack（CrossbowDriver 等价原版状态机）**：
  - 复现 `UNCHARGED → CHARGING → CHARGED → READY_TO_ATTACK` 的装填/延迟/发射顺序；
  - 使用原版 `startUsingItem`/`releaseUsingItem`/`stopUsingItem`、`setChargingCrossbow` 与 `performRangedAttack`；
  - 装填时长取 `CrossbowItem.getChargeDuration(itemstack, mob)`，装填后延迟为 20 + rand(20)，有视线且进入 `READY_TO_ATTACK` 才发射；
  - 接管时若正在装填/已装填/待发射：取消并重新装填/计时，不得提前发射；装填被 `stop()` 清空时必须重新装填，不能复用旧装填状态；
  - 目标失去视线时的行为按原版（`seeTime` 规则、可继续装填但需视线发射）；
  - `stop()` 会清目标、清 `CHARGED_PROJECTILES`、`setAggressive(false)`；按架构做目标快照/恢复与保守冷却重置，不覆盖目标选择器刚选出的新目标。
- **目标**：只读 `getTarget()`；目标变化/消失时立即取消在途攻击与路径请求。
- **Look**：战斗/攻击时看向目标（30/30）；Core LookBehavior 只在没有战斗视线需求时使用。
- **无角色**：没有分配角色时仍可做个体战斗（前置条件满足即可）。

### 3.3 袭击小队与战斗角色

- 小队由 [袭击方案](../events/raid.md) 按 `raid + 波次 + 稳定编队` 维护，不要求共同攻击目标，也不要求成员有目标；成员各自只读自己的 `getTarget()`，Brain 不调用 `setTarget` 建立或传播目标。
- 掠夺者的战斗角色只允许 `HOLD_RANGE`；不再声明 `PRESSURE` 或 `FLANK`。`HOLD_RANGE` 必须由弩驱动读取并实际影响站位/小队跟随；角色只缩小移动站位策略，不修改目标、8 格攻击半径、装填、射击间隔或伤害。
- 目标不同的成员可以属于同一小队并各自使用自身目标；无目标成员不分配战斗角色，由袭击共享移动 Goal 负责其行进，不进入本 Brain 的角色。
- 无存活队长时本 Brain 释放以允许原版旗帜继承，队长不指挥、不写成员目标；有队长但无目标或无角色时回到个体战斗或释放。
- 角色变化时递增 epoch、清空路径、取消在途请求；旧 epoch 的路径结果必须丢弃。
- Boids 可在本档案中承担小队分离/聚合的有限转向力，不承担 `FLANK`；它不替代导航、不改目标，也不能把成员推入无可返回区域。

### 3.4 袭击中的目标警报与队长继承

- 袭击中 `HoldGroundAttackGoal` 不运行；受击警报由 targetSelector 的 `HurtByTargetGoal` 自动保留，只警报附近同具体类（掠夺者警报掠夺者）。
- 队长死亡时该波 `Raid.getLeader(wave)` 变为 null；此时释放回原版，让 `ObtainRaidLeaderBannerGoal`、`Raider.pickUpItem` 与 `Raid.setLeader` 的新队长继承正常运行；新队长出现后重新满足前置条件，再重新接管。
- `Raider.isCaptain()` 只在 `isPatrolLeader()` 且拿着不祥旗帜时为真；Provider 用 `Raid.getLeader(wave)` 作为袭击队长的权威来源，`isCaptain` 作为一致性校验。
- `Raider.aiStep` 的袭击加入、`Raider.die` 的移除、`Raider.pickUpItem` 的队长继承都不干预。

### 3.5 不接管巡逻

- 巡逻中的掠夺者保持原版：`LongDistancePatrolGoal`、`HoldGroundAttackGoal`、`PathfindToRaidGoal` 等全部运行。
- 不新增“巡逻队长群体随行”层；原版已经通过共享巡逻点实现，重复实现会与 `LongDistancePatrolGoal` 冲突。
- MobMind 不为巡逻提供替代的巡逻点广播/目标警报驱动；巡逻战斗完全由原版处理。
- 不把巡逻队长当袭击指挥官；巡逻队长存在不触发袭击角色层。

## 4. 保留项

- 原版 `targetSelector` 的目标选择、换目标与受击警报；`HurtByTargetGoal` 的同类警报（按原版范围与条件）。
- `HoldGroundAttackGoal` 的巡逻目标同步（非袭击、巡逻、目标存在、未 aggressive、最后受击者不是玩家、8 格范围、开始/停止时写目标与 aggressive）。
- `LongDistancePatrolGoal` 的巡逻点共享、16 格同伴、200 tick 失败冷却与 0.7/0.595 速度。
- 袭击队长与旗帜继承：`Raid.getLeader(wave)`、`Raider.isCaptain()`、`Raider.die`、`Raider.pickUpItem`、`ObtainRaidLeaderBannerGoal`。
- 袭击行军、找村民、庆典（`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`）与 `Raider.aiStep` 的袭击加入。
- 弩的装填时长、射击延迟、8 格攻击半径、1.0 速度、弹药类型、弹道、附魔、伤害与耐久。
- 躲 Creaking、`FloatGoal`、`RandomStrollGoal`、`LookAtPlayerGoal` 的原有行为；无目标时释放回原版。
- 装备、附魔、掉落、属性、生成与经验。

## 5. 禁止项

- 不给巡逻中的掠夺者追加队伍/角色/目标传播；不接管巡逻；不把巡逻队长当作袭击战术指挥官。
- 不给无存活队长时的 Brain 分配战斗角色；不让队长替成员选目标；不要求成员共享目标，不把目标写入其他成员。
- 不给掠夺者分配 `FLANK` 或 `PRESSURE`；战斗角色只允许 `HOLD_RANGE`，且必须有驱动消费。
- 不改变弩的装填时间、射击延迟、弹药、弹道、伤害、射程或附魔效果；不扩大 8 格攻击半径。
- 不改变 `NearestAttackableTargetGoal` 的目标合法性；不新增目标；不破坏 `HurtByTargetGoal` 的同类警报范围与条件。
- 不破坏原版受击警报、袭击队长继承、袭击加入/离开逻辑；不修改 `Raid` 状态、波次、成员或队长身份。
- 不使用分散的 AT/mixin invoker 读取 `isPatrolling()`；统一用集中登记的只读窄访问器，且只读、不承载决策。
- 不接管主手非弩或空手的个体；不在无目标时接管；不接管巡逻行军/袭击行军/庆典；这些上下文释放回原版。
- 不利用 `stop()` 丢失的目标或装填状态；不跳过完整装填/延迟周期；不提前发射。
- 不把 Boids 用作第二寻路器、目标传播或 `FLANK`；不允许它单独进入无可返回区域；不启用 Retreat；不新增袭击小队/编队以外的目标共享。
- 不硬编码怪物类型到 Brain/寻路/团队核心；不写 NBT、不做同步、不在 worker 访问世界/实体/注册表。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 弩装填/射击/延迟 | `RangedCrossbowAttackGoal` + `CrossbowAttackMob.performCrossbowAttack` | CrossbowDriver 等价复现；调用原版发射；装填/延迟不缩短 | 状态机时长、装填、延迟、弹药类型、弹道一致；不提前射击 |
| 受击警报 | `HurtByTargetGoal`（targetSelector） | 保留；`Raider.class` 是被忽略的受击来源；警报同具体类 | 受击后附近同类警报仍触发；不新增传播 |
| 8 格内目标同步（巡逻） | `Raider.HoldGroundAttackGoal` | 巡逻不接管，原版保留 | 巡逻中目标同步不丢 |
| 巡逻点共享/移动 | `PatrollingMonster.LongDistancePatrolGoal` | 巡逻不接管，原版保留 | 16 格同伴、200 tick 失败冷却、0.7/0.595 速度不变 |
| 袭击队长继承 | `ObtainRaidLeaderBannerGoal` + `Raider.pickUpItem` | 无队长时释放；原版处理；新队长重新识别 | 旗帜拾取/新队长后角色层恢复 |
| 袭击行军/找村民/庆典 | `PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration` | 无目标/无队长时释放，原版处理 | 不接管时行为不变 |
| 共享穿村路线与无目标 Goal | 原版独立随机 HOME POI；MobMind 的共享路线服务 + 独立 MOVE Goal | 本 Brain 无目标时不接管；村内共享路线由袭击方案处理；村外保留 `PathfindToRaidGoal` | 无目标仍能跟随；不阻塞招募/旗帜继承/庆典 |
| 躲 Creaking | `AvoidEntityGoal(Creaking, 8)` | ProfileAvoidance | 8 格内规避；速度 1.0/1.2 |
| 浮水 | `FloatGoal` | Core/Water | 不溺水、不站桩 |
| 弩损坏/非弩 | `canUseNonMeleeWeapon`、`RangedCrossbowAttackGoal.canUse` | 释放 | 空手/坏弩不接管 |
| 袭击加入 | `Raider.aiStep` | 保留，不干预 | 仍能在 20 tick 间隔加入袭击 |
| 目标选择 | targetSelector | 保留；不新增 | 玩家/村民/铁傀儡目标规则不变 |
| 袭击编队/战斗角色 | 小队编队 + Brain 战斗角色（不要求共同目标） | 小队由袭击方案维护；Brain 角色只允许 `HOLD_RANGE`，必须由驱动消费；无 `PRESSURE`/`FLANK` | 只缩小站位策略；不写目标；Boids 可做队形 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 攻击半径 | 8 格（平方 64） | 原版 `RangedCrossbowAttackGoal` 参数；不可扩大 |
| 路径更新延迟 | 1–2 秒随机 | 原版 `PATHFINDING_DELAY_RANGE` |
| 装填后延迟 | 20 + rand(20) tick | 原版 `CHARGED` 状态 |
| 追踪距离 `seeTime` 门槛 | `< 5` 时满足移动条件 | 原版；还需 `attackDelay == 0` |
| 装填时长 | `CrossbowItem.getChargeDuration(itemstack, mob)` | 原版 |
| 躲 Creaking | 8 格触发；<7 格 sprint 1.2；行走 1.0 | 原版 `AvoidEntityGoal` |
| 角色更新/最短保持 | 20 / 40 tick | 仅组织协同 |
| 队伍上限 | 6 | 仅组织协同 |
| 共享穿村路点更新 | 20 tick 检查；路点变化立即失效 | 仅 active raid、村内、无目标；路点必须安全可达 |
| Boids 队形/间距 | 档案开启 + 小队关系；强度/邻居上限按架构 | 只做有限转向；不替代导航或 `FLANK` |
| 袭击队长识别 | `Raid.getLeader(wave)` 存活 | 权威来源；`Raider.isCaptain()` 一致性校验 |
| 弩可用性 | `PILLAGER_USABLE_CROSSBOWS` | `Pillager.canUseNonMeleeWeapon`；同时满足原版 `CrossbowItem` 判据 |
| 巡逻同伴/失败冷却 | 16 格 / 200 tick | 原版 `LongDistancePatrolGoal`；巡逻不接管 |
| 巡逻速度 | 0.7 / 0.595（队长） | 原版；巡逻不接管 |
| 激活半径 | 16 / 32 / 32+滞回 | 完整/降级/释放，按架构 |

## 8. 验收

- 弩完整周期、装填/延迟、8 格攻击半径、弹药与弹道与原版对照一致；不存在接管后更快发射。
- 接管发生在装填/已装填中途：取消并重新计时；完整周期内不出现提前攻击；被 `stop()` 清空的 `CHARGED_PROJECTILES` 必须重新装填。
- `RangedCrossbowAttackGoal.stop()` 清目标是已知副作用：接管后目标被恢复（若仍合法且未被替换），不覆盖目标选择器刚选出的新目标。
- 巡逻中的掠夺者完全保持原版：巡逻点共享、目标同步、速度差异、队长旗帜都不变；不被 Brain 接管。
- 不在巡逻、有目标、持弩的个体掠夺者（包括前哨站等袭击外个体）可以进入个体战斗；进入巡逻或失去目标后释放。
- 袭击中无队长/队长不存活时：不分配战斗角色并释放回原版；原版 `ObtainRaidLeaderBannerGoal`/`Raider.pickUpItem` 能产生新队长，新队长被重新识别。
- 有队长且成员有目标：角色只允许 `HOLD_RANGE`；不出现 `PRESSURE`/`FLANK`；角色只缩小站位策略；成员目标仍是各自 targetSelector 的结果；没有 `setTarget` 把队长目标写给成员。
- 目标不同或无目标：仍属于同一共享移动小队、不因目标不同被拆散；无目标成员不在 Brain 中分配战斗角色，由袭击共享移动 Goal 负责。
- 受击警报、袭击加入、袭击行军、庆典在原版上下文中不丢失。
- 躲 Creaking、浮水、释放无残留；`isPatrolling()` 访问器只读且不改变世界。
- 不把巡逻队长当袭击指挥官；巡逻队长存在不触发角色层。
- Boids 只承担小队队形/间距（不含 `FLANK`），不出现 `setTarget` 目标共享；不启用 Retreat。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.illager.Pillager`、`Raider`、`Raid`、`PatrollingMonster`、`RangedCrossbowAttackGoal`、`HoldGroundAttackGoal`、`HurtByTargetGoal`、`CrossbowAttackMob`、`AvoidEntityGoal`、`Goal`。
- Wiki（交叉核对，行为以源码为准）：[Pillager](https://minecraft.wiki/w/Pillager)、[Raid](https://minecraft.wiki/w/Raid)、[Patrol](https://minecraft.wiki/w/Patrol)、[Raid captain](https://minecraft.wiki/w/Raid_captain)。
