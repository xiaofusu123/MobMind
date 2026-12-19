# 袭击小队、Boids 与安全移动实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 袭击小队台账、共享穿村路点、无目标移动 Goal、战斗角色、支援跟随、女巫跟随自饮、小队 Boids、安全移动与目标进入 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [袭击方案](../plans/events/raid.md)、[优化方向与调整方案](../architecture/optimization-directions.md)、[怪物 AI 架构](../architecture/mob-ai.md) |
| 状态 | 已编译；GameTest 共注册 53 个 MobMind 用例（另有原版默认用例，共 54 个全部通过）；新增 6 个用例覆盖小队去共同目标、共享穿村路线、女巫跟随自饮、安全移动/目标进入；Layered 异步路径/快照版本另有 2 个用例，见 [layered-pathfinding.md](layered-pathfinding.md)；Boss 见 [boss.md](boss.md) |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `ai/raid/RaidSquadService` | 关卡内小队台账、共享穿村路点、到达/失败推进、路线 epoch、支援锚点、小队 Boids、Goal 优先级安装 |
| `ai/raid/SharedRaidVillageGoal` | 无目标 MOVE Goal：只跟随共享路点，不读写攻击目标与 Raid 状态 |
| `ai/role/RaidRoleService` | 从小队台账重算 `HOLD_RANGE`/`PRESSURE`/`FLANK`；不要求共同目标 |
| `ai/path/PathService` | 保留原严格 `requestNative`；新增 `requestSafe`/`probeSafe` 与安全前缀、可返回性分类 |
| `ai/path/ReturnPathChecker` | 用 `WalkNodeEvaluator` 反向寻路验证返回能力；非标准步行评估器回退原版 |
| `ai/path/SafeMovement` | 普通移动只接受可返回路径/安全前缀；追击先找边缘站位，必要时允许进入不可返回区域 |
| `ai/driver/BoidsOverlay`、`MovementOverlaySupport` | 僵尸分离保留；叠加安全门增加上下文约束与落点支撑/液体/火焰/碰撞检查 |
| `ai/driver/MeleeAttackDriver` | 消费 `PRESSURE`/`FLANK`；接近改用安全移动；移除固定侧翼坐标 |
| `ai/driver/CrossbowAttackDriver` | 消费 `HOLD_RANGE`；移动与目标接近改用 `SafeMovement` |
| `ai/driver/BowAttackDriver`、`IllusionerBowDriver`、`EvokerApproachDriver`、`WitchThrowDriver` | 目标接近/站位改用安全移动；支援单位在远离小队锚点时回到小队 |
| `ai/driver/WitchDrinkDriver`、`mixin/WitchDrinkMixin` | 新增跟随态迅捷自饮条件；保持原版饮用/药水/使用时间 |
| `event/MobMindEvents`、`mixin/MobServerAiStepMixin` | 实体加入安装 Goal、关卡 tick 维护小队、实体 tick 末尾观察/应用 Boids |

## 2. 小队台账与共享穿村

- 成员台账来自 `Raider` 自注册：`EntityJoinLevelEvent` 安装 Goal；每个服务端 AI tick 末尾在 `Mob.serverAiStep` 的 Mixin 中调用 `observe`。不依赖 `ActivationEngine.activeMobs`、Brain 活跃或有共同目标。
- 入队条件：存活、非 noAI、非乘客、当前 Raid active/未结束/未停止、完整细节层。乘客骑手由组合控制层处理，劫掠兽作为移动所有者计入编队。
- 编队按 `Raid` 对象 + 波次维护，单队上限 6、总预算 16；新成员优先填入未满队伍，已有成员保留槽位；离队释放槽位，不重排其他队伍。
- 共享路线按 `Raid` 对象 + 波次维护，路点来自原版 HOME POI，以袭击中心为 searched origin、半径 48 选择；不可达或不可返回路点加入 reject 集合，全部处理过后清空 visited 重选，没有可用 POI 时使用中心点（仍需安全可达）。
- 路线 epoch/路点在袭击中心、波次生成数、active/stopped/over/started/between-waves 变化时失效；成员加入/离开、队长更替与成员目标变化不会重排整队或立即清空共享路线。
- 到达判定半径 2 格。先到者在路点等待；所有无目标成员到达或失败、任一成员接战、或等待超过 80 tick 时推进下一路点。失败成员不会立即拖垮整条路线，只有本次路点无任何成员到达时才标记跳过。
- `SharedRaidVillageGoal` 安装优先级 4；原版 `RaiderMoveThroughVillageGoal` 与 `LongDistancePatrolGoal` 调为 5，女巫 `WaterAvoidingRandomStrollGoal` 调为 8。原版旗帜(1)、战斗/施法/门/规避(1–3)优先；村外仍由 `PathfindToRaidGoal` 接近与招募，失败庆典与袭击结束照常让路。

