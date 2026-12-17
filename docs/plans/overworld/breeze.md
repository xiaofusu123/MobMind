# 旋风人优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `breeze`（旋风人）；原生 Brain 适配（`NativeBrainAdapter`） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 16 节） |
| 相关事件 | [试炼刷怪笼](../events/trial-spawner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

旋风人是原生 Brain + 跳跃/滑行 + 风弹单位。优化通过独立的 `NativeBrainAdapter` 实现：

- 适配器在原生 Brain 之外提供只读上下文：Brain 已选目标、当前 Activity、跳跃/风弹/滑行相关记忆、姿态与试炼刷怪笼成员关系；
- 适配器可提供有界的移动叠加；移动叠加是可关闭能力，必须通过原版对照；
- 不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag 接管；保留原生 Brain 的 Activity/Behavior/Memory/Sensor 与目标选择；
- 目标只读；不写 `ATTACK_TARGET` 等记忆；不新增目标或目标传播；
- 保留风弹、长跳、滑行、投射物反弹、高度/跳跃圆环与试炼刷怪笼的生成/成员规则；试炼的 47 格约束通过 trial-spawner 的只读上下文施加；
- 不做队伍/角色/首领协同，不改变试炼进度、奖励、不祥状态或原版的数值与冷却。

## 2. 原版机制与约束（源码核对）

### 2.1 原生 Brain 与调度

- `Breeze extends Monster`；属性：生命 30、速度 0.63、follow range 24、攻击 3，经验 10；`canAttackType` 只接受玩家与铁傀儡；`isInvulnerableTo` 对来自旋风人的伤害返回 true；寻路惩罚 `DANGER_TRAPDOOR`、`DAMAGE_FIRE` 为 -1。
- `Breeze.customServerAiStep` 先 `getBrain().tick(...)`，再 `BreezeAi.updateActivity`，最后 `super.customServerAiStep`；`getTarget()` 返回 `getTargetFromBrain()`；`getHurtBy()` 读取 `HURT_BY` 记忆。GoalSelector 不调度其实际行为。
- 活动（`BreezeAi`）：`CORE`、`IDLE`、`FIGHT`；默认活动为 `FIGHT`；`updateActivity` 按 `FIGHT → IDLE` 选择首个有效活动。
- `CORE`：`Swim(0.8)`、`LookAtTargetSink(45, 90)`。
- `IDLE`：`StartAttacking`（`NEAREST_ATTACKABLE`）、`StartAttacking`（`getHurtBy()`）、`SlideToTargetSink(20, 40)`、`DoNothing(20, 100)`/`RandomStroll(0.6)`。
- `FIGHT`（条件：`ATTACK_TARGET` 存在且 `WALK_TARGET` 不存在）：`StopAttackingIfTargetInvalid`（目标最近 100 tick 内不可攻击即停止）、`Shoot`、`LongJump`、`ShootWhenStuck`、`Slide`。

### 2.2 风弹与投射物反弹

- `Shoot`：目标距离平方小于 256（16 格）；`BREEZE_SHOOT` 存在、无 `BREEZE_SHOOT_COOLDOWN`/`CHARGING`/`RECOVERING`、无 `WALK_TARGET`、无 `BREEZE_JUMP_TARGET`；初始延迟 15 tick、恢复 4 tick、冷却 10 tick；距离缩放 0.7，`BreezeWindCharge`（`BREEZE_WIND_CHARGE`），瞄准目标眼部或骑乘时的偏移高度，带难度相关散布；使用 `BREEZE_SHOOT`、`BREEZE_SHOOT_CHARGING`、`BREEZE_SHOOT_RECOVERING`、`BREEZE_SHOOT_COOLDOWN` 记忆与 `SHOOTING` 姿态。
- `ShootWhenStuck`：若实体在骑乘、在水中或带有悬浮效果，立即写入 `BREEZE_SHOOT` 60 tick。
- 投射物反弹：`Breeze.deflection` 对非 `BREEZE_WIND_CHARGE`/`WIND_CHARGE` 投射物，若实体类型带 `EntityTypeTags.DEFLECTS_PROJECTILES`，播放 `BREEZE_DEFLECT` 并用 `ProjectileDeflection.REVERSE.deflect` 反弹；风弹本身不被反弹。

### 2.3 长跳、滑行与高度/跳跃圆环

- `LongJump`：依赖 `ATTACK_TARGET` 存在、`BREEZE_JUMP_COOLDOWN` 不存在、`BREEZE_SHOOT` 不存在、`WALK_TARGET` 不存在；要求在地面或水中且不处于 `Swim.shouldSwim`；目标超出 follow range 时会清除 `ATTACK_TARGET`；目标距离 4 格以内不跳；当前所处方块非蜂蜜块且上方 1–4 格为空气或水；落点为 `BreezeUtil.randomPointBehindTarget` 在目标背后 4–8 格并吸附到表面；使用角度 40/55/60/75/80 计算跳跃向量。
- 长跳时序：吸气（`INHALING`）10 tick；落地或入水结束；跳跃后 `BREEZE_JUMP_COOLDOWN` 为 10 tick，若带 `HURT_BY` 则为 2 tick；同时写入 `BREEZE_SHOOT` 100 tick。
- 滑行：`Slide` 要求 `ATTACK_TARGET` 存在、无 `WALK_TARGET`、无 `BREEZE_JUMP_COOLDOWN`、无 `BREEZE_SHOOT`、在地面、不在水中且姿态为 `STANDING`；以速度 0.6 设置 `WALK_TARGET`；目标处于内圈时尝试 `DefaultRandomPos.getPosAway(5, 5)` 取远离点，否则在目标背后随机点与中圈点之间取点。`SlideToTargetSink(20, 40)` 开始时设置 `SLIDING` 与 `BREEZE_SLIDE` 音效，结束时恢复 `STANDING`，若有 `ATTACK_TARGET` 则写入 `BREEZE_SHOOT` 60 tick。
- 高度/圆环：`Breeze.withinInnerCircleRange` 以 `closerThan(center, 4, 10)` 判定（水平 4 格、垂直 10 格）；`BreezeAi` 常量 `JUMP_CIRCLE_INNER_RADIUS = 4`、`MIDDLE_RADIUS = 8`、`OUTER_RADIUS = 24`；`Slide` 中圈取 8–4 格；`LongJump` 使用 follow range 24 计算跳跃速度。
- 姿态/动画/音效：`SHOOTING`、`INHALING`、`SLIDING`、`LONG_JUMPING` 姿态，以及 `BREEZE_CHARGE`、`BREEZE_JUMP`、`BREEZE_LAND`、`BREEZE_SLIDE`、`BREEZE_WHIRL` 等原版音效由实体与行为维护。

### 2.4 试炼刷怪笼

- 旋风人可由试炼刷怪笼生成并登记到 `currentMobs`；成员是否存活、是否在同一维度、参与原版生成/计数/奖励/冷却/不祥转换规则，见 [试炼刷怪笼](../events/trial-spawner.md)。
- 原版 `TrialSpawner` 在成员超过 47 格、死亡、移除或跨维度后不再跟踪该成员；因此风弹、跳跃和滑行不能把成员带出 47 格，也不能改变成员集合。
- 成员关系只存在于刷怪笼侧的 UUID 集合，没有实体级成员标签；成员身份必须只读 `currentMobs`，不按距离、时间或房间位置推断。

## 3. 优化内容

### 3.1 `NativeBrainAdapter` 只读上下文

- 按实体/档案注册，仅服务端；完整或降级细节层按架构规则；异常或无法隔离时停用适配器并保持原版。
- 只读读取：`getTarget()`/`getTargetFromBrain()`、`getBrain().getActiveNonCoreActivity()`、`getPose()`、乘客/水中/悬浮状态，以及以下原版记忆与试炼只读上下文：
  - 目标与受击：`ATTACK_TARGET`、`HURT_BY`；
  - 跳跃：`BREEZE_JUMP_TARGET`、`BREEZE_JUMP_COOLDOWN`、`BREEZE_JUMP_INHALING`、`BREEZE_LEAVING_WATER`；
  - 风弹：`BREEZE_SHOOT`、`BREEZE_SHOOT_CHARGING`、`BREEZE_SHOOT_RECOVERING`、`BREEZE_SHOOT_COOLDOWN`；
  - 试炼：由 trial-spawner 只读上下文提供的成员关系、`spawnerPos` 与 47 格约束。
- 上下文只用于档案判断、观测与安全门控；不写 Memory，不改变目标、活动、姿态、行为或传感器。

### 3.2 有界移动叠加（可关闭）

- 档案显式启用且通过原版对照后才叠加；关闭开关立即停止。
- 在原生 Brain tick 与 `MoveControl` 输出之后做有界的位置/速度修正；不替换 `PathNavigation`，不写 `ATTACK_TARGET`、`WALK_TARGET`、`BREEZE_*` 等 Brain 记忆，不改变姿态、不发起风弹/长跳/滑行。
- 修正幅度、作用半径、邻居/目标数和持续时间有上限；不把实体推入危险方块、液体、熔岩或虚空，不跳过安全覆盖；不改变碰撞、击退和原版导航。
- 暂停/不叠加的门控：姿态不是 `STANDING`；存在 `BREEZE_JUMP_TARGET`、`BREEZE_JUMP_INHALING` 或 `BREEZE_SHOOT`；骑乘/被骑乘、在水中、带悬浮效果；死亡、移除或离开细节层。
- 试炼约束：作为试炼成员时，移动叠加必须读取 trial-spawner 只读上下文中的 `spawnerPos` 与 47 格跟踪距离，并保证任何时刻都不把成员带出该范围；无法从只读上下文确认成员关系或无法保证距离时，不启用移动叠加并保持原版移动。
- 必须对照风弹、长跳、滑行、姿态/音效、目标选择与试炼成员计数；无法隔离或对照失败时关闭移动叠加，仅保留只读上下文。

### 3.3 不接管的状态与试炼约束

- 骑乘、水中、悬浮：`ShootWhenStuck` 与 `LongJump` 的原版条件由实体/Brain 维护；适配器不修改这些状态，不启用移动叠加。
- 跳跃/风弹/滑行进行中：`BREEZE_JUMP_*`、`BREEZE_SHOOT*` 与对应姿态由原生 Behavior 维护；适配器只读，不写、不清除、不重置冷却。
- 试炼成员：生成、成员登记、47 格移除、计数、奖励、冷却和不祥转换全部由原版 `TrialSpawner` 维护；适配器只读成员关系与距离约束，不改编成成员、不新增标签。
- 死亡、移除、离开试炼、区块卸载或维度切换：适配器清理上下文与叠加；不持久化上下文。

## 4. 保留项

- 原生 Brain 的 Activity/Behavior/Memory/Sensor、目标选择与 `getHurtBy` 读取。
- 风弹：`BreezeWindCharge`、16 格范围、15 tick 初始延迟、4 tick 恢复、10 tick 冷却、0.7 距离缩放、难度散布、`SHOOTING` 姿态和音效。
- 长跳：10 tick 吸气、4 格净空、非蜂蜜块、目标背后 4–8 格落点、40/55/60/75/80 角度、10 tick 冷却（受伤 2 tick）、跳跃后 100 tick `BREEZE_SHOOT`。
- 滑行：`SLIDING` 姿态、0.6 速度、`SlideToTargetSink(20, 40)`、结束写入 60 tick `BREEZE_SHOOT`、音效与粒子。
- 投射物反弹：`DEFLECTS_PROJECTILES`、`ProjectileDeflection.REVERSE`、`BREEZE_DEFLECT`；风弹不被反弹。
- 高度/跳跃圆环：内圈 4 格水平/10 格垂直、`JUMP_CIRCLE_INNER/MIDDLE/OUTER` 的 4/8/24、`Slide` 的 8–4 格中圈、follow range 24。
- 试炼刷怪笼的生成、成员进入/移除、47 格跟踪、计数、奖励、冷却、不祥转换与不祥试炼装备。
- 生命 30、速度 0.63、攻击 3、follow range 24、经验 10、只攻击玩家/铁傀儡、对旋风人伤害免疫、寻路惩罚、声音/动画与粒子。
- 目标选择、受击来源、负面状态和原版生成规则。

## 5. 禁止项

- 不套用 `TacticalBrain`、宿主 Goal 或 Flag 接管；不把原生 Brain 替换成 GoalSelector Brain；不把原生 Brain 生物伪装成 Goal 生物。
- 不替换或改写 Activity/Behavior/Memory/Sensor；不写 `ATTACK_TARGET`、`BREEZE_JUMP_TARGET`、`BREEZE_JUMP_COOLDOWN`、`BREEZE_SHOOT` 等记忆；不调用 `setTarget`；不新增目标或传播。
- 不改变风弹类型/参数/范围/延迟/冷却、长跳、滑行、投射物反弹、姿态、音效、粒子或跳跃圆环。
- 不改变试炼刷怪笼的生成、成员集合、47 格跟踪、计数、奖励、冷却、不祥转换或不祥试炼装备。
- 不创建队伍/角色/首领；不把试炼刷怪笼当队长；不共享目标；不添加“不祥 AI 模式”。
- 不给实体添加隐藏成员标签，不按距离/时间/房间推断成员；成员关系只读 `currentMobs`。
- 不把移动叠加实现成新的寻路、目标或 Activity 层；不跨越安全覆盖，不把成员带出 47 格。
- 不在 `INHALING`、`LONG_JUMPING`、`SLIDING`、`SHOOTING` 等状态中强制移动或写记忆。
- 不写 NBT、不跨维度保留上下文、不修改试炼事件进度。

## 6. 适配器约束

- 通用边界见 [怪物 AI 架构](../../architecture/mob-ai.md) 第 16 节，本节只补充旋风人组的专用约束。
- 采用独立的 `NativeBrainAdapter`：不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag，不替换原生 Brain 的 Activity/Behavior/Memory/Sensor；目标只读，不写 `ATTACK_TARGET` 等目标记忆，不新增目标或传播。
- 只读接口限于 `getTarget()`/`getTargetFromBrain()`、`getActiveNonCoreActivity()`、`getPose()`、只读记忆访问与实体状态读取；不调用 Brain 写 API（`setMemory`、`setMemoryWithExpiry`、`eraseMemory`、`setActiveActivity*`），不调用 `setTarget`。
- 不改变 `customServerAiStep` 的调用顺序；移动叠加仅在 Brain tick 与 `MoveControl` 之后以窄 hook 实现，不替换导航、移动控制、姿态/音效或客户端同步。
- 试炼刷怪笼上下文只能由只读 Provider 提供；成员集合以 `currentMobs` 为准，成员变化/状态变化/不祥转换时上下文失效；无法确定时返回无上下文，不按距离或时间推断。
- 47 格是硬约束：任何移动叠加都必须从只读上下文读取并满足该约束；无法保证时禁用移动叠加、保留只读上下文或释放回原版。
- 同一实体不得同时启用 GoalSelector 宿主接管；死亡、移除、离开试炼、区块卸载、维度切换或异常时清理上下文与叠加，并用原版 Brain 继续运行。
- 不使用隐藏成员标记、角色或队伍；不伪造试炼成员关系；不写 NBT、不跨维度；不改变生成、掉落、装备或奖励。
- 验收须覆盖只读性（无记忆/目标写入）、原版行为对照（风弹、长跳、滑行、反弹、圆环、试炼成员）和适配器关闭/异常回退。

## 7. 验收

- 目标：仍来自 `getTargetFromBrain()`；玩家/铁傀儡目标规则、100 tick 攻击有效性判定同原版；适配器不调用 `setTarget`，不出现攻击目标记忆写入。
- Activity 与姿态：`FIGHT → IDLE` 活动选择、`SHOOTING`/`INHALING`/`SLIDING`/`LONG_JUMPING` 姿态、动画与音效同原版；适配器不抢占活动或姿态。
- 风弹：16 格范围、15 tick 初始延迟、4 tick 恢复、10 tick 冷却、0.7 距离缩放、`BreezeWindCharge` 类型和难度散布同原版；不改变发射时机。
- 长跳/滑行：10 tick 吸气、4 格净空、4–8 格落点、五种跳跃角度、10/2 tick 冷却、100 tick `BREEZE_SHOOT`、`SlideToTargetSink(20, 40)` 与 60 tick `BREEZE_SHOOT` 同原版。
- 反弹与圆环：`ProjectileDeflection.REVERSE`、`BREEZE_DEFLECT`、风弹不被反弹；内圈 4/10、圆环 4/8/24、`Slide` 8–4 格、follow range 24 同原版。
- 试炼：Provider 读取的成员与 `pack().currentMobs` 一致；任何成员不被移动带出 47 格；成员进入/移除、计数、奖励、冷却、不祥转换与不祥试炼生成不受影响；不修改刷怪笼状态。
- 团队：不出现角色、队伍、首领、共享目标、隐藏成员标签或不祥 AI 模式。
- 生命周期：关闭开关、死亡、移除、离开试炼、区块卸载、维度切换后无上下文与叠加残留；异常回退原版 Brain。
- 只读断言：无 Brain 记忆写入、无 GoalSelector 接管、无 NBT 写入、无目标传播；不修改实体成员关系。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.breeze.Breeze`、`BreezeAi`、`Shoot`、`ShootWhenStuck`、`LongJump`、`Slide`、`BreezeUtil`、`Brain`、`Activity`、`MemoryModuleType`、`ProjectileDeflection`、`net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity`、`TrialSpawner`。
- 事件文档：[试炼刷怪笼](../events/trial-spawner.md)。
- Wiki：[Breeze](https://minecraft.wiki/w/Breeze)、[Trial Spawner](https://minecraft.wiki/w/Trial_Spawner)。
