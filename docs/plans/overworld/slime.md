# 史莱姆优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `slime`、`magma_cube`（岩浆怪） |
| 维度 | 主世界（归类）；主世界、下界（岩浆怪） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [试炼刷怪笼](../events/trial-spawner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

史莱姆/岩浆怪是**跳跃移动、按体型缩放、死亡分裂**的敌人：移动由 `SlimeMoveControl` 与 `JumpControl` 驱动，伤害来自接触而不是攻击 Goal，分裂在 `remove` 的回调中完成。**本方案决定：保持原版，不建立 Brain 档案，不做 AI 优化。**

- 不把跳跃移动替换成普通行走或寻路，不把史莱姆/岩浆怪套进 `PathNavigation` 模型。
- 不改变体型公式（生命 = size²、速度 = 0.2 + 0.1 × size、攻击 = size、经验 = size）、跳跃延迟、分裂、接触伤害。
- 不改变岩浆怪的护甲 = size × 3、`isOnFire()` 恒为 false、跳跃延迟 ×4、攻击 +2、光照值 1.0、岩浆跳跃。
- 不新增目标、警报或目标传播；不分配队伍、角色、共享目标；不干预 `MobSplitEvent` 与子体继承。

## 2. 原版机制与约束（源码核对）

### 2.1 实体、体型与移动

- `Slime extends Mob implements Enemy`；`MagmaCube extends Slime`；构造函数把 `moveControl` 设为 `Slime.SlimeMoveControl`。
- `setSize`：尺寸钳制在 1–127；`MAX_HEALTH` 基础值 = `size * size`；`MOVEMENT_SPEED` 基础值 = `0.2F + 0.1F * size`；`ATTACK_DAMAGE` 基础值 = `size`；`xpReward = size`；`refreshDimensions` 与 `reapplyPosition` 同步尺寸。
- 自然生成尺寸来自 `finalizeSpawn`：`i = random.nextInt(3)`，在地形难度满足时 `i` 可加 1（i < 2 时），`size = 1 << i`，即自然尺寸为 1、2、4；NBT `Size` 写入 `getSize() - 1`。
- `SlimeMoveControl`：按 `yRot` 慢转朝向；着地时把速度设为 `speedModifier * MOVEMENT_SPEED`，`jumpDelay` 归零时按 `getJumpDelay()` 重置并调用 `jump()`，`isAggressive` 时 `jumpDelay /= 3`；未到跳跃时刻则停止前进；滞空时保留速度。
- `SlimeAttackGoal` 只带 LOOK Flag：设置 `SlimeMoveControl` 的方向与 `isAggressive = isDealsDamage()`，持续至 `reducedTickDelay(300)` 计时耗尽。
- `SlimeKeepOnJumpingGoal` 在非乘客时把 wanted movement 设为 1.0；`SlimeRandomDirectionGoal` 在无目标且着地/水中/岩浆中/悬浮时随机选方向；`SlimeFloatGoal` 在水中/岩浆中按 0.8 概率跳跃并把 wanted movement 设为 1.2。
- `getJumpDelay()` 为 `random.nextInt(20) + 10`（10–29）；`Slime.tick` 处理挤压动画、落地粒子/音效与 `wasOnGround`。

### 2.2 目标选择与接触伤害

- goal：goal 1 `SlimeFloatGoal`、goal 2 `SlimeAttackGoal`、goal 3 `SlimeRandomDirectionGoal`、goal 5 `SlimeKeepOnJumpingGoal`。
- targetSelector：goal 1 玩家（随机间隔 10、需要视线、不要求可达、y 差 ≤ 4）、goal 3 `IronGolem`（需要视线）；**没有** `HurtByTargetGoal` 或同类警报。
- `isDealsDamage()`：`Slime` 为 `!isTiny() && isEffectiveAi()`；`MagmaCube` 覆盖为 `isEffectiveAi()`（尺寸 1 的岩浆怪仍可造成伤害）。
- 接触入口只有 `playerTouch(Player)` 和 `push(Entity)` 中的 `IronGolem` 分支；两者调用 `dealDamage`。
- `dealDamage` 要求服务端、存活、`isWithinMeleeAttackRange` 且 `hasLineOfSight`，使用 `damageSources().mobAttack(this)` 与 `getAttackDamage()`（即 `ATTACK_DAMAGE` 属性，岩浆怪 +2），成功后播放 `SLIME_ATTACK` 并执行原版攻击后效果。
- 没有普通近战攻击 Goal，也没有 `BreakDoorGoal`/门行为。

### 2.3 分裂

- `remove(RemovalReason)`：服务端、`size > 1` 且 `isDeadOrDying` 时，子体数量为 `2 + random.nextInt(3)`（2–4），子体尺寸为 `size / 2`。
- 通过 `convertTo(..., ConversionType.SPLIT_ON_DEATH, ..., EntitySpawnReason.TRIGGERED, ...)` 生成；转换参数带当前队伍，回调中对每个子体调用 `setSize(j, true)` 并设置位置。
- 期间设置 `preventConversionSpawns`；子体先收集到列表，再触发 NeoForge `MobSplitEvent`；事件取消则不把子体加入世界。
- 子体的队伍继承与原版 `convertTo` 行为保持，不由 MobMind 改写。

### 2.4 岩浆怪差异

- `MagmaCube` 覆盖 `setSize`：在父类基础上把 `ARMOR` 基础值设为 `size * 3`。
- `isOnFire()` 恒为 false；`getLightLevelDependentMagicValue()` 为 1.0；`getJumpDelay()` 为父类结果 ×4；`decreaseSquish()` 使用 0.9。
- `jumpFromGround` 在父类跳跃速度上增加 `size * 0.1F`；岩浆中的 `jumpInLiquid` 使用 `0.22F + size * 0.05F` 的垂直速度；`isDealsDamage()` 只要求 `isEffectiveAi()`；`getAttackDamage()` 在父类基础值上 +2。
- 粒子为 `FLAME`，受伤/死亡/挤压/跳跃音效使用岩浆怪版本；`checkMagmaCubeSpawnRules` 只检查难度不是 PEACEFUL。

## 3. 不优化范围与理由

- **范围**：`slime` 与 `magma_cube` 的全部 AI 行为保持原版，包括跳跃、体型、接触伤害、分裂、目标选择与岩浆怪差异。
- **理由**：
  - 移动由 `SlimeMoveControl` + `JumpControl` 驱动，没有攻击 Goal，伤害来自接触判定；接管路径寻路或攻击会改变跳跃物理、攻击距离与命中条件。
  - 体型同时决定生命、速度、攻击、经验与碰撞尺寸，分裂又在 `remove` 回调中生成子体并触发 NeoForge 事件；改写这些会直接影响数值、掉落与分裂逻辑。
  - 目标选择只有玩家与铁傀儡，没有队伍、首领或群体关系；原版跳跃规则本身就是怪物原型的一部分。
- 不启用 Boids、Retreat、队伍、角色、共享目标或新目标传播。

## 4. 保留项

- `SlimeMoveControl`、`SlimeAttackGoal`、`SlimeRandomDirectionGoal`、`SlimeKeepOnJumpingGoal`、`SlimeFloatGoal` 与跳跃延迟 10–29、`isAggressive` 时 `/3`。
- 体型 1–127、生命 `size²`、速度 `0.2 + 0.1 × size`、攻击 `size`、经验 `size`、自然尺寸 1/2/4、尺寸缩放。
- 接触伤害：`playerTouch`、`push(IronGolem)`、`dealDamage` 的近战距离/视线要求、`SLIME_ATTACK` 音效与攻击后效果。
- 分裂：2–4 个 `size / 2` 子体、`SPLIT_ON_DEATH`、`TRIGGERED`、队伍继承、`preventConversionSpawns`、`MobSplitEvent` 取消语义。
- 目标选择：玩家（y 差 ≤ 4）与铁傀儡；无同类警报。
- 岩浆怪：护甲 `size × 3`、`isOnFire()` 为 false、跳跃延迟 ×4、攻击 +2、光照值 1.0、跳跃速度增量、岩浆跳跃、粒子/音效与生成规则。
- 属性、经验、NBT `Size`/`wasOnGround`、死亡掉落。

## 5. 禁止项

- 不为史莱姆/岩浆怪建立 Brain 档案，不接管 `goalSelector`，不禁用或替换原版 Goal 的 Flag。
- 不删除或替换 `SlimeMoveControl`、`SlimeAttackGoal`、`SlimeRandomDirectionGoal`、`SlimeKeepOnJumpingGoal`、`SlimeFloatGoal`，不改写 `tick`、`remove`、`jumpFromGround`、`jumpInLiquid`。
- 不把跳跃移动替换成行走/寻路或 `PathNavigation` 移动；不修改 `MoveControl` 与 `JumpControl` 的跳跃行为。
- 不修改体型公式、生命/速度/攻击/经验、跳跃延迟、`isAggressive` 的 `/3`、分裂数量/尺寸/队伍继承。
- 不修改接触伤害入口、距离/视线要求、`isDealsDamage` 判定与攻击后效果。
- 不修改岩浆怪的护甲、`isOnFire`、跳跃延迟、跳跃速度、攻击 +2、光照值、粒子/音效与生成规则。
- 不干预 NeoForge `MobSplitEvent`、子体生成或原版队伍继承；不新增目标、警报或目标传播。
- 不分配队伍、角色、侧翼、共享目标；不使用 Boids/Retreat。

## 6. 验收

- 不注册史莱姆/岩浆怪档案；两者不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复或 PathService 请求。
- 同场景对照原版：自然尺寸 1/2/4；生命 `size²`、速度 `0.2 + 0.1 × size`、攻击 `size`、经验 `size` 与碰撞尺寸一致。
- 跳跃延迟 10–29（岩浆怪 ×4）、攻击状态时 `/3`、着地/滞空与水中/岩浆中移动行为一致；不出现 PathNavigation 寻路。
- 接触伤害仍只经由 `playerTouch` 与 `push(IronGolem)`，保留距离/视线要求与音效；无近战攻击 Goal。
- 分裂生成 2–4 个 `size / 2` 子体，队伍继承与 `MobSplitEvent` 取消行为不变；不出现额外子体。
- 目标选择仍为玩家与铁傀儡，无同类警报；不出现队伍、角色、共享目标或目标传播。
- 岩浆怪的护甲 `size × 3`、`isOnFire` 为 false、跳跃延迟 ×4、攻击 +2、光照值 1.0 与岩浆跳跃一致。
- 由于不接管，两者不产生任何 MobMind 路径请求、目标快照或旧宿主残留。

## 7. 参考

- 源码：`net.minecraft.world.entity.monster.Slime`、`MagmaCube`、`Slime.SlimeMoveControl`、`Slime.SlimeAttackGoal`、`Slime.remove`、`MobSplitEvent`。
- Wiki：[Slime](https://minecraft.wiki/w/Slime)、[Magma Cube](https://minecraft.wiki/w/Magma_Cube)。
