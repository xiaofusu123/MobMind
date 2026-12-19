# 恶魂优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `ghast`（恶魂） |
| 维度 | 下界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

恶魂是**飞行 + 蓄力火球**的大型远程单位，移动由 `GhastMoveControl` 与 `travelFlying` 完成，火球由 `GhastShootFireballGoal` 统一管理蓄力、发射与冷却；它没有近战 Goal，也没有受击警报。**本方案做原版框架内的飞行走位/站位优化：Brain 负责保持 64 格内视线与高度；`GhastFlightDriver` 复用原版 MoveControl；`GhastLookDriver` 保留原版朝向；`GhastShootFireballGoal` 不重写；不改属性、弹道、爆炸威力与反射规则。**

- Brain 只在有目标时接管飞行移动；目标消失、超出条件或释放后，原版 `RandomFloatAroundGoal` 恢复。
- 火球继续由原版 `GhastShootFireballGoal` 执行：64 格与视线、10 tick 音效、20 tick 发射、`chargeTime=-40`、`ExplosionPower` 与 `LargeFireball` 完全不变。
- `GhastLookDriver` 复现 `GhastLookGoal` 的 `faceMovementDirection`；`GhastMoveControl` 与 `travelFlying` 不改。
- 目标选择只接受玩家；`enableGhast=true` 时垂直过滤由原版 `<=4.0` 放宽到 `<=16.0`，`enableGhast=false` 时回退原版 `<=4.0`；不新增目标类型、警报或目标传播；不分配角色、队伍、共享目标；不使用 Boids/Retreat。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与飞行

- `Ghast extends Mob implements Enemy`；属性：`MAX_HEALTH 10`、`FOLLOW_RANGE 100`、`CAMERA_DISTANCE 8`、`FLYING_SPEED 0.06`；`xpReward = 5`。
- 构造函数把 `moveControl` 设为 `new Ghast.GhastMoveControl(this, false, () -> false)`；`travel` 调用 `travelFlying(..., 0.02F)`；`checkFallDamage` 为空，`onClimbable` 返回 false。
- `GhastMoveControl` 的 `MOVE_TO` 按 `floatDuration` 节流，向 wanted position 累加 `FLYING_SPEED * 5.0 / 3.0` 的速度，并用 `canReach` 做碰撞检查；普通恶魂传入 `careful=false`、`shouldBeStopped=false`。
- 没有使用 `PathNavigation` 的 Goal；`RandomFloatAroundGoal` 通过 `MoveControl.setWantedPosition` 选择随机飞行目标。
- `GhastLookGoal` 的 `requiresUpdateEveryTick` 为真；每 tick 调用 `Ghast.faceMovementDirection(this.ghast)`，按当前速度设定朝向；它不直接扫视目标。

### 2.2 Goal 与目标选择

`registerGoals`：

- goal 5 `RandomFloatAroundGoal`（Flag MOVE）：在自身 ±16 格范围内选点（受 home 限制，最多 64 次尝试），把目标交给 `MoveControl`；
- goal 7 `GhastLookGoal`（Flag LOOK）；
- goal 7 `GhastShootFireballGoal`（没有设置 Goal Flag）；
- targetSelector：goal 1 `NearestAttackableTargetGoal<Player>`，构造参数为随机间隔 10、需要视线、不要求可达；原版过滤条件为 `|目标.y - 自身.y| <= 4.0`。`GhastTargetingMixin` 在 `registerGoals` 末尾以相同构造参数重建该 Goal：`enableGhast=true` 时过滤为 `<=16.0`，关闭时保持 `<=4.0`。

目标选择没有 `HurtByTargetGoal`，没有门/近战 Goal，也没有同类警报。

**索敌高度差说明**：`|目标.y - 自身.y|` 过滤只在 `NearestAttackableTargetGoal` 选择目标时检查。目标锁定后，`TargetGoal.canContinueToUse()` 不再重检 y 差；但如果目标中途丢失，重新索敌仍受当前过滤限制（`enableGhast=true` 为 `<=16`，关闭时为原版 `<=4`）。`GhastFlightDriver` 的 4 格高度差仍只是是否请求调整高度的战斗站位阈值，不是索敌过滤。

### 2.3 GhastShootFireballGoal

- `canUse`：目标存在；`start`：`chargeTime = 0`；`stop`：`setCharging(false)`；`requiresUpdateEveryTick()` 为真。
- 每 tick：目标与自身距离平方 < 4096（64 格）且有视线时，`chargeTime++`；
  - `chargeTime == 10` 播放音效事件 1015；
  - `chargeTime == 20` 生成 `LargeFireball`，爆炸威力使用 `getExplosionPower()`（默认 1，可由 NBT `ExplosionPower` 覆盖），生成在恶魂视线前方 4 格，方向由目标相对位置计算，并把 `chargeTime` 置为 -40；
