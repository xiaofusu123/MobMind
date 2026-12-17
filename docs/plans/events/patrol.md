# 巡逻事件优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 事件 |
| 范围 | Java 版劫掠者巡逻队（pillager patrol）与巡逻队长 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关种族 | [掠夺者](../overworld/pillager.md)、[卫道士](../overworld/vindicator.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

**巡逻队保持原版组织行为，MobMind 不做 AI 优化、不接管。** 原版已经实现了“队长带领、成员共享巡逻点、速度差异、受击警报、巡逻中目标同步、队长旗帜”等完整机制；再加一层会与 `LongDistancePatrolGoal` 和 `HoldGroundAttackGoal` 冲突，收益小、风险大。

因此本方案只做：

- 一个只读 ContextProvider，向 ContextService 提供“该实体正在巡逻 / 是巡逻队长 / 巡逻点 / 是否可加入巡逻”等上下文；
- 上下文只用于诊断、性能统计和禁用条件，绝不授权组织协同角色层；
- 不把巡逻队长当袭击指挥官；巡逻与袭击重叠时袭击上下文优先；
- 没有袭击上下文时，巡逻中的掠夺者/卫道士不进入 Brain；有 active raid 时以袭击上下文为准。

## 2. 原版机制与约束（源码核对）

### 2.1 巡逻生成与队长

`PatrolSpawner.tick`：

- 只在 `spawnMonsters` 为真且 `SPAWN_PATROLS` 游戏规则允许时处理；计时器每 tick 递减 1，降到 0 或以下时加上 12000 + 随机 1200。
- 只在白天、且以 1/5 概率尝试生成；随机选择一名非旁观玩家，要求玩家位置距村庄的 section 距离超过 2（`!isCloseToVillage(player.blockPosition(), 2)`）；在玩家周围水平偏移 24–47 格（每个坐标独立随机正负）的已加载区块中选取位置；要求 `CAN_PILLAGER_PATROL_SPAWN` 环境属性允许；尝试生成 `ceil(effectiveDifficulty) + 1` 名成员。
- 只生成 `PILLAGER`，spawn reason 为 `PATROL`；第一个成员（`leader=true`）调用 `setPatrolLeader(true)` 与 `findPatrolTarget()`，其余成员不设巡逻点；生成前检查 `NaturalSpawner.isValidEmptySpawnBlock` 与 `PatrollingMonster.checkPatrollingMonsterSpawnRules`（方块光 >8 不允许，其余同普通怪物生成规则）。
- `PatrollingMonster.finalizeSpawn`：spawn reason 为 `PATROL` 时设置 `patrolling = true`；非 `PATROL`/`EVENT`/`STRUCTURE` 的生成以 6% 概率且 `canBeLeader()` 为真时设置 `patrolLeader = true` 并戴上不祥旗帜、头部掉落率 2.0（前哨站等情况）。
- 巡逻生成条件、间隔、光等级等保持原版，MobMind 不修改。

### 2.2 巡逻移动与成员共享

`PatrollingMonster.LongDistancePatrolGoal`（goal 4，MOVE，成员速度 0.7，队长速度 0.595）：

- 当 `isPatrolling() && getTarget() == null && !hasControllingPassenger() && hasPatrolTarget()` 且 200 tick 失败冷却结束时运行。
- 导航完成后：
  - 找 16 格内可加入巡逻的同伴（`getEntitiesOfClass(PatrollingMonster.class, inflate(16))`，要求 `canJoinPatrol()` 且不是自己）；`Raider.canJoinPatrol()` 在 active raid 时返回 false；
  - 如果没有同伴，自己 `setPatrolling(false)`；
  - 队长到达/接近自己的巡逻点（10 格内）时，`findPatrolTarget()` 选新点；
  - 在巡逻点附近按原版方式旋转偏移后取 10 格外的目标点，高度图定位；路径成功后，如果自己是队长，把新巡逻点写给所有同伴（`setPatrolTarget`）；
  - 导航失败由 `moveRandomly()` 兜底并进入 200 tick 冷却。
- `removeWhenFarAway`：正在巡逻的实体在距离平方 ≤ 16384（约 128 格）前不会因远离玩家而消失；`Raider` 重写为有 `currentRaid` 时永不因远离玩家消失。
- `isPatrolling()` 是 protected，Provider 读取需通过集中登记的窄访问器；`isPatrolLeader()`、`hasPatrolTarget()`、`getPatrolTarget()`、`canJoinPatrol()` 是 public。访问器遵循 [怪物 AI 架构](../../architecture/mob-ai.md) 的最窄 hook 与集中登记约束。

### 2.3 巡逻中的目标行为

- `Raider.isCaptain()` = 头上戴不祥旗帜（物品与 `Raid.getOminousBannerInstance` 匹配）且 `isPatrolLeader()`；巡逻队长通常满足。
- `Raider.HoldGroundAttackGoal`（掠夺者 goal 2、卫道士 goal 4；MOVE+LOOK）：
  - `canUse` 要求 `getCurrentRaid() == null`、`isPatrolling()`、`getTarget() != null`、`!isAggressive()`、最后受击者不是玩家；
  - `start`：停止导航，把 8 格内 `Raider` 的目标同步为自身目标；
  - `stop`：把 8 格内 `Raider` 的目标同步并 `setAggressive(true)`，自身也设为 aggressive；
  - `tick`：距目标超过 10 格时看向目标、每 50 tick 播放环境音；≤10 格时设置 aggressive。
  - 这是巡逻上下文中的原版目标同步，不是袭击机制。
- `HurtByTargetGoal(this, Raider.class).setAlertOthers()` 位于掠夺者/卫道士的 targetSelector：构造参数 `Raider.class` 表示攻击者为 `Raider` 时不触发；触发后在 follow range、垂直 ±10 格内，以受击者的 `getClass()` 过滤其他同类（各自同类），再调用 `setTarget` 警报；`setAlertOthers()` 无参数，不额外排除警报类型。女巫使用 `HurtByTargetGoal(this, Raider.class)`，没有 `setAlertOthers`。
- 掠夺者/卫道士的目标仍由原版 `targetSelector` 选择（玩家、类村民、铁傀儡等，视线要求按各自源码）；`HoldGroundAttackGoal` 的 10 格只用于设置 aggressive 与看向目标，攻击启动仍由原版攻击 Goal 按目标和武器驱动。
- 原版 `LongDistancePatrolGoal` 的巡逻点共享是**移动任务传播**，不是战斗目标传播；`HoldGroundAttackGoal` 才是战斗目标同步。两者都在 Goal Flag 下运行。

### 2.4 与袭击的关系

- 巡逻成员若加入 active raid，`Raider.canJoinPatrol()` 变为 false；`Raider.aiStep` 在当前无袭击且 `canJoinRaid()` 时每 20 tick 尝试加入附近的 active raid。巡逻队伍与袭击队伍可能重叠。
- 巡逻队长（`isPatrolLeader`）与袭击队长（`Raid.getLeader(wave)`）不是同一权威来源；一个巡逻队长加入袭击后仍是“巡逻队长”，但袭击角色层只看 `Raid.getLeader(wave)`。
- 不要依据“戴不祥旗帜”同时推断两件事。
- 巡逻与袭击重叠时，袭击上下文优先；巡逻上下文不阻止袭击上下文，也不授权任何角色层。

## 3. 优化内容

- 不接管巡逻中的实体：巡逻上下文本身不启用 Brain，不新增 AI 行为、驱动或目标传播；没有袭击上下文时，巡逻中的掠夺者/卫道士完全保持原版。
- 只提供只读 ContextProvider：输出是否巡逻、是否巡逻队长、巡逻点、是否可加入巡逻等只读状态，供诊断、性能统计和禁用条件使用。
- 不授权组织协同角色层，不把巡逻队长当袭击指挥官；角色层只由袭击上下文按 [raid.md](raid.md) 的规则成立。
- 与袭击重叠时按袭击上下文处理；巡逻上下文既不授权角色层，也不把巡逻身份带入袭击角色组。

## 4. 保留项

- `PatrolSpawner` 的生成条件、计时器、白天/概率、玩家与村庄检查、环境属性、生成数量与生成规则。
- `PatrollingMonster.finalizeSpawn` 的 `patrolling`/`patrolLeader` 状态、不祥旗帜与头部掉落率。
- `LongDistancePatrolGoal` 的巡逻点共享、16 格同伴范围、队长/成员速度差异、200 tick 失败冷却、随机移动兜底、`findPatrolTarget`、`canJoinPatrol`。
- `HoldGroundAttackGoal` 的 `canUse` 条件（含 `getCurrentRaid() == null`）、8 格内目标同步、10 格 aggressive 与看向目标。
- `HurtByTargetGoal` 的受击警报、同类过滤、攻击者类型排除与范围条件。
- 掠夺者/卫道士的原版目标选择（玩家、类村民、铁傀儡；卫道士含 Johnny 规则）与攻击 Goal。
- `Raider.canJoinPatrol`、`aiStep` 加入袭击、巡逻与袭击重叠时的原版关系。
- 巡逻生成/消失/持久化规则、装备/属性/掉落。

## 5. 禁止项

- 不接管巡逻中的实体（没有袭击上下文时不启用 Brain）；不新增“巡逻队长群体随行”层（原版已有共享巡逻点）。
- 不把巡逻队长当袭击指挥官；不以 `isPatrolLeader` 或巡逻状态授权角色层。
- 不修改巡逻生成、生成间隔、队长概率、巡逻点、移动速度、持久化/消失规则。
- 不新增目标传播或按目标同步；不调用 `setTarget`。
- 不把巡逻 Provider 当成员/队长来源，不伪造关系；不按距离/时间推断巡逻成员。
- 不干预 `Raider` 加入袭击、`LongDistancePatrolGoal`、`HoldGroundAttackGoal` 的运行；不改 `HoldGroundAttackGoal` 的 8 格/10 格条件。
- 不把巡逻上下文与袭击/试炼等上下文混合；冲突时按袭击上下文处理。
- 不硬编码怪物类型或事件名到 Brain/寻路/团队核心。

## 6. Provider 设计与约束

- `eventType`：patrol。
- 读取：
  - `isPatrolLeader()`；
  - `hasPatrolTarget()` / `getPatrolTarget()`；
  - `isPatrolling()`（通过集中登记的窄访问器读取）；
  - `canJoinPatrol()`；
  - 是否 active raid（`Raider.hasActiveRaid()`），用于与袭击上下文冲突时的判定。
- 可达的同伴/队长关系不逐实体扫描世界获得，而是从完整细节层活跃成员/邻近查询得到，或由 TeamService 维护；不伪造成员或队长关系。
- 只读约束：Provider 只输出上下文，不修改世界、不写 `setTarget`、不改变目标选择或 Goal 状态；巡逻上下文本身不启用 Brain。
- 角色授权：巡逻上下文绝不授权组织协同角色层；袭击角色层只由袭击 Provider 与 TeamService 按 [raid.md](raid.md) 成立。
- 上下文优先关系：同一实体处于 active raid 时按袭击上下文处理；巡逻上下文不能把袭击上下文关掉，也不能把巡逻身份带进角色组。
- epoch：巡逻开始/结束、队长变化、巡逻目标变化、成员加入/离开、加入袭击时递增；用于日志/诊断时，版本随读取维护，用于禁用/活跃判断时按上述变化递增。缓存按关卡/维度维护，区块/关卡卸载时丢弃。

## 7. 验收与测试

- 没有袭击上下文时，巡逻实体不被 Brain 接管；原版 `LongDistancePatrolGoal` 的巡逻点共享、速度差异、200 tick 冷却、同伴 16 格范围保持。
- 巡逻队长可被 `isPatrolLeader()`/`isCaptain()` 识别；Provider 不伪造成员/队长关系。
- 巡逻中 `HoldGroundAttackGoal` 的目标同步仍按原版（8 格 / 10 格 / 条件）运行；袭击中因 `getCurrentRaid() != null` 不运行。
- 巡逻队长不触发袭击角色层；加入 active raid 后按袭击 Provider 的 `Raid.getLeader(wave)` 判断；巡逻与袭击重叠时按袭击上下文处理，巡逻上下文不阻止也不授权。
- 巡逻生成/消失/持久化规则不变；不按距离/时间推断巡逻成员。
- Provider 的 `isPatrolling` 访问不改变世界，无写操作；窄访问器已集中登记并通过测试。
- 其它事件（试炼/袭击/攻城）不会把巡逻上下文误判成自己的上下文。
- 受击警报仍按原版：攻击者为 `Raider` 时不触发，警报同类与范围条件不变。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.PatrollingMonster`、`PatrolSpawner`、`Raider`（`HoldGroundAttackGoal`、`registerGoals`、`aiStep`、`canJoinPatrol`）、`Pillager`、`Vindicator`、`Raid`、`HurtByTargetGoal`。
- Wiki：[Patrol](https://minecraft.wiki/w/Patrol)、[Raid captain](https://minecraft.wiki/w/Raid_captain)。
