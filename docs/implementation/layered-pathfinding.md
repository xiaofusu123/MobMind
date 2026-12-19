# Layered / 异步寻路实现记录

| 项目 | 内容 |
| --- | --- |
| 状态 | 已实现可选后端并通过编译；已补齐角色/Tactic epoch、目标漂移、Pre 安装、每 tick 提交预算/观测、同步寻路入口统一和全局区段上限；GameTest 53 个 MobMind 用例（另有原版默认用例，共 54 个）全部通过；Native 仍是默认/降级后端；性能与逐语义对照尚未完成 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 范围 | `ai/path` 下 Layered/异步地面寻路、快照/版本/缓存、失败分类与回退；不改变目标选择、战斗数值或 `PathNavigation` 跟随 |
| 相关 | [架构 §7](../architecture/mob-ai.md)、[优化方向 §3.2](../architecture/optimization-directions.md)、[袭击小队与安全移动](raid-squad.md) |

## 1. 开关与后端选择

- `enableLayeredPathfinding` 默认 `false`。开启后 Native 仍作为不支持能力、快照失败或预算拒绝时的回退。
- 只有同时满足以下条件才使用 Layered：全局开关开启、档案 `preferredPathBackend(mob)` 返回 `LAYERED`、实体是标准 `GroundPathNavigation` + `WalkNodeEvaluator`、`layeredPathfindingTypes` 允许该实体 ID（为空表示允许所有已声明档案）。
- 已声明 Layered 的档案：僵尸/溺尸/尸壳等 `ZombieProfile`、`SkeletonProfile`、`PillagerProfile`、`VindicatorProfile`、`EvokerProfile`、`IllusionerProfile`、`RavagerProfile`、`WitchProfile`、`SpiderProfile`、`CreeperProfile`。非标准导航（如两栖、爬墙、飞行、水生）在 `LayeredPathService.eligible` 处回退 Native/原版。
- 可调起点：`layeredMaxVisitedNodes=8192`、`layeredWorkerThreads=2`、`layeredMaxInFlightPerLevel=8`、`layeredMaxDispatchPerTick=2`、`layeredMaxCommitPerTick=2`、`layeredMaxSnapshotSections=512`、`layeredMaxSectionsPerRequest=256`、`layeredVerticalRadius=24`、`layeredResultCacheSize=128`、`layeredMaxComputeMillis=20`。

## 2. 异步流水线

```text
实体 AI tick / SafeMovement 调用 PathService
  → requestSafe/requestNative 校验后端并调用 LayeredPathService.request
  → 首次请求入队，返回等待态（SafeMovement 返回 KEEP_CURRENT）
  → 下一次 LevelTickEvent.Pre：先前结果回收、校验；队列请求取主线程快照
  → 有界 worker 池执行 Layered A*
  → 后续 Pre 校验 requestId、实体/关卡、目标键与目标漂移、PathEpoch、
    约束与上下文 epoch、区块加载/版本、世界边界和 30 秒 TTL
  → 若请求来自 SafeMovement：Pre 用同一安全策略分类并安装到 PathNavigation
  → 下一 AI tick 消费结果并再次校验/幂等安装，驱动据此更新路径间隔
  → PathNavigation 继续跟随
```

`requestNative` 等非 SafeMovement 请求仍由调用方在后续 AI tick 安装；SafeMovement 路径在 Pre 校验后即安装，并在消费时二次校验。一次 Layered 请求仍比同 tick 的 Native 请求多出等待 tick。

预算边界：

- worker 线程数、每请求节点上限、每关卡在途上限、每 tick 派发上限、每请求计算墙钟超时和取消路径独立；
- 已增加每 tick 提交上限（`layeredMaxCommitPerTick`）、worker/快照/完成/状态/缓存命中等 `LayeredPathMetrics` 计数，以及全局区段缓存上限；仍未实现全局 worker 队列上限、软预算降载和自动性能日志；
- worker 不读取 `Level`/实体/可变注册表；只读取主线程制作的不可变快照、能力快照、几何约束和路径计算结果。

## 3. 快照、版本与缓存