- 目标超出 64 格或没有视线时，只在 `chargeTime > 0` 时递减；
- 每 tick 以 `setCharging(chargeTime > 10)` 同步充能状态。
- 该 Goal 没有 Goal Flag，因此 Brain 的 MOVE/LOOK 接管不会停掉它；火球节奏由它继续执行。

### 2.4 火球反射与无敌

- `isReflectedFireball` 判断直接实体是否为 `LargeFireball` 且伤害来源实体是否为玩家。
- `hurtServer`：反射火球分支调用 `super.hurtServer(..., 1000.0F)` 并返回 true；其他伤害先看 `isInvulnerableTo`。
- `isInvulnerableTo` 对反射火球有专门分支，普通无敌规则照旧。
- 恶魂没有近战攻击，`doHurtTarget` 不参与战斗；目标消失或超出范围时由 `GhastShootFireballGoal` 的 `canUse` 与目标选择器决定。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `ghast`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 有合法目标（只读 `getTarget()`）；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失、骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层或配置关闭时释放回原版。释放后 `RandomFloatAroundGoal` 与 `GhastLookGoal` 自动恢复；`GhastShootFireballGoal` 始终保留。

### 3.2 飞行移动与站位

- Brain 通过 `GhastFlightDriver` 设置 `MoveControl` 的 wanted position；不替换 `GhastMoveControl`、不修改 `travelFlying` 的飞行物理、碰撞检查与 `floatDuration` 节流。
- 有目标时，飞行目标点用于保持原版 64 格内且可见的交战位置：目标太远、失去视线或垂直差距过大时接近/调整高度；避免无目标随机漂浮与战斗目标竞争。
- 不使用 `PathNavigation`，不把恶魂改成地面寻路单位；不加入新攻击方式、近战、门行为或额外规避。
- 无目标时释放，原版 `RandomFloatAroundGoal` 在自身 ±16 格/最多 64 次尝试/受 home 限制的规则下继续。
- 高度调整不修改 `FLYING_SPEED`、`follow range` 或 `travelFlying` 的 0.02F 系数。

### 3.3 朝向驱动（`GhastLookDriver`）

- 复现 `GhastLookGoal`：每 tick 调用原版 `Ghast.faceMovementDirection`，按速度设定朝向。
- `GhastShootFireballGoal` 继续使用原版 `getViewVector` 计算生成位置；`GhastLookDriver` 不改为持续注视目标，不改变火球方向/生成位置。
- 无目标时释放，原版 `GhastLookGoal` 恢复。

### 3.4 火球与反射

- `GhastShootFireballGoal` 原样保留，Brain 不接管其 `chargeTime`、蓄力音效、发射、40 tick 冷却和 `setCharging` 同步。
- 64 格/视线门槛、10/20 tick、`ExplosionPower`、`LargeFireball` 生成位置与方向、反射 1000 伤害分支、`isInvulnerableTo` 全部不变。
- 不通过 Brain 生成火球、不复制 `LargeFireball`、不提前/延迟发射。

### 3.5 目标与角色

- 目标选择只接受玩家，其余构造参数保持原版（随机间隔 10、需要视线、不要求可达）；垂直过滤在 `enableGhast=true` 时为 ≤16，关闭时回退原版 ≤4；没有 `HurtByTargetGoal`、没有同类警报。
- Brain 只读 `getTarget()`；不新增目标、警报或目标传播。
- 不分配角色、队伍、侧翼或共享目标；不启用 Boids/Retreat；不创建/晋升首领。

### 3.6 不接管的状态

- 无目标时的随机浮空、随机游走、朝向与 `GhastLookGoal`：保持原版。
- 骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层、目标失效时释放回原版。
- 释放时不取消正在进行的 `GhastShootFireballGoal` 蓄力/冷却；火球状态继续由原版管理。

## 4. 保留项

- `GhastMoveControl`、`travelFlying` 的飞行移动、碰撞检查、无摔落伤害、不可攀爬。
- `RandomFloatAroundGoal`、`GhastLookGoal`、`GhastShootFireballGoal` 与全部构造参数；`GhastShootFireballGoal` 不设 Goal Flag。
- 64 格与视线门槛、10 tick 音效、20 tick 发射、`chargeTime=-40`、`ExplosionPower` 默认值与 NBT 覆盖。
- `LargeFireball` 的弹道、爆炸、点燃；火球反射的 1000 伤害分支与 `isInvulnerableTo` 特殊处理。
- 玩家目标选择的 y 差过滤（`enableGhast=true` 时 `<=16`，关闭时原版 `<=4`；仅首次索敌，锁定后不再重检 y 差，丢失目标后重新索敌仍受当前过滤限制）；无 `HurtByTargetGoal`、无近战、无门行为。
- 属性、经验、音效、生成规则与 `getMaxSpawnClusterSize() = 1`；`GhastLookGoal` 的 `faceMovementDirection` 语义由 `GhastLookDriver` 等价保留。

