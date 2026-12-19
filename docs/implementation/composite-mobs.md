# 组合怪物实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 原版骑乘/多乘客组合：鸡骑士、蜘蛛骑士、袭击劫掠兽骑手、骆驼尸壳商队、僵尸鹦鹉螺骑兵 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [组合怪物优化方案](../plans/composite/composite-mobs.md)、[怪物 AI 架构](../architecture/mob-ai.md) |
| 状态 | 已编译、构建；开发专用服务器启动冒烟与 RCON 生命周期冒烟通过；GameTest 已覆盖五种组合识别/速度/移动所有权/骆驼激活/鹦鹉螺只读目标、导航吸收、Brain 只读目标视图与 `eraseMemory` 保护、冲刺所有权切换、劫掠兽骑手无目标游走与有目标追击；逐场景人工对照待补 |
| 未改范围 | 僵尸马骑兵、骷髅陷阱骑兵、炽足兽骑手、猪灵骑疣猪兽保持原版；事件另见[事件实现记录](events.md) |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `composite/CompositeControl` | 独立组合控制层：候选登记、原版组合判定、移动所有权、吸收/清理、目标只读上下文、配置关闭与异常回退 |
| `event/MobMindEvents` | 在实体加入/离开、关卡 tick Pre、关卡卸载时驱动组合控制层；组合层在普通 `ActivationEngine` 之后运行 |
| `MobMindConfig` | 新增 `enableCompositeMobs` 主开关，以及 `enableChickenJockey`、`enableSpiderJockey`、`enableRavagerRider`、`enableCamelHuskCaravan`、`enableZombieNautilusJockey`，默认均为 `true` |
| `mixin/MobCompositeControlMixin` | 仅对“当前被吸收移动输出”的骑手，让 `getNavigation()`/`getMoveControl()` 返回其自己的导航与移动控制 |
| `mixin/MoveControlCompositeMixin`、`mixin/LeapAtTargetGoalCompositeMixin`、`mixin/SpiderAttackGoalCompositeMixin` | 鸡骑士的速度来源、蜘蛛自己的扑击与近战入场检查 |
| `mixin/CamelCompositeMixin` | 骆驼尸壳商队被 Mob 骑手控制期间跳过原生 `Camel.customServerAiStep` 的 Brain tick |
| `mixin/BrainCompositeMixin` | 僵尸鹦鹉螺的只读 `ATTACK_TARGET` 视图、非冲刺 Behavior 抑制与目标记忆擦除保护 |
| `mixin/ChargeAttackCompositeMixin` | 在 `ChargeAttack.start`/`stop` 边界切换僵尸鹦鹉螺与溺尸的移动所有权 |
| `mixin/TargetGoalCompositeMixin` | 吸收骑手的目标可达性检查仍从坐骑探测，避免改变原版 `targetSelector` 的可达性判断 |
| `mixin/EntityCompositeMixin` | 仅活跃的劫掠兽骑手组合让坐骑自己的移动 Goal 不再被通用的 `hasControllingPassenger()` 检查阻止 |

本轮**没有新增访问转换器**，也没有新增 NBT、网络包或客户端代码。既有 AT `Mob.moveControl` 继续只供移动叠加基座使用；其余状态全部通过公开 API 与上述窄 Mixin 读取。

## 2. 原版组合识别与边界

- 每个关卡只登记五种可作为组合坐骑的实体：`chicken`、`spider`、`ravager`、`camel_husk`、`zombie_nautilus`。候选只来自服务端 `EntityJoinLevelEvent`；骑手不是候选，活跃状态按坐骑维护。
- 组合只在实体完整 AI tick 边界激活；激活前普通 `ActivationEngine` 已按 `isPassenger()`/`isVehicle()` 释放骑手的普通 Brain 档案，因此同一实体不同时运行普通档案与组合控制层。
- 识别只接受方案列出的原版结构，并使用 NeoForge 已持久化的 `Mob.getSpawnType()` 排除常规命令生成（`COMMAND` 不启用）：

| 组合 | 结构条件 | 出生原因条件 |
| --- | --- | --- |
| 鸡骑士 | `chicken.isChickenJockey()`，唯一乘客为婴儿 `Zombie` 类，且该乘客为控制乘客 | 鸡与骑手均为非空、非 `COMMAND` |
| 蜘蛛骑士 | 唯一乘客为 `skeleton`（精确类型），且其为控制乘客 | 蜘蛛与骷髅出生原因相同且均非 `COMMAND`（原版 `Spider.finalizeSpawn` 用蜘蛛的出生原因创建骷髅） |
| 劫掠兽骑手 | 唯一乘客为 `pillager`/`evoker`/`vindicator`，且其为控制乘客 | 劫掠兽与骑手均为 `EVENT`（原版 `Raid.spawnGroup`） |
| 骆驼尸壳商队 | 乘客为 `[husk]`、`[husk, parched]` 或前座离开后的 `[parched]`，且第一乘客为控制乘客 | 骆驼尸壳、所有乘客均为 `NATURAL` |
| 僵尸鹦鹉螺骑兵 | 唯一乘客为 `drowned`（精确类型），且其为控制乘客 | 鹦鹉螺与溺尸出生原因相同，且为 `NATURAL` 或 `STRUCTURE` |

