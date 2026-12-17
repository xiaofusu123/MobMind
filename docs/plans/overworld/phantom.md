# 幻翼优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `phantom`（幻翼） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

幻翼是**锚点盘旋 + SWOOP 俯冲**的飞行单位，战斗由 `PhantomAttackStrategyGoal`、`PhantomSweepAttackGoal`、`PhantomCircleAroundAnchorGoal` 的 CIRCLE/SWOOP 相位驱动，移动由 `PhantomMoveControl` 完成。**本方案只优化 SWOOP 相位的俯冲接近/拦截路径：Brain 负责俯冲移动目标，`PhantomSweepDriver` 等价保留猫驱赶、命中、取消与结束语义；CIRCLE 相位、锚点、目标选择、体型与攻击伤害全部保持原版。**

- Brain 只在 `attackPhase == SWOOP` 且有合法目标时接管俯冲移动；CIRCLE 相位继续由原版 `PhantomCircleAroundAnchorGoal` 与 `PhantomAttackStrategyGoal` 运行。
- `PhantomSweepDriver` 等价复现 `PhantomSweepAttackGoal`：猫扫描/`hiss()`/中止、命中检测、伤害、1039 音效、碰撞/受击取消、结束时清目标并回 CIRCLE。
- 俯冲移动仍使用 `PhantomMoveControl` 的 `moveTargetPoint`；Brain 只在接近段选择有界移动目标，支持目标速度前导与高度/碰撞避让；命中判定仍使用原版包围盒膨胀 0.2。
- 不改变体型 0–64、尺寸缩放、攻击伤害 `6 + size`、猫驱赶、CIRCLE/SWOOP 相位与锚点、目标选择；不新增目标、警报或目标传播；不分配角色、队伍、共享目标；不使用 Boids/Retreat。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与体型

- `Phantom extends Mob implements Enemy`；`xpReward = 5`，生命默认 20。
- `ID_SIZE` 由 `setPhantomSize` 钳制在 0–64；同步更新时调用 `refreshDimensions()`，并把 `ATTACK_DAMAGE` 基础值设为 `6 + size`。
- `getDefaultDimensions` 按 `1.0F + 0.15F * size` 缩放碰撞尺寸；`anchor_pos` 与 `size` 写入/读取 NBT。
- `finalizeSpawn` 把 `anchorPoint` 设为当前方块位置上方 5 格。
- 构造函数设置 `PhantomMoveControl`、`PhantomLookControl`（`tick` 为空）和 `PhantomBodyRotationControl`；`travel` 调用 `travelFlying(..., 0.2F)`；`checkFallDamage` 为空，`onClimbable` 返回 false。

### 2.2 Goal 与目标选择

`registerGoals`：

- goal 1 `PhantomAttackStrategyGoal`（没有设置 Goal Flag）；
- goal 2 `PhantomSweepAttackGoal`（Flag MOVE）；
- goal 3 `PhantomCircleAroundAnchorGoal`（Flag MOVE）；
- targetSelector：goal 1 `PhantomAttackPlayerTargetGoal`。

`PhantomAttackPlayerTargetGoal`：

- 目标条件为 `TargetingConditions.forCombat().range(64.0)`；
- 首次扫描前等待 `reducedTickDelay(20)`，每次扫描后重置为 `reducedTickDelay(60)`；
- 在自身包围盒扩大 `(16, 64, 16)` 的范围内取玩家，按 Y 从高到低排序，逐个用 `TargetingConditions.DEFAULT` 检查 `canAttack`，命中后 `setTarget(player)`；
- 没有 `HurtByTargetGoal`，没有同类警报或目标传播。

### 2.3 相位与锚点

`PhantomAttackStrategyGoal`：

