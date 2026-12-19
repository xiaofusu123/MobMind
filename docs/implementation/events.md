# 事件实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 袭击、巡逻、试炼刷怪笼与不祥试炼的只读上下文；僵尸攻城与僵尸增援的既有边界 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [怪物 AI 架构](../architecture/mob-ai.md)、[袭击](../plans/events/raid.md)、[巡逻](../plans/events/patrol.md)、[试炼刷怪笼](../plans/events/trial-spawner.md)、[僵尸攻城](../plans/events/zombie-siege.md)、[僵尸增援](../plans/events/zombie-reinforcements.md) |
| 状态 | 已编译、构建；开发专用服务器启动冒烟通过；GameTest 共注册 53 个 MobMind 用例（另有原版默认用例，共 54 个全部通过）；袭击小队/共享穿村/安全移动见 [raid-squad.md](raid-squad.md)，Layered/异步寻路见 [layered-pathfinding.md](layered-pathfinding.md)，Boss 见 [boss.md](boss.md)；游戏内逐事件对照待补 |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `ai/context/EventContext` | 只读上下文接口：稳定 `eventType` 与单调 `epoch` |
| `ai/context/ContextConstraint` | 只读球形硬约束：`center`、`radius`、位置允许判断 |
| `ai/context/ContextProvider` | Provider 接口：上下文、约束、拒绝 Brain 激活、关卡 tick、实体离开与关卡卸载回调 |
| `ai/context/ContextService` | Provider 注册表与关卡生命周期；按 Pre 顺序刷新、按实体离开清理、按关卡卸载丢弃；不扫描世界 |
| `ai/context/RaidContextProvider`、`RaidEventContext` | 只读袭击上下文：当前 Raid、波次、波次队长、存活状态、袭击阶段、中心、目标 UUID、epoch |
| `ai/raid/RaidSquadService`、`SharedRaidVillageGoal` | 袭击成员台账、共享穿村路点、无目标移动 Goal、小队 Boids 与支援锚点 |
| `ai/context/PatrolContextProvider`、`PatrolEventContext` | 只读巡逻上下文：是否巡逻、巡逻队长、巡逻点、可加入巡逻、是否 active raid、epoch |
| `ai/context/TrialSpawnerContextProvider`、`TrialSpawnerSnapshot`、`TrialMemberContext` | 按刷怪笼索引的只读上下文：`pack()` 成员/玩家/冷却/总数、状态、不祥、epoch、45 格硬约束 |
| `ai/MobProfile`、`ai/ActivationEngine` | 默认声明支持硬约束；末影人因传送未被守卫覆盖而显式返回 false；归属不明时拒绝 Brain 激活 |
| `mixin/MobServerAiStepMixin` | `serverAiStep` 末尾应用小队 Boids、钳制速度，`aiStep` 末尾校正最终位置；仅对 MobMind 管理的约束对象执行 |
| `ai/driver/BoidsOverlay` | 同笼成员优先作为 Boids 邻居来源，仍受原档案/配置门控 |
| `ai/path/PathService`、`ReturnPathChecker`、`SafeMovement` | `requestNative` 继续拒绝不可达部分路径与约束外节点；`requestSafe`/`probeSafe` 区分完整、安全前缀与不可返回终点，供共享路线和目标进入策略使用 |
| `ai/illager/IllagerAccess` | 袭击和巡逻的既有档案前置统一改用只读 Provider |
| `nativeai/NativeBrainContext`、`BreezeNativeProfile`、`NativeBrainManager` | 旋风人只读试炼成员上下文；叠加仅在唯一成员与 45 格约束下允许，并在叠加输出前再次校验 |
| `mixin/BlockEntityTrialSpawnerMixin` | 在 `BlockEntity.setLevel`/`setRemoved` 登记/注销 `TrialSpawnerBlockEntity`；其他方块实体立即返回 |

## 2. ContextService 与生命周期