- 多乘客只按当前原版顺序接受；额外玩家、命令骑乘、整合包自定义组合或类型不匹配不会启用组合修复。其余原版组合（僵尸马、骷髅陷阱、炽足兽、猪灵骑疣猪兽）没有代码路径。
- 状态不按玩家距离分层，也不使用隐藏实体标记；它只随服务端实体 tick 的原版关系存在。

## 3. 各组合修复

### 3.1 鸡骑士

- 骑手仍是移动所有者，鸡自己的 GoalSelector 仍按原版被 `Mob.updateControlFlags` 禁用。
- `MoveControlCompositeMixin` 只替换 `MoveControl.tick` 中三处 `getAttributeValue(Attributes.MOVEMENT_SPEED)` 的有效值来源：鸡骑士使用控制乘客（婴儿僵尸类）当前的 `MOVEMENT_SPEED`；其他实体和属性读取完全不变。
- 不修改鸡或骑手的属性实例；`IsChickenJockey`、不下蛋、10 经验、生成概率、骑手攻击/装备/使用物品不变。

### 3.2 蜘蛛骑士

- 移动权归蜘蛛。组合控制层每 tick 在实体 AI 前重新启用蜘蛛的 `MOVE`/`LOOK`/`JUMP` Flag，覆盖 `Mob.updateControlFlags` 对 Mob 控制乘客的禁用；`Mob.tick` 每 5 tick 的再次禁用会在下一个 AI tick 前被重新覆盖。
- `SpiderAttackGoalCompositeMixin` 在 `Spider$SpiderAttackGoal.canUse` 中把 `isVehicle()` 检查限制为仅原版组合放行；`LeapAtTargetGoalCompositeMixin` 同理放行原版组合的 `hasControllingPassenger()` 检查。蜘蛛亮度规则、困难随机药水、目标选择与 `SpiderAttackGoal.canContinueToUse` 的明亮随机清目标未改。
- 骷髅骑手通过 `MobCompositeControlMixin` 使用自己的导航与 `MoveControl`。其弓、瞄准、装填、装备与物品使用 Goal 照常运行，移动请求不再到蜘蛛；`RangedBowAttackGoal` 中对坐骑的 `lookAt` 未改，保留骑手瞄准。
- 释放时停止骑手自己的导航与移动控制、清空蜘蛛移动意图，并按 `Mob.updateControlFlags` 的规则恢复蜘蛛 Flag；骷髅死亡/下车后蜘蛛恢复原版，蜘蛛死亡后骷髅恢复自身 AI。

### 3.3 袭击劫掠兽骑手

- 移动权归劫掠兽，保留 `Ravager.updateControlFlags` 的 `RAIDERS` 例外与其自己的近战/咆哮/眩晕/踩踏 Goal。
- 掠夺者、唤魔者、卫道士骑手通过同一 `Mob.getNavigation()`/`getMoveControl()` 吸收获得自己的控制实例；弩装填/发射、法术施放、卫道士近战、瞄准/视线、装备与药水使用继续原版运行，且不再停止或拖慢劫掠兽。
- 原版 `RandomStrollGoal`、`PathfindToRaidGoal` 与 `StrollThroughVillageGoal` 还额外检查 `hasControllingPassenger()`，会在有骑手时阻止坐骑自己的游走/袭击调动 Goal。`EntityCompositeMixin` 仅对活跃的劫掠兽骑手组合返回 `false`，让移动权归坐骑时这些 Goal 仍能运行；不改变上车/下车、控制乘客与 Flag 规则。创造模式下没有战斗目标时，劫掠兽因此仍会按原版游走/前往袭击目标，而不是站在原地。
- 不修改袭击波次、队长、旗帜、骑手生成条件或劫掠兽的属性/伤害。

### 3.4 骆驼尸壳商队

- 前座骑手（尸壳，前座离开后为干枯者）拥有常态移动，沿用原版骑手对坐骑导航的委托；第二乘客（干枯者）被吸收移动输出但仍可射箭与瞄准。
- 组合激活时停止骆驼 Brain 当前运行的 Behavior，随后 `CamelCompositeMixin` 跳过 `Camel.customServerAiStep`，因此 `CamelAi` 的游走、跟随、随机坐下、目标与活动更新不再与骑手导航竞争；`Camel` 的交互、受伤、摔落/冲刺物理、鞍/拴绳规则与被动行为保持原版。
- 前座尸壳离开后，干枯者成为控制乘客，控制层把移动权交还给它并清理旧骑手意图；所有骑手离开后释放，骆驼 Brain 在下一 tick 恢复原版。

