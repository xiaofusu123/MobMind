# 苦力怕优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `creeper`（苦力怕） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

苦力怕是“接近后引爆”的敌人，引爆由 `Creeper.tick` 与 `SwellGoal` 的状态驱动，不是普通近战伤害模型。**本方案做原版框架内的接近/走位优化：Brain 负责接近与站位，`CreeperSwellDriver` 等价保留膨胀方向规则，`Creeper.tick` 继续负责倒计时与爆炸；不改属性、膨胀阈值、爆炸半径与爆炸效果。**

- Brain 负责接近、绕障与站位；膨胀判定和爆炸状态仍由原版规则决定。
- `CreeperSwellDriver` 复现 `SwellGoal`：3 格内或已有膨胀方向时启动，目标为空、超过 7 格或失去视线时把膨胀方向设为 -1，否则设为 1；保留其 MOVE 优先级。
- 保留 `Creeper.tick` 的 `swell`/`oldSwell`、`maxSwell`、`CREEPER_PRIMED`、`PRIME_FUSE`、爆炸、药水云、充能、雷击、点燃、`causeFallDamage` 增加膨胀、击掉头颅与 NBT。
- 保留猫/豹猫规避、山羊不被选为目标、目标选择与受击目标；不新增目标、警报或目标传播；不分配角色、队伍、共享目标；不使用 Boids/Retreat。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与属性

- `Creeper extends Monster`；`createAttributes` 只设置 `MOVEMENT_SPEED 0.25`，生命沿用默认 20，`xpReward` 继承 `Monster` 的 5。
- NBT：`powered`、`Fuse`（写入 `maxSwell`）、`ExplosionRadius`、`ignited`；默认 `maxSwell=30`、`explosionRadius=3`。
- `thunderHit` 调用父类后把 `DATA_IS_POWERED` 设为 true；`isPowered()` 读取同步数据。充能时 `explodeCreeper` 使用 `explosionRadius * 2.0`。
- `setTarget` 忽略 `Goat`，山羊不会被设为当前目标；`getMaxFallDistance` 依目标与当前生命调整。
- `Creeper.doHurtTarget` 直接返回 true，不造成伤害；`MeleeAttackGoal` 只负责接近、站位与空挥表现，苦力怕的实际伤害来自爆炸。

### 2.2 Goal 与目标选择

`registerGoals`：

- goal 1 `FloatGoal`；
- goal 2 `SwellGoal`（Flag MOVE）；
- goal 3 `AvoidEntityGoal<Ocelot>` 与 `AvoidEntityGoal<Cat>`（6.0、1.0、1.2）；
- goal 4 `MeleeAttackGoal(this, 1.0, false)`；
- goal 5 `WaterAvoidingRandomStrollGoal(this, 0.8)`；
- goal 6 `LookAtPlayerGoal(Player, 8.0)`、`RandomLookAroundGoal`；
- targetSelector：goal 1 `NearestAttackableTargetGoal<Player>(true)`、goal 2 `HurtByTargetGoal(this)`（未调用 `setAlertOthers`）。

目标选择没有同类警报，也没有门/破门 Goal。

### 2.3 SwellGoal

- `canUse`：`getSwellDir() > 0`，或存在目标且距离平方 < 9（3 格内）。
- `start`：停止当前导航并记住当时的目标；`requiresUpdateEveryTick()` 为真。
- `tick`：记住的目标为空、距离平方 > 49（超过 7 格）或失去视线时 `setSwellDir(-1)`；否则 `setSwellDir(1)`。
- `stop`：只清空记住的目标；膨胀值本身由 `tick` 逐步回落。
- `SwellGoal` 只写膨胀方向；`Creeper.tick` 在点燃时强制置 1；真正的倒计时与爆炸在 `Creeper.tick`。
- GoalSelector 优先级：`SwellGoal`（MOVE）高于猫/豹猫规避与 `MeleeAttackGoal`；膨胀判定运行时占用 MOVE，避免与新移动竞争。

### 2.4 实体 tick 与爆炸

- `tick`：`oldSwell = swell`；`isIgnited()` 时强制 `setSwellDir(1)`；方向 > 0 且 `swell == 0` 时播放 `CREEPER_PRIMED` 并触发 `PRIME_FUSE`；`swell += swellDir`，下限 0；`swell >= maxSwell` 时钳到 `maxSwell` 并调用 `explodeCreeper()`。
- `explodeCreeper`：仅服务端；`dead = true`；以 `explosionRadius * (isPowered() ? 2.0 : 1.0)` 调用 `serverlevel.explode(..., Level.ExplosionInteraction.MOB)`；随后按当前药水效果生成 `AreaEffectCloud`（半径 2.5、等待 10、持续 300），触发死亡效果并 `discard()`。
- `causeFallDamage`：每次摔落伤害把 `(int)(fallDistance * 1.5)` 加到 `swell`，超过 `maxSwell - 5` 时钳到该值；该回调不受 Goal Flag 控制。
- 点燃入口：`mobInteract` 对 `ItemTags.CREEPER_IGNITERS`（打火石/火焰弹）调用 `ignite()` 并消耗耐久或物品；NBT `ignited` 也会调用 `ignite()`。
- 充能苦力怕击杀实体时，`killedEntity` 按 `CHARGED_CREEPER` 掉落表为被击杀者掉落头颅。

