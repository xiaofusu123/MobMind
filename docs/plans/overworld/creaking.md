# 嘎枝优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `creaking`（嘎枝）；原生 Brain 适配（`NativeBrainAdapter`），只读上下文 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 16 节） |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

嘎枝是与 Creaking Heart 绑定的原生 Brain 单位。优化通过独立的 `NativeBrainAdapter` 只提供只读上下文：

- 适配器读取 Brain 已选目标、当前 Activity、心跳绑定、保护者、移动冻结、攻击冷却与无敌动画相关状态；不做移动控制或行为接管；
- 不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag 接管；保留原生 Brain 的 Activity/Behavior/Memory/Sensor 与目标选择；
- 目标只读；不写 `ATTACK_TARGET` 等记忆；不新增目标或目标传播；
- 保留 Creaking Heart 绑定、保护、受伤转移、无敌、撕裂、移动冻结、攻击间隔与原生 Brain；
- 不做队伍/角色/首领协同，不改变数值、掉落或生成。

## 2. 原版机制与约束（源码核对）

### 2.1 原生 Brain 与调度

- `Creaking extends Monster`；属性：生命 1、速度 0.4、攻击 3、follow range 32、step height 1.0625，经验 0；`canUsePortal` 在有心跳绑定时为 false，`fireImmune` 在有心跳绑定时为 true。
- `customServerAiStep` 先 `getBrain().tick(...)`，再 `CreakingAi.updateActivity`；未调用 `super.customServerAiStep`。GoalSelector 不调度其实际行为。
- `getTarget()` 返回 `getTargetFromBrain()`。
- 活动（`CreakingAi`）：`CORE`、`IDLE`、`FIGHT`；默认 `IDLE`；`updateActivity` 在 `canMove()` 为 false 时调用 `useDefaultActivity()`，否则按 `FIGHT → IDLE` 选择首个有效活动。
- `CORE`：`Swim(0.8)`（仅 `canMove()` 时）、`LookAtTargetSink(45, 90)`、`MoveToTargetSink`。
- `IDLE`：`StartAttacking`（`isActive()`，目标来自 `NEAREST_VISIBLE_ATTACKABLE_PLAYER`）、视线目标、随机游走 0.3 / 视线游走 / 闲置。
- `FIGHT`：`SetWalkTargetFromAttackTargetIfTargetOutOfReach`、`MeleeAttack.create(Creaking::canMove, 40)`、`StopAttackingIfTargetInvalid`（目标必须仍在 `NEAREST_VISIBLE_ATTACKABLE_PLAYERS` 中）。

### 2.2 Creaking Heart 绑定与保护

- 心跳方块实体 `CreakingHeartBlockEntity` 在 `AWAKE` 且无现有保护者时通过 `SpawnUtil` 生成嘎枝并调用 `setTransient(heartPos)`；`setTransient` 写入 `HOME_POS` 并设置寻路惩罚。
- `isHeartBound()` 为 `getHomePos() != null`；`HOME_POS` 是同步数据，NBT 中存为 `home_pos`。
- 心跳的 `isProtector(creaking)` 以保护者的实体引用或 UUID 判断；保护者距离超过 34 格、心跳环境不活跃且保护者非持久、玩家眼部卡在嘎枝体内（连续超过 4 次）时，心跳移除保护者。
- 嘎枝寻路使用 `HomeNodeEvaluator`：距 `HOME_POS` 超过 1024 平方格（32 格）且不比重算起点更近的节点视为阻塞；心跳自身也以 32 格作为游走半径常量。
- 心跳被破坏时 `preRemoveSideEffects` 调用 `removeProtector(null)`；无伤害来源时直接 `tearDown()`，有伤害来源时走死亡效果与撕裂流程。

### 2.3 受伤转移、无敌与撕裂

- `hurtServer`：没有 `HOME_POS` 或来源带 `BYPASSES_INVULNERABILITY` 时走普通 `super.hurtServer`；否则，在未处于无敌、无敌动画剩余为 0 且未死亡时：
  - 需要来源满足：直接实体是生物或投射物，或存在可追责玩家；否则返回 false。
  - 设置 8 tick 无敌动画并广播实体事件 66，触发实体动作事件；若 `HOME_POS` 处的方块实体是 `CreakingHeartBlockEntity` 且 `isProtector(this)`，则在存在追责玩家时调用 `creakingHurt()`，并播放受伤音效。该路径返回 true，不扣嘎枝生命。
  - `creakingHurt` 让心跳播放粒子、按状态散布 2–3 个树脂团，并设置 100 tick 的发射计时。
