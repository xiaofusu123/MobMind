# MobMind

MobMind 是面向 **Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21** 的怪物 AI 增强模组。
设计文档在 [docs/README.md](docs/README.md)，当前代码覆盖末地与下界首轮、主世界僵尸类与骷髅类、主世界刌民（掠夺者、卫道士、唤魔者、幻术师、劫掠兽、女巫）、主世界蜘蛛/洞穴蜘蛛、守卫者/远古守卫者、苦力怕、幻翼、旋风人/监守者/嘎枝的原生 Brain 只读上下文、事件只读上下文（袭击、巡逻、试炼刷怪笼）、袭击小队共享穿村与支援跟随、小队 Boids、安全移动、可选的 Layered/异步寻路、骑乘/多乘客组合怪物控制层，以及默认开启的末影龙/凋灵 Boss 原版构件编排与默认关闭的 D-32 BOSS增强生命上限。

## 当前实现

- 通用 GoalSelector 基座：完整 AI tick 边界激活/释放、每 tick Flag 守护、目标快照恢复、攻击冷却保守重置、无 Flag 宿主 Goal、异常回退；按最近玩家距离区分完整（默认 16 格）与降级（默认 32 格）细节层。
- 移动叠加基座：`OverlayMoveControl` 在原版 `MoveControl` 输出后叠加有界水平分量，释放时恢复原实例；自定义 `MoveControl` 子类不安装包装。
- 末影人：战斗接近与近战驱动，保留原版注视冻结、传送、搬放方块、白天清目标、愤怒与水敏感。
- 烈焰人：战斗移动/视线与 `BlazeAttackDriver`，保留 60/6/100/20 tick 攻击节奏、火球参数、近战、缓降与高度补偿。
- 恶魂：飞行走位与 `GhastLookDriver`，`enableGhast` 开启时首次索敌的垂直差由原版 ±4 放宽到 ±16（关闭时回退 ±4），保留 `GhastShootFireballGoal`、64 格/视线门槛、火球反射与爆炸参数。
- 猪灵、猪灵蛮兵、疣猪兽、僵尸疣猪兽：独立 `NativeBrainAdapter` 只读上下文；有界移动叠加默认开启，可通过 `enableNativeMovementOverlay` 关闭，并受各自 Activity、骑乘、使用物品、繁殖与规避门控。
- 僵尸类（`zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin`）：`ZombieProfile`；近战、长矛、溺尸三叉戟与白天去水的原版等价驱动；成人僵尸/尸壳/僵尸村民在完整细节层启用 Boids 与既有僵尸首领随行；保留警报、破门、增援、首领属性、转换、愤怒与溺尸水陆导航。
- 骷髅类（`skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton`）：`SkeletonProfile`；持弓等价驱动（攻击间隔从实体读取）、避狼优先级、凋灵骷髅近战；遮挡超过 20 tick 时经 Native `PathService` 验证的有界视线站位；`PathService` 将空路径与原版返回但未到达目标的不可达部分路径（`canReach() == false`）都按 `UNREACHABLE` 进入退避；保留日照限制、箭矢效果、粉雪转换与武器切换释放。
- 刌民：掠夺者弩攻击、卫道士近战/Johnny 与巡逻排除（袭击木门/铜门上下文释放回原版，保留原版开门/破门竞争）、唤魔者/幻术师法术姿态与施法锁定、幻术师弓、劫掠兽重近战、女巫治疗筛选/确定性自饮/投掷；六类均保留浮水、避 Creaking（唤魔者另避玩家）、目标选择与受击警报。
- 蜘蛛/洞穴蜘蛛：`SpiderProfile`；仅在亮度 `< 0.5` 时接管，保留 `WallClimberNavigation` 爬墙、`LeapAtTargetGoal(0.4)` 等价扑击、避 Armadillo、近战与洞穴蜘蛛毒。
- 守卫者/远古守卫者：`GuardianProfile`；仅在有目标且在水中的守卫者上接管，`GuardianBeamDriver` 等价复现 `GuardianAttackGoal` 的 -10 预热、事件 21、80/60 tick Beam、伤害与停止清理；远古保留 home 16 格限制。
- 苦力怕：`CreeperProfile`；`CreeperSwellDriver` 等价 `SwellGoal` 只写膨胀方向，膨胀占用 MOVE 时停止规避与接近，爆炸、点燃、充能、摔落增胀与猫/豹猫规避保持原版。
- 幻翼：`PhantomProfile`；仅在 SWOOP 相位接管，`PhantomSweepDriver` 等价复现猫驱赶、0.2 膨大命中、1039 事件、碰撞/受击取消与停止清理，并对 `moveTargetPoint` 做有界前导/高度避障；CIRCLE 始终释放。
- 旋风人/监守者/嘎枝：独立 `NativeBrainProfile` 只读上下文（目标、Activity、姿态与各自跳跃/风弹、愤怒/振动/钻地、心跳绑定/冻结记忆，旋风人另含试炼成员上下文）；监守者与嘎枝严格只读。旋风人移动叠加在唯一试炼成员且 45 格硬约束可保证时启用，并受全局开关与自身姿态/跳跃/风弹/骑乘/水中/悬浮门控。
- 组合怪物：独立 `CompositeControl` 控制层在服务端识别原版鸡骑士、蜘蛛骑士、袭击劫掠兽骑手、骆驼尸壳商队和僵尸鹦鹉螺骑兵；每个组合只保留一个移动所有者，非所有者的导航/MoveControl 输出被吸收，攻击、施法、装填与视线照常运行。蜘蛛恢复自身移动、近战与扑击；掠夺者/唤魔者/卫道士骑手不再停下或拖慢劫掠兽；骆驼尸壳原生 Brain 在骑乘期间暂停；僵尸鹦鹉螺以只读的骑手当前目标驱动原版冲刺并在冲刺期间临时接管移动；鸡骑士只把有效速度来源改为骑手 `MOVEMENT_SPEED`。其余原版组合保持原版，普通 Brain 档案继续在骑乘状态释放。
- 袭击小队：`RaidSquadService` 从 `Raider` 自注册台账维护 `袭击 + 波次 + 稳定编队`（单队 6、总预算 16），不要求共同目标或 Brain 活跃；共享穿村路点来自原版 HOME POI 并经过安全可达/可返回校验，成员到达/失败或接战后推进。`SharedRaidVillageGoal` 只负责无目标移动并保持旗帜/战斗/施法/门优先；`RaidRoleService` 按小队分配 `HOLD_RANGE`/`PRESSURE`/`FLANK`（掠夺者仅 `HOLD_RANGE`，卫道士 `PRESSURE`/`FLANK`，劫掠兽 `PRESSURE`），角色仅作用于已有自身目标且 Brain 活跃的成员。支援单位跟随共享路线/小队锚点；女巫在跟随态且明显分离时可按原版流程迅捷自饮。保留原版不祥旗帜拾取与队长继承，并通过 NeoForge 枚举扩展追加 `MOBMIND_ILLUSIONER` 入袭击波次。
- Boids 与安全移动：僵尸 Boids 保持分离；小队成员在 MoveControl 输出后获得有界分离/聚合/对齐/编队/侧翼偏置，不产生路径、不改目标。`PathService` 新增安全前缀与可返回性分类，`ReturnPathChecker` 使用反向步行寻路校验返回能力；`SafeMovement` 让普通移动只走可返回路径，追击目标先尝试攻击边缘，边缘不可达时才允许进入不可返回区域，只有无前向路径才回退。近战/弩/弓/幻术师/唤魔者/女巫驱动已接入该策略。
- Layered/异步寻路（可选）：`LayeredPathService` 在主线程制作不可变区块区段快照，经有界 worker 执行“近距细层 / 远距粗层走廊 + 细层”地面 A*，再由主线程按 requestId、键、`PathEpoch`（角色/Tactic 已接入，模式/消费者字段预留）、目标 UUID/漂移、上下文/约束 epoch、区块版本、世界边界和 30 秒 TTL 校验；`SafeMovement` 请求在 Pre 校验后直接安装，消费时二次校验；`PathService` 的 `requestSafe`/`requestNative` 可按档案转交 Layered，失败分类为 `UNREACHABLE`/`NODE_BUDGET_EXHAUSTED`/`STALE`/`CANCELLED`/`UNSUPPORTED`，Native 仍是默认与回退。`LevelChunkPathVersionMixin` 提供纯计数区块版本钩子；每 tick 提交上限与 `LayeredPathMetrics` 计数已接入；配置默认关闭（`enableLayeredPathfinding`、`layeredPathfindingTypes`），性能与逐语义对照尚未完成。
- 事件上下文：`ContextService` 统一注册 `RaidContextProvider`、`PatrolContextProvider`、`TrialSpawnerContextProvider`，只读原版袭击/巡逻/试炼刷怪笼状态并提供 epoch 与硬约束；巡逻上下文不授权角色、袭击优先；试炼硬约束在 AI 输出后、travel 前钳制速度并在 step 末尾校正位置，`PathService` 与同笼 Boids 也读取约束；无法由移动守卫保证的档案（末影人传送）仍释放回原版，多刷怪笼归属不明时不接管。
- 潜影贝、末影螨：按方案保持原版，不注册 GoalSelector 档案。
- 末影龙（`enableEnderDragonBossAI`，默认开启）：独立 `DragonChoreographer` 仅使用原版阶段/构件，提供合法玩家受击回应优先、每窗口最多 3 发且单目标最多 2 发的离散扫射窗口、越顶吐息（最多 2 朵原版龙息云）、火球接原版冲撞与掠翼航线；不新增阶段/同步字段/属性，强制阶段与死亡/水晶流程保留。
- 凋灵（`enableWitherBossAI`，默认开启）：独立 `WitherChoreographer` 提供侧头分火、10 tick 三头合击窗口、成功受伤后的一次性受击反压标记，以及仅利用真实 `destroyBlocksTick` 窗口的破障飞行意图；主头 40 tick、侧头更新间隔、空闲蓝色颅骨、无敌/破块/回血/力量阶段与全部颅骨参数不变。
- BOSS增强（世界游戏规则，默认关闭）：`mobmind:boss_enhancement` 开启时把凋灵/末影龙的 `MAX_HEALTH` 基点设为 `mobmind:wither_max_health`/`mobmind:ender_dragon_max_health`（默认 600/1000），并让**新生成的 Boss 以新上限满血开始**；已存在且受伤的 Boss 不补满、不缩放，原本满血的 Boss 随上限变化同步到新满值；关闭还原 300/200。规则值不变时，不覆盖其他模组或命令对 `MAX_HEALTH` 基点的直接修改。不改其他属性或原版机制，也不联动两套 Boss AI 开关。这些规则可在创建世界的“游戏规则”界面或通过 `/gamerule` 设置。
- 稳定性与性能：激活/释放生命周期保证驱动只停止一次并取消在途 Layered 请求；修复长矛驱动的完整 AI tick 节拍、Layered 走廊回退/太阳裁剪/worker 异常；区块写入钩子在 Layered 关闭且无缓存时快速返回；试炼刷怪笼按 UUID 建索引；激活、小队、角色与 Boids 复用每 tick 玩家距离快照；SafeMovement 与 Layered 路径复用已分类结果；角色 epoch 按成员单调递增。

