# 主世界僵尸与骷髅实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 僵尸类（`zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin`）与骷髅类（`skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton`） |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [怪物 AI 架构](../architecture/mob-ai.md)、[僵尸方案](../plans/overworld/zombie.md)、[骷髅方案](../plans/overworld/skeleton.md) |
| 状态 | 已编译、构建；开发专用服务器加载验证通过；GameTest 已覆盖通用接管基座、PathService 不可达/部分路径与退避、僵尸近战冷却/长矛切换、骷髅弓周期、溺尸三叉戟周期及 Boids/首领随行；逐场景人工对照待补 |
| 前置批 | 细节层、MoveControl 包装/移动叠加、僵尸首领随行、PathService（Native）与视线站位已在本次一并补齐 |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `ai/profile/ZombieProfile` | 僵尸类统一档案：成人/转换/愤怒/`okTarget` 前置条件、变种驱动选择、目标合法性、Boids/首领随行叠加声明 |
| `ai/profile/SkeletonProfile` | 骷髅类统一档案：主手弓/凋灵骷髅近战选择、地面导航、粉雪转换与武器切换释放 |
| `ai/driver/MeleeAttackDriver` | `MeleeAttackGoal` 等价复现；支持 `ZombieAttackGoal` 抬臂 `aggressive` 语义；20 tick 间隔 |
| `ai/driver/SpearUseDriver` | `SpearUseGoal` 等价复现：20 tick 减半蓄力、`LandRandomPos.getPosAway` 后撤点、50 tick 后撤上限 |
| `ai/driver/ZombieCombatDriver` | 在长矛与近战之间按主手 `kinetic_weapon` 切换，避免两个原版 Goal 重叠 |
| `ai/driver/DrownedTridentDriver` | `DrownedTridentAttackGoal`/`RangedAttackGoal` 等价复现：40 tick 间隔、10 格射程、物品使用与 `performRangedAttack` |
| `ai/driver/DrownedCombatDriver` | 复现溺尸优先级：白天去水（1）压过三叉戟/近战（2）；主手三叉戟决定三叉戟或近战 |
| `ai/driver/BowAttackDriver` | `RangedBowAttackGoal` 等价复现：15 格、20 tick 拉弓、`seeTime`、侧移、`performRangedAttack` 与视线站位接入 |
| `ai/driver/SkeletonCombatDriver` | 复现 `AvoidEntityGoal<Wolf>`（优先级 3）对弓/近战（优先级 4）的抢占与恢复 |
| `ai/driver/SightStance` | 骷髅有界视线站位：20 tick 遮挡后选一个可见且可达的候选点，结束条件严格受控 |
| `ai/driver/AiTickClock` | 按 `tickCount + id` 奇偶判断完整 AI tick，用于优先级切换 |
| `ai/MovementOverlay`、`ai/OverlayMoveControl`、`ai/MovementOverlaySupport` | MoveControl 包装器与移动叠加基座：原版输出后叠加有界水平分量；释放时恢复原 MoveControl |
| `ai/driver/BoidsOverlay` | 僵尸类 Boids：同档案/同关卡活跃成员快照、试炼同笼优先、邻居上限、分离力与安全门控 |
| `ai/driver/ZombieLeaderService`、`ai/driver/ZombieLeaderOverlay` | 既有僵尸首领识别（原版修饰符）与群体随行锚点：16 加入/24 退出、完整细节层 |
| `ai/path/PathService` | Native 寻路服务：路径计算/状态、10 tick 请求间隔、20→600 tick 失败退避；不移动实体 |
| `ai/ActivationEngine` | 细节层查询、活跃成员快照、MoveControl 包装安装/恢复、Boids/首领叠加的挂载点 |
| `MobMindConfig` | `enableZombie`、`enableSkeleton`、`fullDetailRadius`、`enableZombieBoids`、`boidsMaxNeighbors`、`boidsStrength`、`enableZombieLeaderFollow`、`zombieLeaderFollowStrength` |
| `META-INF/accesstransformer.cfg` | 放宽 `AbstractSkeleton`/`Bogged`/`Parched` 的攻击间隔读取方法与 `Mob.moveControl` 字段 |