- 没有有效心跳/保护者时，`tick` 把生命设为 0；`tickDeath` 在“有心跳绑定且 `IS_TEARING_DOWN` 为真”时累加死亡时间，超过 45 tick 后 `tearDown` 移除；`removeProtector` 无伤害来源时立即 `tearDown`，有伤害来源时先 `creakingDeathEffects`、标记撕裂并设生命为 0。
- 无敌动画时长 8 tick、攻击动画 15 tick、死亡/撕裂计时 45 tick；`CAN_MOVE`、`IS_ACTIVE`、`IS_TEARING_DOWN`、`HOME_POS` 为同步数据。

### 2.4 移动冻结与激活

- `aiStep` 在服务端用 `checkCanMove()` 计算并同步 `CAN_MOVE`；状态切换时停止移动并播放 `CREAKING_FREEZE`/`CREAKING_UNFREEZE`。
- `checkCanMove()` 读取 `NEAREST_PLAYERS`：玩家注视嘎枝（0.5 视线判定，排除伪装）时返回 false；未激活时，被 12 格内（`ACTIVATION_RANGE_SQ = 144`）的玩家注视会调用 `activate(player)` 并返回 false；没有可攻击玩家而处于激活时调用 `deactivate()`。
- `activate(player)` 写入 `ATTACK_TARGET` 并置 `IS_ACTIVE=true`；`deactivate()` 清除 `ATTACK_TARGET` 并置 `IS_ACTIVE=false`。
- `canMove()` 为 false 时，`CreakingPathNavigation`、`CreakingMoveControl`、`CreakingLookControl`、`CreakingJumpControl`、`CreakingBodyRotationControl` 不推进；`isPushable`、`push`、`knockback` 也被短路。
- `playerIsStuckInYou()` 检查最近玩家眼部是否落入嘎枝碰撞箱，计数超过 4 时触发心跳移除保护者。

### 2.5 攻击

- 激活时 `activate(player)` 写入 `ATTACK_TARGET`；此后 `IDLE` 的 `StartAttacking` 只在 `isActive()` 为真且 `NEAREST_VISIBLE_ATTACKABLE_PLAYER` 存在时写入该玩家；`FIGHT` 中的 `StopAttackingIfTargetInvalid` 要求目标仍在 `NEAREST_VISIBLE_ATTACKABLE_PLAYERS` 中。
- `MeleeAttack.create(Creaking::canMove, 40)` 要求 `canMove()` 且攻击间隔 40 tick；`doHurtTarget` 设置 15 tick 攻击动画。
- `CAN_MOVE` 为 false 时 Brain 使用默认活动，攻击行为同样受 `canMove()` 限制。

## 3. 优化内容

### 3.1 `NativeBrainAdapter` 只读上下文

- 按实体/档案注册，仅服务端；完整或降级细节层按架构规则；异常时停用并保持原版。
- 只读读取：`getTarget()`/`getTargetFromBrain()`、`getBrain().getActiveNonCoreActivity()`、`canMove()`、`isActive()`、`isTearingDown()`、`isHeartBound()`、`getHomePos()`，以及心跳保护状态、同步数据与以下只读记忆：
  - 目标：`ATTACK_TARGET`；
  - 移动/激活：`CAN_MOVE`、`IS_ACTIVE`、`HOME_POS` 同步数据；
  - 攻击：`ATTACK_COOLING_DOWN` 与 `MeleeAttack` 的原版攻击冷却状态；
  - 个体状态：类型、存活、noAI、死亡/移除。
- 心跳绑定与保护状态只读自 `HOME_POS` 与 `CreakingHeartBlockEntity.isProtector`；不写心跳、不触发 `creakingHurt`、不改变树脂或发射计时。
- 上下文只用于档案判断、观测与验收；不写 Memory，不改变目标、活动、姿态、冻结状态、无敌或传感器。

### 3.2 不做移动控制或接管