- `MobMind` 构造时调用 `ContextService.bootstrap()`，注册 `raid`、`patrol`、`trial_spawner` 三个 Provider。
- `MobMindEvents` 在 `LevelTickEvent.Pre` 先调用 `ContextService.onLevelTick(level)`，再调用 `ActivationEngine`；因此本 tick 的 Entity 接管/释放读取到的是刚刷新的试炼成员快照。
- `EntityLeaveLevelEvent` 调用 `ContextService.onEntityLeave`，`LevelEvent.Unload` 调用 `ContextService.onLevelUnload`；Provider 不跨关卡复用状态。
- Provider 只读原版状态，不调用 `setTarget`、不写实体/Brain 记忆、不创建首领、不改变事件生成/奖励/冷却/不祥转换。
- 当前没有工作线程访问世界；Provider 的刷新与查询都在服务端主线程。

## 3. 袭击上下文

- `RaidContextProvider.contextOf(Raider)` 只从 `Raider.getCurrentRaid()` 读取；没有当前袭击时返回空。
- 波次队长只取 `Raid.getLeader(raider.getWave())`，`leaderAlive` 要求存在、存活且未移除；不以旗帜外观、血量、名称或 `isCaptain()` 替代。
- 输出 `active`、`stopped`、`over`、`betweenWaves`、`firstWaveSpawned`、`started`、`groupsSpawned`、`totalRaidersAlive`、`center`，以及只读的目标 UUID/存活状态。
- `IllagerAccess.hasUsableRaidContext` 改用 Provider：无当前袭击时仍是个体战斗；active raid 必须未结束且当前波次有存活队长。无队长时原来的旗帜继承与 `ObtainRaidLeaderBannerGoal` 仍有机会运行。
- 袭击组织不再只从 `ActivationEngine.activeMobs(level)` 取成员：`RaidSquadService` 由 `Raider` 自注册维护 `Raid + 波次 + 稳定编队`，无目标/支援/骑手组合也可入队；成员自己的 `getTarget()` 只用于战斗角色资格，不再作为分组键，不在成员间复制目标。Provider 不读取 `Raid` 私有集合，不写目标。
- `RaidRoleService` 按小队分配 `HOLD_RANGE`/`PRESSURE`/`FLANK`；Brain 活跃、自身合法目标、存活队长、非队长本人仍是角色条件。队长死亡/移除只使战斗角色失效，不中断共享穿村；原版目标选择、旗帜继承与波次生成不变。
- 共享穿村路点、成员到达/失败推进、Goal 优先级（旗帜/战斗/施法/门优先，原版穿村/巡逻与随机游走让路）与支援跟随细节见 [raid-squad.md](raid-squad.md)。
- 袭击生成、队长继承、劫掠兽骑手、Bossbar、胜利/失败、掉落和 `MOBMIND_ILLUSIONER` 枚举追加未改动。

## 4. 巡逻上下文

- `PatrolContextProvider.contextOf(PatrollingMonster)` 只在 `isPatrolling()` 为真时输出，读取 `isPatrolLeader()`、`getPatrolTarget()`、`canJoinPatrol()`，并带 `activeRaid` 标志。
- `activeRaid` 由 `Raider.hasActiveRaid()` 只读取得；袭击上下文优先，巡逻 Provider 不授权角色层，也不阻止袭击上下文。
- `IllagerAccess.isInPatrolContext` 改为“存在巡逻上下文且 `activeRaid == false`”，保留原版非袭击巡逻不接管的行为。
- 不改 `LongDistancePatrolGoal`、`HoldGroundAttackGoal`、`HurtByTargetGoal`、巡逻生成/消失/持久化与 `PatrolSpawner`。
- `isPatrolling` 沿用已登记的窄访问器，不新增访问器。

## 5. 试炼刷怪笼上下文

### 5.1 索引与读取

- `BlockEntityTrialSpawnerMixin` 对 `BlockEntity.setLevel` 和 `setRemoved` 注入尾部回调，仅处理 `TrialSpawnerBlockEntity`：
  - 加入 `ServerLevel` 时登记到该关卡 Provider；
  - 离开服务端关卡或 `setRemoved`（破坏、区块卸载、替换）时注销；
  - 关卡卸载由 `ContextService` 清空该关卡状态。
- `TrialSpawnerContextProvider` 每个 `LevelTickEvent.Pre` 遍历已登记刷怪笼，读取：
  - `TrialSpawner.getStateData().pack()` 的 `currentMobs`、`detectedPlayers`、`cooldownEndsAt`、`nextMobSpawnsAt`、`totalMobsSpawned`；
  - `TrialSpawner.getState()` 与 `isOminous()`；
  - 不使用反射，不调用 `applyOminous`、`resetAfterBecomingOminous` 或任何刷新/生成/奖励 API。
