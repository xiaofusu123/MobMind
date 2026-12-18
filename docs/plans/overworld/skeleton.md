# 骷髅优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | 骷髅类：`skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton` |
| 维度 | 主世界（归类）；主世界、下界（凋灵骷髅变种） |
| 变种 | 流浪者、`bogged`、`parched`、凋灵骷髅；差异见 2.5 和 3.3–3.6 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [试炼刷怪笼](../events/trial-spawner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

骷髅/流浪者是**个体远程单位**，不建立队伍、不分配角色。MobMind 的优化只限于：更稳定地保持原版 15 格射程与视线、目标被遮挡时的有界站位调整、更合理地绕障与站位；**不改弓的蓄力、射速、精度、箭矢效果或日照/避狼行为**。凋灵骷髅按本文档内的近战内容处理。

- 持弓档案覆盖 `skeleton`/`stray`；`bogged`/`parched` 共用同一弓档案，但攻击间隔必须从实体读取（`getHardAttackInterval()`/`getAttackInterval()`，50/70），完整周期按原版。箭矢效果全部由原版 `getArrow` 产生。
- 只在有合法目标时接管；目标消失、主手不再是弓、离开细节层、进入转换或死亡/骑乘/被拴住等即释放回原版。主手非弓时释放回原版，不做近战接管；弓/近战 Goal 的切换继续由原版 `reassessWeaponGoal()` 负责。
- `wither_skeleton` 默认持石剑，是本文档内的近战优化内容；按原版 `reassessWeaponGoal()` 选中近战 Goal 时接管，选中弓 Goal 时释放回原版。
- 目标选择保留原版 `targetSelector`；`HurtByTargetGoal(this)` 没有 `setAlertOthers`，受击只选择攻击者，不警报同类；Brain 不新增目标、不传播目标。
- 不启用 Retreat、Boids、队伍、角色、包抄；远程站位使用个体 `HOLD_RANGE`。
- 保留原版弓蓄力/发射/冷却、侧移、精度/弹道、箭矢效果（流浪者缓慢、`bogged` 中毒与剪毛、`parched` 虚弱与免疫）、避开狼、日照路径限制、粉雪转换，以及凋灵骷髅的近战、凋零、火焰箭、下界路径与目标选择。

## 2. 原版机制与约束（源码核对）

Flag 守护、完整 tick 边界、目标快照/恢复、冷却重置、PathService/ControlBus 与 worker 访问约束按 [怪物 AI 架构](../../architecture/mob-ai.md)。

### 2.1 目标选择

`AbstractSkeleton.registerGoals()` 在 `targetSelector` 中注册：

- 优先级 1：`HurtByTargetGoal(this)`。受击后把攻击者设为目标；没有调用 `setAlertOthers`，因此**不**触发同类警报。
- 优先级 2：`NearestAttackableTargetGoal<Player>(this, Player.class, true)`（需要视线）。
- 优先级 3：`NearestAttackableTargetGoal<IronGolem>(this, IronGolem.class, true)`（需要视线）。
- 优先级 3：`NearestAttackableTargetGoal<Turtle>(this, Turtle.class, 10, true, false, Turtle.BABY_ON_LAND_SELECTOR)`（幼年海龟，需要视线，`randomInterval=10`）。

`WitherSkeleton.registerGoals()` 先加入 `NearestAttackableTargetGoal<AbstractPiglin>(this, AbstractPiglin.class, true)`（优先级 3，需要视线），再调用 `super.registerGoals()`。

MobMind 保留目标选择器：目标选择、换目标与受击选择继续由原版驱动；Brain 只读目标，不调用 `setTarget` 新增目标或传播目标。

### 2.2 行为 Goal 与 Flag

`AbstractSkeleton.registerGoals()` 加入以下行为 Goal；`reassessWeaponGoal()` 动态决定优先级 4 是弓还是近战：

| 优先级 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 2 | `RestrictSunGoal` | 无 | 空 Flag，接管期间继续运行；设置 `GroundPathNavigation.setAvoidSun(true/false)`，Brain 路径必须尊重 |
| 3 | `FleeSunGoal` | MOVE | 接管时被停；只在无目标时运行；无目标时释放回原版 |
| 3 | `AvoidEntityGoal<>(Wolf, 6.0F, 1.0, 1.2)` | MOVE | 接管时被停；由 ProfileAvoidance 在战斗中复现 |
| 4 | `RangedBowAttackGoal` 或 `MeleeAttackGoal(this, 1.2, false)` | MOVE, LOOK | 接管时被停；`skeleton`/`stray`/`bogged`/`parched` 由 BowDriver 复现弓，不做近战接管；`wither_skeleton` 由 MeleeDriver 复现近战 |
| 5 | `WaterAvoidingRandomStrollGoal(1.0)` | MOVE | 无目标时释放回原版 |
| 6 | `LookAtPlayerGoal(Player, 8.0F)` / `RandomLookAroundGoal` | LOOK | 无目标时释放回原版；战斗视线由 Brain 独占 |

`reassessWeaponGoal()` 在生成、读档、装备变化时调用：先移除弓和近战 Goal，再用 `ProjectileUtil.getWeaponHoldingHand(this, item -> item instanceof BowItem)` 检查主手/副手的弓持有手；若该手物品是 `BowItem`，按难度设置 `setMinAttackInterval(getHardAttackInterval()` 或 `getAttackInterval())` 并把弓 Goal 加回优先级 4，否则加回 `MeleeAttackGoal(this, 1.2, false)`。`canUseNonMeleeWeapon` 使用 NeoForge 标签 `SKELETON_USABLE_BOWS`（原版内容来自弓类工具标签）；`getPreferredWeaponType` 返回 `SKELETON_PREFERRED_WEAPONS`。

### 2.3 弓攻击状态机（`RangedBowAttackGoal`）

- 构造参数：速度 1.0、最小攻击间隔 20、攻击半径 15 格（半径平方 225）。
- `reassessWeaponGoal()` 按难度设置最小攻击间隔：困难用 `getHardAttackInterval()`，其他难度用 `getAttackInterval()`；`skeleton`/`stray` 为 20/40，`bogged`/`parched` 为 50/70。
- `canUse`：目标非空且 `isHolding` 弓；`canContinueToUse`：目标仍有效且（`canUse` 或导航未结束）且仍持弓。
- 每 tick（`requiresUpdateEveryTick=true`）：
  - 维护 `seeTime`：有视线 +1，无视线 -1；视线状态翻转（`hasLineOfSight` 与 `seeTime > 0` 不一致）时重置为 0。
  - 与目标距离平方 ≤ 15² 且 `seeTime >= 20` 时 `navigation.stop()` 并 `strafingTime++`；否则 `navigation.moveTo(target, 1.0)` 且 `strafingTime = -1`。
  - `strafingTime >= 20` 时，各以 0.3 概率翻转 `strafingClockwise`/`strafingBackwards` 并清零；`strafingTime > -1` 时，若距离平方 > 0.75×225 则取消后退，若 < 0.25×225 则后退，调用 `MoveControl.strafe(后退 ? -0.5 : 0.5, 顺时针 ? 0.5 : -0.5)` 并 `lookAt(target, 30, 30)`；否则 `lookControl.setLookAt(target, 30, 30)`。
  - 正在使用物品：无视线且 `seeTime < -60` 则 `stopUsingItem()`；有视线且使用 tick ≥ 20 则 `stopUsingItem()`、调用 `performRangedAttack(target, BowItem.getPowerForTime(tick))` 并把 `attackTime` 设为当前最小攻击间隔。
  - 未使用物品：`--attackTime <= 0 && seeTime >= -60` 时 `startUsingItem(持弓手)`。
- `stop()`：`setAggressive(false)`、`seeTime = 0`、`attackTime = -1`、`stopUsingItem()`；**不清空目标**。
- 箭矢：`performRangedAttack` 使用 `BowItem.getPowerForTime(使用 tick)`，以 `1.6F` 速度和 `14 - difficulty.id * 4` 精度调用 `Projectile.spawnProjectileUsingShoot` 并播放 `SKELETON_SHOOT`；`getArrow` 在变种中附加效果。
- 完整射击周期 = 20 tick 拉弓 + 攻击间隔：`skeleton`/`stray` 困难 40 tick、简单/普通 60 tick；`bogged`/`parched` 困难 70 tick、简单/普通 90 tick。

### 2.4 无目标、日照与转换

- `RestrictSunGoal` 无 Flag，`canUse` 为白天 + 头盔为空 + 地面导航；`start` 设置 `GroundPathNavigation.setAvoidSun(true)`，`stop` 设回 `false`。它不检查目标，接管期间仍会运行。
- `FleeSunGoal`（MOVE）只在 `getTarget() == null`、白天、着火、头顶可见天空、无头盔时运行；无目标时释放回原版后由它处理。
- `Skeleton.tick`：粉雪中累计 140 tick 后调用 `startFreezeConversion(300)`，300 tick 后转换为 `Stray`；`isFreezeConverting()` 表示转换状态，`isShaking` 与之对应。
- 无目标时，`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal` 等由原版处理。

### 2.5 变种差异（源码核对）

| 变种 | 原版差异 | MobMind 影响 |
| --- | --- | --- |
| `stray` | 继承 `AbstractSkeleton`；`getArrow` 给箭附加缓慢 600 tick；其他 AI 同基础骷髅 | 与 `skeleton` 共用弓档案；缓慢由原版发射路径保留 |
| `bogged` | 继承 `AbstractSkeleton`；生命 16；`getArrow` 给箭附加中毒 100 tick；`getHardAttackInterval()=50`、`getAttackInterval()=70`；实现 `Shearable`：`isSheared`/`setSheared`、`readyForShearing() = !isSheared() && isAlive()`、`shear` 播放音效并按 `BOGGED_SHEAR` 掉落表生成蘑菇；`mobInteract` 的原版剪毛分支被 `false` 短路，交互由 NeoForge `IShearable` 处理 | 共用弓档案；间隔必须从实体读取（50/70）；保留箭矢效果、剪毛状态与掉落 |
| `parched` | 继承 `AbstractSkeleton`；生命 16；`getArrow` 给箭附加虚弱 600 tick；`canBeAffected` 对虚弱返回 false；攻击间隔 50/70 | 共用弓档案；间隔从实体读取（50/70）；保留虚弱箭与免疫 |
| `wither_skeleton` | 继承 `AbstractSkeleton`；默认石剑、近战、基础攻击伤害 4；`doHurtTarget` 命中附加凋零 200 tick；`targetSelector` 增加对 `AbstractPiglin` 的目标；免疫凋零；`getArrow` 使箭点燃 100 秒；`PathType.LAVA` 权重 8.0；`canHoldItem` 排除 `WITHER_SKELETON_DISLIKED_WEAPONS`；`getPreferredWeaponType` 为 null；生成时不附魔；继承拒绝拾取长矛 | 本文档近战内容；不进入弓档案；按原版 `reassessWeaponGoal` 选中近战 Goal 时接管，选中弓 Goal 时释放 |

注意：`AbstractSkeleton.reassessWeaponGoal()` 会根据持有弓的手动态切换优先级 4 的 Goal；`Bogged`/`Parched` 的慢间隔来自各自覆盖的 `getHardAttackInterval`/`getAttackInterval`，必须从实体读取，不能在驱动中写死 20/40。

## 3. 优化内容

### 3.1 通用前置条件

- 类型在该档案内：`skeleton`/`stray`/`bogged`/`parched` 走弓档案，`wither_skeleton` 走近战档案；
- 存活，非 noAI，非骑乘/被骑乘，未被拴住，使用地面导航；
- 目标存在且合法，处于完整细节层或降级细节层；
- 弓档案：主手为 `BowItem`（`reassessWeaponGoal` 的判据）；否则释放回原版，不做近战接管。主手非弓而副手为弓时原版可能仍选择弓 Goal，此情况释放回原版由原版处理；
- 近战档案（`wither_skeleton`）：`reassessWeaponGoal` 当前选中的是 `MeleeAttackGoal`；选中弓 Goal 时释放回原版；
- `skeleton` 不处于粉雪转换（`isFreezeConverting`）；
- 死亡、骑乘、被拴住、noAI、离开细节层或配置关闭时释放。

### 3.2 持弓战斗（BowDriver）

- **Core**：水域/熔岩/危险方块的生存移动；视线；必要的 `ProfileAvoidance`。
- **ProfileAvoidance（狼）**：等价原版 `AvoidEntityGoal<>(Wolf, 6.0F, 1.0, 1.2)`：在水平 6 格、垂直 3 格的包围盒内找最近的狼，用 `DefaultRandomPos.getPosAway(this, 16, 7, wolf.position())` 选远离点，路径必须可达；行走速度 1.0，与狼距离平方 < 49（7 格内）时用 1.2。战斗中必须保留该行为。
- **Chase / HOLD_RANGE**：
  - 目标距离 ≤ 15 格且 `seeTime >= 20` 时按原版停走，使用原版侧移语义；
  - 目标超出 15 格或 `seeTime` 不足时接近/绕障以恢复射程与视线；使用 PathService/Native 请求路径，由 `PathNavigation` 跟随；
  - 普通接近与视线站位都不得进入无可返回路线的区域；若目标在不可返回区域，先在边缘可达位置争取恢复射程和视线；边缘无法让目标进入 15 格射程且无安全入口时，按 [袭击方案](../events/raid.md) 第 4 节的同类原则考虑进入（优先可返回路径，必要时无返回路径也可进入），不因无返回路线放弃追击；只有连前进路径都不存在时才回退；
  - 视线被遮挡时允许有界站位移动：仅当目标仍合法，由 Brain 在可达候选中选择能恢复视线的站位点，路径可达性由 PathService 验证；到达、恢复视线、目标变化/消失、路径失败（`UNREACHABLE`/`NODE_BUDGET_EXHAUSTED`）或离开细节层立即结束；失败后按架构退避，不在没有新信息时重复请求；不得连续无界后撤，也不把站位移动变成新的撤退行为；
  - 不做 Flank；不共享站位；不做跨实体角色；
  - 侧移只通过控制意图和 `MoveControl.strafe` 语义表达，不产生路径。
- **Attack（BowDriver 等价 `RangedBowAttackGoal`）**：
  - 起手：`attackTime` 归零且 `seeTime >= -60` 时使用原版 `startUsingItem`；允许在暂无视线时继续拉弓，但发射要求当前有视线；
  - 判定：使用 tick ≥ 20 且有视线时调用原版 `stopUsingItem` 与 `performRangedAttack(target, BowItem.getPowerForTime(tick))`；
  - 收招：按实体读取的最小攻击间隔等待（困难 `getHardAttackInterval()`，否则 `getAttackInterval()`）；侧移与视线条件与原版一致；
  - 丢失视线按原版 `seeTime` 规则：`seeTime < -60` 时停止使用；`seeTime >= -60` 才可重新开始拉弓；无视线不发射；
  - 接管时若正在拉弓/射击，取消并按完整周期（拉弓 + 间隔）重新计时，不能更快；攻击间隔必须从实体读取（`bogged`/`parched` 为 50/70），不得写死 20/40。
- **目标**：只读 `getTarget()`；目标变化/消失时立即取消攻击、清路径和在途请求。
- **Look**：Core LookBehavior 仅在没有战斗视线需求时使用；攻击/追踪期间看向目标。
- **释放**：失去目标、主手不再是弓、离开细节层、粉雪转换、死亡、骑乘、被拴住、配置关闭、异常。

### 3.3 近战战斗：凋灵骷髅（`wither_skeleton`）

- 等价 `MeleeAttackGoal(this, 1.2, false)`：
  - 每 20 tick 最多一次攻击；需要近战距离与视线；
  - 使用原版 `doHurtTarget`，保留石剑/持物伤害、凋零 200 tick、挥击与音效；
  - 未看到目标时不重算路径（`followingTargetEvenIfNotSeen=false`，只走完已开始的路径）；
  - 接管时若攻击正在冷却或已开始，取消并按完整 20 tick 重新计时，不得提前攻击；
  - `MeleeAttackGoal.stop()` 会清空目标（创造/旁观玩家除外）、把 aggressive 置回 false 并停掉导航；按架构快照目标，仅在目标仍合法且未被新目标替换时恢复。
- **目标**：只读 `getTarget()`；保留目标选择器，包括优先级 3 的 `AbstractPiglin` 目标；不新增目标、不传播目标。
- **保留**：基础攻击伤害 4、凋零 200 tick、凋零免疫、`PathType.LAVA` 权重 8.0、`WITHER_SKELETON_DISLIKED_WEAPONS` 持物限制、`getPreferredWeaponType` 为 null、生成时不附魔、装备/掉落。
- **火焰箭**：`getArrow` 点燃 100 秒属于原版武器切换后的弓 Goal 行为；持弓时本档案释放回原版，不在近战档案中额外扩展。
- **释放**：失去目标、`reassessWeaponGoal` 切换到弓 Goal、离开细节层、死亡、骑乘、被拴住、配置关闭、异常。
- 不分配角色、不共享目标、不随首领。

### 3.4 变种：流浪者（`stray`）

- 与 `skeleton` 共用弓档案；攻击间隔从实体读取（继承 20/40）。
- 箭矢缓慢 600 tick 由原版 `Stray.getArrow` 产生，Brain 不改。
- 目标选择、日照、避狼、侧移与精度/弹道同弓档案；不新增队伍/角色。

### 3.5 变种：`bogged`

- 共用弓档案；必须从实体读取攻击间隔：`getHardAttackInterval()=50`、`getAttackInterval()=70`；完整周期为困难 70 tick、简单/普通 90 tick，不得使用 `skeleton` 的 40/60。
- 箭矢中毒 100 tick 由原版 `getArrow` 产生；Brain 不改。
- 保留 `Shearable`、`isSheared`/`setSheared`、`readyForShearing()`、剪毛音效与蘑菇掉落；Brain 不控制剪毛，也不因接管改变可剪毛判定。
- 保留生命 16；目标选择、日照、避狼与侧移行为同弓档案。

### 3.6 变种：`parched`

- 共用弓档案；攻击间隔同 `bogged`（50/70），完整周期困难 70 tick、简单/普通 90 tick。
- 箭矢虚弱 600 tick 由原版 `getArrow` 产生；`canBeAffected` 对虚弱的免疫必须保留；生命 16 保留。
- 其他同弓档案：目标选择、日照、避狼、侧移、精度/弹道不变；不新增队伍/角色。

### 3.7 不接管的状态

- `skeleton`/`stray`/`bogged`/`parched` 主手非 `BowItem`：释放回原版，由原版 `reassessWeaponGoal` 选择弓/近战 Goal；不做近战接管。
- `wither_skeleton` 持弓（原版 `reassessWeaponGoal` 选中弓 Goal）：释放回原版，不进入弓档案。
- 无目标：释放回原版，`RestrictSunGoal`/`FleeSunGoal`/游走/环视按原版处理。
- 粉雪转换中、死亡/移除、骑乘/被骑乘、被拴住、noAI、非地面导航：普通档案保持原版并释放；骑乘组合（如蜘蛛骑士、骷髅陷阱骑兵）由 [组合怪物](../composite/composite-mobs.md) 处理（蜘蛛骑士按修复恢复蜘蛛攻击；骷髅陷阱保持原版）。

## 4. 保留项

- 原版 `targetSelector` 的目标选择与换目标；`HurtByTargetGoal(this)` 不警报同类。
- `RestrictSunGoal` 的空 Flag 与 `GroundPathNavigation.avoidSun` 开关；`FleeSunGoal` 仅在无目标时运行。
- `AvoidEntityGoal<>(Wolf, 6.0F, 1.0, 1.2)` 的触发范围、远离点与速度。
- 弓的 15 格半径、1.0 速度、20 tick 拉弓、20/40（或 50/70）最小攻击间隔、`seeTime` 计数、侧移 0.5 与 0.3 翻转、`performRangedAttack` 的 1.6F 速度与 `14 - difficulty.id * 4` 精度、`BowItem.getPowerForTime`、音效与弹道。
- `reassessWeaponGoal` 的弓/近战切换、主副手判定、`SKELETON_USABLE_BOWS` 与 `SKELETON_PREFERRED_WEAPONS` 标签。
- 变种差异：`stray` 缓慢箭；`bogged` 中毒箭、剪毛与蘑菇掉落；`parched` 虚弱箭与虚弱免疫；`wither_skeleton` 近战、凋零、火焰箭、`PathType.LAVA`、猪灵目标、凋零免疫与持物限制。
- 装备、附魔、掉落、生成、经验、音效、生命（`bogged`/`parched` 16）、基础攻击伤害 4。
- 粉雪转换（140 + 300 tick）、`Shearable`、`canBeAffected`。
- 无目标时 `FleeSunGoal`、`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal`。

## 5. 禁止项

- 不改变弓的蓄力时间、射击间隔、精度、箭速、箭矢效果、射程或耐久；不修改 `BowItem.getPowerForTime` 的结果。
- 不把 `skeleton`/`stray` 的 20/40 间隔写死给 `bogged`/`parched`；变种间隔必须从实体读取。
- 不启用 Boids；不给骷髅/流浪者/`bogged`/`parched` 队伍、角色、侧翼、目标传递或攻击节奏控制。
- 不新增“撤退”能力；骷髅原版没有低血量撤退，本方案不启用 Retreat。
- 不破坏或移除避狼行为；不在战斗中丢失 `AvoidEntityGoal` 的等价语义。
- 不在白天移除 `RestrictSunGoal` 的导航开关，不让路径无视日照限制；自定义 A* 不支持 `avoidSun` 时必须使用 Native。
- 不为了“保持射程”而调用 `setTarget` 或改变目标选择；`HurtByTargetGoal` 不新增同类警报、不传播目标。
- 不对主手非弓的 `skeleton`/`stray`/`bogged`/`parched` 做近战接管；不在弓档案中驱动近战，也不在近战档案中驱动弓。
- 不改变凋灵骷髅的伤害、凋零时长、火焰箭、下界路径权重、持物限制、装备/掉落；不把 `wither_skeleton` 并入弓档案。
- 不修改转换、剪毛、虚弱免疫、箭矢效果、掉落、装备、生命或生成；不写 NBT、不做新的同步；不在 worker 访问世界/实体/注册表。
- 不创建或晋升首领；不硬编码怪物类型到 Brain/寻路/团队核心；差异通过档案、Provider 与驱动表达。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 弓蓄力/发射/冷却 | `RangedBowAttackGoal` + `performRangedAttack` | BowDriver 等价复现；攻击间隔从实体读取；使用原版发射与箭矢 | 完整周期 40/60 或 70/90；伤害、精度、箭矢效果、音效一致；不更快 |
| 侧移/站位 | `RangedBowAttackGoal` 的 `strafingTime` 与 `MoveControl.strafe` | 由控制层按原版参数表达；仅经 `MoveControl` 输出 | 0.5/0.3/20 tick 参数一致；不产生路径 |
| 视线恢复站位 | Brain 有界站位 | 单次一个可达候选点；到达/恢复视线/目标变化/路径失败即退出 | 遮挡后能恢复视线；不连续无界后撤 |
| 避狼 | `AvoidEntityGoal` | ProfileAvoidance 复现；战斗中也保留 | 6 格触发；1.0/1.2 速度；远离点路径 |
| 日照路径限制 | `RestrictSunGoal` 无 Flag + `GroundPathNavigation.avoidSun` | 保留；Native 继承；自定义 A* 必须支持 `avoidSun`，否则用 Native | 白天无头盔路径避开日照 |
| 无目标避日/游走/环视 | `FleeSunGoal` / `WaterAvoidingRandomStrollGoal` / `LookAtPlayerGoal` / `RandomLookAroundGoal` | 无目标时释放回原版 | 无目标行为不变 |
| 武器切换 | `reassessWeaponGoal` | 主手非弓释放；`wither_skeleton` 持弓释放 | 切换后不误接管，不新增近战接管 |
| 受击选目标 | `HurtByTargetGoal(this)` | targetSelector 保留；无 `setAlertOthers` | 受击后仍选攻击者；不触发同类警报 |
| 流浪者缓慢箭 | `Stray.getArrow` | 原版发射路径保留 | 命中后缓慢 600 tick |
| `bogged` 中毒箭/剪毛 | `Bogged.getArrow`、`Shearable` | 原版发射/剪毛；弓驱动读取 50/70 间隔 | 中毒 100 tick；剪毛与蘑菇掉落；慢间隔保留 |
| `parched` 虚弱箭/免疫 | `Parched.getArrow`、`canBeAffected` | 原版；弓驱动读取 50/70 间隔 | 虚弱 600 tick；免疫虚弱；慢间隔保留 |
| 凋灵骷髅近战/凋零 | `MeleeAttackGoal(1.2, false)`、`doHurtTarget` | MeleeDriver 等价复现；20 tick 间隔；调用原版 | 凋零 200 tick；伤害 4；距离/视线/间隔一致 |
| 凋灵骷髅火焰箭/下界路径/目标 | `getArrow`、`PathType.LAVA`、targetSelector | 原版保留；持弓释放；`PathType.LAVA` 8.0 | 火焰 100 秒（原版弓）；下界路径权重不变；猪灵目标不变 |
| 粉雪转换 | `Skeleton.tick` | 转换中释放；完成由原版替换为 `Stray` | 140 + 300 tick；无旧宿主残留 |
| 水/熔岩/危险方块 | Core Swim/AvoidBlock | Core 必须覆盖 | 安全覆盖攻击冻结 |
| 视线/观战 | Core Look + 原版 LookAt | 战斗优先；无目标时释放回原版 | LookBehavior 不抢战斗视线 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 射程 | 15 格 | 原版 `RangedBowAttackGoal`；不可扩大 |
| 拉弓时间 | 20 tick | 原版 |
| 射击间隔 | 20/40 tick（`skeleton`/`stray`，困难/简单普通）；50/70 tick（`bogged`/`parched`） | 从 `getHardAttackInterval()`/`getAttackInterval()` 读取；不可调低 |
| 完整射击周期 | 40/60 tick（`skeleton`/`stray`）；70/90 tick（`bogged`/`parched`） | 20 tick 拉弓 + 间隔；按原版 |
| 侧移 | ±0.5；20 tick 重选；0.3 翻转概率；0.75/0.25 × 15² 阈值 | 原版 `MoveControl.strafe` |
| 目标可见阈值 | `seeTime >= 20` 停走；`seeTime >= -60` 可开始拉弓；`seeTime < -60` 停止使用 | 原版 |
| 避狼 | 6 格触发；<7 格用 1.2；行走 1.0 | 原版 `AvoidEntityGoal` |
| 视线恢复站位 | 单次 1 个可达候选点；路径请求间隔/退避 10 tick | 必须可达；恢复视线/到达/失败即退出；不得无限后撤 |
| 凋灵骷髅近战间隔/速度 | 20 tick / 1.2 | 原版 `MeleeAttackGoal` |
| 凋灵骷髅凋零 | 200 tick | 原版 `doHurtTarget` |
| 凋灵骷髅基础攻击伤害 | 4 | 原版属性；不得修改 |
| 凋灵骷髅火焰箭 | 100 秒 | 原版 `getArrow`；仅原版弓 Goal |
| 下界路径 LAVA 权重 | 8.0 | 原版 `PathType.LAVA` |
| `bogged`/`parched` 生命 | 16 | 原版 |
| `bogged` 中毒箭 | 100 tick | 原版 |
| `parched` 虚弱箭 | 600 tick | 原版 |
| 粉雪转换 | 140 tick 累积 + 300 tick 转换 | 原版 `Skeleton.tick` |
| 自定义 A* | 必须支持 `avoidSun`，否则该档案使用 Native | 日照档案约束 |
| 激活半径 | 16 / 32 / 32+滞回 | 完整/降级/释放，按架构 |

## 8. 验收

- 完整射击周期：`skeleton`/`stray` 困难 40 tick、简单/普通 60 tick；`bogged`/`parched` 困难 70 tick、简单/普通 90 tick；伤害、精度、箭速、音效与同场景原版一致。
- 接管发生在拉弓中途：取消并重新计时，完整周期内不得出现第二次射击；不得比原版快。
- 攻击间隔从实体读取：`bogged`/`parched` 出现 70/90 tick 周期，不套用 `skeleton` 的 40/60。
- 目标在 15 格外或视线被遮挡：Brain 靠近/绕障；进入 15 格且 `seeTime >= 20` 后按原版停走/侧移。
- 视线被遮挡：只选择可达站位点，恢复视线/到达/目标变化/路径失败即退出；不出现无限后撤或拉扯。
- 普通接近/站位不进入无可返回区域；目标在不可返回区域时边缘射程优先，边缘无法恢复 15 格射程或视线时才允许进入（含无返回路径），没有前向路径才回退；目标不被清理，部分路径不被当作完整到达。
- 避狼：狼进入 6 格时仍触发规避，即使 Brain 正在战斗；速度 1.0/1.2 与原版一致。
- 白天无头盔：Native 路径仍避免日照；`RestrictSunGoal` 未被破坏；自定义 A* 不支持 `avoidSun` 时使用 Native。
- 无目标时：完全释放回原版，避日/游走/环视行为不变。
- 主手非弓（`skeleton`/`stray`/`bogged`/`parched`）：释放；不出现近战接管；弓/近战切换由原版 `reassessWeaponGoal` 完成。
- 凋灵骷髅：近战 20 tick、伤害 4、凋零 200 tick、猪灵目标、凋零免疫、LAVA 8.0、持物限制与掉落不变；持弓时释放，不因 Brain 增加攻击速度或伤害。
- 目标选择器仍可选择玩家/铁傀儡/幼年海龟；凋灵骷髅仍可选中 `AbstractPiglin`；Brain 不调用 `setTarget` 新增目标。
- 受击后只选择攻击者，不触发同类警报（`HurtByTargetGoal(this)` 无 `setAlertOthers`）；Brain 不对附近同类做目标传播。
- 流浪者命中缓慢 600 tick；`bogged` 中毒 100 tick、剪毛/蘑菇掉落不变；`parched` 虚弱 600 tick、虚弱免疫不变；`bogged`/`parched` 生命 16 不变。
- 粉雪转换（140 + 300 tick）可完成；转换/死亡/离开细节层时立即释放，无旧宿主/旧路径残留；Flag 守护、目标快照、冷却重置等通用测试通过。
- 该档案不产生 Boids、Retreat、队伍、角色、侧翼或共享目标；不创建/晋升首领；不写 NBT、不做同步、不在 worker 访问世界。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.skeleton.AbstractSkeleton`、`Skeleton`、`Stray`、`Bogged`、`Parched`、`WitherSkeleton`、`RangedBowAttackGoal`、`MeleeAttackGoal`、`RestrictSunGoal`、`FleeSunGoal`、`AvoidEntityGoal`、`HurtByTargetGoal`、`TargetGoal`、`Goal`、`ProjectileUtil`、`Mob`。
- Wiki（交叉核对，行为以源码为准）：[Skeleton](https://minecraft.wiki/w/Skeleton)、[Stray](https://minecraft.wiki/w/Stray)、[Bogged](https://minecraft.wiki/w/Bogged)、[Parched](https://minecraft.wiki/w/Parched)、[Wither Skeleton](https://minecraft.wiki/w/Wither_Skeleton)。
