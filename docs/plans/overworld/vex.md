# 恼鬼优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `vex`（恼鬼） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关种族 | [唤魔者](evoker.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

恼鬼是唤魔者召唤的**无重力、有限寿命、可穿墙飞行**单位，并复制 owner 的目标。归属、寿命、穿墙、冲锋与目标复制都直接依赖实体 tick、`TraceableEntity` 与目标选择器。**本方案决定：保持原版，不建立 Brain 档案，不做 AI 优化。**

- 不改变 owner 关系、目标复制（`VexCopyOwnerTargetGoal`）、有限寿命、`noPhysics`/`noGravity`、冲锋攻击、主手铁剑与受击警报。
- 不改变唤魔者召唤时的 owner、`boundOrigin`、有限寿命与队伍加入设置。
- 不新增目标、警报或目标传播；不把恼鬼当普通飞行近战；不分配队伍、角色、共享目标。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与生命周期

- `Vex extends Monster implements TraceableEntity`；`MAX_HEALTH 14`、`ATTACK_DAMAGE 4`、`xpReward = 3`。
- 构造函数把 `moveControl` 设为 `VexMoveControl`。
- `tick`：在 `super.tick()` 期间把 `noPhysics` 设为 true，之后恢复为 false，并每 tick `setNoGravity(true)`；`hasLimitedLife` 时递减 `limitedLifeTicks`，归零后每 20 tick 以 `starve` 伤害来源受到 1 点伤害并重置计数。
- `finalizeSpawn` 生成默认装备：主手铁剑，掉落率 0，并执行默认附魔生成；`populateDefaultEquipmentSlots` 设置铁剑与掉落率 0。
- NBT 保存 `bound_pos`、`life_ticks` 与 `owner`；`restoreFrom` 复制 owner 引用。

### 2.2 Goal 与目标选择

`registerGoals`：

- goal 0 `FloatGoal`；
- goal 4 `Vex.VexChargeAttackGoal`（Flag MOVE）；
- goal 8 `Vex.VexRandomMoveGoal`（Flag MOVE）；
- goal 9 `LookAtPlayerGoal(Player, 3.0F, 1.0F)`；
- goal 10 `LookAtPlayerGoal(Mob, 8.0F)`；
- targetSelector：goal 1 `HurtByTargetGoal(this, Raider.class).setAlertOthers()`、goal 2 `Vex.VexCopyOwnerTargetGoal`、goal 3 `NearestAttackableTargetGoal<Player>(true)`。

`HurtByTargetGoal(this, Raider.class)` 忽略 `Raider` 造成的伤害；`setAlertOthers()` 无参数，受击时警报同具体类的恼鬼。目标选择还包括玩家选择；没有门/破门 Goal，也没有使用 `PathNavigation` 的 Goal。

### 2.3 Owner 目标复制

`VexCopyOwnerTargetGoal`：

- `canUse`：`getOwner()` 非空、owner 有目标，且自身 `canAttack(owner.getTarget(), copyOwnerTargeting)` 通过；`copyOwnerTargeting` 为 `forNonCombat().ignoreLineOfSight().ignoreInvisibilityTesting()`；
- 条件不成立时不选择目标；`start` 把自身目标设为 owner 当前目标（owner 为空则为 null），再调用父类 `start`；
- 这是原版的目标复制，不是 MobMind 新增的目标传播。

### 2.4 移动、冲锋与寿命

`VexChargeAttackGoal`：

- `canUse`：目标存活、`MoveControl` 没有 wanted position、`random.nextInt(reducedTickDelay(7)) == 0`，且距离平方 > 4；
- `start`：向目标眼高设置 wanted position，`setIsCharging(true)` 并播放 `VEX_CHARGE`；`stop`：清除蓄力标志；
- `tick`：包围盒与目标相交时调用 `doHurtTarget` 并清除蓄力；否则距离平方 < 9 时向目标眼高更新 wanted position。

`VexRandomMoveGoal`：

- `canUse`：没有 wanted position 且 `random.nextInt(reducedTickDelay(7)) == 0`；
- 以 `boundOrigin`（为空时当前位置）为圆心，在 X/Z ±7、Y ±5 内尝试 3 个空方块位置，设置 wanted position（速度参数 0.25）；没有目标时也看向该点。

`VexMoveControl` 按 wanted position 修正速度；没有目标时朝运动方向、有目标时朝目标方向调整朝向。移动不通过 `PathNavigation`，穿墙与无重力由 `noPhysics`/`noGravity` 维持。

### 2.5 唤魔者召唤