- `canUse`：目标存在且可攻击；`start`：`nextSweepTick = adjustedTickDelay(10)`，相位设为 CIRCLE，并调用 `setAnchorAboveTarget()`；
- `setAnchorAboveTarget`：把锚点设在目标方块位置上方 `20 + random.nextInt(20)` 格，Y 低于海平面时钳到海平面 + 1；
- `stop`：若有锚点，按当前锚点的 `MOTION_BLOCKING` 高度图高度再上移 `10 + random.nextInt(20)` 格；
- CIRCLE 相位每 tick 递减 `nextSweepTick`；归零时切换到 SWOOP，重新设置目标上方锚点，播放 `PHANTOM_SWOOP` 音效，并把 `nextSweepTick` 设为 `adjustedTickDelay((8 + random.nextInt(4)) * 20)`；
- 该倒计时只在 CIRCLE 相位递减。

### 2.4 盘旋、俯冲与目标选择后果

`PhantomCircleAroundAnchorGoal`：

- `canUse`：没有目标或相位为 CIRCLE；
- `start`：距离 `5.0 + rand * 10.0`（5–15），高度偏移 `-4.0 + rand * 9.0`（-4 到 5），绕行方向随机；
- 角度每次递增 15°；每 `adjustedTickDelay(350)` 重选高度，每 `adjustedTickDelay(250)` 距离 +1（超过 15 回到 5 并反向），每 `adjustedTickDelay(450)` 重选角度；
- 与移动目标点距离平方 < 4 时重选；上下有方块时调整高度并重选；
- 锚点为空时用当前位置初始化；`moveTargetPoint` 在锚点周围按距离/高度/角度计算。

`PhantomSweepAttackGoal`（Flag MOVE）：

- `canUse`：目标存在且相位为 SWOOP；
- `canContinueToUse`：目标存活、非旁观/创造玩家、相位仍为 SWOOP，并且未被猫吓退；
- 每 20 tick 在 16 格内扫描 `Cat`，让每只猫 `hiss()`；范围内有猫时 `isScaredOfCat = true`，俯冲中止；
- `stop`：`setTarget(null)`，相位恢复 CIRCLE；
- `tick`：把移动目标设为目标的 `y + 0.5` 位置；包围盒扩大 0.2 后与目标相交时调用 `doHurtTarget`，相位恢复 CIRCLE，并触发音效事件 1039；否则在水平碰撞或 `hurtTime > 0` 时提前恢复 CIRCLE。

`PhantomMoveControl` 朝 `moveTargetPoint` 调整速度与朝向，水平碰撞时把偏航角加 180°；不通过 `PathNavigation` 移动。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `phantom`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 有合法目标，且 `attackPhase == SWOOP`；
- 不在目标为旁观/创造玩家的无效状态；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

释放条件：目标消失/失效、相位回到 CIRCLE、猫驱赶中止、骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层或配置关闭。释放回 CIRCLE 相位时，原版 `PhantomAttackStrategyGoal`/`PhantomCircleAroundAnchorGoal` 继续；不保留 Brain 的旧俯冲目标。

### 3.2 俯冲移动（Brain）

- Brain 只在 SWOOP 相位写入 `PhantomMoveControl` 的移动目标（`moveTargetPoint`）；`PhantomMoveControl`、`travelFlying`、`PhantomLookControl` 与水平碰撞偏航逻辑保持原版。
- 目标选择按原版 `PhantomAttackPlayerTargetGoal`；Brain 不替换目标，只读取目标位置与速度。
- 俯冲接近支持**有界前导与高度/碰撞避让**：Brain 在接近段按目标速度做有限前导、选择可通行高度/接近点，避免过早水平碰撞；进入命中检测范围前保持目标位置附近的接近点。命中判定仍由 `PhantomSweepDriver` 按原版包围盒膨胀 0.2 与目标包围盒相交执行。
- 不加入新攻击、近战、远程或目标切换；不修改 `size`、攻击伤害、相位时长、锚点、盘旋半径/高度、核验条件；不使用 `PathNavigation` 替代 `PhantomMoveControl`。
- CIRCLE 相位不接管；原版盘旋、锚点与 `PHANTOM_SWOOP` 音效照常运行。