### 3.5 僵尸鹦鹉螺骑兵

- 常态移动权归溺尸。组合激活时保留 `ChargeAttack` 与 `CountDownCooldownTicks`，停止并随后抑制其余原生 Brain Behavior（游走、跟随、诱惑、`StartAttacking`、`MoveToTargetSink`、`LookAtTargetSink` 等），防止非冲刺移动和自身目标选择。
- `BrainCompositeMixin` 仅对当前活跃的僵尸鹦鹉螺 Brain 重定向 `ATTACK_TARGET` 的**读取**：
  - `getMemory(ATTACK_TARGET)` 返回骑手当前已有且仍合法的目标；无目标时返回空；
  - `checkMemory(ATTACK_TARGET, ...)` 按“骑手目标是否存在”回答活动条件与 Behavior 前置条件；
  - `eraseMemory(ATTACK_TARGET)` 在组合期间被保护，避免 `ChargeAttack.stop()` 擦除坐骑原有目标记忆。
  - 不调用 `setTarget`，不写 `ATTACK_TARGET`/`ANGRY_AT`，不向其他实体传播；目标死亡、移除、跨维度或变成创造/旁观玩家时立即不再提供。
- 原版 `ChargeAttack` 的 80 tick 冷却、0.5 速度、2.0 击退、12/11 格限制、伤害、音效与临时接管均未改。`ChargeAttackCompositeMixin` 在 start/stop 时通知控制层：
  - 冲刺开始后，骑手成为被吸收者，鹦鹉螺临时拥有移动权；骑手的导航/MoveControl 输出不再作用于鹦鹉螺；
  - 冲刺结束或停止后，骑手重新成为移动所有者；不保存旧路径，由骑手 Goal 重新请求。
- 骑手死亡、下车、组合关闭或异常时移除 Brain 读取映射，恢复原版目标选择与原生 Brain 行为。

## 4. 生命周期与回退

- 激活在完整 AI tick 边界；释放、骑手变化、死亡、移除、关卡卸载和配置关闭在下一次 Pre 或事件路径清理。活跃状态每 tick 校验坐骑存活、关卡、配置和原版组合结构。
- 移动所有权变化时清空坐骑导航与 MoveControl；被吸收骑手加入/移除时清空其自己的导航与 MoveControl，不保存路径、不恢复目标。`onMobLeave` 对坐骑或骑手离开都立即释放相关状态。
- 配置关闭（全局或单组合）后 `releaseAll` 清空活跃状态和吸收集合，回到原版；异常在 `onLevelTick` 中记录日志并释放该坐骑，不遗留吸收或 Brain 映射。
- 所有集合为服务端主线程的 `IdentityHashMap`/Identity Set；关卡卸载清理，客户端不注册状态。

## 5. Mixin 与 Hook 登记

| Hook | 作用 | 不承担 |
| --- | --- | --- |
| `Mob.getNavigation` / `Mob.getMoveControl` HEAD | 仅对被吸收骑手返回其自己的控制实例 | 不替换坐骑导航、不改控制乘客判定、不改攻击 Goal |
| `TargetGoal.canReach` Redirect | 被吸收骑手的目标可达性探测继续使用坐骑导航 | 只计算检查路径，不提交移动、不改目标选择规则 |
| `MoveControl.tick` 三处 `getAttributeValue` Redirect | 仅鸡骑士读取骑手的有效移动速度 | 不写属性、不改玩家骑乘速度 |
| `LeapAtTargetGoal.canUse` Redirect | 仅原版蜘蛛骑士放行 `hasControllingPassenger()` 检查 | 不改跳跃概率、冲量或作用对象 |
| `Spider$SpiderAttackGoal.canUse` Redirect | 仅原版蜘蛛骑士放行 `isVehicle()` 检查 | 不改近战伤害/间隔、亮度规则或目标选择 |
| `Camel.customServerAiStep` HEAD | 商队组合期间跳过原生 Brain tick | 不替换 Brain、不改活动/记忆、不改 Camel 被动回调 |
| `Brain.getMemory` / `checkMemory` / `eraseMemory` HEAD | 仅活跃僵尸鹦鹉螺的 `ATTACK_TARGET` 读取视图与擦除保护 | 不写目标记忆、不读骑手以外的目标来源 |
| `Brain.startEachNonRunningBehavior` / `tickEachRunningBehavior` Redirect | 活跃僵尸鹦鹉螺只允许 `ChargeAttack` 与 `CountDownCooldownTicks` | 不替换 Activity/Behavior，不停止冲刺或冷却 |
| `ChargeAttack.start` / `stop` HEAD | 通知控制层临时切换鹦鹉螺与骑手移动所有权 | 不改冲刺参数、伤害、冷却或目标 |
| `Entity.hasControllingPassenger` HEAD | 仅活跃的劫掠兽骑手组合让坐骑自己的 `RandomStrollGoal`/`PathfindToRaidGoal`/`StrollThroughVillageGoal` 通过检查 | 不改变真实控制乘客、上下车、控制权或 Flag 规则 |