`Evoker` 的召唤法术每次生成 3 只恼鬼（`EntitySpawnReason.MOB_SUMMONED`），并设置：

- `setOwner(Evoker.this)`；
- `setBoundOrigin(blockpos)`；
- `setLimitedLife(20 * (30 + random.nextInt(90)))`，即 600–2380 tick；
- 唤魔者属于队伍时，把恼鬼加入同一 `PlayerTeam`。

这些设置见 [唤魔者方案](evoker.md)，恼鬼侧不额外改写。

## 3. 不优化范围与理由

- **范围**：`vex` 的全部 AI 行为保持原版，包括 owner 复制、目标选择、受击警报、冲锋、随机移动、穿墙/无重力与有限寿命。
- **理由**：
  - owner 目标复制在目标选择器中完成，有限寿命、穿墙与无重力在 `tick` 中完成，冲锋和随机移动直接写 `MoveControl`；接管会同时触及归属、寿命、物理与目标来源，风险远大于个体移动优化的收益。
  - 恼鬼的寿命和 owner 关系决定它何时消失、跟随谁；改动这些关系会改变唤魔者召唤与袭击单位的整体行为。
  - 目标选择已包含 owner 复制、玩家和受击警报，不需要新增群体关系。
- 不启用 Boids、Retreat、队伍、角色、共享目标或新目标传播。

## 4. 保留项

- `VexCopyOwnerTargetGoal` 的 owner 目标复制条件与行为；owner 为空或目标不可攻击时不选目标。
- 有限寿命计数与每 20 tick 的 `starve` 伤害；`noPhysics` 在 `super.tick()` 期间开启、之后关闭；每 tick `setNoGravity(true)`。
- `VexChargeAttackGoal` 的冲锋判定、音效、`setIsCharging` 状态与命中调用；`VexRandomMoveGoal` 围绕 `boundOrigin` 的随机选点。
- `VexMoveControl` 的移动与朝向；默认主手铁剑与掉落率 0；属性、经验、音效。
- 目标选择：owner 复制、玩家选择、`HurtByTargetGoal(this, Raider.class).setAlertOthers()`。
- 唤魔者召唤生成的 3 只恼鬼、owner、`boundOrigin`、有限寿命与队伍设置。

## 5. 禁止项

- 不为恼鬼建立 Brain 档案，不接管 `goalSelector`，不禁用或替换原版 Goal 的 Flag。
- 不删除或替换 `VexCopyOwnerTargetGoal`、`VexChargeAttackGoal`、`VexRandomMoveGoal`、`VexMoveControl`，不改写 `tick`、寿命或 `noPhysics`/`noGravity` 逻辑。
- 不改变 owner 关系、目标复制条件、有限寿命 600–2380 tick 与每 20 tick 的伤害。
- 不改变冲锋音效、命中判定、随机移动范围、移动速度或穿墙/无重力行为。
- 不改变目标选择与受击警报；不新增目标、警报或目标传播；不改变与唤魔者/袭击者的关系。
- 不修改唤魔者召唤的 owner、`boundOrigin`、寿命与队伍设置；不新增或减少召唤数量。
- 不把恼鬼改成受重力、走 `PathNavigation` 的普通单位；不分配队伍、角色、侧翼、共享目标；不使用 Boids/Retreat。

## 6. 验收

- 不注册恼鬼档案；恼鬼不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复或 PathService 请求。
- owner 有合法目标时复制为目标；owner 为空或目标不可攻击时不选择目标；不产生额外目标传播。
- 有限寿命按 600–2380 tick 递减，归零后每 20 tick 受到 1 点 `starve` 伤害；`noPhysics` 只在 `super.tick()` 期间为 true，`noGravity` 每 tick 为 true。
- 冲锋触发、音效、命中与清除蓄力状态一致；随机移动围绕 `boundOrigin`；主手铁剑与掉落率 0 不变。
- 目标选择包含 owner 复制、玩家与受击警报；`Raider` 伤害不触发仇恨，同类警报保留；无新增目标。
- 唤魔者召唤：每次 3 只，owner、`boundOrigin`、有限寿命与队伍设置不变。
- 不出现队伍、角色、共享目标或目标传播；不出现旧的 owner/寿命/路径残留。

## 7. 参考

- 源码：`net.minecraft.world.entity.monster.Vex`、`Vex.VexCopyOwnerTargetGoal`、`Vex.VexChargeAttackGoal`、`Vex.VexRandomMoveGoal`、`Vex.VexMoveControl`、`net.minecraft.world.entity.monster.illager.Evoker`。
- Wiki：[Vex](https://minecraft.wiki/w/Vex)。