该结构说明膨胀方向与爆炸状态必须由原版语义维护；本方案只替换接近/走位与膨胀方向驱动，不重写 `Creeper.tick`、`explodeCreeper` 或实体回调。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `creeper`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 有合法目标（只读 `getTarget()`）；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失、骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层或配置关闭时释放回原版。释放时保留 `swell`、`swellDir`、`oldSwell`、已点燃/充能和当前药水/掉落状态，不取消正在进行的膨胀或爆炸；原版 `SwellGoal`/`MeleeAttackGoal` 接管。

### 3.2 接近与站位

- Brain 使用原版 `PathNavigation` 接近目标、绕障、维持可引爆的接近方向；不修改移动速度属性与寻路代价。
- 普通接近不得进入无可返回路线的区域；目标在不可返回区域时先尝试边缘可达位置，只有边缘无法让目标落入原版引爆/近身判定范围时才允许进入（优先可返回路径，必要时无返回路径也进入，不因无返回路线放弃追击）；没有前进路径才回退。该规则不改变膨胀阈值、爆炸半径或爆炸机制。
- 当 `SwellGoal` 规则会占用 MOVE（`swellDir > 0` 或目标距离平方 <9）时，Brain 停止水平移动，由 `CreeperSwellDriver` 与 `Creeper.tick` 接管膨胀状态；否则 Brain 接近目标。
- `MeleeAttackGoal` 的接近/空挥表现由 Brain 与 `CreeperMeleeDriver` 等价保留：接近目标、按原版距离触发空挥；`doHurtTarget` 仍不造成伤害。
- 猫/豹猫规避按原版 `AvoidEntityGoal` 规则（6 格、1.0/1.2）与优先级执行；`SwellGoal` 的 MOVE 优先级高于规避，不把规避误当作更优先行为。
- Brain 不把目标替换为山羊；`setTarget` 的 `Goat` 过滤保留。

### 3.3 膨胀方向驱动（`CreeperSwellDriver`）

- 等价复现 `SwellGoal`：
  - `canUse`：`swellDir > 0` 或目标距离平方 <9；
  - `start`：停止导航并记录目标；
  - `tick`：目标为空、距离平方 >49 或失去视线时 `setSwellDir(-1)`，否则 `setSwellDir(1)`；
  - `stop`：清空记录的目标。
- 驱动只写 `swellDir`，不写 `swell`、不调用 `explodeCreeper`、不播放音效；`Creeper.tick` 负责倒计时、`CREEPER_PRIMED`、`PRIME_FUSE` 与爆炸。
- 该驱动占用 MOVE；运行时 Brain 不叠加水平移动；驱动停止后 Brain 才恢复接近。
- 被点燃、`causeFallDamage` 增加膨胀、NBT `ignited`/`Fuse`、充能等实体回调继续生效。

### 3.4 爆炸、药水云与掉落

- `Creeper.tick`、`explodeCreeper`、`causeFallDamage`、`thunderHit`、`mobInteract`、`killedEntity`、`dropCustomDeathLoot` 等保持原版。
- 3 格开始、7 格取消、`maxSwell=30`、`explosionRadius=3`、充能半径 ×2、`Level.ExplosionInteraction.MOB`、药水云、雷击、点燃、山羊过滤与头颅掉落不变。
- Brain 不提前或延迟爆炸、不改变爆炸位置、不把爆炸改写成攻击伤害。

### 3.5 目标与角色

- 目标选择保留：`NearestAttackableTargetGoal<Player>(true)` 与 `HurtByTargetGoal(this)`（不警报同类）；山羊不进入目标。
- Brain 只读 `getTarget()`；不新增目标、警报或目标传播。
- 不分配角色、队伍、侧翼或共享目标；不启用 Boids/Retreat；不创建/晋升首领。

### 3.6 不接管的状态

- 无目标时的随机游走、看向玩家、随机环顾：保持原版。
- 骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层、外部移动事件接管时释放回原版。
- 爆炸已触发、死亡、实体已移除时不再接管；释放后不重置 `swell`。

## 4. 保留项

- `FloatGoal`、`SwellGoal`、猫/豹猫 `AvoidEntityGoal`、`MeleeAttackGoal` 的接近/空挥、`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal`。
- `Creeper.tick` 的膨胀/爆炸、`maxSwell=30`、`explosionRadius=3`、充能 ×2 半径、`thunderHit`、`causeFallDamage` 增加 `swell`、点燃入口、药水云、充能掉落与 NBT 字段。
- 3 格内开始、目标消失或超过 7 格或失去视线时取消的膨胀规则；山羊不被 `setTarget` 接受。
- `targetSelector` 的玩家选择与 `HurtByTargetGoal(this)`；不新增同类警报。
- 属性、经验、掉落、音效、粒子与移动/寻路代价；`SwellGoal` 与 `MeleeAttackGoal` 在释放后恢复。
- 不修改 `CreeperMeleeDriver` 的空伤害语义；不把爆炸改写成攻击 FSM 的伤害动作。