## 6. 配置与验证

新增配置均位于 `config/mobmind-server.toml`，默认值为 `true`：`enableCompositeMobs`、`enableChickenJockey`、`enableSpiderJockey`、`enableRavagerRider`、`enableCamelHuskCaravan`、`enableZombieNautilusJockey`。关闭主开关或任一组合开关后，该组合在下一 tick 释放回原版；普通 `enableTacticalBrains` 开关不影响组合控制层。

已执行：

- `.\gradlew compileJava`：通过。
- `.\gradlew build`：通过，产物 `build/libs/mobmind-1.0.0.jar`。
- 开发专用服务器启动冒烟：`Done (1.501s)`，`mobmind.mixins.json (19)` 全部准备/应用，新增配置写入并加载，日志无 Mixin、AT、枚举或 MobMind 异常。
- RCON 生命周期冒烟：在强制加载区块中用 `neoforge:spawn_type` NBT 生成五种组合结构，调试日志确认 `SPIDER_JOCKEY`、`CHICKEN_JOCKEY`、`RAVAGER_RIDER`、`CAMEL_HUSK_CARAVAN`、`ZOMBIE_NAUTILUS_JOCKEY` 全部激活；杀死各自骑手后五种组合全部释放，其中骆驼尸壳商队在尸壳死亡移除后以干枯者为控制乘客重新激活。日志无组合激活/协调失败异常。该测试只验证状态识别与生命周期，不验证攻击/速度/冲刺手感。
- 劫掠兽骑手移动修复：用户在使用创造模式测试袭击时反馈骑手组合原地不动；定位到坐骑自己的 `RandomStrollGoal`/`PathfindToRaidGoal`/`StrollThroughVillageGoal` 仍被 `hasControllingPassenger()` 阻止，而无战斗目标时骑手移动输出又被吸收。新增 `EntityCompositeMixin` 后，活跃劫掠兽骑手组合的坐骑无目标会随机游走、有目标会追击；`runGameTestServer` 54 个用例全部通过（新增 `composite_ravager_rider_moves`，覆盖无目标游走与目标追击），`gradlew build` 通过。

尚未完成：

- 自动化已覆盖：鸡骑士有效速度来源、蜘蛛/劫掠兽骑手的 `absorbsMovement`、骆驼商队激活与双乘客保持、僵尸鹦鹉螺只读骑手目标、`Mob.getNavigation()` 吸收、`Brain.getMemory(ATTACK_TARGET)` 只读视图、`eraseMemory` 保护、冲刺开始/结束的所有权切换、释放后 `ATTACK_TARGET` 实际记忆仍为空、劫掠兽骑手无目标时随机游走与有目标时追击（创造模式下无战斗目标不再站桩）。
- 逐场景人工对照仍缺：鸡骑士与同条件婴儿僵尸移动手感；蜘蛛近战/扑击与骷髅射击同时工作且亮度清目标保持；劫掠兽骑手装填/施法/近战不停止冲锋；骆驼商队不移除前座时不再自行游走、前座离开后干枯者接管；僵尸鹦鹉螺在骑手有目标时冲刺命中并在冲刺结束后交还移动；所有组合的骑手/坐骑死亡、下车、换维度、区块卸载、配置关闭后无残留。RCON 冒烟已覆盖骑手死亡释放与骆驼前座交接的状态层，但未覆盖移动/攻击手感与配置热关闭。
- 组合识别读取 `Mob.getSpawnType()`；常规命令生成（`COMMAND`）或缺少可用出生原因的旧存档组合不启用。该判定无法识别所有外部构造：若命令/整合包显式写入与原版一致的 `neoforge:spawn_type`，或对已自然生成的同类型实体再次执行 `/ride`，仍可能被视为原版组合；本次 RCON 冒烟即通过写入 NBT 构造。方案“自定义组合不套用”受原版没有组合来源隐藏标记的限制，不能视为严格的数据包级隔离。

## 本轮重构加固

- `CompositeControl` 候选只在实体加入时已是载具，或收到 `EntityMountEvent` 时登记；不再把所有已加载的鸡、蜘蛛、骆驼尸壳和僵尸鹦鹉螺加入每 tick 扫描。
- 组合类型识别拆到 `CompositeClassifier`；`CompositeControl` 只保留生命周期、移动所有权与兼容钩子。
- 组合激活、移动所有权、骑手吸收与原版 Brain 只读替换逻辑保持不变。