- 快照变化（成员/玩家/冷却/总数/状态/不祥）时 `TrialSpawnerSnapshot` 的 `equals` 不成立，条目 `epoch` 递增；状态不变时 epoch 保持。新刷怪笼第一次刷新为 1。
- 查询时还会按原版 `shouldMobBeUntracked` 的 47 格、存活、未移除条件即时检查实体；因此即使 `currentMobs` 的移除要到下一次刷怪笼 tick，Provider 也不会继续把已离开的成员当作有效成员。
- 成员只来自 `currentMobs`；不按房间、距离、时间或实体类型推断。`detectedPlayers` 与 `isOminous` 只读输出，不自动触发任何行为。

### 5.2 多刷怪笼与硬约束

- 同一实体同时出现在多个已登记刷怪笼的有效 `currentMobs` 中时：
  - `memberContextOf` 返回空；
  - 不返回任何试炼半径约束；
  - `deniesBrainActivation` 返回真，Goal 档案不接管该实体；
  - Breeze 没有 `trialMember` 上下文，叠加保持关闭。
  这对应方案“归属不明时不接管、不施加试炼半径约束”。
- 唯一成员获得 `maxDistance = 45` 的 `ContextConstraint`，中心为刷怪笼方块中心；它比原版 47 格跟踪多留 2 格安全余量。
- `MobProfile.supportsContextConstraints` 默认返回 `true`；导航/速度型档案依靠中央守卫保证半径。`EndermanProfile` 显式返回 `false`，因为传送会绕过速度守卫，仍在唯一试炼成员上下文中释放回原版。
- 硬约束守卫：
  - `MobServerAiStepMixin` 在 `serverAiStep` 末尾、`travel` 之前调用 `ContextService.enforceMovementConstraints`，按完整位移、仅水平、仅垂直尝试保留不越界的速度，否则清零；
  - 同一 Mixin 在 `aiStep` 末尾调用 `ContextService.enforcePositionConstraints`，若碰撞/推动仍使实体越界，将其投影回约束球面；
  - `PathService.requestNative`/`requestSafe`/`probeSafe` 通过 `ContextService.constraintsFor` 检查路径节点，越界节点会截断安全前缀或在严格请求中按失败退避；
  - `BoidsOverlay` 对试炼成员优先选择同一 `spawnerPos` 的活跃同类作为邻居，再使用其他活跃成员；不改变目标或新建议。
- 守卫只覆盖 `ActivationEngine` 活跃 Goal Agent，以及声明支持的 Native adapter（Breeze/Piglin/Piglin Brute/Hoglin/Zoglin）；监守者/嘎枝仍严格只读，不进入守卫。
- `NativeBrainContext` 记录 `@Nullable TrialMemberContext`；Breeze 只在它存在且当前/预测位置均在 45 格内时允许叠加。

### 5.3 旋风人叠加

- `enableNativeMovementOverlay` 默认 `true`；门控失败或配置关闭时保持只读上下文。
- 门控：唯一试炼成员、`Pose.STANDING`、无 `BREEZE_JUMP_*`/`BREEZE_SHOOT*` 记忆、非乘客/载具、非拴绳、非水中、无悬浮，当前位置在 45 格内且全部 `ContextConstraint` 允许。
- `NativeBrainManager.applyBoundedSeparation` 在提交速度前，对 4 tick 预测位置和本 tick 实际增量位置都做硬约束检查；越界时不写入叠加速度。
- 该叠加只影响 MoveControl 输出后的速度分量，不替换原生 Brain、不写 `ATTACK_TARGET`/`BREEZE_*`/`WALK_TARGET`，不改变风弹、长跳、滑行、姿态、音效或试炼成员计数。
- 未确认成员、归属不明、约束不满足或开关关闭时，保留只读上下文并让原版 Brain 继续；一旦是受管试炼成员，原生移动仍受通用硬约束守卫保护。

## 6. 僵尸攻城与僵尸增援