## 2. 激活、细节层与释放

- 公共门槛沿用 `ActivationEngine`：存活、非 noAI、非拴绳、非骑乘/被骑乘/载客、存在合法目标、目标非创造/旁观玩家、完整 tick 边界、距离与容量门槛。
- 细节层：以最近玩家距离划分完整层（`fullDetailRadius`，默认 16）与降级层（`activationRadius`，默认 32）；释放仍在 32 格基础上加 25% 滞回。Boids、首领随行只在完整层生效；降级层继续运行攻击/移动驱动。
- 僵尸类：仅成人；排除 `isUnderWaterConverting()`；`ZombieVillager.isConverting()` 时释放；`Drowned` 要求原版 `okTarget(target)`；`ZombifiedPiglin` 要求 `isAngryAt(target)`。鸡骑士/僵尸马骑兵/僵尸鹦鹉螺骑兵等乘骑状态由公共门槛排除。
- 骷髅类：要求地面 `GroundPathNavigation`；`Skeleton` 排除 `isFreezeConverting()`；`skeleton`/`stray`/`bogged`/`parched` 要求主手 `BowItem`；`wither_skeleton` 按 `reassessWeaponGoal` 的持弓判定选择近战，持弓时释放回原版。
- 释放时保留目标/愤怒/转换/骑乘等原版状态；`BreakDoorGoal`、`RestrictSunGoal`、`DrownedSwimUpGoal` 等不设 Flag 的 Goal 继续运行。目标快照、Flag 守护与冷却保守重置仍由通用基座处理。
- 当目标是创造/旁观玩家时，候选扫描与释放路径都会执行 `setTarget(null)` 清除该已失效目标；这不选择新目标，只避免 Brain 快照恢复、原版警报或增援直接写入的目标在没有运行中 `TargetGoal` 时继续停留。
- 有移动叠加的档案在激活时把 `Mob.moveControl` 替换为 `OverlayMoveControl`，释放时若仍是本模组包装器则恢复原实例；自定义 MoveControl 子类（如溺尸）不安装叠加，原运动语义保留。

## 3. 僵尸类驱动

### 3.1 僵尸、尸壳、僵尸村民、僵尸猪灵

- `ZombieCombatDriver` 每个完整 tick 判断主手是否带 `kinetic_weapon`：有则运行 `SpearUseDriver`，否则运行 `MeleeAttackDriver`。同一时刻只有一个驱动，避免原版 `SpearUseGoal` 与 `ZombieAttackGoal` 的重复攻击。
- 近战调用 `MeleeAttackDriver`：`ZombieAttackGoal` 的 `raiseArmTicks` 抬臂逻辑、`isWithinMeleeAttackRange`、视线、原版 `swing`/`doHurtTarget` 与 20 tick 间隔；接管/切换时按完整间隔重新计时。
- 长矛调用 `SpearUseDriver`：主手 `KINETIC_WEAPON` 组件、`KineticWeapon.computeDamageUseDuration` 减半、10 格接近、2 格后撤触发、6–7/9–11 格后撤点与 50 tick 后撤上限均取自原版表达式；调用原版 `startUsingItem`/`stopUsingItem`。
- `Husk` 的日光免疫与饥饿、`ZombieVillager` 的治愈转换状态、`ZombifiedPiglin` 的愤怒速度修饰符与 `customServerAiStep` 警报均未改动。
- `Zombie.hurtServer` 的困难难度增援生成、`handleAttributes` 的首领属性与 `setCanBreakDoors` 保持原版；Brain 不生成、晋升或修改首领。
- `MoveThroughVillageGoal`（优先级 6）与 `ZombieAttackTurtleEggGoal`（优先级 4）在存在攻击目标时被优先级 3 的近战 Goal 阻塞；Brain 只在有目标时激活，无目标即释放回原版，因此本批次不另写村庄/海龟蛋驱动。攻击目标不可达时的 Goal 轮换细节仍保留原版语义边界，见第 7 节。

### 3.2 溺尸