### 3.3 俯冲驱动（`PhantomSweepDriver`）

- 等价复现 `PhantomSweepAttackGoal` 的攻击/取消/结束语义：
  - 每 20 tick 在 16 格内扫描 `Cat`，每只 `hiss()`；范围内存在猫时中止俯冲；
  - 目标必须存活且不是旁观/创造玩家；
  - 目标包围盒膨胀 0.2 与自身相交时调用原版 `doHurtTarget`，相位恢复 CIRCLE，并触发音效事件 1039（静音时不播放）；
  - 水平碰撞或 `hurtTime > 0` 时提前恢复 CIRCLE；
  - 结束（中止、命中、碰撞、受击或治疗）时按原版 `stop()` 清空目标并恢复 CIRCLE。
- Brain 负责移动，`PhantomSweepDriver` 只负责猫、命中、取消、结束与目标清理；不得重复调用 `doHurtTarget` 或重复播放音效。
- 释放/结束时若 `attackPhase` 回到 CIRCLE，原版 Sweep Goal 不再运行；若目标仍在，原版 `PhantomAttackPlayerTargetGoal` 会在原版扫描间隔后重新选择。
- 原版状态与结果保持：体型/伤害、猫驱赶、相位、锚点、目标扫描、音效、命中判定与取消条件。

### 3.4 目标与角色

- `PhantomAttackPlayerTargetGoal` 的 64 格、Y 排序、扫描间隔与目标条件保持原版；Brain 不新增目标、警报或目标传播。
- 不分配角色、队伍、侧翼或共享目标；不启用 Boids/Retreat；不创建/晋升首领。
- 不改变 `PhantomAttackStrategyGoal` 的相位/锚点或 `PhantomCircleAroundAnchorGoal` 的随机参数。

### 3.5 不接管的状态

- CIRCLE 相位、无目标、目标失效、猫驱赶中止：释放回原版。
- 骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层、外部移动事件接管：释放回原版。
- 释放时不取消已触发的命中/音效，不重复结算；保留相位与锚点状态。

## 4. 保留项

- `PhantomAttackPlayerTargetGoal`、`PhantomAttackStrategyGoal`、`PhantomSweepAttackGoal`、`PhantomCircleAroundAnchorGoal` 与 `PhantomMoveControl`；`PhantomSweepAttackGoal` 在释放后恢复。
- CIRCLE/SWOOP 相位、`nextSweepTick` 初值与 8–11 秒的下一轮俯冲间隔、锚点选取与海平面钳制。
- 盘旋距离 5–15、高度 -4 到 5、15° 步进、周期重选参数；俯冲相交判定、音效事件 1039、碰撞/受击取消。
- 16 格内猫的扫描、`hiss()` 与驱赶效果；每 20 tick 扫描。
- 体型 0–64、尺寸缩放 1 + 0.15 `size`、攻击伤害 6 + `size`、目标选择范围 64 与 Y 排序。
- 默认生命、经验、音效、NBT `anchor_pos`/`size`；无 `HurtByTargetGoal`。
- 无目标盘旋、CIRCLE 相位与释放后的原版飞行行为；无 `PathNavigation` 替代。

## 5. 禁止项

