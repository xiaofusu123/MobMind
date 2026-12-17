# 烈焰人优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `blaze`（烈焰人） |
| 维度 | 下界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

烈焰人是**空中缓降 + 三连火球/近战**的敌人：普通游走走原版 `PathNavigation`，战斗接近由 `BlazeAttackGoal` 直接写 `MoveControl` 的 wanted position，火球节奏由同一条攻击状态机管理。**本方案做原版框架内的走位/站位与攻击执行优化：Brain 负责战斗接近、视线与绕障；`BlazeAttackDriver` 等价保留原版攻击状态机；不改属性、攻击数值、火球参数与受水规则。**

- Brain 负责战斗接近、保持视线、绕障与高度；保留原版攻击距离、`lastSeen` 与高度补偿语义，不加入风筝/侧移。
- `BlazeAttackDriver` 复现 `BlazeAttackGoal` 的 60 tick 蓄力、三连火球（每发间隔 6 tick）、100 tick 冷却、2 格近战与 20 tick 间隔；火球散布、伤害、点燃、生成位置与音效不变。
- 保留 `aiStep` 缓降、`customServerAiStep` 的 `allowedHeightOffset` 高度补偿、受水伤害、火免疫、`DATA_FLAGS_ID` 蓄力标志与音效。
- 目标选择、`HurtByTargetGoal(this).setAlertOthers()`、无目标游走与随机视线保持原版；不新增目标、警报或目标传播；不分配角色、队伍、共享目标；不使用 Boids/Retreat。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与移动

- `Blaze extends Monster`；属性：`ATTACK_DAMAGE 6`、`MOVEMENT_SPEED 0.23`、`FOLLOW_RANGE 48`，生命默认 20；`xpReward = 10`。
- 寻路代价：`WATER -1`、`LAVA 8`、`DANGER_FIRE 0`、`DAMAGE_FIRE 0`；`isSensitiveToWater()` 返回 true；实体类型带火免疫。
- 没有专用 `MoveControl` 子类，也没有 `noGravity`。`aiStep` 在离地且垂直速度小于 0 时把 y 分量乘 0.6（缓降），并处理客户端烟雾与音效。
- 攻击中的接近使用 `getMoveControl().setWantedPosition(...)`；`MoveTowardsRestrictionGoal` 与 `WaterAvoidingRandomStrollGoal` 仍使用原版 `PathNavigation`。
- `customServerAiStep`：每 100 tick 用 `random.triangle(0.5, 6.891)` 重算 `allowedHeightOffset`；目标眼高高于自身眼高加偏移且可攻击时，按 `(0.3F - 当前垂直速度) * 0.3F` 给垂直速度加修正。

### 2.2 Goal 与目标选择

`registerGoals`：

- goal 4 `Blaze.BlazeAttackGoal`（Flag MOVE、LOOK，`requiresUpdateEveryTick` 为真）；
- goal 5 `MoveTowardsRestrictionGoal(this, 1.0)`；
- goal 7 `WaterAvoidingRandomStrollGoal(this, 1.0, 0.0F)`；
- goal 8 `LookAtPlayerGoal(Player, 8.0)`、`RandomLookAroundGoal`；
- targetSelector：goal 1 `HurtByTargetGoal(this).setAlertOthers()`、goal 2 `NearestAttackableTargetGoal<Player>(true)`。

目标选择没有门/破门 Goal；`setAlertOthers()` 无参数，受击时警报同具体类的烈焰人。

### 2.3 BlazeAttackGoal

- `canUse`：目标存在、存活且 `canAttack`；`start` 清零 `attackStep`；`stop` 清空蓄力状态与 `lastSeen`。
- 每 tick 递减 `attackTime`；按是否有视线维护 `lastSeen`。
- 距离平方 < 4（2 格内）且有视线：`attackTime <= 0` 时重置为 20 并调用 `doHurtTarget`；同时用 `MoveControl.setWantedPosition` 接近目标。
- 有视线且距离平方 < follow range 平方：`attackTime <= 0` 时推进 `attackStep`：
  - 第 1 步：`attackTime = 60`，`setCharged(true)`；
  - 第 2–4 步：`attackTime = 6`，每步发射 1 发 `SmallFireball`；
  - 第 5 步：`attackTime = 100`，`attackStep = 0`，`setCharged(false)`。
- 火球速度由目标相对位置与 `sqrt(sqrt(distanceSqr)) * 0.5` 计算，随机散布使用 `RandomSource.triangle`；生成位置为烈焰人身体上方附近。弹道、伤害与点燃继续由 `SmallFireball` 决定。
- 其余情况下，`lastSeen < 5` 仍用 `MoveControl.setWantedPosition` 追目标；否则停在该分支。
- 近战与远程共用同一 `attackTime` 字段；远程发射节奏由 `attackStep` 与 `attackTime` 共同决定。