## 5. 禁止项

- 不修改属性、生命、飞行速度、follow range、经验或生成规则。
- 不删除或替换 `GhastMoveControl`、`GhastLookGoal`、`GhastShootFireballGoal`；不改写 `travel`、`hurtServer`、`isInvulnerableTo`。
- 不修改 64 格/视线门槛、10/20 tick、`chargeTime=-40`、`ExplosionPower`、火球生成位置、方向、弹道或反射 1000 伤害分支。
- 不修改 `GhastLookGoal` 的 `faceMovementDirection` 语义；不改成持续注视目标。
- 不把恶魂改成地面寻路单位；不使用 `PathNavigation` 替代 `GhastMoveControl`。
- 不把首次索敌的垂直过滤改成 `>16` 或无条件跨高度；关闭 `enableGhast` 时必须回退原版 `<=4` 行为。
- 不新增近战、门行为、目标、警报或目标传播；不分配角色、队伍、侧翼、共享目标；不使用 Boids/Retreat。
- 不允许 Brain 停掉或提前重置 `GhastShootFireballGoal`；不复制火球生成。
- 不创建/晋升首领；不修改 `Raid`、事件或掉落。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 飞行移动 | `GhastMoveControl`/`travelFlying`，`RandomFloatAroundGoal` 设 wanted | Brain/`GhastFlightDriver` 设置 wanted；原版 MoveControl 执行 | 飞行速度、碰撞与无摔落伤害一致；无目标恢复随机漂浮 |
| 朝向 | `GhastLookGoal` → `faceMovementDirection` | `GhastLookDriver` 等价复现 | 朝向随速度变化；火球生成位置不变 |
| 火球 | `GhastShootFireballGoal`（无 Flag） | 原样运行 | 64 格/视线、10/20 tick、-40、威力、反射一致 |
| 目标 | `NearestAttackableTargetGoal<Player>`，y 差 ≤4 | `GhastTargetingMixin` 在 `enableGhast=true` 时放宽到 ≤16；关闭回退原版 | 目标仅玩家、无警报、无传播；10 格可锁定、>16 不锁定 |
| 目标锁定/释放 | 有目标接管，无目标释放 | Brain/驱动清理 wanted 与旧移动意图 | 无目标随机漂浮恢复；无旧宿主残留 |
| 火球反射/无敌 | `hurtServer`/`isInvulnerableTo` | 不改 | 1000 伤害与无敌判断一致 |
| 角色/队伍 | 无 | 不启用 | 无角色、队伍、共享目标 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 生命 / 飞行速度 / follow range | 10 / 0.06 / 100 | 不改 |
| 蓄力音效 / 发射 / 冷却 | 10 / 20 / -40 tick | 不改 |
| 蓄力范围 / 目标 y 差 | 64 格 / ≤4（`enableGhast=true` 时 ≤16） | 蓄力范围不改；垂直过滤按开关切换 |
| 随机浮空 | ±16 格、最多 64 次尝试、受 home 限制 | 无目标时原版 |
| 火球爆炸威力 | 默认 1，NBT 可覆盖 | 不改 |
| 朝向 | `faceMovementDirection` | 由 `GhastLookDriver` 保留 |
| 角色 / 队伍 / 侧翼 / Boids / Retreat | 关闭 | 不启用 |

## 8. 验收

- 同场景对照原版：发射后 `chargeTime=-40`，64 格内且有视线时递增，10 播放音效、20 再次发射；超出范围或无视线时按原版递减。
- `ExplosionPower` 默认 1、NBT 覆盖有效；`LargeFireball` 生成位置、方向、爆炸、点燃与音效一致；反射火球 1000 伤害、普通无敌判断一致。
- 飞行移动保持 `GhastMoveControl`/`travelFlying` 的速度、碰撞、无摔落伤害与不可攀爬；无目标时随机浮空恢复。
- 朝向保持 `faceMovementDirection`；`GhastShootFireballGoal` 不被 Brain 停掉、不出现提前/重复发射。
- 首次索敌时 `enableGhast=true` 下 y 差 10 格可锁定、22 格不锁定；关闭时回退原版 >4 不锁定；锁定后高度变化不会仅因 y 差失败；丢失视线导致目标中断后，重新索敌仍受当前过滤限制；无 `HurtByTargetGoal`、无同类警报、无近战、无门行为。
- 释放/死亡/骑乘/离开细节层无旧路径、旧 wanted 或旧目标残留；不出现角色、队伍、共享目标或目标传播。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Ghast`（`GhastMoveControl`、`GhastLookGoal`、`GhastShootFireballGoal`、`RandomFloatAroundGoal`、`travelFlying`）、`LargeFireball`。
- Wiki（交叉核对，行为以源码为准）：[Ghast](https://minecraft.wiki/w/Ghast)。