- 不修改体型 0–64、尺寸缩放、攻击伤害 `6 + size`、生命、经验或掉落。
- 不删除或替换四个战斗 Goal 与 `PhantomMoveControl`；不改写 `finalizeSpawn`、`travel` 或体型同步逻辑。
- 不修改锚点规则、CIRCLE/SWOOP 切换、盘旋距离/高度/步进/周期、俯冲命中与取消条件。
- 不修改猫驱赶、扫描半径与 20 tick 周期；不取消猫造成的俯冲中止。
- 不修改玩家目标扫描范围 64、扫描间隔、Y 排序或目标条件；不新增目标、警报或目标传播。
- 不为 Brain 增加新攻击、近战、远程、额外伤害、目标切换、侧翼或角色；不使用 Boids/Retreat。
- 不在 CIRCLE 相位接管；不把幻翼改成走 `PathNavigation` 的地面/普通飞行单位；不替换 `PhantomMoveControl`。
- 不重复命中、重复音效或重复结算；不恢复已被原版 `stop()` 清掉的目标（由原版扫描恢复）。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| SWOOP 移动 | `PhantomSweepAttackGoal` 设目标点、`PhantomMoveControl` 飞行 | Brain 在 SWOOP 相位设置有界移动目标；原版 MoveControl 使用 | 俯冲路径/高度/拦截优化；命中判定不变 |
| 猫驱赶 | 每 20 tick 扫描 16 格内猫、`hiss()`、中止 | `PhantomSweepDriver` 等价复现 | 猫出现时中止；无猫正常俯冲 |
| 命中/伤害 | 包围盒膨胀 0.2 后 `doHurtTarget`、1039 音效 | `PhantomSweepDriver` 调用原版 | 伤害、命中/音效一致；不重复 |
| 取消/结束 | 水平碰撞、`hurtTime>0`、命中、猫、无效目标 | `PhantomSweepDriver` 清目标并回 CIRCLE | 取消条件与目标清理一致 |
| 相位/锚点 | `PhantomAttackStrategyGoal`、`PhantomCircleAroundAnchorGoal` | CIRCLE 相位不接管；原版运行 | 相位/锚点/盘旋参数一致 |
| 目标选择 | `PhantomAttackPlayerTargetGoal` | 保留 | 64 格、Y 排序、扫描间隔一致；无警报 |
| 释放 | 原版 Sweep/Circle/Strategy 恢复 | 清 Brain 俯冲目标；回 CIRCLE | 无旧路径/旧移动目标残留 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 生命 / 经验 | 20 / 5 | 不改 |
| 体型 / 尺寸缩放 / 伤害 | 0–64 / 1 + 0.15 × size / 6 + size | 不改 |
| 目标范围 / 扫描间隔 | 64 格 / 首次 20 tick、之后 60 tick（折半） | 不改 |
| 盘旋距离 / 高度 | 5–15 格 / -4 到 5 | 不改 |
| 俯冲间隔 | 8–11 秒 | 不改 |
| 猫扫描 | 16 格 / 每 20 tick | 不改 |
| 命中判定 | 包围盒膨胀 0.2 | 不改 |
| 角色 / 队伍 / 侧翼 / Boids / Retreat | 关闭 | 不启用 |

## 8. 验收

- CIRCLE/SWOOP 相位切换、锚点位置、盘旋半径/高度、8–11 秒俯冲间隔与同场景原版一致；CIRCLE 相位无 Brain 接管。
- SWOOP：Brain 俯冲接近/高度/避障优化后，命中仍按包围盒膨胀 0.2；伤害、1039 音效、结束时清目标与 CIRCLE 恢复一致；不重复命中/音效。
- 16 格内有猫时猫 `hiss()`，俯冲中止并回到 CIRCLE；无猫正常俯冲；猫扫描周期不变。
- 目标扫描每约 60 tick、首次约 20 tick，范围 64，按 Y 从高到低；无 `HurtByTargetGoal`。
- 体型 0–64 的碰撞尺寸缩放与攻击伤害 `6 + size` 一致；不修改生命、经验、掉落、锚点与 NBT。
- 释放/死亡/骑乘/离开细节层无旧俯冲目标/旧路径；不出现角色、队伍、共享目标或目标传播。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Phantom`（`PhantomAttackStrategyGoal`、`PhantomSweepAttackGoal`、`PhantomCircleAroundAnchorGoal`、`PhantomMoveControl`、`PhantomAttackPlayerTargetGoal`）、`Cat`。
- Wiki（交叉核对，行为以源码为准）：[Phantom](https://minecraft.wiki/w/Phantom)。