### 2.4 火球与状态

- `setCharged` 修改 `DATA_FLAGS_ID` 第 0 位；`isOnFire()` 返回 `isCharged()`；蓄力标志由原版同步。
- `SmallFireball` 使用烈焰人作为 owner；火球参数、伤害、点燃与音效由原版处理；本方案不重写。
- `hurtServer`/`isInvulnerableTo` 等原版伤害规则保留；受水伤害与火免疫保持不变。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `blaze`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 有合法目标（只读 `getTarget()`）；
- 不处于正在运行的返回限制区/外部移动事件状态；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失、骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层或配置关闭时释放回原版。释放时清空驱动蓄力状态，并让原版 `BlazeAttackGoal` 从安全状态恢复；不得保留旧宿主、旧路径或陈旧火球时序。

### 3.2 移动与站位

- Brain 通过控制层设置 `MoveControl` 的 wanted position；继续使用原版 `MoveControl`/飞行移动，不把烈焰人改成地面 `PathNavigation` 单位。
- 移动语义保持原版：有视线且距离平方小于 follow range 平方时接近目标；目标过近（距离平方 <4）时按原版近战/接近分支执行；失去视线时按 `lastSeen` 规则短暂追击，之后停止。
- Brain 可优化绕障、视线与高度；不加入风筝、侧移、额外规避或新的攻击距离；`customServerAiStep` 的高度补偿与 `aiStep` 缓降在移动层之外继续生效。
- 无目标时释放，`MoveTowardsRestrictionGoal`/`WaterAvoidingRandomStrollGoal`/视线 Goal 按原版运行。

### 3.3 攻击驱动（`BlazeAttackDriver`）

- 等价复现 `BlazeAttackGoal` 的状态：
  - `attackStep`、`attackTime`、`lastSeen`、`charged`；`requiresUpdateEveryTick` 语义；
  - `canUse`：目标存在、存活且 `canAttack`；
  - 距离平方 <4、有视线且 `attackTime <= 0`：`attackTime = 20`，调用原版 `doHurtTarget`；
  - 有视线且距离平方 < follow range²、`attackTime <= 0`：按第 1 步 60/蓄力、第 2–4 步 6/发射、第 5 步 100/结束推进；火球按原版目标相对位置、`sqrt(sqrt(distanceSqr)) * 0.5` 与 `RandomSource.triangle` 生成；生成位置、弹道与音效沿用原版；
  - `stop`：`setCharged(false)`、`lastSeen = 0`。
- 驱动只负责攻击状态与火球/近战执行，不直接写 `MoveControl`；移动由 Brain 负责。两者共享只读的目标、视线与攻击状态。
- 接管时如果原版 `BlazeAttackGoal` 正在蓄力/攻击，按不低于原版的保守值重新开始攻击序列：不得提前火球、提前近战或缩短 60/6/100/20 的间隔。
- 释放时清除驱动状态，让原版 `BlazeAttackGoal` 恢复；不得提前触发或复制火球。

### 3.4 高度、缓降与状态

- `aiStep` 离地缓降（y × 0.6）与客户端烟雾/音效保持不变。
- `customServerAiStep` 每 100 tick 的 `allowedHeightOffset` 与垂直速度修正在 Brain 移动之外继续生效；Brain 不覆盖该修正、不修改 `allowedHeightOffset`。
- `setCharged`/`isCharged`/`isOnFire` 的同步语义保留；不为其他系统改写该状态。

### 3.5 目标、警报与角色

- `NearestAttackableTargetGoal<Player>` 与 `HurtByTargetGoal(this).setAlertOthers()` 保留；受击警报范围、同具体类过滤与原版一致。
- 战斗目标只读 `getTarget()`；Brain/驱动不新增目标、警报或目标传播。
- 不分配角色、队伍、侧翼或共享目标；不启用 Boids/Retreat；不将烈焰人作为袭击单位或首领。

### 3.6 不接管的状态

- 无目标时的随机游走、返回限制区、看向玩家、随机环顾：保持原版。
- 骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层、外部移动事件接管时释放回原版。
- 释放时保留当前生命、火球/攻击冷却以安全方式处理；不丢弃已生成的火球。

## 4. 保留项

- 属性：攻击 6、移动速度 0.23、follow range 48、生命 20、经验 10、掉落与受水伤害。
- 原版移动：`MoveControl` wanted position、`PathNavigation` 游走、`aiStep` 缓降、`customServerAiStep` 高度补偿。
- 攻击：蓄力 60 tick、三连发间隔 6 tick、100 tick 冷却、2 格近战与 20 tick 间隔、火球数量（每步 1 发）、散布、生成位置、伤害、点燃与音效。
- `BlazeAttackGoal` 的原版状态机和 `DATA_FLAGS_ID` 蓄力状态；驱动与它等价，释放后恢复原版 Goal。
- 目标选择、`HurtByTargetGoal(this).setAlertOthers()`；无目标游走/视线行为。
- 无目标、袭击/限制区规则、骑乘/被拴住等状态的释放；不新增角色/队伍/共享目标。

