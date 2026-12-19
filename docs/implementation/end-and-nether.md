# 末地与下界首轮实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 末地、下界专项中的单生物 AI 与原生 Brain 适配首轮 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [怪物 AI 架构](../architecture/mob-ai.md)、[末影人](../plans/end/enderman.md)、[烈焰人](../plans/nether/blaze.md)、[恶魂](../plans/nether/ghast.md)、[猪灵](../plans/nether/piglin.md)、[疣猪兽](../plans/nether/hoglin.md) |
| 状态 | 已编译通过并由用户进行首轮游戏内测试；GameTest 已覆盖末影人近战/目标状态恢复、烈焰人 60/6/6/6/100 火球节奏、恶魂飞行与朝向驱动、PathService 退避；完整玩家场景对照与性能测试待补 |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `ai/ActivationEngine` | 候选管理、完整 tick 激活/释放、距离/数量门槛、Flag 守护、目标快照条件恢复、生命周期清理 |
| `ai/BrainHostGoal` | 无 Flag、`requiresUpdateEveryTick()` 为真的宿主 Goal |
| `ai/BrainAgent` | 每实体驱动集合、旧 Goal 清理后的目标恢复、异常回退 |
| `ai/profile/*` | 末影人、烈焰人、恶魂档案及启用/释放条件 |
| `ai/driver/*` | 原版攻击、移动、朝向与浮水机制等价驱动 |
| `nativeai/*` | 猪灵/猪灵蛮兵/疣猪兽/僵尸疣猪兽的只读上下文、可选有界叠加与生命周期 |
| `mixin/MobServerAiStepMixin` | 原生 Brain 叠加的唯一窄 hook：`Mob.serverAiStep` 尾部，`MoveControl` 之后、`travel` 之前 |
| `META-INF/accesstransformer.cfg` | 最小访问放宽；见第 5 节 |

## 2. 接管时序

1. `LevelTickEvent.Pre` 仅在即将到来的 AI tick 为完整 tick 时安排激活/释放。
2. 激活时先快照 `GoalSelector.disabledFlags`、当前目标与“是否有带 MOVE/LOOK/JUMP 的运行中 Goal”。
3. 添加无 Flag 宿主并禁用 MOVE/LOOK/JUMP；完整 tick 的 `goalSelector.tick()` 清理阶段会停止旧 Flag Goal。
4. 宿主 `start()` 在旧 Goal 的 `stop()` 之后运行：仅当当前目标为空、快照目标仍合法且此前确有被停止的控制 Goal 时恢复目标。
5. 每个实体 tick 的 `Pre` 再次禁用 MOVE/LOOK/JUMP，覆盖 `Mob.updateControlFlags()` 每 5 tick 的重设。
6. 释放时停止驱动、移除宿主、清空 Brain 路径、按快照恢复 Flag；若期间发生骑乘/载客关系变化，改用与 `Mob.updateControlFlags()` 等价的当前规则恢复。

驱动启动时按完整原版间隔重新计时，避免利用旧 Goal 丢失的私有冷却提前攻击。

## 3. 末地与下界生物

| 实体 | 路线 | 驱动/保留 |
| --- | --- | --- |
| `ender_man` | GoalSelector 档案 | `FloatDriver`、`EndermanMeleeDriver`；保留目标选择、注视冻结、传送、搬放、白天清目标、水敏感 |
| `blaze` | GoalSelector 档案 | `BlazeAttackDriver`、`BlazeMovementDriver`；保留目标选择、`HurtByTargetGoal.setAlertOthers()`、缓降、高度补偿、火球参数 |
| `ghast` | GoalSelector 档案 | `GhastFlightDriver`、`GhastLookDriver`；保留 `GhastShootFireballGoal`、`GhastMoveControl`、`travelFlying`、反射 |
| `piglin`、`piglin_brute` | NativeBrainAdapter | 只读上下文：目标、Activity、欣赏、打猎、骑乘、愤怒、回避、使用物品、幼年/僵尸化/拴绳 |
| `hoglin`、`zoglin` | NativeBrainAdapter | 只读上下文：目标、Activity、繁殖、PACIFIED、驱避物、回避、猪灵、幼年/僵尸化/拴绳 |
| `shulker`、`endermite` | 保持原版 | 不注册档案，不安装宿主，不禁用 Flag |

### 3.1 停用与保留的 Goal

| 档案 | 会被 Flag 停用的原版 Goal | 保留并继续运行的机制 |
| --- | --- | --- |
| 末影人 | `FloatGoal`、`EndermanFreezeWhenLookedAt`、`MeleeAttackGoal`、`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal` | 目标选择器全部 Goal；`EndermanTakeBlockGoal`/`EndermanLeaveBlockGoal`（无 Flag）；冻结条件成立时释放回原版；`setTarget`、`customServerAiStep`、`hurtServer`、`aiStep` |
| 烈焰人 | `BlazeAttackGoal`、`MoveTowardsRestrictionGoal`、`WaterAvoidingRandomStrollGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal` | 目标选择器；`customServerAiStep` 高度补偿；`aiStep` 缓降；`DATA_FLAGS_ID` 蓄力状态；`doHurtTarget`/`SmallFireball` |
| 恶魂 | `RandomFloatAroundGoal`、`GhastLookGoal` | `GhastShootFireballGoal`（无 Flag）；目标选择器；`GhastMoveControl`、`travelFlying`、`hurtServer`、`isInvulnerableTo` |