## 5. 禁止项

- 不修改属性、移动速度、生命、经验、掉落、火焰/药水效果或寻路代价。
- 不删除、改写或绕过 `SwellGoal`、`Creeper.tick`、`explodeCreeper`、`causeFallDamage`、`thunderHit`、`mobInteract`、`killedEntity` 等原版逻辑。
- 不修改 3 格开始、7 格取消、`maxSwell`、`explosionRadius`、充能半径倍率、爆炸交互类型、药水云或掉落。
- 不改变猫/豹猫规避、山羊过滤、目标选择或受击目标；不新增目标、警报或目标传播。
- 不把爆炸改写成攻击 FSM 的伤害动作；不把爆炸时机/位置复用为其他能力；不提前/延迟引爆。
- 不分配队伍、角色、侧翼、共享目标；Boids 保持关闭（无群体关系），不启用 Retreat；不通过寻路服务改写爆炸状态。
- 不允许 Brain 在 `SwellGoal`/`CreeperSwellDriver` 占用 MOVE 时叠加水平移动；不重置 `swell`/`swellDir`。
- 不修改 `CreeperMeleeDriver` 的 `doHurtTarget` 空伤害行为；不创建伪近战伤害。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 触发膨胀 | `SwellGoal` 3 格/7 格/视线规则 | `CreeperSwellDriver` 等价写入 `swellDir` | 3 格开始、>7 格/无视线回落 |
| 增减膨胀 | `Creeper.tick` 累积 `swell` | 不改 | 到达 `maxSwell` 时爆炸；点燃/摔落/爆炸行为一致 |
| 接近 | `MeleeAttackGoal`（无伤害） | Brain 接近 + `CreeperMeleeDriver` 空挥 | 接近、绕障与空挥表现一致；不造成近战伤害 |
| 猫/豹猫规避 | `AvoidEntityGoal` 6.0/1.0/1.2 | Brain/ProfileAvoidance 等价 | 6 格内规避；优先级按原版 |
| 爆炸 | `Creeper.tick`/`explodeCreeper` | 不改 | 半径、充能、药水云、掉落、点燃一致 |
| 目标 | `NearestAttackableTargetGoal`/`HurtByTargetGoal` | 保留 | 玩家/受击目标；山羊过滤；无同类警报 |
| 无目标行为 | 游走/视线 Goal | 释放回原版 | 无目标行为不变 |
| 释放 | 原版 Goal 恢复 | 保留 `swell`/`swellDir` 与已点燃状态 | 不中断/不重复爆炸；无旧宿主残留 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 移动速度 / 生命 / 经验 | 0.25 / 20 / 5 | 不改 |
| 开始 / 取消耗时 | 3 格 / >7 格或失去视线 | 不改 |
| `maxSwell` / `explosionRadius` | 30 / 3（充能 ×2） | 不改 |
| 猫/豹猫规避 | 6.0 格、1.0/1.2 | 原版 |
| 摔落增加膨胀 | `(int)(fallDistance * 1.5)`，上限 `maxSwell - 5` | 不改 |
| 角色 / 队伍 / 侧翼 / Boids / Retreat | 关闭 | 不启用 |

## 8. 验收

- 3 格内开始膨胀；目标消失、超过 7 格或失去视线后 `swell` 回落；持续膨胀达 30 tick 时爆炸；半径 3，充能 6；不提前、不延迟。
- 雷击/打火石/火焰弹点燃、充能状态、`causeFallDamage` 增加膨胀、药水云、充能击杀掉落与原版一致。
- 猫/豹猫规避仍触发；山羊不会被选为目标；目标选择与受击目标规则不变；无同类警报。
- 接近/绕障/空挥不造成近战伤害；Brain 在 `SwellGoal`/`CreeperSwellDriver` 占用 MOVE 时不移动；停止/释放时不重置 `swell`。
- 无目标时随机游走、看玩家、随机环顾保持原版；释放后原版 `SwellGoal`/`MeleeAttackGoal` 恢复。
- 普通接近不进入无可返回区域；目标在内时边缘可达位置优先，边缘无法使目标进入原版引爆/近身判定范围才允许进入，无返回路径也可进入，只有无前进路径才回退。
- 不出现角色、队伍、共享目标、目标传播；不改变掉落、经验、音效、粒子与地形破坏规则。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Creeper`、`SwellGoal`、`AvoidEntityGoal`、`MeleeAttackGoal`、`HurtByTargetGoal`、`GoalSelector`。
- Wiki（交叉核对，行为以源码为准）：[Creeper](https://minecraft.wiki/w/Creeper)。
