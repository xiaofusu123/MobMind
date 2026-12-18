# 女巫优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `witch`（女巫） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md) |
| 相关文档 | [唤魔者](evoker.md)、[幻术师](illusioner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

女巫是原版药水支援/远程单位，不是弩手也不是近战。**本方案做原版框架内的行为优化：不改属性，不改原版药水种类、效果、数值、60 tick 投掷节奏、10 格射程与弹道；只优化移动/站位、治疗目标筛选、自饮决策与投掷决策。**

- Brain 负责移动、站位与绕障；保持 10 格投掷距离与视线，不加入侧移/风筝。
- `WitchThrowDriver` 等价 `RangedAttackGoal` 的 60 tick 投掷、10 格射程与视线条件；不改变 `performRangedAttack` 的药水选择、弹道与音效。
- `WitchDrinkDriver` 把原版每 tick 随机自饮改为按原版条件的确定性优先级；药水、使用时间、效果、`SPEED_MODIFIER_DRINKING` 与 `DATA_USING_ITEM` 不变。
- `WitchHealTargetGoal` 收紧治疗目标候选：只选 active raid 中受伤的 `Raider`，优先最低生命比例；保留原版搜索间隔、冷却与 `attackPlayersGoal.canAttack` 联动。战斗目标仍由原版 `targetSelector` 选择。
- 投掷决策：治疗目标已无治疗需求、目标失效或正在饮用时不投掷；不进入新的 60 tick 冷却，不消耗药水，不改变有实际投掷时的 60 tick 间隔。
- 不改战斗目标选择、受击警报、袭击加入/离开、队长与旗帜关系；不分配战斗角色、不共享目标；作为袭击小队成员参与共享移动和支援站位；Boids 可用于队形/间距，不承担包抄；不启用 Retreat 或攻击节奏控制。
- 女巫的迅捷自饮属于原版能力：在跟随/支援状态与小队或共享路点分离时，可按原版自饮流程触发迅捷药水；不修改基础属性、药水效果、等级或使用时间。
- 不改变 `HurtByTargetGoal(this, Raider.class)` 不警报同类的行为；不改变女巫在袭击中的治疗/支援定位。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与属性

- `Witch extends Raider implements RangedAttackMob`。
- 属性：生命 26、移动速度 0.25；`getDamageAfterMagicAbsorb` 对 `WITCH_RESISTANT_TO` 伤害保留 15%，自身伤害为 0。
- 女巫在袭击波次中通过 `Raid.RaiderType.WITCH` 生成；`Raider.aiStep` 也会让女巫加入附近 active raid。`canBeLeader()` 为 false，`applyRaidBuffs` 为空；本方案不改变这些规则。

### 2.2 目标选择与治疗目标

- `HurtByTargetGoal(this, Raider.class)`：受击后选攻击者，忽略来自 `Raider` 的伤害来源；**没有** `setAlertOthers()`，不警报同类。
- `NearestHealableRaiderTargetGoal<Raider>`：
  - 构造参数：`Raider.class`、`mustSee=true`、搜索间隔 500（`reducedTickDelay(500)` = 250 tick）、选择器 `hasActiveRaid() && candidate.getType() != WITCH`。
  - `canUse`：自身冷却 >0 或 `random.nextBoolean()` 为 false 时不选（50% 概率门）；非 active raid 时不选；然后查找目标。
  - `start`：冷却设为 `reducedTickDelay(200)` = 100 tick，并写入目标。
  - 目标条件不检查目标是否受伤或已有再生效果；可能选中满血或已有效果的 Raider。
- `NearestAttackableWitchTargetGoal<Player>`：`canAttack` 由 `aiStep` 按治疗目标冷却切换；冷却 >0 时不能选择玩家目标。
- 女巫 `aiStep` 每 tick 递减治疗目标冷却，冷却 ≤0 时允许攻击玩家、>0 时禁止；`HurtByTargetGoal` 与治疗/攻击目标的优先级保持原版。
- 战斗目标选择（受击、玩家、治疗目标）保持原版；只有治疗目标候选的筛选与优先级按 3.3 调整。

### 2.3 投掷与药水选择

- `RangedAttackGoal(this, 1.0, 60, 10.0F)`：
  - 最小 = 最大攻击间隔 60 tick；速度修饰符 1.0；攻击半径 10 格。
  - `seeTime`：有视线 +1、无视线清零；距离 >10 格或 `seeTime < 5` 时向目标移动，否则停止导航；视线朝向使用 30°/30°。
  - 到攻击时刻且有视线时调用 `performRangedAttack`；没有侧移或规避 Goal。
- `performRangedAttack`：
  - 正在饮用时不投掷。
  - 目标为 `Raider`：生命 ≤4 用 `Healing`，否则用 `Regeneration`；投掷后清空目标。
  - 目标为玩家：水平距离 ≥8 且无缓慢用 `Slowness`；目标生命 ≥8 且无中毒用 `Poison`；距离 ≤3、无虚弱且 25% 随机用 `Weakness`；否则用 `Harming`。
  - 投掷带目标速度预判：`target.getDeltaMovement()` 加到 x/z，`y` 减去 1.1 后再加水平距离的 0.2；以 0.75 速度、8.0 散布发射 `ThrownSplashPotion`。
  - 音效 `WITCH_THROW`；药水效果、弹道、伤害与命中判定完全由原版承担。

### 2.4 自饮状态

- `aiStep`：未饮用时按随机判定选药：
  - 15% 且 `isEyeInFluid(WATER)` 且无 `WATER_BREATHING` → `WATER_BREATHING`；
  - 15% 且（着火或最后伤害来源属于 `IS_FIRE`）且无 `FIRE_RESISTANCE` → `FIRE_RESISTANCE`；
  - 5% 且生命 < 最大生命 → `HEALING`；
  - 50% 且目标存在、无 `SPEED`、目标水平距离平方 >121 → `SWIFTNESS`。
- 选中后：主手放入对应药水；`usingTime = getUseDuration(this)`；`setUsingItem(true)`；播放 `WITCH_DRINK`；添加 `SPEED_MODIFIER_DRINKING`（`drinking`，-0.25 ADD_VALUE）。
- 饮用中：`usingTime--`，≤0 时 `setUsingItem(false)`、清空主手、应用药水效果（含 `POTION_DURATION_SCALE`）、触发 `GameEvent.DRINK`、移除 `SPEED_MODIFIER_DRINKING`。
- `DATA_USING_ITEM` 同步饮用状态；`isDrinkingPotion()` 为真时 `performRangedAttack` 不投掷。粒子广播按原版 7.5E-4 概率触发。
- 自饮逻辑的随机判定是自饮部分唯一改变的行为；药水效果、使用时间、消耗主手、速度修饰符、音效与粒子保持原版。

### 2.5 继承的 Goal 与袭击

- `Raider.registerGoals()` 的 `ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration` 保留。
- 自身 Goal：`FloatGoal`、`RangedAttackGoal`、`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal`。
- `Raider.aiStep`、`Raider.die`、`Raider.pickUpItem` 的袭击加入/队长/旗帜逻辑保留。
- `canBeLeader()` false；`applyRaidBuffs` 为空；袭击波次生成与加入规则不变；女巫不进入战斗角色层，但可作为袭击小队成员参与共享移动和支援站位。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `witch`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 有合法目标（`getTarget()` 为玩家或 `Raider`）；
- 无目标时不进入本 Brain；村庄内由 [袭击方案](../events/raid.md) 的共享穿村 Goal 负责支援跟随，村外由原版 `PathfindToRaidGoal` 负责；
- 不处于正在运行的袭击移动 Goal（`ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`）；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失、骑乘/被骑乘、被拴住、noAI、进入袭击移动 Goal、死亡/移除、离开细节层或配置关闭时释放回原版。释放时保留当前 `usingTime`、主手药水、`DATA_USING_ITEM`、`SPEED_MODIFIER_DRINKING` 与治疗目标冷却，不取消正在进行的饮用。无目标时 Brain 释放；在 active raid 村庄内由共享穿村 Goal 负责支援跟随，非袭击/非共享小队时原版游走继续。

### 3.2 移动与站位

- Brain 使用原版 `PathNavigation`（Native 后端）接近/保持投掷位置；目标 10 格投掷距离与视线，绕障、避免与友军重叠。无目标时由袭击共享穿村 Goal 跟随小队；有目标时在支援站位和自身 10 格射程内行动，仍使用自己的目标。
- `WitchThrowDriver` 负责攻击时机与视线条件：保持 `seeTime`、10 格判断、60 tick 间隔与 30°/30° 注视；当距离 >10 格或 `seeTime < 5` 时由 Brain 向目标移动，否则停止水平移动。
- 普通接近不得进入无可返回路线的区域；目标在不可返回区域时按 [袭击方案](../events/raid.md) 第 4 节处理（边缘投掷/攻击优先，边缘无法命中再允许进入，不因无返回路线停止追击）。
- **不加入侧移、风筝、躲避近战或新增规避 Goal**；这些未纳入本方案。
- Core 保留浮水/游泳（`FloatGoal`，JUMP）；不改变移动速度属性与寻路代价。
- 无目标时：在 active raid 村庄内由共享穿村 Goal 跟随；非袭击/非共享小队时随机游走、看向玩家、随机环顾保持原版。Boids 只在共享小队关系中提供有限分离/聚合/支援站位，不承担包抄偏置、不改目标。

### 3.3 治疗目标筛选

- 用 `WitchHealTargetGoal` 取代原版 `NearestHealableRaiderTargetGoal` 的候选筛选/优先级；其余搜索节奏沿原版：
  - 仅 active raid；只选 `Raider`；排除女巫；`mustSee=true`；跟随距离内；
  - 保留 500 tick（折半 250 tick）随机搜索间隔与 50% 随机门；
  - 保留 100 tick 起始冷却，以及冷却 >0 时 `attackPlayersGoal.canAttack=false`、冷却 ≤0 时恢复的联动；
  - 选中后写入 `Raider` 目标；`performRangedAttack` 仍按原版 `Healing`（≤4）/`Regeneration`（>4）选择，投掷后清空目标。
- 新增候选条件：
  - 只选生命 < 最大生命的袭击者；
  - 已有 `Regeneration` 且生命 > 4 的袭击者不重复选中；
  - 生命 ≤4 的袭击者仍可选中，优先使用原版 `Healing`；
  - 多个合格候选时优先生命比例最低者，生命比例相同按原版最近距离选择。
- 治疗目标仍属于 `Raider` 目标选择通道；战斗目标选择（受击、玩家）不变；不新增目标类型、不向其他实体传播目标。
- 不改变治疗药水效果、投掷间隔/射程/弹道，不把女巫改成输出单位。
- 这是目标选择的窄例外：只收紧治疗目标候选，见架构 D-24。

### 3.4 自饮决策

- `WitchDrinkDriver` 复现原版 `aiStep` 的饮用/消耗流程，保留 `usingTime`、主手药水、`setUsingItem`、`GameEvent.DRINK`、药水效果、音效与粒子。
- 未饮用时使用**确定性优先级**，前三个原版条件保持：
  1. `isEyeInFluid(WATER)` 且无 `WATER_BREATHING` → `WATER_BREATHING`；
  2. 着火或最后伤害来源属于 `IS_FIRE` 且无 `FIRE_RESISTANCE` → `FIRE_RESISTANCE`；
  3. 生命 < 最大生命 → `HEALING`；
  4. 无 `SPEED`，且“目标存在、目标水平距离平方 >121”**或**“处于共享小队支援跟随且与小队/共享路点已明显分离” → `SWIFTNESS`。
- 第 4 条是把既有迅捷自饮用于跟随的触发扩展，不新增药水、效果、等级、使用时间或属性。其余条件与原版一致。
- 不再使用 15%/15%/5%/50% 随机判定；这只改变判定方式。迅捷自饮是女巫的原版能力，不属于属性修改。
- 当前确定性自饮重定向只在 Brain 活跃时生效；无目标支援跟随 Goal 不在 Brain 中，因此计划必须让“跟随态分离”的迅捷条件能在该状态下判定并触发。非跟随状态的普通女巫不新增该触发。
- 饮用开始时设置 `usingTime`、放入主手药水、播放 `WITCH_DRINK`、添加原版 `SPEED_MODIFIER_DRINKING`（-0.25 ADD_VALUE）；结束时清空主手、应用效果、触发 `GameEvent.DRINK`、移除该修饰符。
- **不改属性**；`SPEED_MODIFIER_DRINKING` 是原版临时修饰符，原样保留，不新增持久属性修饰符。
- 正在饮用时 `isDrinkingPotion()` 为真，`WitchThrowDriver`/`performRangedAttack` 不投掷；释放时保留饮用进度，由原版继续。

### 3.5 投掷决策

- 在实际投掷前检查：
  - 目标存活、仍在有效范围/视线内；
  - 目标不是已经不需要治疗的 `Raider`（按 3.3 条件：满血，或已有 `Regeneration` 且生命 > 4）；
  - 当前未饮用（`isDrinkingPotion()` 为假）；
  - 否则不投掷、不消耗药水、不播放投掷音效、不进入新的 60 tick 冷却。
- 对玩家目标，药水选择完全沿用原版（`Slowness`/`Poison`/`Weakness`/`Harming`）；对 `Raider` 目标，仍用原版 `Healing`/`Regeneration` 判定。
- 有实际投掷时保持 60 tick 最小/最大间隔、10 格射程、0.75 速度、8.0 散布、目标速度预判与 `WITCH_THROW` 音效；不改变伤害与效果。
- 不通过投掷决策改变战斗目标选择，不新增目标、警报或目标传播。

### 3.6 目标、袭击与角色

- 受击目标、玩家目标、治疗目标冷却与 `attackPlayersGoal.canAttack` 联动保留；3.3 只收紧治疗候选。
- 袭击加入/离开、死亡移除、旗帜/队长逻辑与 `canBeLeader=false` 保留；女巫不创建或晋升首领。
- 不进入战斗角色层，不共享目标、不分配战斗角色；作为袭击小队成员参与共享移动和支援站位；Boids 可用于队形/间距，不承担侧翼/包抄；不启用 Retreat。
- 不改变 `applyRaidBuffs`（空）与 `Raid.RaiderType.WITCH` 的生成规则。

### 3.7 不接管的状态

- 无目标时的随机游走、看向玩家、随机环顾、浮水与非跟随自饮保持原版；active raid 村庄内的支援跟随由袭击共享移动 Goal 处理，跟随状态可触发既有迅捷自饮。
- 正在运行的袭击移动 Goal：不接管。
- 骑乘/被骑乘（包括命令/整合包放在坐骑上）、被拴住、noAI、死亡/移除、离开细节层：释放回原版。
- 正在饮用或 `usingTime > 0` 时释放：保留饮用状态；原版 `aiStep` 继续消耗与生效。

### 3.8 释放清理

- 释放 Brain 的移动意图、旧路径、`seeTime`/投掷计时与占位；不回退药水效果、不丢弃主手药水、不修改治疗冷却。
- 下一个完整 tick 由原版 `RangedAttackGoal`/`NearestHealableRaiderTargetGoal` 恢复；释放后不留下旧宿主、旧目标或旧移动吸收。

## 4. 保留项

- 属性：生命 26、移动速度 0.25、`getDamageAfterMagicAbsorb` 的魔法抗性；不新增属性修饰符（原版 `drinking` -0.25 临时修饰符除外）。
- `HurtByTargetGoal(this, Raider.class)` 不警报同类；战斗目标选择、治疗目标类型（Raider）、`attackPlayersGoal` 冷却联动。
- 60 tick 投掷节奏、10 格射程、`Healing`/`Regeneration`/`Slowness`/`Poison`/`Weakness`/`Harming` 选择规则、目标速度预判、0.75 速度、8.0 散布、`ThrownSplashPotion` 与音效。
- 自饮药水种类、条件、使用时间、效果、主手消耗、`SPEED_MODIFIER_DRINKING`、`DATA_USING_ITEM`、`WITCH_DRINK`、粒子。
- 女巫的袭击波次生成、`Raider.aiStep` 加入/离开、`canBeLeader=false`、`applyRaidBuffs` 为空、旗帜与队长继承关系。
- 生命/伤害/药水效果/掉落/经验/装备/生成；不分配战斗角色、不做目标传播、不共享目标；可参与小队支援移动和 Boids 队形，不承担侧翼/包抄。
- 不创建或晋升首领；不修改 `Raid` 的波次/生成/队长逻辑。

## 5. 禁止项

- 不修改女巫的属性（生命、速度、魔法抗性等）；不新增持久属性修饰符；不修改原版 `drinking` -0.25 临时修饰符。
- 不改变药水种类、效果、数值、60 tick 投掷间隔、10 格射程、0.75 速度、8.0 散布、目标速度预判、`ThrownSplashPotion` 或音效。
- 不改变 `HurtByTargetGoal(this, Raider.class)` 不警报同类；不新增受击警报或目标传播。
- 不新增治疗目标类型（只选 `Raider`），不治疗非 Raider 友军；不改变女巫不攻击村民、优先治疗袭击者的定位。
- 不删除、替换或绕过 `RangedAttackGoal`、`NearestHealableRaiderTargetGoal`、`NearestAttackableWitchTargetGoal`、`HurtByTargetGoal` 而不提供等价驱动。
- 不写、不清零、不重置 `usingTime`、`DATA_USING_ITEM`、主手药水、治疗目标冷却或 `attackPlayersGoal.canAttack`（除原版联动外）。
- 不加入侧移、风筝、躲避近战、额外规避、群体投掷、预判落点、新药水、新效果、新攻击方式；这些不在本方案。
- 不分配战斗角色、不做目标传播、不共享目标；Boids 仅用于小队分离/聚合/支援站位，不承担侧翼/包抄；不启用 Retreat；不把女巫当作袭击指挥官。
- 不创建/晋升首领；不修改 `Raid.RaiderType`、袭击波次/队长/旗帜、`applyRaidBuffs` 或生成。
- 不修改击中/NBT/网络/客户端；不把女巫档案硬编码进核心。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 移动/站位 | `RangedAttackGoal` 的接近/停步 + Brain 站位 | Brain 负责走位；`WitchThrowDriver` 负责 60 tick/10 格/视线 | 距离、视线、停步与原版一致；无侧移 |
| 投掷时机 | `RangedAttackGoal` 60 tick | `WitchThrowDriver` 保持 60 tick 与 30°/30° 注视 | 投掷周期、声音、药水弹道一致 |
| 药水选择/弹道 | `Witch.performRangedAttack` | 直接调用原版；Raider/Player 规则不变 | 药水种类、效果、预判、0.75/8.0、音效一致 |
| 治疗目标 | `NearestHealableRaiderTargetGoal` | `WitchHealTargetGoal` 收紧候选、优先低生命；保留间隔/冷却/玩家目标联动 | 只选受伤目标、跳过满血/再生（>4）、优先低生命；战斗目标不变 |
| 自饮 | `Witch.aiStep` 随机条件 | `WitchDrinkDriver` 确定性优先级，原版药水/使用时间/效果 | 与已满足条件的原版路径一致；药水/音效/修饰符不变 |
| 跟随态迅捷自饮 | 原版条件要求目标与距离 | 非 Brain 的支援跟随状态也要能触发第 4 条迅捷条件 | 无目标女巫可跟上小队；非跟随女巫不新增触发；药水/效果/时间不变 |
| 饮用状态 | `DATA_USING_ITEM`/`usingTime`/主手 | 原版字段与同步保留 | 饮用期间不投掷；释放后继续；无残留 |
| 受击警报 | `HurtByTargetGoal(this, Raider.class)` | 不改 | 不警报同类；Raider 伤害来源被忽略 |
| 袭击关系 | `Raider` Goals/`aiStep`/`canBeLeader=false` | 不改；袭击移动 Goal 运行时不接管 | 加入/离开、旗帜/队长继承、`applyRaidBuffs` 空不变 |
| 共享穿村/支援跟随 | 原版随机穿村；MobMind 共享路线 + 独立 MOVE Goal | 村内无目标由袭击方案跟随；本 Brain 有目标时才接管 | 无目标仍跟随；非袭击游走不变；不阻塞旗帜/招募/庆典 |
| Boids 支援队形 | 原版无；`MovementOverlay` | 仅做分离/聚合/对齐，有限转向，不替代路径 | 不脱离小队；不承担侧翼/包抄；不单独决定进入区域 |
| 目标/角色 | 原版 `targetSelector`；本方案无战斗角色 | 只收紧治疗目标；不分配战斗角色/不共享目标 | 无战斗角色、无目标传播、无共享目标 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 生命 / 速度 | 26 / 0.25 | 不改 |
| 投掷间隔 / 射程 | 60 tick / 10 格 | 不改 |
| 投掷速度 / 散布 | 0.75 / 8.0 | 不改 |
| 药水选择 | 原版 `Healing`/`Regeneration`/`Slowness`/`Poison`/`Weakness`/`Harming` | 不改 |
| 治疗搜索 | 500 tick（折半 250）/ 50% gate / 100 tick 冷却 | 保留原版节奏 |
| 治疗候选 | active raid、Raider、存活、可见、生命 < 最大、非满血；`Regeneration` 且生命 >4 跳过；低生命优先 | 3.3 |
| 自饮优先级 | 水下呼吸 → 抗火 → 治疗 → 迅捷 | 确定性；迅捷可在跟随态由小队距离触发；药水与效果不变 |
| `SPEED_MODIFIER_DRINKING` | `drinking`，-0.25 临时修饰符 | 沿用原版 |
| 治疗冷却期间玩家目标 | `attackPlayersGoal.canAttack=false` | 保留原版联动 |
| 战斗角色 / 侧翼 / 目标共享 / Retreat | 关闭 | 支援移动可参与；无战斗角色、无侧翼/包抄、无目标共享 |
| Boids | 队形/间距 | 仅共享小队关系中启用；不由 Boids 决定目标或进入区域 |

## 8. 验收

- **移动与站位**：女巫保持 10 格与视线时停步投掷、超出射程或视线不足时接近；没有侧移/风筝；60 tick 投掷周期与同场景原版一致；浮水/游走无回归。
- **治疗目标**：只选择 active raid 中受伤的 Raider；满血目标与 `Regeneration` 且生命 >4 的目标不被选；生命 ≤4 的受伤目标仍可使用 Healing；多候选优先最低生命比例；500 tick/50% gate、100 tick 冷却与玩家目标锁定联动保持原版；战斗目标选择不变。
- **自饮**：满足原版条件时按确定性优先级自饮；跟随态可与小队/路点分离作为迅捷触发，且该触发不依赖 Brain 活跃；饮用/消耗/效果/音效/`DATA_USING_ITEM`/`SPEED_MODIFIER_DRINKING` 与同场景原版一致；不新增药水/效果；不修改属性。
- **投掷决策**：无治疗需求、目标失效或正在饮用时不投掷、不播放投掷音效、不进入新的 60 tick 冷却；有实际投掷时仍为 60 tick、10 格、0.75/8.0、目标预判与音效；不增加目标/警报/传播。
- **目标/袭击**：`HurtByTargetGoal` 不警报同类；`canBeLeader=false`、`applyRaidBuffs` 为空、袭击加入/离开与旗帜继承不变；不分配战斗角色、不共享目标；在小队中可参与共享移动/支援站位。
- **释放**：无目标、袭击移动 Goal、骑乘、被拴住、noAI、死亡、离开细节层时释放 Brain；保留饮用与冷却状态；无旧宿主/旧路径残留。无目标时是否仍在跟随由袭击共享移动 Goal 决定，非袭击保持原版。
- **不变项**：属性、药水种类/效果/数值、投掷间隔/射程/弹道、掉落、经验、装备、生成、袭击波次/队长不变；不执行上述未纳入的行为。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Witch`（`aiStep`、`performRangedAttack`、`registerGoals`、`getDamageAfterMagicAbsorb`）、`Raider`、`RangedAttackGoal`、`NearestHealableRaiderTargetGoal`、`NearestAttackableWitchTargetGoal`、`ThrownSplashPotion`、`HurtByTargetGoal`、`PotionContents`、`MobEffects`。
- Wiki（交叉核对，行为以源码为准）：[Witch](https://minecraft.wiki/w/Witch)、[Raid](https://minecraft.wiki/w/Raid)。
