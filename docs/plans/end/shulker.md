# 潜影贝优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `shulker`（潜影贝） |
| 维度 | 末地 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

潜影贝是**附着、开壳/闭壳、20 格射程追踪弹与传送**的敌人，没有常规行走或寻路。开壳/攻击、闭壳减伤、传送与同类受击警报都由原版 Goal 与实体回调共同维护。**本方案决定：保持原版，不建立 Brain 档案，不做 AI 优化。**

- 不改变开壳/闭壳 `peek`、`ShulkerAttackGoal`、20 格射程、攻击间隔、`ShulkerBullet`、传送与复制、和平难度限制、同类警报。
- 不改变闭壳时的 `covered` 护甲与箭矢免疫；不把闭壳误当成完全无敌。
- 不新增目标、警报或目标传播；不把潜影贝当普通近战/远程单位；不分配队伍、角色、共享目标。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与壳状态

- `Shulker extends AbstractGolem implements Enemy`；`MAX_HEALTH 30`、`xpReward = 5`；`getDeltaMovement()` 恒为零，`setDeltaMovement()` 为空实现，`getMovementEmission()` 为 `NONE`，不使用常规行走。
- `DATA_PEEK_ID` 取值 0–100；`currentPeekAmount` 按每 tick 0.05 向 `rawPeekAmount * 0.01` 平滑，变化时重新计算包围盒并推移实体。
- `setRawPeekAmount`：先移除 `covered` 护甲修饰符；`peek == 0` 时添加永久 `+20` 护甲修饰符并播放闭壳音效/容器关闭事件，否则播放开壳音效/容器打开事件；`isClosed()` 等价于 `rawPeekAmount == 0`。
- `tick`：服务端且不是乘客、当前位置/附着面无法维持时调用 `findNewAttachment()`：能在当前方块找到可附着面则改附着面，否则 `teleportSomewhere()`。
- `tick` 中的 `currentPeekAmount` 平滑与 `move(MoverType.SHULKER_BOX)` 触发的 `teleportSomewhere()` 都是实体回调，不受 Goal Flag 控制。

### 2.2 受伤与传送

- `hurtServer`：闭壳且直接伤害实体是 `AbstractArrow` 时直接返回 false（箭矢无效）；否则走 `super.hurtServer`（闭壳时已有 `+20` 护甲）。
- 受伤成功后，若 `health < maxHealth * 0.5` 且 `random.nextInt(4) == 0`，调用 `teleportSomewhere()`；否则若伤害带 `IS_PROJECTILE` 且直接实体类型为 `SHULKER_BULLET`，调用 `hitByShulkerBullet()`。
- `teleportSomewhere`：需要 `!isNoAi()` 且存活；最多 5 次，在当前位置 X/Y/Z 各 ±8 格内选点，要求 Y 高于世界最低点、方块为空、在世界边界内、无碰撞、存在可附着面。
- 候选点通过后触发 NeoForge `EntityTeleportEvent.EnderEntity`；事件取消则本次不传送。成功时 `unRide()`、设置附着面、播放传送音效、`setPos`、触发 `TELEPORT` 游戏事件、把 `DATA_PEEK_ID` 直接置 0、`setTarget(null)`。
- `hitByShulkerBullet`：仅在开壳且 `teleportSomewhere()` 成功时生效；统计 8 格内存活潜影贝数量（`i`），只有当 `random.nextFloat() >= (i - 1) / 5.0` 时才在原位置生成同色复制体（`EntitySpawnReason.BREEDING`），附近存活潜影贝越多复制概率越低。
- `canStayAt`、`findAttachableSurface`、`isPositionBlocked` 以及 NeoForge 传送事件和方块碰撞判断都保持原版。

### 2.3 Goal 与目标选择

`registerGoals`：

- goal 1 `LookAtPlayerGoal(Player, 8.0F, 0.02F, true)`；
- goal 4 `ShulkerAttackGoal`（Flag MOVE、LOOK，`requiresUpdateEveryTick` 为真）；
- goal 7 `ShulkerPeekGoal`；
- goal 8 `RandomLookAroundGoal`；
- targetSelector：goal 1 `HurtByTargetGoal(this, this.getClass()).setAlertOthers()`、goal 2 `ShulkerNearestAttackGoal(this)`、goal 3 `ShulkerDefenseAttackGoal(this)`。

目标选择细节：

- `HurtByTargetGoal(this, this.getClass())` 忽略同类造成的伤害；`setAlertOthers()` 无参数，受击时警报同具体类的潜影贝。
- `ShulkerNearestAttackGoal` 选择玩家，和平难度下 `canUse` 为 false；搜索区域按附着面轴向外扩（沿该轴 4 格、其余轴按 follow range）。
- `ShulkerDefenseAttackGoal` 仅在 `getTeam() != null` 时可用，目标是 `Enemy`；它不创建队伍，也不改变已有队伍关系。
- 没有常规地面寻路 Goal，也没有 `PathNavigation` 移动。

### 2.4 攻击与 peek

`ShulkerAttackGoal`：

- `canUse`：目标存活且难度不是 PEACEFUL；`start`：`attackTime = 20`，`setRawPeekAmount(100)`；`stop`：`setRawPeekAmount(0)`。
- `tick`：非和平难度下递减 `attackTime`；目标存在时以 180°/180° 转向目标；距离平方 < 400（20 格内）时，`attackTime <= 0` 后把 `attackTime` 重置为 `20 + random.nextInt(10) * 20 / 2`（20–110 tick），生成带当前附着面轴的 `ShulkerBullet` 并播放射击音效；距离平方不小于 400（20 格及以上）时 `setTarget(null)`。
- `ShulkerBullet` 的追踪、碰撞与伤害由原版处理。

