# 守卫者优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `guardian`、`elder_guardian`（远古守卫者） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关文档 | [组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

守卫者/远古守卫者是水下 Beam 攻击单位，不使用陆地寻路体系。**本方案对水中的守卫者做个体站位/视线优化**；保留原版 `WaterBoundPathNavigation`、`GuardianMoveControl` 与 Beam 状态机。

- 只在有合法目标且处于水中时接管；离水、无目标或被骑乘时释放回原版。
- Beam（80 tick；远古 60 tick）的状态机由 `GuardianBeamDriver` 等价复现； Brain 不重写伤害、视线清除、目标清除、攻击目标同步与随机游走触发。
- 水下游走使用 Native 后端；不实现自定义水下寻路后端。
- 远古守卫者的挖掘疲劳、持久化与 home 16 格由原版维护；Brain 不将远古守卫者带出 home 限制。
- 不分配角色/队伍、不共享目标、不新增目标或目标传播；不启用 Boids/Retreat。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与属性

- `Guardian extends Monster`；`ElderGuardian extends Guardian`。
- 属性：守卫者生命 30、速度 0.5、攻击 6；远古守卫者生命 80、速度 0.3、攻击 8。
- 导航/移动：`createNavigation` 返回 `WaterBoundPathNavigation`；构造函数设置 `Guardian.GuardianMoveControl`，`setPathfindingMalus(PathType.WATER, 0.0F)`。
- `randomStrollGoal` 默认 interval 80；远古构造改为 400；远古构造 `setPersistenceRequired()`。
- 远古 `customServerAiStep`：`(tickCount + id) % 1200 == 0` 时对 50 格内玩家施加 `MINING_FATIGUE` 6000 tick、等级 2（显示限制 1200）；`hasHome()` 为假时 `setHomeTo(blockPosition(), 16)`。
- 远古 `createAttributes`：在守卫者基础上速度 0.3、攻击 8、生命 80。

### 2.2 Goal 与 Flag

`Guardian.registerGoals()`：

| 优先级 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 4 | `GuardianAttackGoal` | MOVE, LOOK | `GuardianBeamDriver` 等价复现 |
| 5 | `MoveTowardsRestrictionGoal(1.0)` | MOVE, LOOK | 无目标/越界时释放回原版；Brain 尊重 home |
| 7 | `RandomStrollGoal(1.0, 80)` | MOVE, LOOK | 无目标时释放回原版（远古 interval 400） |
| 8 | `LookAtPlayerGoal(Player, 8.0)` / `LookAtPlayerGoal(Guardian, 12.0, 0.01)` | LOOK | 无目标时释放回原版 |
| 9 | `RandomLookAroundGoal` | LOOK | 无目标时释放回原版 |

目标选择：

- `NearestAttackableTargetGoal<LivingEntity>(10, true, false, GuardianAttackSelector)`。
- `GuardianAttackSelector` 仅接受 `Player`、`Squid`、`Axolotl` 且距离平方 > 9.0；守卫者没有 `HurtByTargetGoal`，不会因受击而额外选目标（原版行为）。
- 目标选择与目标合法性由原版维护；Brain 不新增目标。

### 2.3 `GuardianAttackGoal`（Beam）

- `canUse`：`getTarget()` 非空且存活。
- `canContinueToUse`：`super` 为真且（远古总是继续；否则目标存在且距离平方 > 9.0）。
- `start`：`attackTime = -10`、停止导航、以 90°/90° 注视目标、`needsSync = true`。
- `requiresUpdateEveryTick()` 为真。
- `tick`：停止导航、以 90°/90° 注视；无视线时 `setTarget(null)`；否则 `attackTime++`：
  - `attackTime == 0`：`setActiveAttackTarget(target.getId())`；非静默时广播事件 21；
  - `attackTime >= getAttackDuration()`：伤害 `1`（困难 +2、远古 +2）通过 `hurtServer(indirectMagic)`，再调用 `doHurtTarget`，然后 `setTarget(null)`。
- `stop`：`setActiveAttackTarget(0)`、`setTarget(null)`、`randomStrollGoal.trigger()`。
- 攻击时长：守卫者 `getAttackDuration() = 80`，远古 = 60。
- `GuardianMoveControl` 的摆动/速度/朝向逻辑与 `WaterBoundPathNavigation` 保留。

## 3. 优化内容

### 3.1 激活与释放

- 类型为 `guardian` 或 `elder_guardian`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客；
- 处于水中（`isInWater()`）；
- 有合法目标（只读 `getTarget()`）；
- 处于完整细节层或降级细节层，驱动已通过机制验收；
- 远古守卫者：处于 home 限制内（`isWithinRestriction()` / home 16 格）；越界或 home 不可用时释放回原版。

目标消失、离水、被骑乘、进入 home 外（远古）、死亡/移除或离开细节层时释放回原版。

### 3.2 Brain 行为

- **Core**：水域生存移动；保留 `WaterBoundPathNavigation` 与 `GuardianMoveControl`；不复写水下物理。
- **Chase/Position**：使用原版 `PathNavigation`（Native 后端）调整水下站位/视线；不进入 Flank。
- **Beam（`GuardianBeamDriver`）**：等价复现 `GuardianAttackGoal`：
  - 进入时 `attackTime = -10`、停止导航、按 90°/90° 注视目标、`needsSync = true`；
  - 每 tick 停止导航并注视；无视线清目标（按原版）；
  - `attackTime == 0` 设置激活攻击目标并广播事件 21（非静默）；
  - 到达 `getAttackDuration()` 执行原版 `hurtServer(indirectMagic)` 与 `doHurtTarget`，然后清目标；
  - 非远古目标距离 ≤ 3 格时按原版 `canContinueToUse` 结束并清目标/触发随机游走；
  - 释放时按原版执行 `stop` 的清理（`setActiveAttackTarget(0)`、清目标、`randomStrollGoal.trigger()`），再由原版 Goal 接管。