- `DrownedCombatDriver` 按完整 tick 复现：`DrownedGoToWaterGoal`（优先级 1，白天、不在水、10 次随机找水）先于三叉戟/近战；去水期间暂停攻击驱动，导航结束后恢复。
- 主手为三叉戟时运行 `DrownedTridentDriver`，否则运行近战；三叉戟 40 tick 间隔、10 格射程、`seeTime >= 5` 停步、`performRangedAttack` 的投掷/回收与音效均为原版调用。
- `AmphibiousPathNavigation`、`DrownedMoveControl`、去水/上岸/上浮的游泳逻辑与 `wantsToSwim`/`searchingForLand` 未改动。`DrownedGoToBeachGoal`（优先级 5）在攻击目标有效时被优先级 2 阻塞；`DrownedSwimUpGoal` 不设 Flag，Brain 接管期间继续运行。
- 激活要求 `okTarget(target)`；目标在白天不在水中时释放回原版，不自行扩大攻击范围。溺尸不套用普通僵尸的溺水转换，也不使用 Boids/首领随行（其档案中没有这些层级）。

### 3.3 僵尸 Boids 与首领随行

- **Boids**：`ZombieProfile.createOverlays` 只为成人 `zombie`/`husk`/`zombie_villager` 创建 `BoidsOverlay` 与 `ZombieLeaderOverlay`。Boids 只在 `enableZombieBoids` 且完整细节层时生效；邻居来自 `ActivationEngine.activeMobs(level)` 的同关卡活跃 Agent 快照，要求同 `MobProfile`、同属 Boids 档案、存活且完整细节层；若实体是试炼成员，同一 `spawnerPos` 的活跃同类优先于其他邻居，再按实体 ID 稳定排序后最多读取 `boidsMaxNeighbors`（默认 6）个，水平半径 3 格、垂直差 1 格。
- Boids 权重为 `(3 - d) / 3`，归一化后按 `boidsStrength * min(1, 合力长度)` 叠加；`MovementOverlaySupport` 把水平速度限制在 0.0625 平方以内，并检查预测位置的碰撞、液体、下方支撑与火焰，不产生路径、不改变目标。使用物品（攻击/蓄力冻结）、乘骑、拴绳、液体、noAI、低于世界底部或当前速度已超上限时禁用。
- **首领随行（群体随行级）**：`ZombieLeaderService` 只读取原版 `minecraft:leader_zombie_bonus` 属性修饰符（`MAX_HEALTH`），不创建/晋升/修改首领。首领需存活、成人、未转换、处于完整细节层；不要求首领自身有活跃 Brain。成员在 16 格内加入、24 格外退出并带滞回，每 20 tick 在成员为空时检索一次；只在完整细节层生效，离开完整层清除当前首领。
- 移动层仅提供指向首领位置的有界水平聚拢分量（16 格内不拉，超过后按距离 4 格渐进到配置强度），不读取/跟随首领目标，不分配角色、不共享目标、不改变攻击节奏。当前实现是“群体随行”层级所需的只读领袖跟随；僵尸方案明确不使用组织协同/角色层，因此未建立 TeamBlackboard 的角色与目标情报。

## 4. 骷髅类驱动

### 4.1 持弓骷髅

- `BowAttackDriver` 复现 `RangedBowAttackGoal`：15 格平方 225、1.0 速度、20 tick 拉弓、`seeTime` 增减与 `-60` 阈值、停走条件 `seeTime >= 20`、20 tick 侧移计时、0.3 翻转概率、0.5 侧移量与 0.75/0.25 距离阈值。
- 发射使用原版 `BowItem.getPowerForTime`、`performRangedAttack`、`ProjectileUtil.getWeaponHoldingHand`；箭矢效果（流浪者缓慢、`bogged` 中毒、`parched` 虚弱）与音效不改。
- 攻击间隔每 tick 从实体读取：困难 `getHardAttackInterval()`，其他难度 `getAttackInterval()`；`bogged`/`parched` 得到 50/70，不会套用 20/40。
- 接管时取消在途拉弓，从最小攻击间隔加 20 tick 拉弓的完整周期重新计时。

### 4.2 避狼