末影人额外用 `FloatDriver` 等价补回被停用的 `FloatGoal`（只调用原版 `jumpControl`，不改水域物理）。

### 3.2 激活与释放门槛

- 公共门槛：存活、未被移除、非 noAI、非被拴绳、非骑乘/被骑乘、存在有效目标、目标非创造/旁观玩家、处于激活半径内；释放半径带 25% 滞回。
- 末影人：目标为玩家、距离平方 ≤256 且 `isBeingStaredBy` 时释放；无目标、白天清目标、骑乘/拴绳等同样释放。
- 烈焰人/恶魂：无目标、离开细节层、骑乘/拴绳、配置关闭时释放。
- 原生 Brain：不安装宿主、不禁用 Flag、不替换 Activity/Behavior/Memory/Sensor；只读上下文按细节层维护。

### 3.3 末影人目标状态保留

旧 `MeleeAttackGoal.stop()` 会调用 `setTarget(null)`，清除 `targetChangeTime`、`DATA_CREEPY`、`DATA_STARED_AT` 与 `attacking` 修饰符。恢复目标时：

- 调用原版 `setTarget(target)` 恢复目标身份、`DATA_CREEPY` 与 `attacking` 修饰符；
- 把激活时快照的 `targetChangeTime` 写回，避免重置白天清目标计时；
- 若激活时 `hasBeenStaredAt()` 为真，再调用原版 `setBeingStaredAt()`。

## 4. 原生 Brain 适配器

- 上下文只读 `getTarget()`、`getActiveNonCoreActivity()`、原版记忆与实体状态；不调用 `setMemory`/`eraseMemory`/`setActiveActivity*`/`setTarget`。
- 读上下文：猪灵侧包含 `ADMIRING_ITEM`、`ADMIRING_DISABLED`、`HUNTED_RECENTLY`、`RIDE_TARGET`、`ANGRY_AT`、`UNIVERSAL_ANGER`、`AVOID_TARGET`、`HURT_BY`、可猎杀疣猪兽等；疣猪兽侧包含 `BREED_TARGET`、`PACIFIED`、`NEAREST_REPELLENT`、`AVOID_TARGET`、`NEAREST_VISIBLE_ADULT_PIGLIN`、`ATTACK_TARGET`、`HURT_BY`。
- 有界叠加位于 `Mob.serverAiStep` 尾部：读取最多配置数量的同类近邻，沿水平方向做受限分离；限制速度上限，检查碰撞、液体、火焰与下方支撑，超限或门控失败时不改速度。
- 门控：猪灵在幼年、骑乘/载客、拴绳、僵尸化、使用物品、`ADMIRE_ITEM`/`CELEBRATE`/`AVOID`/`RIDE` 时禁用；疣猪兽在幼年、繁殖、僵尸化、拴绳、骑乘/载客、`AVOID` 时禁用；僵尸疣猪兽按相同个体门槛处理。
- 默认开启有界叠加（`enableNativeMovementOverlay=true`），可用配置关闭；自动门控与事件硬约束测试已覆盖，逐档案游戏内对照仍需补充。

## 5. 访问器与窄 hook 登记

| 名称 | 用途 | 原因 |
| --- | --- | --- |
| `GoalSelector.disabledFlags` | 快照/恢复被 MobMind 触碰的 MOVE/LOOK/JUMP | 公开 API 只能设置，无法读取接管前状态 |
| `Blaze.setCharged` | 攻击驱动复现 `DATA_FLAGS_ID` 蓄力态 | 方法包私有 |
| `EnderMan.targetChangeTime` | 目标恢复时保留白天清目标计时 | 字段私有，`setTarget` 会重置 |
| `EnderMan.isBeingStaredBy` | 判断原版注视冻结门槛 | 方法包私有 |
| `MobServerAiStepMixin` | 原生 Brain 叠加在 Brain/MoveControl 之后、travel 之前 | 没有对应的公开事件处于该精确位置 |

没有放宽 `Mob.updateControlFlags`：其子类覆写使访问放宽不成立；引擎在骑乘关系变化时以等价规则恢复 Flag。

## 6. 验证

已执行：