- `PathSnapshotCache` 按关卡保存不可变 `SectionSnapshot`（16×16×16）LRU，并按配置做单请求内裁剪和跨关卡全局上限裁剪；请求只从已加载的 `LevelChunk` 取区块/区段，缺区块直接回退 Native。
- 请求快照水平半径为 `ceil(max(followRange, 16))`，垂直半径由 `layeredVerticalRadius` 限制；单请求区段数超过 `layeredMaxSectionsPerRequest` 时回退 Native。
- 快照同时保存 MOTION_BLOCKING 高度（避日判断）、区块位置和世界边界快照。
- `LevelChunkPathVersionMixin` 只在 `LevelChunk.setBlockState` 成功写入时递增区块版本，并清掉对应区段快照与结果缓存；钩子不改变写入结果。
- 区块卸载/关卡卸载通过 NeoForge `ChunkEvent.Unload`/`LevelEvent.Unload` 清理快照与缓存；另保留 30 秒 TTL 兜底，覆盖未经过该钩子的写入和卸载事件缺失。
- 结果缓存键包含维度、起点/终点方块、精度、目的（普通/追击）、移动能力签名、约束签名、事件上下文 epoch 签名和 `PathEpoch`（角色/Tactic/模式/消费者）；条目保存区块版本签名，命中前再次校验区块版本与 TTL。
- 未覆盖：直接写 `ProtoChunk`/`LevelChunkSection`、未加载区块或绕过 `LevelChunk.setBlockState` 的第三方写入，只能依赖 30 秒 TTL；区段与结果缓存上限均有界。

## 4. Layered A*

- `LayeredPathfinder` 在 worker 中运行，输入只有 `PathSnapshot`、`PathCapabilities`、目标方块、精度、节点/时间预算和 `ContextConstraint` 列表。
- 近距（起终点距离不超过 16 格）直接在细层做地面 A*；远距先用 4×4×4 粗格 BFS 得到通行走廊，再把细层搜索限制在走廊内。走廊只是搜索空间提示：若细层在走廊内得到 `UNREACHABLE`，会清掉走廊重跑一次完整细层 A*，避免把可达目标误报为不可达；预算耗尽不重试。
- 评估器复制 `WalkNodeEvaluator` 的路径类型选择：门（可开/可过）、栅栏/墙、树叶、水域（可浮/不可浮）、梯子/铁轨、陷阱、粉末雪、火焰/岩浆危险、摔落距离、台阶与跳跃、实体宽高碰撞。
- 尊重 `GroundPathNavigation.avoidSun`、`canPathToTargetsBelowSurface`、`canOpenDoors`、`canPassDoors`、`canFloat`、`canWalkOverFences` 和页面级 `ContextConstraint` 边界；避日截断按快照高度近似。
- 起终点高度按 `GroundPathNavigation.createPath` 的地表定位规则处理；目标在快照外或区块未加载则回退 Native。
- 路径平滑目前是保守的共线压缩：只合并同一水平方向上连续的 `OPEN`/`WALKABLE` 节点，不跨越跳跃、门、水域、危险或其他动作节点；没有实现更激进的可视直线平滑。
- 结果仍是 `Path`；`reached` 由 A* 目标判定决定，未到达的搜索只返回 `canReach()==false` 的部分路径，不当作完整到达。

## 5. 失败分类、退避与取消

- 状态：`SUCCESS`、`UNREACHABLE`（搜索空间耗尽）、`NODE_BUDGET_EXHAUSTED`（节点/时间预算）、`CANCELLED`（尚未到期/超时排队/调用方撤销）、`STALE`（结果校验失败）、`UNSUPPORTED`（导航/快照/能力不支持，回退 Native）。
- `UNREACHABLE` 使用 20→40→80→160→320→600 tick 指数退避；`NODE_BUDGET_EXHAUSTED` 使用独立的 5→10→20→40→80→160→320→600 tick 退避，不会升级为永久不可达；`SUCCESS` 重置失败计数并保持 10 tick 请求间隔。
- 结果安装前校验（回收时和消费时各一次）：requestId、token/key、`PathEpoch`、实体仍在同一关卡且未移除、目标实体仍存活且位置漂移不超过请求容差、约束与上下文 epoch 未变、区块全部加载且版本未变、世界边界未变、快照未超过 30 秒。任一失败丢弃并返回 `STALE`；Pre 已安装但消费时失效的路径会被停止。
- 键变化、配置关闭、实体离开关卡、关卡卸载或 `cancel` 会清掉在途请求与 ready 结果；已提交给 worker 的任务仍可能完成，但结果不会被安装。
- 角色 epoch 由 `SafeMovement` 从 `RaidRoleService` 自动补入，Tactic epoch 由 `MeleeAttackDriver` 的 `TacticSource` 传入；目标追击请求还携带目标 UUID，回收/消费时校验目标仍存活且与请求锚点距离在容差内。`PathEpoch` 预留 mode/consumer 字段，但当前没有对应的模式/攻击安全覆盖系统；`PathService` 的 `ready()`/Native 退避状态与 Layered 状态仍是两套。

## 6. 接入点