## 5. 禁止项

- 不修改属性、攻击伤害、移动速度、follow range、生命、经验或掉落；不修改受水伤害/火免疫。
- 不修改蓄力 60 tick、三连发间隔 6 tick、100 tick 冷却、近战 20 tick 间隔、2 格近战距离或火球数量。
- 不修改火球散布、速度计算、生成位置、伤害、点燃、音效或 `SmallFireball` 行为。
- 不删除或绕过 `BlazeAttackGoal`、`BlazeAttackDriver` 的等价状态；不提前火球/近战、不缩短冷却、不重复发射。
- 不修改 `aiStep` 缓降、`customServerAiStep` 高度补偿、`allowedHeightOffset` 或 `DATA_FLAGS_ID` 语义。
- 不把烈焰人改成地面寻路单位；不以自定义寻路替代战斗中的 `MoveControl`；不加入风筝/侧移/新规避。
- 不新增目标、警报或目标传播；不分配角色、队伍、侧翼、共享目标；不使用 Boids/Retreat。
- 不修改 `HurtByTargetGoal(this).setAlertOthers()` 的警报规则；不创建/晋升首领。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 战斗移动 | `BlazeAttackGoal` 直接写 `MoveControl.setWantedPosition` | Brain 按原版距离/视线/`lastSeen` 规则设置 wanted position；驱动不写移动 | 接近/停步/绕障与视线一致；无额外风筝 |
| 蓄力/三连发 | `BlazeAttackGoal` 的 `attackStep`/`attackTime`/`charged` | `BlazeAttackDriver` 等价复现 | 60 tick 蓄力、6 tick 间隔、100 tick 冷却一致 |
| 近战 | 2 格内 `doHurtTarget`、20 tick 间隔 | 驱动保留 | 距离/伤害/间隔一致；不提前 |
| 火球 | `SmallFireball`、`sqrt(sqrt(distanceSqr))*0.5`、triangle 散布 | 直接调用原版 | 数量/生成位置/散布/伤害/点燃/音效一致 |
| 缓降/高度 | `aiStep`、`customServerAiStep` | 不覆盖，继续运行 | 离地缓慢下落、高度补偿一致 |
| 目标/警报 | `NearestAttackableTargetGoal`、`HurtByTargetGoal(this).setAlertOthers()` | 保留 | 目标规则与受击警报一致 |
| 无目标游走/视线 | `MoveTowardsRestrictionGoal`、`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal` | 无目标释放回原版 | 无目标行为不变 |
| 释放 | 原版 `BlazeAttackGoal` 恢复 | 清驱动状态与蓄力，不提前攻击 | 无旧宿主/旧路径/旧火球时序残留 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 攻击 / 速度 / follow range | 6 / 0.23 / 48 | 不改 |
| 蓄力 / 三连发间隔 / 冷却 | 60 / 6 / 100 tick | 不改 |
| 近战距离 / 间隔 | 2 格 / 20 tick | 不改 |
| 火球速度公式 | `sqrt(sqrt(distanceSqr)) * 0.5` + triangle 散布 | 不改 |
| 缓降 | 离地且垂直速度 <0 时 y × 0.6 | 不改 |
| 高度偏移 | 每 100 tick `triangle(0.5, 6.891)` | 不改 |
| 角色 / 队伍 / 侧翼 / Boids / Retreat | 关闭 | 不启用 |

## 8. 验收

- 同场景对照原版：60 tick 蓄力后三连发、每发间隔 6 tick、随后 100 tick 冷却；2 格内近战每 20 tick 一次；火球数量、散布、生成位置、伤害、点燃与音效一致；不提前、不重复。
- Brain 移动保持原版接近/视线/`lastSeen`/距离规则，绕障与高度补偿一致；无额外风筝/侧移；无目标时释放。
- 接管时处于蓄力/攻击中不会提前攻击；释放后原版 Goal 恢复，无重复火球或旧状态。
- `aiStep` 缓降、`customServerAiStep` 高度补偿、`DATA_FLAGS_ID` 蓄力、受水伤害与火免疫不变。
- 目标选择与受击警报规则不变；不出现角色、队伍、共享目标、目标传播。
- 释放/死亡/骑乘/离开细节层无旧宿主、旧路径或旧移动吸收残留。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Blaze`（`BlazeAttackGoal`、`aiStep`、`customServerAiStep`）、`SmallFireball`、`HurtByTargetGoal`、`MoveControl`。
- Wiki（交叉核对，行为以源码为准）：[Blaze](https://minecraft.wiki/w/Blaze)。
