# 幻术师优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `illusioner`（幻术师） |
| 维度 | 主世界（归类）；袭击/命令/整合包（无自然生成） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md) |
| 相关文档 | [唤魔者](evoker.md)、[恼鬼](vex.md)、[骷髅](skeleton.md)、[组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

幻术师是**隐身/失明法术 + 弓**的混合单位，原版不自然生成。**本方案优化其 AI：Brain 负责移动、站位与避让，法术与弓的状态机继续由原版驱动保留；同时把幻术师加入袭击波次生成（见 [袭击](../events/raid.md) 2.4）。**

- Brain 负责移动/站位/绕障与避让；施法姿态期间按原版停止水平导航并注视目标，Brain 不叠加水平移动。
- 法术执行继续由原版 `SpellcasterUseSpellGoal` 子类（`IllusionerMirrorSpellGoal`、`IllusionerBlindnessSpellGoal`）完成；它们不设置 Goal Flag，Brain 的 Flag 接管不会停掉它们。`SpellcasterCastingSpellGoal`（MOVE、LOOK）被 Flag 接管停掉时，由 `SpellCastingDriver` 复现停导航、注视与清除同步法术 ID。
- 弓由 `IllusionerBowDriver` 等价复现 `RangedBowAttackGoal(this, 0.5, 20, 15.0F)`；蓄力、间隔、精度、弹道、侧移与音效沿用原版。施法优先于弓：施法姿态期间不拉弓/射击。
- 不改法术类型、时序、效果、弓的数值、目标选择与受击警报；不分配战斗角色、不共享目标；作为袭击小队成员参与共享移动与支援站位。
- Boids 可用于小队分离、聚合和支援队形，不承担侧翼偏转；不启用 Retreat 或攻击节奏控制。
- 袭击归属：幻术师是 `Raider`；通过 `Raid.RaiderType` 扩展追加 `MOBMIND_ILLUSIONER` 加入波次（追加在 `RAVAGER` 之后，生成表见袭击 2.4）。它保留原版袭击移动 Goal、队长旗帜继承、加入/离开与 Bossbar 逻辑；不分配战斗角色，但参与共享移动与支援跟随。

## 2. 原版机制与约束（源码核对）

### 2.1 实体、目标选择与袭击归属

- `Illusioner extends SpellcasterIllager implements RangedAttackMob`；`xpReward = 5`。
- 属性：移动速度 0.5、follow range 18、生命 32。
- `finalizeSpawn` 先设置主手弓（`setItemSlot(MAINHAND, new ItemStack(Items.BOW))`），再调用 `super.finalizeSpawn`。
- `targetSelector`：
  - 1：`HurtByTargetGoal(this, Raider.class).setAlertOthers()`。`Raider.class` 表示忽略来自袭击者的伤害来源；`setAlertOthers()` 无参数，受击后把目标同步给附近**同具体类**（幻术师）、尚无目标且未与攻击者结盟的同类，水平范围取 follow range、垂直 ±10 格。
  - 2：`NearestAttackableTargetGoal<Player>(true).setUnseenMemoryTicks(300)`（需要视线）。
  - 3：`NearestAttackableTargetGoal<AbstractVillager>(false).setUnseenMemoryTicks(300)`（不要求视线）。
  - 3：`NearestAttackableTargetGoal<IronGolem>(false).setUnseenMemoryTicks(300)`（不要求视线）。
- `AbstractIllager.canAttack` 排除幼年村民。
- 原版幻术师没有自然生成池，也不在 `Raid.RaiderType` 中；本模组通过 NeoForge 可扩展枚举追加 `MOBMIND_ILLUSIONER`（追加在 `RAVAGER` 之后）使其加入袭击波次。`Illusioner` 继承 `PatrollingMonster.canBeLeader()` 为 true；由于追加在现有类型之后，原版各波首个 `canBeLeader()` 的队长选择不变；队长死亡或被移除后，它仍可按原版 `ObtainRaidLeaderBannerGoal` / `pickUpItem` 继承队长，不由 MobMind 额外选举。
- 它继承 `Raider`/`PatrollingMonster` 的袭击与巡逻移动 Goal；这些 Goal 运行时不接管（见 3.1）。

### 2.2 Goal 与 Flag

`registerGoals` 先调用 `super.registerGoals()`，继承：

| Goal 顺序 | Goal | Flag | 说明 |
| --- | --- | --- | --- |
| 1 | `ObtainRaidLeaderBannerGoal` | MOVE | 袭击中拾取不祥旗帜；`canBeLeader()` 继承 `PatrollingMonster` 为 true |
| 3 | `PathfindToRaidGoal` | MOVE | 无目标时前往袭击并招募附近袭击者 |
| 4 | `LongDistancePatrolGoal` | MOVE | 巡逻 |
| 4 | `RaiderMoveThroughVillageGoal` | MOVE | 无目标时穿行村庄 |
| 5 | `RaiderCelebration` | MOVE | 袭击失败且无目标时庆祝 |

幻术师自身加入：

| Goal 顺序 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 0 | `FloatGoal` | JUMP | Core 浮水/游泳复现 |
| 1 | `SpellcasterCastingSpellGoal` | MOVE, LOOK | `SpellCastingDriver` 等价复现：停导航、注视、结束时清同步法术 ID |
| 3 | `AvoidEntityGoal<>(Creaking, 8.0, 1.0, 1.2)` | MOVE | ProfileAvoidance 等价复现 |
| 4 | `IllusionerMirrorSpellGoal` | 无 | 保留运行；Brain 不接管、不重建其计时与效果 |
| 5 | `IllusionerBlindnessSpellGoal` | 无 | 保留运行 |
| 6 | `RangedBowAttackGoal<>(this, 0.5, 20, 15.0F)` | MOVE, LOOK | `IllusionerBowDriver` 等价复现 |
| 8 | `RandomStrollGoal(0.6)` | MOVE | Brain 无目标时释放；村内 active raid 由共享穿村 Goal 负责，非袭击保持原版 |
| 9 | `LookAtPlayerGoal(Player, 3.0, 1.0)` | LOOK | Brain 无目标时释放；非袭击保持原版 |
| 10 | `LookAtPlayerGoal(Mob, 8.0)` | LOOK | Brain 无目标时释放；非袭击保持原版 |

### 2.3 法术状态机（`SpellcasterIllager`）

- `spellCastingTickCount` 每 tick 在 `customServerAiStep` 递减；服务端 `isCastingSpell()` 按该值 > 0，客户端按同步数据 `DATA_SPELL_CASTING_ID` > 0；`setIsCastingSpell(spell)` 写入当前法术 ID。
- `getArmPose()`：`isCastingSpell()` 时为 `SPELLCASTING`；否则 `isAggressive()` 时为 `BOW_AND_ARROW`，否则 `CROSSED`。
- `SpellcasterCastingSpellGoal`（MOVE、LOOK）：`canUse` 为 `getSpellCastingTime() > 0`；`start` 调用 `navigation.stop()`；`stop` 调用 `setIsCastingSpell(NONE)`；`tick` 注视 `getTarget()`，角度为 `getMaxHeadYRot()`/`getMaxHeadXRot()`。
- `SpellcasterUseSpellGoal`（两个法术 Goal 的基类）**不设置任何 Goal Flag**：
  - `canUse`：目标存在且存活、未在施法、`tickCount >= nextAttackTickCount`。
  - `start`：`attackWarmupDelay = adjustedTickDelay(getCastWarmupTime())`；`spellCastingTickCount = getCastingTime()`；`nextAttackTickCount = tickCount + getCastingInterval()`；播放准备音效并 `setIsCastingSpell(spell)`。
  - 未覆写 `requiresUpdateEveryTick()`（为 false），因此 `adjustedTickDelay` 按 `reducedTickDelay` 向上取整折半：预热 20 → 10 tick。`getCastingTime()` 与 `getCastingInterval()` 不折半。
  - `tick`：`attackWarmupDelay--`；到 0 时执行 `performSpellCasting()` 并播放 `getCastingSoundEvent()`。
- 预热结束（法术生效）早于 `spellCastingTickCount` 归零（施法姿态结束），两者不能合并或互换。

法术具体值：

| 法术 Goal | 预热（实际） | 施法 tick | 间隔 | 条件 | 效果 / 音效 |
| --- | --- | --- | --- | --- | --- |
| `IllusionerMirrorSpellGoal` | 20（10） | 20 | 340 | `super.canUse()` 且自身没有隐身效果 | 自身获得隐身 1200 tick；准备音效 `ILLUSIONER_PREPARE_MIRROR`；法术 ID `DISAPPEAR` |
| `IllusionerBlindnessSpellGoal` | 20（10） | 20 | 180 | `super.canUse()`、目标非空、目标 id 不等于 `lastTargetId`、难度严格高于普通（困难）；`start` 记录目标 id | 目标获得失明 400 tick；准备音效 `ILLUSIONER_PREPARE_BLINDNESS`；法术 ID `BLINDNESS` |

施法音效为 `ILLUSIONER_CAST_SPELL`（`getCastingSoundEvent`）。`lastTargetId` 使同一目标只触发一次失明，目标变化后才会再次具备条件。

### 2.4 弓攻击（`RangedBowAttackGoal`）

- `canUse`：目标非空且任一手中的物品是 `BowItem`；`canContinueToUse`：`(canUse || !navigation.isDone()) && isHoldingBow`。
- `start`：`setAggressive(true)`；`stop`：`setAggressive(false)`、`seeTime = 0`、`attackTime = -1`、`stopUsingItem()`。
- 每 tick（`requiresUpdateEveryTick=true`）：
  - 维护 `seeTime`：有视线 +1、无视线 -1；视线状态翻转（`hasLineOfSight` 与 `seeTime > 0` 不一致）时重置为 0。
  - 距离平方 ≤ 15² 且 `seeTime >= 20` 时 `navigation.stop()` 并 `strafingTime++`；否则 `navigation.moveTo(target, 0.5)` 且 `strafingTime = -1`。
  - `strafingTime >= 20` 时，各以 0.3 概率翻转 `strafingClockwise`/`strafingBackwards` 并清零；`strafingTime > -1` 时，距离平方 > 0.75×15² 取消后退、< 0.25×15² 后退，调用 `MoveControl.strafe(后退 ? -0.5 : 0.5, 顺时针 ? 0.5 : -0.5)` 并 `lookAt(target, 30, 30)`；否则 `lookControl.setLookAt(target, 30, 30)`。
  - 正在使用物品：无视线且 `seeTime < -60` 则 `stopUsingItem()`；有视线且使用 tick ≥ 20 则 `stopUsingItem()`、以 `BowItem.getPowerForTime(tick)` 调用 `performRangedAttack`，并把 `attackTime` 设为 20。
  - 未使用物品：`--attackTime <= 0 && seeTime >= -60` 时 `startUsingItem(持弓手)`。
- 15.0F 是 `attackRadius`（靠近/侧移距离与距离因子），不是硬性最大射程；有视线且拉弓完成即可射击。
- `performRangedAttack`：从持弓手取弓与箭，经 `ProjectileUtil.getMobArrow` 生成箭，弓可 `customArrow`；以 1.6F 速度、`14 - difficulty.getId() * 4` 精度调用 `Projectile.spawnProjectileUsingShoot`，并播放 `SKELETON_SHOOT`。箭的伤害、效果与拾取按原版箭矢规则。
- 完整射击周期为 20 tick 拉弓 + 20 tick 攻击间隔。
- 施法姿态（`spellCastingTickCount > 0`）期间 `SpellcasterCastingSpellGoal` 与弓 Goal 共用 MOVE/LOOK，施法 Goal 优先级更高；原版此时弓被停掉，不拉弓、不射击、不侧移。这一优先级必须保留。

### 2.5 其他表现

- 客户端 `aiStep` 在隐身时维护 4 个幻影偏移、粒子与 `ILLUSIONER_MIRROR_MOVE` 音效；`getIllusionOffsets` 只用于渲染。它们不参与服务端 AI，但必须保留，不被任何驱动改写。
- `Raider.aiStep` 的袭击加入探测、`Raider.die` 的袭击移除、`Raider.pickUpItem` 的旗帜拾取与队长设置都在实体回调中，不随 Goal Flag 停止。
- 幻术师加入袭击后按原版 `Raid.joinRaid` 创建/加入：`EntitySpawnReason.EVENT`、同波次、`finalizeSpawn`、`applyRaidBuffs`、加入波次与 Bossbar 总生命；不新增隐藏成员标记。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `illusioner`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 持有弓（任一持弓手满足原版 `isHoldingBow`）；
- 有合法目标（只读 `getTarget()`）；
- 无目标时不进入本 Brain；村庄内由 [袭击方案](../events/raid.md) 的共享穿村 Goal 负责支援跟随，村外由原版 `PathfindToRaidGoal` 负责；
- 不处于正在运行的袭击/巡逻移动 Goal（`ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal`）；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失（村内 active raid 由共享穿村 Goal 负责支援跟随，村外保持原版）、失去弓、骑乘/被骑乘、被拴住、noAI、进入袭击/巡逻移动 Goal、死亡/移除、离开细节层或配置关闭时 Brain 释放。释放时保留 `spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell` 与正在使用的物品状态，不重置正在进行的施法/拉弓。

### 3.2 移动、站位与避让

- **Core**：水域/熔岩/危险方块生存；浮水/游泳复现 `FloatGoal`（JUMP），在施法期间仍生效。
- **支援站位**：使用原版 `PathNavigation`（Native 后端）接近有利射击/施法位置、绕障与保持视线；在小队中承担支援站位，不分配战斗角色、不共享目标。
- 普通接近不得进入无可返回路线的区域；目标在不可返回区域时按 [袭击方案](../events/raid.md) 第 4 节处理（边缘射程优先，边缘打不到再允许进入）。
- **施法锁定**：当 `spellCastingTickCount > 0` 时，按 `SpellcasterCastingSpellGoal.start` 语义停止 `PathNavigation` 水平移动并注视目标；Brain 不提交水平移动；施法姿态结束后恢复。Core 浮水/游泳不受影响。
- **弓的移动/侧移**：由 `IllusionerBowDriver` + 控制层按原版 `RangedBowAttackGoal` 的 `seeTime`/`strafingTime`/0.5 侧移语义表达；施法期间不侧移、不拉弓。
- **ProfileAvoidance**：等价复现 `AvoidEntityGoal<>(Creaking, 8.0, 1.0, 1.2)`：8 格触发、行走 1.0、7 格内冲刺 1.2；逃跑点按原版 `DefaultRandomPos.getPosAway` 选点并验证可达。没有玩家规避 Goal。
- **Look**：施法期间按 `SpellcasterCastingSpellGoal` 注视 `getTarget()`，角度使用 `getMaxHeadYRot()`/`getMaxHeadXRot()`；非施法期间战斗视线由 Brain 独占；无目标时 Brain 释放，村内 active raid 由共享穿村 Goal 负责。
- Boids 可用于小队分离/聚合/支援队形，不作为第二寻路器、不承担侧翼、不改目标、不能单独把人推入无可返回区域；不启用 Retreat、战斗角色或目标共享。

### 3.3 法术驱动（`SpellCastingDriver`）

- **保留原版 UseSpell Goal**：`IllusionerMirrorSpellGoal` / `IllusionerBlindnessSpellGoal` 继续运行；`spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell`、`lastTargetId` 由原版字段维护。Brain/驱动不得写入、清零或重置这些字段，也不得复制 `performSpellCasting()`；否则会出现二次施法或提前施法。
- **补回被停掉的 CastingSpell Goal 行为**（禁用 MOVE/LOOK 会让 `SpellcasterCastingSpellGoal` 被 `stop()`）：
  - 接管瞬间若 `spellCastingTickCount > 0`，`stop()` 已把同步法术 ID 清为 NONE；驱动按 `getCurrentSpell()` 重新调用 `setIsCastingSpell(...)`，恢复客户端法术同步、粒子和手臂姿态。
  - 施法期间每 tick：停止 `PathNavigation` 水平移动；注视 `getTarget()`，角度同原版。
  - `spellCastingTickCount` 归零时调用 `setIsCastingSpell(NONE)`，与 `SpellcasterCastingSpellGoal.stop()` 等价。
  - 驱动只复现上述被停掉的行为，不执行法术效果、不播放准备/施法音效、不修改计时。
- **释放**：原版 `SpellcasterCastingSpellGoal` 重新接管视觉、注视与清除；其 `canUse` 按 `spellCastingTickCount > 0` 自动恢复。释放时保留进行中的预热/施法状态。
- 法术状态枚举（`SpellcasterIllager.IllagerSpell`）与 `spellCastingTickCount` 通过幻术师专用驱动的最小访问器读取，不把法术类型硬编码到通用核心。

### 3.4 弓驱动（`IllusionerBowDriver`）

- 等价复现 `RangedBowAttackGoal(this, 0.5, 20, 15.0F)`：
  - `seeTime`/视线翻转、距离 ≤ 15 格且 `seeTime >= 20` 时停走与侧移、超过 15 格或视线不足时接近/绕障；
  - 侧移 `strafingTime` 20 tick、0.3 翻转、0.5 侧移、0.75/0.25 × 15² 阈值、30°/30° 注视；
  - `attackTime` 初始 -1，完整射击周期 20 tick 拉弓 + 20 tick 攻击间隔；
  - 未使用物品且 `attackTime <= 0 && seeTime >= -60` 时 `startUsingItem`；使用 tick ≥ 20 且有视线时 `stopUsingItem` 并调用原版 `performRangedAttack(target, BowItem.getPowerForTime(tick))`；无视线且 `seeTime < -60` 时停止使用；
  - 侧移只通过控制意图/`MoveControl.strafe` 语义表达，不产生路径。
- **施法优先**：当 `spellCastingTickCount > 0` 时，弓驱动不开始新拉弓、不发射、不侧移；若正在拉弓，按原版 `SpellcasterCastingSpellGoal` 抢占 `RangedBowAttackGoal` 的语义停止使用物品，不提前射击。施法结束后按原版 `seeTime`/`attackTime` 规则恢复。
- **接管**：若正在拉弓，按完整周期重新计时，不能更快；使用原版 `performRangedAttack`、箭矢与音效，不重写伤害/精度/弹道。
- 目标只读 `getTarget()`；目标变化/消失时取消射击、清路径和在途请求；不调用 `setTarget`。

### 3.5 目标与袭击

- 目标选择、受击同类警报、300 tick unseen memory、幼年村民排除保持原版；Brain 不新增目标或传播目标。
- 袭击中加入/离开、波次、队长、旗帜继承、`HurtByTargetGoal` 警报、Bossbar 与胜利/失败由原版维护；袭击/巡逻移动 Goal 运行时不接管。
- 幻术师是 `Raider`，加入袭击后按原版目标选择战斗；作为小队成员参与共享移动与支援站位，但不分配战斗角色、不共享目标。
- 不创建或晋升首领；幻术师是否成为袭击队长完全由原版 `Raid.spawnGroup` 的队长选择、`pickUpItem` 与 `ObtainRaidLeaderBannerGoal` 继承决定；Brain 不写 `patrolLeader`、旗帜或队长标记。

### 3.6 不接管的状态

- 无目标时：若处于 active raid 且在村庄内，由袭击共享穿村 Goal 负责支援跟随；非袭击或无共享小队关系时，随机游走、看向玩家、巡逻、前往袭击、庆祝保持原版。
- 正在运行的袭击/巡逻移动 Goal：不接管。
- 骑乘/被骑乘（包括被命令/整合包放在坐骑上）、被拴住、noAI、死亡/移除、离开细节层：释放回原版。
- 无弓：释放回原版，不接管弓攻击。

## 4. 保留项

- `FloatGoal`、`SpellcasterCastingSpellGoal`、`AvoidEntityGoal(Creaking)`、`IllusionerMirrorSpellGoal`、`IllusionerBlindnessSpellGoal`、`RangedBowAttackGoal`、`RandomStrollGoal`、`LookAtPlayerGoal`。
- 隐身：施法姿态 20 tick、实际预热 10 tick、间隔 340 tick、隐身 1200 tick；失明：施法姿态 20 tick、实际预热 10 tick、间隔 180 tick、失明 400 tick、困难难度与目标变化条件；`lastTargetId`；准备/施法音效与法术同步。
- 弓：`RangedBowAttackGoal(0.5, 20, 15.0F)`、拉弓 20 tick、攻击间隔 20 tick、`seeTime`/侧移逻辑、1.6F 速度、`14 - difficulty.getId() * 4` 精度、`SKELETON_SHOOT` 音效与箭矢规则；施法优先于弓的原版优先级。
- 目标选择、受击同类警报、300 tick unseen memory、幼年村民排除；属性、经验（5）、主手弓、掉落与生成；加入袭击后的波次/队长/旗帜/Bossbar 关系。
- 避 `Creaking` 的 8 格触发、行走 1.0、7 格内冲刺 1.2；客户端分身/粒子/音效表现。
- `Raider.aiStep`/`die`/`pickUpItem` 的袭击与旗帜逻辑；`Raid.joinRaid`/`applyRaidBuffs`/`finalizeSpawn` 的袭击成员创建。
- 不分配战斗角色、不共享目标、不做目标传播；可参与袭击小队共享移动、支援站位和 Boids 支援队形，但不承担 `FLANK`、不启用 Retreat。

## 5. 禁止项

- 不删除、替换或绕过 `SpellcasterCastingSpellGoal`、`IllusionerMirrorSpellGoal`、`IllusionerBlindnessSpellGoal`、`RangedBowAttackGoal`、`AvoidEntityGoal(Creaking)` 而不给等价驱动。
- 不写、不清零、不重置 `spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell`、`lastTargetId`；不复制 `performSpellCasting()` 或准备/施法音效。
- 不修改隐身 1200 tick、失明 400 tick、预热（20 → 10）/施法 tick（20）/间隔（340、180）、困难条件、目标变化条件，也不合并预热与施法姿态计时。
- 不修改弓的 0.5 速度修正、20 tick 拉弓/间隔、15 格攻击半径、侧移规则、1.6F 速度、精度、箭矢与音效；不提前或重复射击；施法期间不拉弓/射击。
- 不修改目标选择、受击警报、袭击/巡逻移动 Goal、属性、经验、掉落、主手弓；不新增目标、警报或目标传播。
- 不分配战斗角色、不做目标传播、不共享目标；可参与袭击小队共享移动、支援站位和 Boids 支援队形；不承担 `FLANK`、不启用 Retreat。
- 不修改 `Raid.RaiderType` 既有项的顺序/数量与 `getPotentialBonusSpawns` 逻辑；不改变 `Raid.spawnGroup` 的既有生成与首任队长选择；不创建/晋升队长。
- 不修改客户端分身表现、袭击 Bossbar、胜利/失败、掉落与附魔；不写 NBT、不做同步。
- 不把实体类型、法术类型或事件名硬编码进 Brain/寻路/团队核心；差异通过档案、Provider 与专用驱动表达。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 施法姿态/注视/同步 | `SpellcasterCastingSpellGoal`（MOVE, LOOK） | `SpellCastingDriver` 复现停导航、注视目标、结束时清同步 ID；接管时恢复同步 | 手臂姿态、粒子、法术同步与清除时机一致 |
| 法术预热/施法 tick/间隔 | `SpellcasterUseSpellGoal`（无 Flag） | 保留运行，不接管计时与执行 | 预热折半、施法 tick、间隔与音效一致 |
| 隐身 | `IllusionerMirrorSpellGoal` | 保留；Brain 不改效果/时长 | 20（10）/20/340/1200；无隐身时可施放 |
| 失明 | `IllusionerBlindnessSpellGoal` | 保留；Brain 不改效果/时长/条件 | 20（10）/20/180/400；困难且目标变化；`lastTargetId` |
| 弓 | `RangedBowAttackGoal(0.5, 20, 15.0F)` | `IllusionerBowDriver` 等价复现 | 20 拉弓 + 20 间隔、15 格、侧移/视线、箭矢/音效一致 |
| 施法优先 | CastingSpellGoal 与弓共用 MOVE/LOOK，施法优先级 1 | 施法期间不拉弓/射击/水平移动 | 施法期间无弓攻击；结束后恢复 |
| 避 Creaking | `AvoidEntityGoal(8, 1.0, 1.2)` | ProfileAvoidance | 8 格、1.0/1.2、可达逃跑点 |
| 浮水 | `FloatGoal`（JUMP） | Core 复现 | 水中不溺水；施法期间仍生效 |
| 目标选择 | `targetSelector` | 保留 | 受击同类警报、玩家/村民/铁傀儡、300 tick、幼年村民排除 |
| 袭击移动/加入 | `Raider` Goals、`Raider.aiStep` | 移动 Goal 运行时不接管；加入/离开保留 | 拾旗/队长/前往袭击/村庄/庆祝/巡逻不变 |
| 袭击生成 | `Raid.spawnGroup` + 新增 `RaiderType.MOBMIND_ILLUSIONER` | 追加幻术师生成；见袭击 2.4 | 波次表/队长/Bossbar/成员关系与袭击文档一致 |
| 共享穿村路线与支援跟随 | 原版随机穿村；MobMind 共享路线 + 独立 MOVE Goal | 本 Brain 无目标时不接管；村内由袭击方案跟随，村外保留原版；有目标时进入支援站位 | 无目标仍跟随；不改目标；不阻塞旗帜/招募/庆典 |
| Boids 支援队形 | 原版无；`MovementOverlay` | 仅做分离/聚合/对齐，有限转向，不替代路径 | 不脱离小队；不卡门/不进入陷阱；不承担 `FLANK` |
| 游走/视线 | `RandomStrollGoal`/`LookAtPlayerGoal` | Brain 无目标时释放；村内 active raid 由共享穿村 Goal 负责 | 非袭击无目标行为不变；袭击小队跟随生效 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 移动速度 / 生命 / follow range | 0.5 / 32 / 18 | 原版属性 |
| 隐身预热/施法/间隔/效果 | 20（10）/ 20 / 340 / 1200 tick | `IllusionerMirrorSpellGoal` |
| 失明预热/施法/间隔/效果 | 20（10）/ 20 / 180 / 400 tick | 仅困难且目标变化；`lastTargetId` |
| 弓速度/最小攻击间隔/攻击半径 | 0.5 / 20 tick / 15 格 | `RangedBowAttackGoal(0.5, 20, 15.0F)` |
| 拉弓时间 | 20 tick | 完整周期 40 tick |
| 弓侧移 | 20 tick 重选；0.3 翻转；±0.5；0.75/0.25 × 15² | 原版 `RangedBowAttackGoal` |
| 避 Creaking | 8 格 / 1.0 / 1.2（7 格内） | 原版 |
| 施法优先级 | 高于弓 | 施法期间不拉弓/射击/水平移动 |
| 战斗角色 / 侧翼 / 目标共享 / Retreat | 关闭 | 支援移动可参与；无战斗角色、无 `FLANK`、无目标共享 |
| Boids | 队形/间距 | 仅在小队关系中启用；不由 Boids 决定目标或进入区域 |
| 袭击生成 | `MOBMIND_ILLUSIONER` 波次表 `{0,0,0,0,0,1,0,1}` | 追加在 `RAVAGER` 之后；无额外奖励生成 |

## 8. 验收

- 法术：隐身（预热 10、施法 20、间隔 340、效果 1200）与失明（预热 10、施法 20、间隔 180、效果 400、困难且目标变化）的时序/音效/同步与同场景原版一致；`lastTargetId` 行为一致；不提前、不重复。
- 接管瞬间正在施法：客户端法术同步/粒子、手臂姿态、音效不丢失；计时不重置；施法期间停止水平导航并注视目标。
- 弓：20 tick 拉弓 + 20 tick 间隔；0.5 速度修正、15 格攻击半径、`seeTime`/侧移、1.6F 速度、精度、箭矢与 `SKELETON_SHOOT` 一致；施法期间不拉弓/射击，结束后恢复；不提前射击。
- 目标选择：受击同类警报（同具体类、排除攻击者已结盟者）、玩家/村民/铁傀儡、300 tick memory、幼年村民排除保持原版；Brain 不调用 `setTarget`。
- 避 `Creaking`：8 格触发、行走 1.0、7 格内冲刺 1.2 与可达逃跑点保持原版。
- 袭击：`MOBMIND_ILLUSIONER` 按波次表生成（普通第 5 波 1 只；困难第 5/7 波各 1 只；奖励波普通/困难 1 只、简单 0 只）；追加在 `RAVAGER` 之后，不改变既有类型的数量/顺序与首任队长；按原版 `joinRaid` 加入波次/Bossbar；队长死亡后按原版旗帜继承可被重新识别；可作为小队成员共享移动/支援站位，但不分配战斗角色、不共享目标、不做目标传播，也不创建额外首领。
- 袭击/巡逻移动 Goal 运行时不接管；拾旗、前往袭击、村庄穿行、庆祝、巡逻与 `Raider.aiStep` 加入、Bossbar 无回归。
- 无目标时 Brain 释放，村内 active raid 由共享穿村 Goal 跟随，非袭击保持原版；失去弓、骑乘、被拴住、死亡、离开细节层时释放，保留法术/弓状态，无旧宿主/旧路径残留。
- 客户端分身/粒子/音效表现保持不变；属性、经验、掉落、附魔、生成与既有袭击规则不变。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.illager.Illusioner`（`IllusionerMirrorSpellGoal`、`IllusionerBlindnessSpellGoal`）、`SpellcasterIllager`（`SpellcasterCastingSpellGoal`、`SpellcasterUseSpellGoal`）、`AbstractIllager`、`Raider`、`PatrollingMonster`、`RangedBowAttackGoal`、`AvoidEntityGoal`、`ProjectileUtil`、`Projectile`、`BowItem`、`Raid`（`spawnGroup`、`RaiderType`、`joinRaid`、`applyRaidBuffs`、`getLeader`）。
- Wiki（交叉核对，行为以源码为准）：[Illusioner](https://minecraft.wiki/w/Illusioner)、[Raid](https://minecraft.wiki/w/Raid)。