- 适配器不提供移动叠加，不注册 `MoveControl`/`PathNavigation`/`LookControl`/`JumpControl`/`BodyRotationControl` 的修改钩子，不发起路径请求，不修改位置、速度、朝向或跳跃。
- 适配器不改变 `customServerAiStep` 的调用顺序，不替换或重排 `CreakingAi` 的活动/行为，不调用 `CreakingAi.updateActivity`。
- 不调用 `activate`、`deactivate`、`setIsActive`、`setHomePos`、`setTransient`、`setTearingDown`、`tearDown`、`setHealth`、`remove`、`creakingDeathEffects`、`hurtServer`，也不写 `ATTACK_TARGET` 等 Brain 记忆。
- 适配器只向档案与验收提供只读上下文，不提供行为增强或移动入口。

### 3.3 状态与生命周期

- 心跳绑定/保护/受伤转移/无敌/撕裂：`HOME_POS`、`CreakingHeartBlockEntity`、`hurtServer`、`tick`、`tickDeath`、`tearDown` 由原版维护；适配器只读，不修改、不取消、不延长。
- 移动冻结：`CAN_MOVE`、`checkCanMove`、`activate`/`deactivate` 与原版控制类由实体维护；适配器不写 `CAN_MOVE`、不强制解除冻结。
- 攻击间隔与目标：`ATTACK_TARGET`、`MeleeAttack(40)`、`NEAREST_VISIBLE_ATTACKABLE_PLAYERS` 与 `isActive` 由原版 Brain 维护；适配器不写记忆、不新增目标。
- 死亡、移除、心跳破坏、细节层关闭、维度切换或异常：适配器清理只读上下文；不持久化、不跨维度、不保留实体引用。

## 4. 保留项

- 原生 Brain 的 Activity/Behavior/Memory/Sensor、`CORE`/`IDLE`/`FIGHT`、默认 `IDLE`、冻结时使用默认活动与 `getTargetFromBrain()`。
- Creaking Heart 绑定：`HOME_POS`、`isHeartBound`、`isProtector`、32 格游走半径、34 格移除、`HomeNodeEvaluator` 的 32 格寻路限制、`SpawnUtil` 生成与心跳 NBT 关联。
- 保护与受伤转移：`hurtServer` 的绕过/无心跳路径、8 tick 无敌动画、实体事件 66、玩家责任下的 `creakingHurt`、树脂 2–3 与 100 tick 发射、受伤音效、不扣生命。
- 撕裂与死亡：`IS_TEARING_DOWN`、45 tick 撕裂、`tearDown` 移除、`creakingDeathEffects`、心跳销毁时的立即撕裂或死亡效果。
- 移动冻结：`CAN_MOVE` 同步、玩家注视冻结、12 格激活、无目标失活、玩家卡入超过 4 次触发心跳移除；所有移动/推挤/击退控制类的 `canMove()` 门控。
- 攻击：激活后 `ATTACK_TARGET` 来自 `NEAREST_VISIBLE_ATTACKABLE_PLAYER`、`MeleeAttack(40)`、15 tick 攻击动画、目标可达性停止。
- 属性：生命 1、速度 0.4、攻击 3、follow range 32、step height 1.0625、经验 0、心跳绑定时抗火与禁止传送门。
- 音效、动画、粒子、同步数据与所有原版生成/掉落规则。

## 5. 禁止项

- 不套用 `TacticalBrain`、宿主 Goal 或 Flag 接管；不把原生 Brain 替换成 GoalSelector Brain；不把原生 Brain 生物伪装成 Goal 生物。
- 不替换或改写 Activity/Behavior/Memory/Sensor；不写 `ATTACK_TARGET` 等记忆；不调用 `setTarget`；不新增目标或传播。
- 不做移动控制或接管：不做移动叠加、不发起路径请求、不修改位置/速度/朝向/跳跃、不修改寻路/移动/视线/跳跃/身体旋转控制。
- 不改变 Creaking Heart 绑定、保护、受伤转移、无敌、撕裂、移动冻结、攻击间隔、攻击动画或原生 Brain。
- 不调用 `activate`、`deactivate`、`setIsActive`、`setHomePos`、`setTransient`、`setTearingDown`、`tearDown`、`setHealth`、`remove`、`creakingDeathEffects`、`hurtServer` 等实体方法。
- 不创建队伍/角色/首领；不共享目标；不改心跳方块、生成、树脂或世界事件机制。
- 不写 NBT、不跨维度保留上下文、不持久化适配器状态。

## 6. 适配器约束