- `SkeletonCombatDriver` 复现 `AvoidEntityGoal<>(Wolf, 6.0F, 1.0, 1.2)`：6 格水平/3 格垂直包围盒、战斗目标条件、`DefaultRandomPos.getPosAway(this, 16, 7, wolf.position())`、候选点不得比当前更靠近狼、`createPath` 可达后可避；速度按 7 格内 1.2/否则 1.0。
- 避狼按完整 AI tick 检查，优先级高于弓/近战；避狼期间暂停攻击驱动，路径结束后的完整 tick 先重新检查避狼，再恢复攻击。

### 4.3 凋灵骷髅

- `MeleeAttackDriver` 以 1.2 速度、20 tick 间隔复现 `MeleeAttackGoal(this, 1.2, false)`；`ALWAYS` 语义对应原版包装 Goal 在启动时 `setAggressive(true)`、停止时 `setAggressive(false)`。
- 调用原版 `doHurtTarget`，保留伤害 4、凋零 200 tick、`PathType.LAVA` 8.0、持物限制、凋零免疫与装备/掉落。
- 持弓（主手或副手被 `reassessWeaponGoal` 识别为弓）时档案释放回原版；不进入弓档案。

### 4.4 视线站位、保留项与边界

- **PathService（默认 Native，可选 Layered）**：默认 `requestNative` 调用原版 `PathNavigation.createPath` 并返回 `SUCCESS`/`UNREACHABLE` 等状态，不移动实体；10 tick 请求间隔，失败退避 20→40→80→160→320→600 tick；目标 UUID 变化重置退避。原版 `PathFinder` 在未到达目标时仍可能返回只走到最近可达节点的部分路径（`canReach() == false`）；因此空路径和不可达部分路径都记为 `UNREACHABLE` 并进入同一退避，不把部分路径当作 `SUCCESS` 安装。原版后端无法区分搜索预算耗尽；启用 `enableLayeredPathfinding` 且档案/实体白名单允许时，`requestNative`/`requestSafe` 可转交 `LayeredPathService` 并报告 `NODE_BUDGET_EXHAUSTED`，否则回退 Native。路径跟随仍由 `PathNavigation` 完成；Layered 的异步快照与 worker 不替代跟随器，详见 [layered-pathfinding.md](layered-pathfinding.md)。
- **SightStance**：`seeTime` 达到 -20（连续遮挡 20 tick）且 PathService 允许请求时，用 `LandRandomPos.getPos(mob, 8, 4, predicate)` 选一个可站立的候选点，predicate 用方块视线裁剪检查目标眼睛可见性并优先离当前更近的位置；随后只向 PathService 请求这一个候选点。成功后经 `PathNavigation` 移动到该点；恢复视线、到达、目标变化/消失、路径失败或 Brain 释放时立即结束；到达后仍无视线、没有候选或路径失败都会进入 PathService 退避，不在没有新信息时重复请求；候选不采用 `getPosAway`，不会形成连续无界后撤。
- `RestrictSunGoal` 无 Flag，Brain 接管期间继续设置 `GroundPathNavigation.setAvoidSun(true/false)`；当前寻路为 Native 后端，天然继承 `avoidSun`，不需要自定义 A* 的开关支持。
- `FleeSunGoal`（MOVE）仅在无目标时运行；Brain 只在有目标时激活，无目标释放后由原版处理。
- 骷髅方案不使用 Boids/Retreat/队伍/角色，仍保持关闭。

## 5. 访问器

| 名称 | 用途 | 原因 |
| --- | --- | --- |
| `AbstractSkeleton.getHardAttackInterval`、`getAttackInterval` | 读取困难/普通最小攻击间隔 | 原方法为 protected；驱动需要按实体读取，不能按类型写死 |
| `Bogged.getHardAttackInterval`、`getAttackInterval` | 同上 | 子类覆写为 protected；放宽父类后必须同步放宽覆写，否则 Java 可见性冲突 |
| `Parched.getHardAttackInterval`、`getAttackInterval` | 同上 | 同上 |
| `Mob.moveControl` | 激活时安装 `OverlayMoveControl`，释放时恢复原实例 | `Mob.getMoveControl()` 只有 getter，`serverAiStep` 直接调用字段；没有公开替换 API |

## 6. 验证

已执行：