## 3. 战斗角色

- 角色组键改为 `raid + 波次 + 稳定编队`，不再以共同目标为键；角色资格仍要求 `ActivationEngine.isActive`、完整细节层、自身合法目标、存活队长、非乘客/载具、档案声明允许角色且非队长本人。
- 每 20 tick 更新，角色最短保持 40 tick；角色变化/成员目标变化只使该成员角色失效并递增 epoch；无存活队长时 `roleOf` 立即失效，Brain 按原路径释放。
- 掠夺者只声明并分配 `HOLD_RANGE`；卫道士 `PRESSURE`/`FLANK`；劫掠兽 `PRESSURE`；唤魔者/幻术师/女巫不分配战斗角色。
- `HOLD_RANGE` 由 `CrossbowAttackDriver` 消费（无视线或超射程才接近，角色 epoch 变化立即重置路径延迟）；`VindicatorCombatDriver` 与 `RavagerCombatDriver` 通过 `MeleeAttackDriver.TacticSource` 消费 `PRESSURE`/`FLANK`；`FLANK` 的侧向偏置由小队 Boids 提供，移除了未经安全验证的固定侧翼坐标。

## 4. 支援跟随与女巫自饮

- 唤魔者、幻术师、女巫通过同一无目标 Goal 跟随共享村内路线；有目标时由各自驱动继续使用自身原版目标，并在与小队中心距离超过 12 格时用安全移动靠近小队中心，同时保持自己的攻击/施法/投掷周期。
- 女巫治疗筛选、药水种类/等级/持续时间、使用时间与 `SPEED_MODIFIER_DRINKING` 未改。
- 跟随态迅捷自饮仅在：共享 Goal 正在运行、无攻击目标、无 `Speed` 效果、与路线路点（无路点时小队中心）距离平方大于 121 时触发。`WitchDrinkMixin` 仅修改原版 swiftness 条件中的目标/距离读取与随机判定，不复制饮用流程；非跟随女巫在原条件不满足时不会新增触发。

## 5. 小队 Boids

- 在 `Mob.serverAiStep` 末尾（MoveControl 输出之后、travel 之前）应用；仅在成员、完整细节层、Brain 活跃或正在跟随共享 Goal、非施法/非劫掠兽硬直、安全门通过时运行。
- 邻居只来自同编队成员台账，按实体 ID 稳定排序并受 `boidsMaxNeighbors` 限制；不扫描世界。
- 合成分离、聚合、对齐、无目标跟随编队偏移与 `FLANK` 侧向偏置，总力度受 `boidsStrength` 与 `MovementOverlaySupport.MAX_SPEED_SQ` 约束。
- 不改路径、不写目标、不改属性；预测落点仍检查碰撞、液体、支撑、火焰与上下文硬约束；门/窄道/精确站位等场景由安全门与碰撞拒绝覆盖，不发生强行冲入。

## 6. 安全移动与目标进入

- `PathService.requestSafe` 保留 10 tick 成功间隔与 20→600 tick 失败退避；`probeSafe` 为无状态探测。普通成功返回完整可达路径，部分路径裁剪为最长的可返回前缀并标记 `safePrefix`；完整但不可返回的路径标记 `returnable=false`，仅用于目标进入例外。
- `ReturnPathChecker` 用带访问器能力的反向 `WalkNodeEvaluator` + `PathFinder` 从候选终点反查起点；区域、节点上限与导航一致，并检查上下文约束。非标准步行评估器（非 `WalkNodeEvaluator`）报告不支持并回退原版移动。
- `SafeMovement.moveToPoint` 用于共享路线与支援站位：只接受完整可返回路径或安全前缀；完整但不可返回时返回 `UNSAFE` 且不安装路径。
- `SafeMovement.moveToTarget` 用于近战/远程追击：完整可返回直接行；完整不可返回或仅安全前缀时先搜索目标周围可达且可攻击的边缘站位（近战含武器 `ATTACK_RANGE` 分量，远程按驱动射程并需视线），找到则沿安全路径到边缘；否则沿可达前向路径进入不可返回区域；只有无任何前向路径时才返回 `NO_PATH`，目标保持不变。
- 未新增传送、搭方块、挖方块、额外跳跃或速度修改；目标死亡/离开后实体可能无法返回，属方案接受的代价。
- 已接入：共享路线、支援锚点、`MeleeAttackDriver`、`CrossbowAttackDriver`、`BowAttackDriver`、`IllusionerBowDriver`、`EvokerApproachDriver`、`WitchThrowDriver`；末影人传送、避让紧急路径、水生/飞行/原生 Brain 等特殊能力不机械套用。

## 7. 配置与验证