- 通用边界见 [怪物 AI 架构](../../architecture/mob-ai.md) 第 16 节，本节只补充嘎枝的专用约束。
- 采用独立的 `NativeBrainAdapter`：不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag，不替换原生 Brain 的 Activity/Behavior/Memory/Sensor；目标只读，不写 `ATTACK_TARGET` 等目标记忆，不新增目标或传播。
- 只允许只读上下文；不做移动控制、不做移动叠加、不做行为接管。只读接口限于 `getTarget()`、`getTargetFromBrain()`、`getActiveNonCoreActivity()`、`canMove()`、`isActive()`、`isTearingDown()`、`isHeartBound()`、`getHomePos()`、只读记忆访问与实体状态读取。
- 不调用 Brain 写 API（`setMemory`、`setMemoryWithExpiry`、`eraseMemory`、`setActiveActivity*`）、不调用 `setTarget`，也不调用 `activate`/`deactivate`、`setIsActive`、`setHomePos`、`setTransient`、`setTearingDown`、`tearDown`、`setHealth`、`remove`、`creakingDeathEffects` 等实体方法。
- 心跳保护状态只读 `CreakingHeartBlockEntity.isProtector` 与 `HOME_POS`；不调用心跳的 `creakingHurt`、`removeProtector` 或写 `creaking` NBT。
- 不改变 `customServerAiStep`、`aiStep`、`tick` 的调用顺序；不注册移动、寻路、控制类或传感器修改钩子；不修改姿态、动画或客户端同步。
- 同一实体不得同时启用 GoalSelector 宿主接管；死亡、移除、心跳破坏、维度切换、细节层关闭或异常时清理上下文，并用原版 Brain 继续运行。
- 不使用隐藏标记、角色或队伍；不伪造心跳/保护关系；不写 NBT、不跨维度；不改变生成、掉落或经验。
- 验收须覆盖只读性（无记忆/目标/绑定/冻结写入、无移动请求）、原版行为对照（绑定、受伤转移、无敌、撕裂、冻结、攻击）和适配器关闭/异常回退。

## 7. 验收

- 绑定：`HOME_POS`、`isHeartBound`、`isProtector`、32 格游走、34 格移除、32 格寻路限制、心跳生成与 NBT 关联同原版；适配器不写 `HOME_POS` 或心跳数据。
- 保护/受伤转移：有心跳时有效玩家伤害触发 `creakingHurt`、8 tick 无敌动画、音效与树脂/发射计时，嘎枝生命不减少；无心跳或 bypass 来源走普通受伤路径；适配器不改变这些分支。
- 无敌/撕裂：无敌动画 8 tick、攻击动画 15 tick、撕裂计时 45 tick、`tearDown` 移除、心跳销毁的立即/延迟撕裂同原版；适配器不取消或延长。
- 移动冻结：玩家注视冻结/解除、12 格激活、无目标失活、玩家卡入超过 4 次触发心跳移除、`canMove()` 对寻路/移动/视线/跳跃/推挤/击退的门控同原版；适配器不写 `CAN_MOVE`、不发移动请求。
- 攻击：`MeleeAttack(40)`、15 tick 动画、激活后才选择目标、目标可达性停止同原版；攻击频率不高于原版。
- Brain：`CORE`/`IDLE`/`FIGHT`、默认 `IDLE`、冻结时 `useDefaultActivity()`、目标来自 `getTargetFromBrain()` 同原版；适配器不抢占活动或改写目标。
- 状态/属性：生命 1、速度 0.4、攻击 3、follow range 32、step height 1.0625、经验 0、心跳绑定时抗火与禁止传送门同原版。
- 团队：不出现角色、队伍、首领、共享目标或隐藏标记。
- 生命周期：关闭、死亡、移除、心跳破坏、维度切换、细节层关闭或异常后无上下文残留；原版 Brain 继续运行。
- 只读断言：无 Brain 记忆写入、无目标/绑定/冻结写入、无移动控制或路径请求、无 GoalSelector 接管、无 NBT 写入。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.creaking.Creaking`、`CreakingAi`、`Creaking$HomeNodeEvaluator`、`Creaking$CreakingPathNavigation`、`Creaking$CreakingMoveControl`、`Creaking$CreakingLookControl`、`Creaking$CreakingJumpControl`、`net.minecraft.world.level.block.entity.CreakingHeartBlockEntity`、`Brain`、`MeleeAttack`、`Swim`、`StartAttacking`。
- Wiki：[Creaking](https://minecraft.wiki/w/Creaking)、[Creaking Heart](https://minecraft.wiki/w/Creaking_Heart)。