源码审计、接入边界与未完成验收见[末地与下界实现记录](docs/implementation/end-and-nether.md)、[主世界僵尸与骷髅实现记录](docs/implementation/overworld-zombie-skeleton.md)、[主世界刌民实现记录](docs/implementation/overworld-illagers.md)、[主世界剩余种族实现记录](docs/implementation/overworld-remaining.md)、[组合怪物实现记录](docs/implementation/composite-mobs.md)、[袭击小队与安全移动实现记录](docs/implementation/raid-squad.md)、[Layered/异步寻路实现记录](docs/implementation/layered-pathfinding.md)、[事件实现记录](docs/implementation/events.md)和[Boss 专项实现记录](docs/implementation/boss.md)。后续优化方向、参数建议、性能门槛与阶段计划见[优化方向与调整方案](docs/architecture/optimization-directions.md)。

## 构建

```powershell
.\gradlew compileJava
.\gradlew build
.\gradlew runGameTestServer
```

当前 `MobMindGameTests` 与 `MobMindAcceptanceGameTests` 共注册 53 个 GameTest 用例（另有原版默认用例，`runGameTestServer` 报告 54 个全部通过），覆盖事件上下文、通用接管基座、逐档案攻击/法术/走位驱动、长矛完整 AI tick 节拍、PathService 退避、原生 Brain 只读与叠加门控、组合怪物（含劫掠兽骑手有/无目标移动）、Provider 清理、小队去共同目标/共享穿村、女巫跟随自饮、安全移动/目标进入、Layered 异步路径与区块版本快照，以及 Boss 的 D-32 生命上限切换与外部属性保持、D-31 分火/合击/破障和 D-30 窗口/目标/配方轮换/关闭回退。