- `.\gradlew compileJava --offline`：通过。
- `.\gradlew build --offline`：通过，产物为 `build/libs/mobmind-1.0.0.jar`；jar 内含 `mods.toml`、Mixin 配置、访问转换器与全部 AI 类。
- `.\gradlew -I build\local-repo.init.gradle runServer --offline`：开发专用服务器启动成功（`Done (6.966s)!`）；MobMind 1.0.0 加载、事件订阅完成、`run/config/mobmind-server.toml` 生成，日志中没有 Mixin/AT 或 MobMind 异常。该次运行使用本地缓存的 NeoForge 配置与 `DevLaunch` 工件，以避免环境网络抖动。
- 用户启动客户端进入游戏进行首轮人工测试；目前记录的反馈为恶魂跨高度索敌问题，结论见第 8 节。
- 本记录最初写入时目录尚未初始化 Git；当前已初始化 Git，后续提交记录以仓库历史为准。

尚未完成：

- 完整玩家场景对照尚未形成：目前只记录了恶魂垂直索敌反馈；末影人/烈焰人/恶魂的实际激活、释放、目标恢复与攻击节奏仍需逐场景记录。
- GameTest：`MobMindGameTests` 保留事件 Provider、约束、试炼成员、原生叠加门控、硬约束守卫与 Enderman 回退用例；`MobMindAcceptanceGameTests` 已补通用基座（细节层/Flag/目标快照/创造目标/MoveControl 叠加/安全门控/Boids 推送与邻居上限/首领随行/PathService 退避）、末影人 7 点伤害与 20 tick 间隔、目标恢复状态与注视释放门控、烈焰人火球节奏、恶魂飞行/朝向分支（完整 tick、Flag、冷却、传送、猪灵/疣猪兽活动与交易仍待人工或更完整对照）。
- 逐档案原版行为对照：末影人传送/搬放/白昼清目标，烈焰人高度补偿与缓降，恶魂 64 格/10/20/-40 射击，猪灵与疣猪兽的活动/交易/狩猎/繁殖/攻击节奏仍需游戏内人工确认。

## 7. 首轮限制与后续补齐

- 首轮仅启用单生物分支所需的通用基座；当时 TeamService/角色、Boids、Retreat、自定义 PathService/Layered 后端尚未接入。后续僵尸/骷髅批次已补齐完整/降级细节层、MoveControl 叠加、僵尸 Boids 与 Native PathService；袭击小队批次已实现去共同目标的小队台账、共享穿村、小队 Boids 与安全移动（见 [raid-squad.md](raid-squad.md)）；Layered/异步寻路已作为默认关闭的可选后端实现（见 [layered-pathfinding.md](layered-pathfinding.md)），Retreat 仍未实现。
- 首轮完整/降级细节层统一为 32 格激活半径；后续僵尸/骷髅批次已实现按玩家距离划分的完整 16 格/降级 32 格差异，见[主世界僵尸与骷髅实现记录](overworld-zombie-skeleton.md)。
- 原生 Brain 移动叠加现已默认开启；自动化门控与边界测试通过，但逐档案游戏内原版对照仍需继续记录。
- 本轮记录仅覆盖末地与下界；后续已推进主世界僵尸类、骷髅类、刌民、其余主世界种族、组合怪物与袭击/巡逻/试炼刷怪笼事件（见各实现记录）。

## 8. 游戏内测试反馈（2026-12-18，2026-12-19 更新）

| 项目 | 内容 |
| --- | --- |
| 反馈 | 恶魂在目标与自身高度差较大时难以索敌，表现为“得要同一水平面才能索到敌”。 |
| 源码核对 | 1.21.11 的 `Ghast.registerGoals()` 中，`targetSelector` 只有 `NearestAttackableTargetGoal<Player>`，过滤条件为 `Math.abs(target.getY() - this.getY()) <= 4.0`。该条件在首次索敌时生效；`TargetGoal.canContinueToUse()` 之后不再检查 y 差，但目标丢失后重新索敌仍受 ≤4 格限制。 |
| 代码核对 | 原版 `Ghast.registerGoals()` 中 `targetSelector` 只有 `NearestAttackableTargetGoal<Player>`，过滤条件为 `Math.abs(target.getY() - this.getY()) <= 4.0`。该条件在首次索敌时生效；`TargetGoal.canContinueToUse()` 之后不再检查 y 差，但目标丢失后重新索敌仍受过滤限制。 |
| 处理 | 2026-12-19 按用户要求放宽：`GhastTargetingMixin` 在 `Ghast.registerGoals()` 末尾以相同构造参数重建该目标 Goal，`enableGhast=true` 时垂直过滤改为 `<= 16.0`，`enableGhast=false` 时仍为 `<= 4.0`。`GhastFlightDriver` 的 4 格高度差仍只用于决定是否请求调整高度，不是索敌过滤。GameTest `ghast_flight_driver` 增加垂直差 10 格可锁定、22 格不可锁定断言。索敌边界已写入 [恶魂方案](../plans/nether/ghast.md) 的 2.2、4、5、8 节。 |
| 复测 | 用户于 2026-12-19 复测确认当前实现无问题。 |