- **Look**：攻击/注视期间按原版 90°/90° 看向目标；非攻击时由 Brain 负责战斗视线。
- **Home**：远古守卫者在 home 限制内行动；Brain 不将其带出 16 格；越界释放。
- 不启用角色、队伍、侧翼、共享目标、Boids、Retreat、目标传播。

## 4. 保留项

- `WaterBoundPathNavigation`、`GuardianMoveControl`、`PathType.WATER` 权重 0.0。
- `GuardianAttackGoal` 全部状态：`attackTime`、激活攻击目标同步、事件 21、视线清目标、攻击时长 80/60、伤害（1/困难 +2/远古 +2）、`doHurtTarget`、停止时清目标与随机游走触发、`requiresUpdateEveryTick`。
- 目标选择 `GuardianAttackSelector`（Player/Squid/Axolotl，距离平方 > 9.0）；守卫者没有 `HurtByTargetGoal` 的原版事实。
- 远古守卫者的挖掘疲劳（1200 tick 周期、50 格、6000 tick、等级 2、显示 1200）、持久化、home 16、随机游走 interval 400。
- 属性、掉落、生成、袭击/试炼不相关行为；守卫者/远古的随机游走与视线 Goal。

## 5. 禁止项

- 不删除 `GuardianAttackGoal`、`MoveTowardsRestrictionGoal`、`RandomStrollGoal`、视线 Goal 而不给等价驱动。
- 不改变 Beam 时长/伤害/距离/视线/目标清除/激活目标同步、`doHurtTarget`、冷却。
- 不改变远古守卫者挖掘疲劳、持久化、home、随机游走 interval。
- 不新增目标/传播/警报（守卫者本来没有 HurtBy 警报）；不分配角色/队伍；不共享目标。
- 不把守卫者当陆地单位；不替换 `WaterBoundPathNavigation`/`GuardianMoveControl` 而不做等价驱动；不写自定义水下后端。
- 不在离水、被骑乘或远古 home 外接管。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| Beam 状态机 | `GuardianAttackGoal`（MOVE, LOOK） | `GuardianBeamDriver` 等价复现 | -10 预热、0 激活、80/60 时长、伤害/清目标一致 |
| 视野清除 | `GuardianAttackGoal.tick` 无视线清目标 | 驱动等价复现 | 无视线时目标清除时机一致 |
| 激活目标同步 | `setActiveAttackTarget` / 事件 21 | 驱动调用原版 | 客户端光束/音效一致 |
| 水下移动 | `WaterBoundPathNavigation`/`GuardianMoveControl` | 保留；Native 后端 | 水下移动/朝向/游走一致 |
| Home | `MoveTowardsRestrictionGoal`/远古 home 16 | 越界释放，Brain 尊重 home | 远古不离开 home |
| 远古效果 | `ElderGuardian.customServerAiStep` | 原版回调保留 | 1200/50/6000/2/1200 不变 |
| 目标选择 | `GuardianAttackSelector` | 保留 | Player/Squid/Axolotl > 3 格 |
| 随机游走/视线 | `RandomStrollGoal`/Look Goals | 无目标时释放回原版 | 无目标行为不变 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 守卫者/远古攻击时长 | 80 / 60 tick | 原版 `getAttackDuration` |
| Beam 预热 | -10 → 0（10 tick 到激活） | 原版 `attackTime` |
| Beam 伤害 | 1；困难 +2；远古 +2 | 原版 |
| 激活攻击目标事件 | 事件 21 | 非静默时广播 |
| 目标选择距离 | 距离平方 > 9.0 | 原版 `GuardianAttackSelector` |
| 远古挖掘疲劳 | 1200 tick 周期 / 50 格 / 6000 tick / 等级 2 / 显示 1200 | 原版 |
| 远古 home | 16 格 | 原版 `setHomeTo(..., 16)` |
| 随机游走 interval | 80（远古 400） | 原版 |
| 角色/队伍/Boids/Retreat | 关闭 | 不启用 |

## 8. 验收

- Beam 状态：`attackTime` 从 -10 开始、0 激活目标并广播事件、达到 80/60 造成正确伤害/来源并清目标；无视线清目标；停止时清激活目标/清目标/触发随机游走；接管中途不提前/重复伤害。
- 水下移动、朝向、`GuardianMoveControl` 摆动、随机游走 interval 80（远古 400）与同场景原版一致。
- 远古挖掘疲劳（1200 tick 周期、50 格、6000 tick、等级 2）、持久化、home 16 不变；Brain 不把远古带出 home。
- 目标选择保持 Player/Squid/Axolotl 且距离 > 3 格；守卫者不会因受击警报额外选目标（原版行为）。
- 离水/无目标/被骑乘/离开细节层时释放；释放无残留。
- 不出现角色/队伍/共享目标/目标传播/Boids/Retreat；属性/掉落/生成不变。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Guardian`、`ElderGuardian`、`WaterBoundPathNavigation`、`Guardian.GuardianMoveControl`、`Guardian.GuardianAttackGoal`、`Guardian.GuardianAttackSelector`、`MoveTowardsRestrictionGoal`、`RandomStrollGoal`。
- Wiki（交叉核对，行为以源码为准）：[Guardian](https://minecraft.wiki/w/Guardian)、[Elder Guardian](https://minecraft.wiki/w/Elder_Guardian)。