## 服务端配置

配置位于 `config/mobmind-server.toml`。默认开启末影人、烈焰人、恶魂、僵尸类、骷髅类、刌民各档案（`enablePillager`、`enableVindicator`、`enableEvoker`、`enableIllusioner`、`enableRavager`、`enableWitch`）、蜘蛛/守卫者/苦力怕/幻翼（`enableSpider`、`enableGuardian`、`enableCreeper`、`enablePhantom`）、袭击小队（`enableRaidSquad`）、袭击角色（`enableRaidRoles`）、小队 Boids（`enableRaidBoids`）、安全移动（`enableSafeMovement`）、完整/降级细节层、僵尸 Boids（`enableZombieBoids`）与首领随行（`enableZombieLeaderFollow`），以及原生 Brain 只读上下文（`enableNativeReadOnlyContext`、`enableBreeze`、`enableWarden`、`enableCreaking`）。Layered/异步寻路默认关闭：`enableLayeredPathfinding=false`，`layeredPathfindingTypes` 为空时允许所有声明档案、填写实体 ID 列表时只允许白名单；另有 `layeredMaxVisitedNodes`、`layeredWorkerThreads`、`layeredMaxInFlightPerLevel`、`layeredMaxDispatchPerTick`、`layeredMaxCommitPerTick`、`layeredMaxSnapshotSections`、`layeredMaxSectionsPerRequest`、`layeredVerticalRadius`、`layeredResultCacheSize`、`layeredMaxComputeMillis`。Boss 编排默认开启：`enableWitherBossAI=true`、`enableEnderDragonBossAI=true`；D-32 的 BOSS增强与生命上限改由世界游戏规则控制：`mobmind:boss_enhancement=false`、`mobmind:wither_max_health=600`、`mobmind:ender_dragon_max_health=1000`（可在创建世界的“游戏规则”界面设置，两个 AI 开关仍独立）。
组合控制层独立于普通档案：`enableCompositeMobs` 为主开关，`enableChickenJockey`、`enableSpiderJockey`、`enableRavagerRider`、`enableCamelHuskCaravan`、`enableZombieNautilusJockey` 可按组合单独关闭；关闭后回到原版行为。`enableNativeMovementOverlay` 默认为 `true`。关闭 `enableTacticalBrains` 后，所有 GoalSelector 接管会在下一个完整 AI tick 释放回原版。