- 新增配置：`enableRaidSquad`、`enableRaidBoids`、`enableSafeMovement`，默认 `true`；沿用 `enableRaidRoles`、`boidsMaxNeighbors`、`boidsStrength`。
- 新增 GameTest（独立测试环境 batch，避免影响既有 42 个用例的并发布局）：
  - `raid_squad_decoupled_targets`：不同目标/无目标/支援单位同队；角色与目标、队长、小队槽位解耦；Boids 产生有界推力；掠夺者仅声明 `HOLD_RANGE`。
  - `raid_village_shared_route`：占用 HOME POI 建立村庄段；无目标成员共享同一路点并运行共享 Goal；队长移除后路线继续；目标出现离开 Goal、目标消失恢复；袭击停止清空台账与路线。
  - `raid_witch_follow_swiftness`：跟随态且与路点明显分离的女巫走原版流程饮用迅捷。
  - `safe_movement_returnability`：深坑前向可达但反向不可返回；普通移动返回 `UNSAFE`；近战无边缘可攻击时允许进入；远程优先到边缘并可攻击。
  - `safe_movement_long_chase`：落差后远距离目标仍沿可达前向路径追击，不因安全前缀截断而放弃。
- `runGameTestServer` 全部通过；既有 42 个 MobMind 用例保持通过（偶发原版/既有用例的随机时序波动不属于本次改动，最终通过运行见交接记录）。

## 8. 已知边界与后续

- 安全移动尚未接入所有原版漫游/避让 Goal、末影人传送与水陆/飞行特殊能力；这些继续按原版能力处理。
- Boids 采用局部支撑/落点安全检查而非每 tick 反查返回路径，避免额外寻路开销。
- 逐场景人工对照（真实村庄袭击、门竞争、女巫完整投掷/治疗、多个小队规模、性能基准）仍待补。

## 9. 试玩反馈修复

- 空中/跳跃阶段 `createPath` 不可用不再计为不可达失败：`requestSafe` 在 `onGround`/液体/乘客条件不满足时返回瞬时 `CANCELLED`，不累加退避；目标位置变化也重置安全请求退避键，避免僵尸落地或目标移动后长时间站立。
- 安全前缀搜索不再只检查末 8 个节点（上限 128），长距离部分路径在通过落差后不会整段被判不可达；安全前缀请求不再进入指数退避。目标追击在边缘站位不可用时会继续使用可达前向路径，避免远距离或落差后的目标被提前放弃。
- 袭击路线新增停滞超时：成员连续 60 tick 无导航且未到达时按失败结算并推进路线，防止路线等待卡住。
- 所有 Raider 的 `WaterAvoidingRandomStrollGoal`（含劫掠兽 priority 5、女巫 priority 2）统一调到 8，避免非成员时随机游走与 priority 5 的原版穿村 Goal 同级竞争；无目标跟随的编队偏置在接近路点时淡出，并在 `horizontalCollision` 时暂停 Boids，减少门框/狭窄地形卡滞。
- 新增 `safe_movement_long_chase` GameTest，覆盖落差后远距离目标的持续追击；当前 53 个 MobMind 用例（另有原版默认用例，共 54 个）通过。
- 村外卡滞回退：原版 `PathfindToRaidGoal` 在峡谷/大障碍中移动失败（导航空闲或 40 tick 无位移）时，`RaidSquadService` 会在其 tick 之后临时把该次寻路上限提高到 128 格并补装一条朝袭击中心的可达路径；招募仍由原版 Goal 执行。新增 `raid_outside_village_approach` 用例。
- 唤魔者往返修复：目标在射程内但小队较远时，支援锚点改为“目标朝小队方向、仍保留在攻击射程内”的点，不再先冲向小队中心再返回射程；唤魔者接近玩家目标时在约 9 格停止，避免与 8 格原版玩家规避在边界往复；无目标跟随的唤魔者在玩家 9 格内暂停共享穿村，避免“规避—回拉”循环。

## 10. 本轮重构加固

- 小队 Boids/编队/侧翼实现拆到 `RaidBoidsService`，`RaidSquadService.applyBoids` 保留为门面；`RaidSquadService` 的台账与共享路线职责不变。
- `ActivationEngine.nearestPlayerDistanceSq` 按关卡 tick 缓存最近玩家距离，小队成员、角色、Boids、详情层与 Native 管理器复用同一结果。
- `RaidRoleService` 按成员保留单调递增的 role epoch；成员短暂失去资格再获得时不会从 1 重新开始。
- `TacticSource` 可一次返回 tactic 与 epoch，卫道士/劫掠兽不再在同一 tick 重复校验角色。
- 本轮全量 `runGameTestServer`：53 个 MobMind 用例 + 1 个原版默认用例，共 54 个全部通过。