- 不建立 `VillageSiege` 或增援 Provider；事件级信息不进入 Brain 行为授权。
- 攻城僵尸仍由 `VillageSiege` 生成普通 `Zombie`，使用普通僵尸档案；不写 siege 标记、NBT 或成员关系，不按距离/时间推断。
- 增援仍由 `Zombie.hurtServer` 原版回调生成并继承目标；`HurtByTargetGoal` 仍由原版 `targetSelector` 运行。现有 `ActivationEngine` 的目标快照/恢复和创造/旁观目标清理继续覆盖接管窗口，不新增增援统计/队伍/共享目标。
- 上述边界与 [僵尸攻城方案](../plans/events/zombie-siege.md)、[僵尸增援方案](../plans/events/zombie-reinforcements.md) 一致。

## 7. Mixin 与访问器登记

- 新增 `BlockEntityTrialSpawnerMixin`（`mobmind.mixins.json` 中 Mixin 数从 10 增至 11）：
  - `setLevel`：仅在 `self instanceof TrialSpawnerBlockEntity` 时登记/注销；
  - `setRemoved`：同上注销；
  - 选择 `BlockEntity` 是因为 `setLevel`/`setRemoved` 是基类方法，Mixin 不能把基类方法直接注入到未覆写它们的 `TrialSpawnerBlockEntity`；目标内有类型判断，无其他行为。
- 没有新增 Access Transformer；`PatrollingMonster.isPatrolling` 等沿用既有登记。
- Provider 只使用 `TrialSpawnerBlockEntity.getTrialSpawner()`、`TrialSpawner.getStateData().pack()`、`getState()`、`isOminous()` 等公开 API。

## 8. 验证与未完成项

已执行：

- `.\gradlew compileJava`：通过。
- `.\gradlew build`：通过，产物 `build/libs/mobmind-1.0.0.jar`。
- 开发专用服务器启动：最终冒烟 `Done (4.071s)`；日志确认 `mobmind.mixins.json (19)`、`BlockEntityTrialSpawnerMixin` 与 `MobServerAiStepMixin` 的守卫注入被应用，无 Mixin/AT/Provider/MobMind 异常。
- `runGameTestServer`：53 个 MobMind 用例（另有原版默认用例，共 54 个）通过，覆盖约束数学、巡逻/袭击 Provider epoch 与队长、试炼成员/47 格失效/多刷怪笼归属不明/移除、epoch 递增、Breeze 试炼上下文、原生叠加门控、试炼成员 Brain 激活、Enderman 不支持回退、硬约束速度/位置守卫、五种组合、袭击小队去共同目标/共享穿村、女巫跟随自饮与安全移动/目标进入、Layered 异步路径/快照版本与 Boss 专项。

尚未完成：

- 不祥转换的完整状态机、真实刷怪笼生成/冷却/奖励流程仍需游戏内或更完整 GameTest 验证；当前验证了 `pack()` 数据、成员、epoch、45 格、47 格即时失效、多刷怪笼归属不明、方块移除清理及 Provider 实体离开清理。
- 没有游戏内试炼刷怪笼/旋风人叠加对照，也没有袭击/巡逻 Provider 在各波次、队长继承、袭击结束、关卡卸载和区块卸载下的逐场景人工测试。
- 已补原生 Brain 只读断言（上下文捕获前后相等、无 GoalSelector 接管、监守者/嘎枝拒绝叠加）；尚无性能基准与逐 Provider 的内存/引用释放压测。
- 旋风人叠加现已默认开启；仍需完成风弹、长跳、滑行、姿态/音效与试炼成员计数的游戏内原版对照，以确认默认行为手感。

## 9. 本轮重构加固

- `TrialSpawnerContextProvider` 在刷新刷怪笼快照时重建 `UUID → Entry` 索引；`memberContextOf` 与歧义判断不再逐次遍历全部刷怪笼。注册/注销时同步更新索引。
- `ContextService.enforcePositionConstraints` 对重叠球约束最多迭代投影 8 轮，避免后一个约束把位置重新推出前一个约束。
- `ContextService` 的 Provider 注册、关卡 tick、实体离开与卸载顺序保持不变；既有试炼 Provider、多笼歧义与 47 格失效用例保持通过。