## 边界

- 只在服务端运行，不添加网络包、客户端依赖、NBT 或跨存档状态。
- 不新增目标选择/传播，不修改伤害、属性、掉落、装备和生成；例外仅为女巫治疗候选收紧、恶魂首次索敌垂直过滤在 `enableGhast` 开启时由 ±4 放宽到 ±16（关闭回退原版）、幻术师追加进袭击波次、D-30/D-31 的 Boss 合法目标编排与 D-32 的生命上限基点（均见专项方案）；不创建或晋升首领。
- 恶魂首次索敌在 `enableGhast=true`（默认）时使用 `|目标.y - 自身.y| <= 16.0` 过滤；关闭 `enableGhast` 时回退原版 `<= 4.0`。锁定后不再重检 y 差，丢失目标后重新索敌仍受当前过滤限制。
- 当前启用完整/降级细节层、MoveControl 移动叠加、僵尸 Boids 与既有首领随行、Native `PathService`（含安全前缀/可返回性）、可选的 Layered/异步寻路、骷髅有界视线站位、袭击小队共享穿村与去共同目标角色、小队 Boids、安全移动与目标进入策略、袭击/巡逻/试炼刷怪笼只读事件上下文、默认开启的 D-30/D-31 Boss 编排，以及默认关闭的 D-32 生命上限；Retreat 尚未实现，Layered 默认关闭且缺少性能/逐语义验收。村庄共享穿村由小队 Goal 协调，原版巡逻/庆典仍保留；试炼成员中导航/速度型档案继续执行 Brain，并由硬约束守卫保证不越界；末影人传送等未覆盖行为释放回原版。`enableNativeMovementOverlay` 默认开启，旋风人仅在满足唯一试炼成员与 45 格约束时移动。Boss 不进入 Brain、队伍、角色或首领关系；关闭 Boss 开关后行为回到原版。详见实现记录。
- 组合控制层不合并骑手与坐骑，不新增目标选择或目标传播，不写 `ATTACK_TARGET`/`ANGRY_AT`，不修改属性、伤害、冷却、掉落、装备、生成事件、NBT 或客户端状态；只按原版结构与 NeoForge 出生原因识别方案列出的组合，常规命令/整合包自定义组合与其余原版组合保持原版。僵尸鹦鹉螺冲刺读取骑手已有目标属于既定只读例外。