`ShulkerPeekGoal`：

- `canUse`：目标为空、`random.nextInt(reducedTickDelay(40)) == 0` 且当前位置/附着面可维持；
- `start`：`peekTime = adjustedTickDelay(20 * (1 + random.nextInt(3)))`，`setRawPeekAmount(30)`；
- `canContinueToUse`：目标为空且 `peekTime > 0`；`tick` 递减 `peekTime`；`stop` 在目标为空时把 peek 置 0。

## 3. 不优化范围与理由

- **范围**：`shulker` 的全部行为保持原版，包括壳状态、护甲、箭矢免疫、攻击、传送/复制、目标选择、同类警报与队伍防御。
- **理由**：
  - 壳状态、攻击间隔、传送与复制分布在 `tick`、`hurtServer`、`teleportSomewhere`、`hitByShulkerBullet` 和 Goal 中；它没有常规移动，接管需要同时复制壳状态机、弹道、传送与事件，风险高。
  - 闭壳 `+20` 护甲与箭矢免疫、和平难度限制、传送清目标与复制概率都是原版战斗边界；改变会直接影响对抗与刷怪行为。
  - 目标选择与同类警报完整，只有 `ShulkerDefenseAttackGoal` 依赖已有队伍；原版没有需要新增的群体关系。
- 不启用 Boids、Retreat、队伍、角色、共享目标或新目标传播。

## 4. 保留项

- 开壳/闭壳 `peek` 平滑、`setRawPeekAmount` 的护甲/音效/容器事件、`covered` 护甲 `+20`、闭壳箭矢免疫。
- `ShulkerAttackGoal` 的 20 格射程、20–110 tick 攻击间隔、开壳 100 与闭壳 0、`ShulkerBullet`、距离平方不小于 400 时清目标。
- `ShulkerPeekGoal` 无目标时周期性的 peek 判定（`reducedTickDelay(40)`）、20–60 tick 持续时间与 peek 值 30。
- `teleportSomewhere` 的 5 次尝试、±8 格、可附着面检查、NeoForge `EntityTeleportEvent.EnderEntity` 取消、成功后清目标和归零 peek。
- `hitByShulkerBullet` 的复制判定与 `BREEDING` 生成原因；`tick` 的重新附着/传送。
- 目标选择：`ShulkerNearestAttackGoal` 的和平限制、`ShulkerDefenseAttackGoal` 的既有队伍条件、`HurtByTargetGoal(this, this.getClass()).setAlertOthers()` 的同类警报与同类伤害忽略。
- 生命 30、经验 5、颜色变体、无常规移动、无摔落/寻路行为。

## 5. 禁止项

- 不为潜影贝建立 Brain 档案，不接管 `goalSelector`，不禁用或替换原版 Goal 的 Flag。
- 不删除或替换 `ShulkerAttackGoal`、`ShulkerPeekGoal`、`ShulkerNearestAttackGoal`、`ShulkerDefenseAttackGoal`，不改写 `tick`、`hurtServer`、`teleportSomewhere`、`hitByShulkerBullet`。
- 不修改 20 格射程、攻击间隔、开壳 100/闭壳 0、peek 30、`covered` 护甲 `+20`、闭壳箭矢免疫、传送 ±8 格/5 次尝试。
- 不修改传送事件取消、传送成功清目标与归零 peek、复制概率与原位置生成逻辑。
- 不修改和平难度限制、同类警报、同类伤害忽略、既有队伍下的防御目标；不凭空创建队伍。
- 不改变 `ShulkerBullet` 的追踪/碰撞/伤害；不新增目标、警报或目标传播。
- 不把潜影贝改成走 `PathNavigation` 的常规单位；不分配队伍、角色、侧翼、共享目标；不使用 Boids/Retreat。

## 6. 验收

- 不注册潜影贝档案；潜影贝不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复或 PathService 请求。
- 同场景对照原版：开壳/闭壳、`peek` 0–100 平滑、闭壳 `+20` 护甲、闭壳箭矢无效、非箭矢伤害正常生效。
- 20 格内按原版间隔发射 `ShulkerBullet`，距离平方不小于 400（20 格及以上）时清目标；攻击间隔保持 20–110 tick。
- `teleportSomewhere` 的 5 次尝试、±8 格、可附着面、事件取消、传送后清目标与 peek 归零一致；被同类子弹击中时的复制行为一致。
- 和平难度下攻击与选择玩家被禁用；`ShulkerDefenseAttackGoal` 只在既有队伍时生效；同类警报与同类伤害忽略不变。
- 无常规移动、无 `PathNavigation` 路径；不出现队伍、角色、共享目标或目标传播。
- 由于不接管，潜影贝不产生任何 MobMind 路径请求、目标快照或旧宿主残留。

## 7. 参考

- 源码：`net.minecraft.world.entity.monster.Shulker`、`Shulker.ShulkerAttackGoal`、`Shulker.ShulkerPeekGoal`、`Shulker.ShulkerNearestAttackGoal`、`Shulker.ShulkerDefenseAttackGoal`、`ShulkerBullet`、`EntityTeleportEvent.EnderEntity`。
- Wiki：[Shulker](https://minecraft.wiki/w/Shulker)。