- `./gradlew compileJava`：通过。
- `./gradlew build`：通过，产物 `build/libs/mobmind-1.0.0.jar`。
- 开发专用服务器 `runServer`：启动成功（`Done (1.225s)`），MobMind 加载，配置项 `enableZombie`、`enableSkeleton`、`fullDetailRadius`、`enableZombieBoids`、`boidsMaxNeighbors`、`boidsStrength`、`enableZombieLeaderFollow`、`zombieLeaderFollowStrength` 正常写入，无 Mixin/AT/MobMind 异常。
- 本目录已初始化 Git 仓库；基线提交之后按实现分批提交。

尚未完成：

- 自动化已覆盖：`MobMindGameTests` 的事件/试炼/原生叠加/组合用例；`MobMindAcceptanceGameTests` 的完整/降级切换、Flag 守护、目标快照、创造目标清理、MoveControl 安装/恢复与自定义子类跳过、叠加安全门控、Boids 邻域/邻居上限与首领 16/24 格滞回、PathService 10 tick 间隔与 20→40 tick 退避/不可达部分路径、僵尸 20 tick 近战冷却、长矛与近战武器切换、骷髅 40/20 与 Bogged 70/50（按难度从实体读取）加 20 tick 拉弓周期、溺尸 40 tick 三叉戟投掷、女巫治疗筛选静态谓词。
- 仍需人工或更完整对照：长矛后撤路径、避狼抢占、破门 240 tick、增援与首领属性、溺尸水陆导航、僵尸村民治愈转换、视线站位结束条件与逐变种对照。
- 逐场景人工游戏内对照。
- Layered/异步寻路后端（已实现为默认关闭的可选后端；性能与逐语义对照尚未完成，默认仍使用 Native）。

## 7. 与设计文档的边界

- 设计文档中的原版数值、保留项与禁止项均按方案执行；本记录说明代码落点与当前验证状态。
- 前置批已补齐：按玩家距离的完整/降级细节层、MoveControl 包装与移动叠加基座、僵尸 Boids、原版首领随行、Native PathService 与骷髅有界视线站位。
- 僵尸/骷髅方案未要求组织协同与 Retreat；当前未建立 TeamBlackboard 角色/目标情报。村庄移动与海龟蛋 Goal 在无目标时由原版运行，在有攻击目标时被更高优先级攻击/长矛 Goal 阻塞，故没有单独接入 Brain 驱动。

## 8. 游戏内测试反馈（2026-12-18）

| 项目 | 内容 |
| --- | --- |
| 反馈 | 僵尸在玩家切换到创造模式后仍保持仇恨。 |
| 源码核对 | 创造/旁观玩家不满足 `canBeSeenAsEnemy()`，运行中的 `TargetGoal` 会因此停止并调用 `setTarget(null)`；但目标也可能来自 Brain 快照恢复、`HurtByTargetGoal.alertOthers` 或增援的直接 `setTarget`，在没有运行中 `TargetGoal` 时不会自动清空；此前的 Brain 释放路径本身也不清目标。 |
| 处理 | `ActivationEngine` 在每 tick 的候选扫描与 Brain 释放路径中检查当前目标，若为创造/旁观玩家则调用 `setTarget(null)`。该清理只移除已失效玩家目标，不选择或传播新目标。 |
| 验收 | 生存模式吸引僵尸后切换到创造模式，僵尸应释放 Brain 并清除目标；切回生存模式后由原版目标选择器重新决定是否索敌。 |

## 9. 本轮重构加固

- `SpearUseDriver` 现在只在完整 AI tick 推进；原版 `SpearUseGoal` 未覆盖 `requiresUpdateEveryTick`，此前驱动在半 tick 继续递减蓄力/撤离计时，导致约两倍速。
- `BowAttackDriver` 与 `DrownedTridentDriver` 在目标失效时停止物品使用并清理 aggressive；溺尸三叉戟驱动在没有合法目标时不启动使用物品。
- `AvoidanceDriver.reissueNavigation` 修正为在规避状态有效且路径存在时恢复导航；苦力怕近战被规避抢占后也会重发规避路径。
- 新增 `spear_full_tick_gate` GameTest，覆盖半 tick 不推进长矛蓄力。
