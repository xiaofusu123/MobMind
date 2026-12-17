# 末影龙优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | Boss |
| 范围 | `ender_dragon`（`EntityType.ENDER_DRAGON`，末影龙；类 `EnderDragon`） |
| 维度 | 末地（`EndDragonFight`） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 17 节） |
| 相关文档 | [凋灵](wither.md)、[组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

末影龙是**阶段机 + 直接飞行物理 + 多部位 + 终局战斗**的首领：没有 GoalSelector 行为，也没有使用 `targetSelector`；AI 由 `EnderDragonPhaseManager` 在 `aiStep` 中直接驱动，飞行目标来自阶段实例，路径使用自身 24 节点环形图，而不是 `PathNavigation`。它还与 `EndDragonFight`、末影水晶、死亡流程和出路/龙蛋进度深度耦合。**本方案补齐 Boss 覆盖，决定：保持原版，不建立 Brain 档案，不套用 GoalSelector 接管，也不新增 Boss 适配器，不做 AI 优化。**

- 不改变 11 个阶段的转换条件、时长、飞行速度、转向与高度；不改变 24 节点环形图、飞行物理、部位与本体的伤害/击退规则。
- 不改变末影水晶回血、摧毁水晶的伤害与阶段反应、坐姿阶段受伤累计起飞、死亡流程、经验、Bossbar 与 `EndDragonFight` 进度。
- 不新增目标、警报或目标传播；不创建队伍、角色、共享目标；不把末影龙作为团队/角色/首领关系的来源。
- 不注册 MobMind 档案、上下文 Provider、路径请求、移动包装或任何 Boss 专用适配器。

## 2. 原版机制与约束（源码核对）

### 2.1 实体、调度与多部位

- `EnderDragon extends Mob implements Enemy`；`createAttributes()` 只有生命 200 与 `CAMERA_DISTANCE 16`；不注册 Goal（`registerGoals` 未覆盖，`targetSelector` 也不参与其 AI），`getTarget()` 不被阶段机使用。
- 构造时 `noPhysics = true`，建立 8 个 `EnderDragonPart`：`head`（1×1）、`neck`（3×3）、`body`（5×3）、`tail1/2/3`（2×2）、`wing1/2`（4×2）。本体 `isPickable` 为 false；`canRide`、`canUsePortal`、`addEffect` 为 false；`checkDespawn` 为空；`sanitizeScale` 恒为 1.0；`getSoundSource()` 为 `HOSTILE`；`canAttack(LivingEntity)` 等价于 `canBeSeenAsEnemy()`。
- 构造与 `setId`（Forge MC-158205）把 `id + 1 .. id + 8` 分配给 8 个部位，保证客户端命中与同步使用相邻网络 id。
- `DATA_PHASE` 同步阶段 id；`DragonPhase` 与 `DragonDeathTime` 写入 NBT。`dragonFight` 在 `aiStep` 中按 UUID 从 `ServerLevel.getDragonFight()` 绑定；`fightOrigin` 由战斗或生成流程设置，阶段机用它定位 `EndPodiumFeature` 与高度图。
- `aiStep`：`checkCrystals` → 计算扇翅 → 若未死亡且非 noAI，则记录 `flightHistory`、调用当前阶段 `doServerTick(ServerLevel)`；若 tick 中切换了阶段，本 tick 会再调用一次新阶段的 `doServerTick`；然后按阶段 `getFlyTargetLocation()`、`getFlySpeed()`、`getTurnSpeed()` 写入速度与朝向；之后执行部位定位、翅膀击退/头颈伤害、`checkWalls`、`dragonFight.updateDragon(this)`。客户端只做阶段客户端 tick 与音效/粒子。

### 2.2 阶段机（`EnderDragonPhaseManager`）

`EnderDragonPhase` 按定义顺序共 11 个阶段；`EnderDragonPhaseManager` 为每个阶段缓存实例，切换时调用旧实例 `end()`、写入 `DATA_PHASE`、调用新实例 `begin()`；初始阶段（`defineSynchedData` 与构造）为 `HOVERING`。`DYING` 不会被 `hurt` 再次伤害。

| 阶段 | 原版行为与关键数值 | 退出/切换 |
| --- | --- | --- |
| `HOLDING_PATTERN` | 按 24 节点环形图选目标点；当目标点缺失、距离平方小于 100 或大于 22500，或发生水平/垂直碰撞时重新选点；路径完成时以 `random.nextInt(crystalsAlive + 3) == 0` 进入降落；否则以玩家到基座距离与水晶数计算概率进入扫射；其余继续环行（每次选新路径 1/8 概率翻转顺/逆时针） | `LANDING_APPROACH`、`STRAFE_PLAYER` 或继续环行 |
| `STRAFE_PLAYER` | `setTarget(Player)` 后按目标位置规划路径；与目标距离平方小于 4096（64 格）且有视线时 `fireballCharge++`，无视线/超距时递减；charge ≥ 5 且与目标夹角小于 10° 时从头部前方发射 `DragonFireball` 并切回环行；目标为空时记录警告并切回环行 | 发射后 `HOLDING_PATTERN` |
| `LANDING_APPROACH` | 向基座附近的节点规划路径（有玩家时按玩家方向选点，否则固定 (40, 基座高度, 0)），路径完成后降落 | `LANDING` |
| `LANDING` | 目标为基座上方高度图位置；距离平方小于 1.0 时重置火焰计数并进入扫描；`getFlySpeed()` 为 1.5 | `SITTING_SCANNING` |
| `TAKEOFF` | 从基座起飞，路径完成后若距基座大于 10 格则回到环行 | `HOLDING_PATTERN` |
| `SITTING_FLAMING` | 持续 200 tick；第 10 tick 在头部前方 2.5 格处生成 `AreaEffectCloud`（半径 5、持续 200、`INSTANT_DAMAGE`、药水时长缩放 0.25、龙息粒子）；每次 `begin` 增加 `flameCount`；`end` 丢弃龙息云；结束时 `flameCount >= 4` 则起飞，否则扫描 | `TAKEOFF` 或 `SITTING_SCANNING` |
| `SITTING_SCANNING` | 寻找 20 格内且 Y 差绝对值不大于 10 的最近玩家；找到且 `scanningTime > 25` 进入攻击，否则转动身体对准；找不到且 `scanningTime >= 100` 时，在 150 格内找最近玩家，先切起飞再切 `CHARGING_PLAYER` 并设置该玩家位置；找不到则直接起飞 | `SITTING_ATTACKING`、`TAKEOFF`、`CHARGING_PLAYER` |
| `SITTING_ATTACKING` | 咆哮 40 tick 后进入喷火 | `SITTING_FLAMING` |
| `CHARGING_PLAYER` | 以 `getFlySpeed() = 3.0` 冲向保存的目标位置；当距离小于 100、超过 22500 或发生水平/垂直碰撞后 `timeSinceCharge` 递增，超过 0 且达到 10 tick 后回到环行；没有目标时警告并退出 | `HOLDING_PATTERN` |
| `DYING` | 飞行速度 3.0；以基座顶部为飞行目标；服务器 tick 按目标距离与碰撞把生命设为 1 或 0；死亡粒子、经验与移除由 `tickDeath` 推进 | 由 `tickDeath` 在 200 tick 后移除 |
| `HOVERING` | 初始阶段；目标点为当前位置，`isSitting()` 为 true，飞行速度 1.0；没有主动阶段切换 | 由受伤累计或原版战斗流程切换 |

- 阶段机还处理 `onHurt`、`onCrystalDestroyed`、`getFlyTargetLocation`、`getFlySpeed`、`getTurnSpeed`、`isSitting` 等回调；`AbstractDragonSittingPhase` 的 `isSitting()` 为 true，并对箭矢/风弹这类直接实体先点燃 1 秒、返回 0 伤害。
- 阶段时长与门槛没有外露配置：20 格/10 格 Y 差扫描、25/100 tick 扫描计数、150 格充能目标、40 tick 咆哮、200 tick 喷火、2.5 格云前移、4 次喷火、10 tick 充能恢复、64 格/5 次蓄力/10° 射击、100/22500 距离平方与 10 格起飞判定均保持原版常量。

### 2.3 飞行、环图、部位与伤害

- **环图**：24 个节点中 0–11 半径 60（高度：高度图 + 5）、12–19 半径 40（+15）、20–23 半径 20（+5）；节点邻接用 24 位掩码保存，`findPath` 在 24 节点上做带 `BinaryHeap` 的 A*，返回 `Path` 供阶段推进节点；`findClosestNode` 在存活水晶为 0 或没有 dragonFight 时只从 12–23 节点选择。此路径只用于产生下一个飞行目标点，不交给 `PathNavigation`。
- **飞行**：阶段 `getFlyTargetLocation` 给出目标；`aiStep` 直接修改 `deltaMovement`、`moveRelative(0.06F * ...)`、`move(MoverType.SELF, ...)`；`inWall` 时速度乘 0.8，否则用原速度；水平与垂直阻尼及转向由阶段速度/转向系数决定，`noPhysics = true`。
- **部位**：头/颈/身体/尾/翅位置由 `flightHistory` 的历史样本与当前朝向计算；`tickPart` 只设置部位位置。`hurtTime == 0` 时，翅膀范围（外扩 4/2/4、下移 2）内实体被推挤并在未坐姿且 2 tick 内未被击过时受到 5 伤害；头/颈外扩 1 格内实体受到 10 伤害。
- **撞墙**：`checkWalls` 检查头/颈/身体碰撞箱，移除非空气、非 `DRAGON_TRANSPARENT`、非 `DRAGON_IMMUNE` 且 NeoForge `canEntityDestroy` 允许的方块，其余保留并设置 `inWall`；破坏方块触发事件 2008。
- **受伤**（`hurt(ServerLevel, EnderDragonPart, DamageSource, float)`）：`DYING` 阶段返回 false；先调用阶段 `onHurt`；非头部部位伤害变为 `amount / 4 + min(amount, 1.0)`；结果小于 0.01 返回 false；只有来源实体为玩家或伤害带 `ALWAYS_HURTS_ENDER_DRAGONS` 时真正扣血，其他来源返回 true 但不改生命。致命伤害且不在坐姿阶段时把生命设为 1 并进入 `DYING`；坐姿阶段累计 `sittingDamageReceived`，超过最大生命的 25% 时清零并进入 `TAKEOFF`。`hurtServer` 以本体部位转发。
- **水晶**：`checkCrystals` 每 tick 以 1/10 概率在 32 格内重新找最近水晶；存在且未移除时，每 10 tick（`tickCount % 10 == 0` 且未满血）回复 1 点生命。最近水晶被摧毁时对龙造成 10 点爆炸伤害，并调用当前阶段 `onCrystalDestroyed`（环行阶段会对可攻击玩家发起扫射）。
- **死亡与经验**：`kill` 移除实体并通知战斗；`tickDeath` 在 1–200 tick 播放粒子与上升位移；首次击杀经验基数为 12000，否则 500，在 `dragonDeathTime > 150` 每 5 tick 发放 8%（`floor(i * 0.08)`）、在 200 tick 发放 20%，并受 `MOB_DROPS` 与 NeoForge 经验事件影响；200 tick 时 `dragonFight.setDragonKilled(this)` 并移除，`unlimitedLastHurtByPlayer` 保留经验归属。
- **战斗集成**：`dragonFight.updateDragon(this)` 在 `aiStep` 与 `tickDeath` 中刷新战斗状态；`setDragonFight`、`setFightOrigin`、`getFightOrigin`、`onCrystalDestroyed` 与 `setDragonKilled` 共同维护终局流程。末影龙不是 `Raider`，没有 owner/队伍/袭击关系；末影水晶也不是队伍成员。

## 3. 不优化范围与理由

- **范围**：`ender_dragon` 的全部行为保持原版，包括阶段机、飞行物理、24 节点环图、部位伤害/击退、撞墙破坏、末影水晶、死亡经验、Bossbar 与 `EndDragonFight`。
- **理由**：
  - 末影龙没有 GoalSelector 行为、没有使用目标选择器；`TacticalBrain` 需要的宿主 Goal/Flag 接管没有落点。要接管只能替换 `EnderDragonPhaseManager` 或 `aiStep` 的阶段调度，等同于重写 Boss。
  - 阶段转换由水晶数量、玩家位置、目标距离、碰撞、固定 tick 阈值共同决定；任何优化都会改变战斗节奏与难度，属于改 Boss 机制。
  - 移动是直接速度物理与私有的 24 节点 A* 环图，不是 `PathNavigation`；`PathService` 无法在不重写飞行、部位定位与碰撞判定的前提下接入。
  - 多部位伤害、坐姿累计伤害起飞、水晶回血、死亡经验与 `EndDragonFight` 进度耦合在 `aiStep`/`hurt`/`tickDeath`/`onCrystalDestroyed` 回调；接入会直接承担终局与存档一致性风险，收益不足。
  - 末影龙是终局 Boss，不进入 MobMind 的首领识别、团队、角色或事件 Provider 层；也不能据其血量/名称/阶段推断其他实体关系。
- 不启用 Boids、Retreat、队伍、角色、共享目标或新目标传播；不建立 Provider、Profile 或任何 Boss 适配器。
- 多部位 Boss 不按 [组合怪物](../composite/composite-mobs.md) 的骑乘/载客组合处理。

## 4. 保留项

- 阶段：`HOLDING_PATTERN`、`STRAFE_PLAYER`、`LANDING_APPROACH`、`LANDING`、`TAKEOFF`、`SITTING_FLAMING`、`SITTING_SCANNING`、`SITTING_ATTACKING`、`CHARGING_PLAYER`、`DYING`、`HOVERING` 及其全部数值、转换、`begin/end` 与 `DATA_PHASE` 同步。
- 环行/扫射/降落的节点选择、1/8 顺时针翻转、`crystalsAlive + 3` 降落概率、扫射距离 64 格与 5 次蓄力/10° 射击、`DragonFireball` 发射位置与方向。
- 降落/起飞/扫描/喷火/充能/死亡的 tick 计时；扫描 20 格与 Y 差 10、25/100 tick、150 格充能目标、40 tick 咆哮、200 tick 喷火、2.5 格云前移、4 次喷火、10 tick 充能恢复、10 格起飞；`LANDING` 的 1.5 速度、`CHARGING_PLAYER`/`DYING` 的 3.0 速度、`HOVERING` 的 1.0 速度。
- `AreaEffectCloud` 半径 5、200 tick、`INSTANT_DAMAGE`、药水时长缩放 0.25 与龙息粒子；`end()` 丢弃龙息云、`resetFlameCount()`。
- 24 节点环图、邻接掩码、`findPath` 的 A* 与 `findClosestNode` 的水晶条件；直接速度物理、`0.06F` 加速、`inWall` 减震、阻尼、`flightHistory` 与部位定位。
- 部位伤害折减（非头 `/4 + min(amount, 1.0)`、小于 0.01 无效）、玩家/`ALWAYS_HURTS_ENDER_DRAGONS` 限制、坐姿累计 25% 起飞、`DYING` 免伤、翅膀 5 伤害/推挤、头颈 10 伤害、`hurtTime` 条件。
- `checkWalls` 的 `DRAGON_TRANSPARENT`/`DRAGON_IMMUNE`/NeoForge 破坏事件与事件 2008；末影水晶 32 格搜索、每 10 tick 回 1、最近水晶被毁 10 伤害与阶段回调。
- 死亡：`tickDeath` 的粒子、上升、经验 12000/500 与 8%/20% 发放、`MOB_DROPS`、200 tick 移除、`dragonFight.setDragonKilled`、`kill` 与 `updateDragon`。
- 属性：生命 200、`CAMERA_DISTANCE 16`、8 个部位 id 分配；`noPhysics`、不可拾取、不能骑乘/传送门、无状态效果、不自然消失；`canAttack` 的 `canBeSeenAsEnemy`。
- 原版目标与阶段行为；无新增目标、警报或传播。

## 5. 禁止项

- 不建立 Brain 档案，不注册 Profile/Provider，不套用 `TacticalBrain`、宿主 Goal 或 MOVE/LOOK/JUMP Flag 接管，也不新增 Boss 专用适配器。
- 不替换、包装、重排或改写 `EnderDragonPhaseManager`、任何阶段实例、`aiStep`、`hurt`、`hurtServer`、`checkWalls`、`tickDeath`、`onCrystalDestroyed`、`kill`；不复制阶段逻辑到 MobMind。
- 不修改 11 个阶段的转换条件、计时、距离/格数/角度阈值、飞行速度、转向、飞行物理、阻尼、`getFlyTargetLocation` 与阶段 `onHurt`/`isSitting`。
- 不修改 24 节点环图、邻接掩码、`findPath`、`findClosestNode`、`flightHistory` 或任何部位定位/伤害/击退公式。
- 不修改末影水晶 32 格搜索、每 10 tick 回血 1、最近水晶被毁 10 伤害、水晶阶段的点燃/免疫与扫射回调。
- 不修改生命 200、`CAMERA_DISTANCE 16`、经验、Bossbar、死亡计时/粒子/经验、`EndDragonFight` 的进度、水晶、出去传送门/龙蛋/重生流程。
- 不修改 `DragonFireball`、龙息云半径/时长/伤害、`AreaEffectCloud` 的 `INSTANT_DAMAGE` 与 0.25 时长缩放；不新增攻击、阶段或飞行目标。
- 不新增目标、警报或目标传播；不创建队伍、角色或共享目标；不把末影龙纳入 MobMind 的首领/团队/角色/事件 Provider 层，也不按血量/名称/外观推断其关系。
- 不把 8 个部位当成独立实体或骑乘组合；不把末影龙塞进普通种族档案或组合控制层。

## 6. 验收

- 不注册末影龙档案；不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复、路径请求、Provider 或任何适配器。
- 阶段：11 个阶段的初始/切换、`begin/end`、`DATA_PHASE` 同步与 `DragonPhase`/`DragonDeathTime` 读档一致；环行降落概率 `crystalsAlive + 3`、1/8 翻转、扫射 64 格/5 次/10°、降落 1.0 距离、扫描 20 格与 Y 差 10、25/100 tick、150 格充能、40 tick 咆哮、200 tick 喷火、4 次喷火、10 tick 充能恢复、10 格起飞与 `getFlySpeed` 1.5/3.0/1.0 全部同原版。
- 飞行与环图：24 节点坐标/邻接、水晶存活与否的节点范围、`findPath`/`findClosestNode`、速度/转向/阻尼、`inWall`、`flightHistory` 与部位位置同原版。
- 部位与伤害：头/颈/身体/尾/翅 id 与位置；非头伤害 `/4 + min(amount, 1.0)`；玩家/`ALWAYS_HURTS_ENDER_DRAGONS` 限制；坐姿累计 25% 起飞；`DYING` 免伤；翅膀 5 伤害/推挤与头颈 10 伤害；坐姿阶段箭矢/风弹点燃且不受伤害。
- 末影水晶：32 格搜索、每 10 tick 回 1、最近水晶摧毁 10 伤害、阶段回调；撞墙：`DRAGON_TRANSPARENT`/`DRAGON_IMMUNE`/NeoForge 破坏事件与事件 2008。
- 死亡与终局：`kill`、`tickDeath` 的粒子/上升/经验 12000/500 与 8%/20%/`MOB_DROPS`/200 tick 移除、`dragonFight.setDragonKilled`、Bossbar 与 `EndDragonFight` 进度同原版；`unlimitedLastHurtByPlayer` 经验归属一致。
- 不出现队伍、角色、共享目标、目标传播、Provider 状态或 MobMind 残留；不改变 `EndDragonFight`、末影水晶、出去传送门/龙蛋/重生或进度。

## 7. 参考

- 源码：`net.minecraft.world.entity.boss.enderdragon.EnderDragon`、`EnderDragonPart`、`EndCrystal`、`DragonFlightHistory`、`net.minecraft.world.entity.boss.enderdragon.phases`（`EnderDragonPhaseManager`、`EnderDragonPhase`、`DragonPhaseInstance`、`AbstractDragonPhaseInstance`、`AbstractDragonSittingPhase`、`DragonHoldingPatternPhase`、`DragonStrafePlayerPhase`、`DragonLandingApproachPhase`、`DragonLandingPhase`、`DragonTakeoffPhase`、`DragonSittingFlamingPhase`、`DragonSittingScanningPhase`、`DragonSittingAttackingPhase`、`DragonChargePlayerPhase`、`DragonDeathPhase`、`DragonHoverPhase`）、`net.minecraft.world.level.dimension.end.EndDragonFight`、`DragonFireball`、`AreaEffectCloud`、`EndPodiumFeature`。
- Wiki（交叉核对，行为以源码为准）：[Ender Dragon](https://minecraft.wiki/w/Ender_Dragon)、[End Crystal](https://minecraft.wiki/w/End_Crystal)、[End fight](https://minecraft.wiki/w/End_(dimension)#End_fight)。