- `PathService.requestSafe` 和 `requestNative` 在 `LayeredPathService.eligible` 为真时转交 Layered；`requestSafe` 继续使用 `ReturnPathChecker` 返回路径验证，`SafeMovement` 继续负责安全前缀、边缘站位与目标进入策略。`SafeMovement` 请求会把速度、目标 UUID、目标策略和安装标志一并送入 Layered，供 Pre 安装使用。
- `LayeredPathService` 在 `LevelTickEvent.Pre` 处理完成队列和派发队列；`MobMindEvents` 负责离开/卸载钩子；`LevelChunkPathVersionMixin` 负责版本计数。
- `PathSnapshotCache`/`ChunkVersions` 只在主线程访问；`LayeredPathService` 只在主线程修改实体状态和导航。
- 剩余直接 `createPath` 全部收敛在 `PathService` 内部：`AvoidanceDriver`/`SkeletonCombatDriver` 改走 `SafeMovement.moveToPoint`，`RaidSquadService` 的 128 格兜底改走 `PathService.requestNativeBlock`（显式 Native，保留自定义寻路长度）；原版 `targetSelector` 的可达性检查按架构约定不在 MobMind 配额内。

## 7. 验证

- `layered_path_async_basic`：22 格目标、1.2 格高墙、僵尸村民；验证首次请求等待、跨 tick 完成、远距粗层走廊 + 细层路径、目标 reached、节点数大于 1。同一用例随后把节点预算降到 256 并请求封闭目标，验证返回 `NODE_BUDGET_EXHAUSTED` 而不是 `SUCCESS`/`UNREACHABLE`；最后发起一次 SafeMovement 请求但不再调用它，验证路径由 Pre 直接安装到 `PathNavigation`。
- `layered_snapshot_version`：验证区块写入递增版本、旧快照保持不变、新快照不会复用失效区段。
- 全量 `runGameTestServer`：53 个 MobMind 用例 + 1 个原版默认用例 = 54 个全部通过；其中 8 个优化批次用例包含上述两个新用例。

## 8. 文档对照与仍未完成

以下只列出尚未闭环的实现缺口（完全未实现的 Retreat/TeamService 等不在此展开）：

1. **性能与行为基准**：没有 Native vs Layered 的同场景 tick/CPU/节点/失败/内存对照；Layered 未通过“正确性、失败分类、性能”三项门槛，保持默认关闭。
2. **完整原版语义对照**：仅标准地面 `WalkNodeEvaluator`；两栖、爬墙、水生、飞行、传送和模组自定义节点评估器回退原生。评估器的门、跳跃、避日、碰撞和危险方块规则尚未逐项与原版做游戏内对照；平滑只有共线压缩。
3. **非 SafeMovement 安装时序**：`requestNative` 等调用方仍在后续 AI tick 安装；SafeMovement 路径已改为 Pre 安装/消费时二次校验。
4. **剩余预算/观测**：已有限额与计数，但尚无全局 worker 队列上限、软预算降载和自动性能日志；`LayeredPathMetrics` 目前需代码/测试读取。
5. **模式/消费者 epoch**：`PathEpoch` 字段已预留，但当前项目没有对应模式/攻击安全覆盖系统；角色与 Tactic epoch 已接入。

## 9. 本轮重构加固

- `ChunkVersions` 在 Layered 关闭、无快照缓存且无结果缓存时直接返回；`PathSnapshotCache` 增加按 chunk 的 section 索引；`LayeredPathService` 的结果缓存不再在方块写入时全表扫描，而是由读取时的区块版本校验失效。
- `ChunkVersions` 的区块版本表限制为每关卡 8192 条；淘汰旧条目时递增 generation，使引用旧条目的快照或缓存结果失效，避免版本表随世界规模无限增长。
- `PathSnapshotCache` 仅在 `avoidSun` 为真时构建高度图；读取快照的区块列表不再复制整个数组。
- Layered 搜索修复走廊回退后 `visited` 未重置、太阳裁剪可能返回 0 节点路径的问题；worker 捕获 `Throwable` 后仍提交失败结果，避免 `inFlight` 名额泄漏。
- `requestNative` 与 `requestSafe`/`requestForMovement` 使用独立请求流；目标 key 去掉目标方块位置并补传 target UUID，移动目标不再因每格移动取消在途请求。
- `processCompletions` 把安全分类结果随 `Outcome` 返回，`PathService` 消费时不再重复做反向路径分类。
- `ActivationEngine.release` 会取消对应实体的 Layered 请求，防止 Brain 释放后旧结果继续安装路径。
- 结果缓存拆为 `LayeredResultCache`；服务端停止时清理关卡状态、结果缓存并关闭 worker 池，下一次服务端启动可重新创建。
