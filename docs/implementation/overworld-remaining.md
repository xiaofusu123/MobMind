# 主世界剩余种族实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 蜘蛛/洞穴蜘蛛、守卫者/远古守卫者、苦力怕、幻翼；旋风人/监守者/嘎枝原生 Brain 只读上下文 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [怪物 AI 架构](../architecture/mob-ai.md)、[蜘蛛](../plans/overworld/spider.md)、[守卫者](../plans/overworld/guardian.md)、[苦力怕](../plans/overworld/creeper.md)、[幻翼](../plans/overworld/phantom.md)、[旋风人](../plans/overworld/breeze.md)、[监守者](../plans/overworld/warden.md)、[嘎枝](../plans/overworld/creaking.md) |
| 状态 | 已编译、构建；开发专用服务器启动冒烟通过；GameTest 已覆盖事件/原生叠加门控、硬约束守卫与试炼成员激活，并补蜘蛛亮度门控、守卫者 Beam 状态机/水中门控、苦力怕膨胀方向、幻翼 SWOOP/猫中止、监守者/嘎枝只读断言；逐场景人工对照待补 |
| 事件边界 | 试炼刷怪笼只读上下文已由事件批次落地（见[事件实现记录](events.md)）；旋风人移动叠加在唯一试炼成员、45 格硬约束可保证时启用，并受全局 `enableNativeMovementOverlay` 开关控制（当前默认开启） |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `ai/profile/SpiderProfile` | 蜘蛛/洞穴蜘蛛：仅 `getLightLevelDependentMagicValue() < 0.5F` 且存在目标时接管；明亮时释放回原版 |
| `ai/driver/SpiderCombatDriver` | 优先级顺序：避 Armadillo（2）> 跳跃扑击（3）> 近战（4）；浮水由 `FloatDriver` 保留 |
| `ai/driver/SpiderLeapDriver` | 等价 `LeapAtTargetGoal(0.4)`：2–4 格、地面、无控制乘客、`nextInt(reducedTickDelay(5))`、0.4 垂直冲量与同款水平冲量；不产生路径 |
| `ai/driver/AvoidanceDriver` | 增加带 `predicateOnAvoidEntity` 的 `AvoidTarget.of(...)` 重载，供蜘蛛“Armadillo 未受惊”条件使用；既有刌民调用不变 |
| `ai/profile/GuardianProfile` | 守卫者/远古守卫者：有目标且在水中；远古还要求已有 16 格 home 且在其中 |
| `ai/driver/GuardianBeamDriver` | 等价 `GuardianAttackGoal`：-10 预热、0 激活目标/事件 21、80/60 tick、原版 indirectMagic 伤害 + `doHurtTarget`、无视线清目标、停止清理 |
| `ai/profile/CreeperProfile` | 苦力怕：有目标时接管；释放不重置 `swell`/`swellDir` |
| `ai/driver/CreeperCombatDriver` | 优先级顺序：膨胀方向（2）> 避猫/豹猫（3）> 近战空挥（4） |
| `ai/driver/CreeperSwellDriver` | 等价 `SwellGoal`：3 格内/已有膨胀方向时启动，目标为空、>7 格或无视线时写 -1，否则写 1；只写膨胀方向 |
| `ai/driver/CreeperMeleeDriver` | 等价 `MeleeAttackGoal(1.0, false)` 的接近/空挥；`Creeper.doHurtTarget` 的零伤害语义不变 |
| `ai/profile/PhantomProfile` | 幻翼：仅在目标有效且 `attackPhase == SWOOP` 时接管；CIRCLE 与无目标释放 |
| `ai/driver/PhantomSweepDriver` | 等价 `PhantomSweepAttackGoal` 的猫扫描/`hiss()`/中止、命中、1039 事件、碰撞/受击取消与停止清理；同时写有界前导/抬高的 `moveTargetPoint` |
| `nativeai/BreezeNativeProfile` | 旋风人只读上下文；叠加默认可用，事件上下文提供唯一成员与 45 格约束后才允许 |
| `nativeai/WardenNativeProfile` | 监守者只读上下文：目标/活动/愤怒/姿态/anger、振动、出现、钻地、音波记忆 |
| `nativeai/CreakingNativeProfile` | 嘎枝只读上下文：目标/活动/`CAN_MOVE`/`IS_ACTIVE`/`IS_TEARING_DOWN`/`HOME_POS`、心跳保护与攻击冷却记忆 |
| `nativeai/NativeBrainContext` | 扩展只读快照字段；Breeze/Warden/Creaking 字段仅对相应实体读取；不写任何记忆 |
| `nativeai/NativeBrainProfile`、`NativeBrainManager`、`NativeBrainProfiles` | 增加档案级 `enabled()` 开关与三类注册；保持全局原生只读开关 |
| `MobProfiles` | 注册 `spider`/`cave_spider`、`guardian`/`elder_guardian`、`creeper`、`phantom` |
| `MobMindConfig` | 新增 `enableSpider`、`enableGuardian`、`enableCreeper`、`enablePhantom`、`enableBreeze`、`enableWarden`、`enableCreaking`，默认 `true` |
| `META-INF/accesstransformer.cfg` | 新增 Guardian `randomStrollGoal`/`setActiveAttackTarget`，Phantom `attackPhase`/`moveTargetPoint`/`AttackPhase` |

## 2. 蜘蛛与洞穴蜘蛛

- 公共 `ActivationEngine` 已排除骑乘、被骑乘、载客、拴绳、noAI、无合法目标和创造/旁观目标；蜘蛛没有额外骑乘分支。
- 激活/释放只按亮度：`getLightLevelDependentMagicValue() >= 0.5F` 释放。原版 `SpiderTargetGoal` 的明亮不选目标和 `SpiderAttackGoal` 的明亮随机清目标在释放后照常由原版接管，Brain 不重写该随机规则。
- `WallClimberNavigation`、`Spider.tick` 的 `setClimbing(horizontalCollision)`、爬墙、蛛网不减速、毒免疫、`CaveSpider` 毒与生命/尺寸、`finalizeSpawn` 的骷髅骑士与困难随机药水均未改动。
- `AvoidanceDriver` 使用与 `AvoidEntityGoal` 相同的 6 格、1.0/1.2、16/7 逃跑点、路径判断与未受惊过滤；优先于跳跃和近战。
- `SpiderLeapDriver` 只在完整 AI tick 启动/结束，按原版 `reducedTickDelay(5)=3` 的随机判定；冲量公式与 0.4 垂直速度不变，空中不重复触发。
- `MeleeAttackDriver(1.0, true, ALWAYS)` 等价 `MeleeAttackGoal`：20 tick 间隔、追踪未见目标、原版 `doHurtTarget`（洞穴蜘蛛毒在实体覆写中）。接管时冷却按完整 20 tick 重新开始。
- 跳跃或规避抢占时，近战驱动被停止；恢复时重新开始攻击周期，不能利用被打断的旧冷却更快出手。

## 3. 守卫者与远古守卫者

- 激活要求 `isInWater()`；远古守卫者额外要求 `hasHome()` 且 `isWithinHome()`。远古的 `customServerAiStep` 首次设置 16 格 home 后才会纳入；越界释放。
- `GuardianBeamDriver` 复现 `GuardianAttackGoal`（MOVE/LOOK）：
  - `start`：`attackTime = -10`、停止导航、90°/90° 注视、`needsSync = true`；
  - 每 tick：停止导航并注视目标；无视线清空目标；`attackTime++`；
  - `attackTime == 0`：`setActiveAttackTarget(target.getId())`，非静默时广播实体事件 21；
  - 到达 `getAttackDuration()`（守卫者 80、远古 60）：原版 `hurtServer(indirectMagic)`，伤害 1（困难 +2、远古再 +2），随后 `doHurtTarget` 并清目标；
  - 完整 tick 的 `canContinueToUse` 等价：远古只要求目标存活，非远古还要求距离平方 > 9；停止时清激活攻击目标、清目标，并 `randomStrollGoal.trigger()`。
- 原版 `GuardianAttackGoal` 在有目标时每 tick 停止导航，因此本档案不额外提交移动或寻路；`WaterBoundPathNavigation`、`GuardianMoveControl`、`PathType.WATER` 权重、水中物理、随机游走 interval（80，远古 400）、`GuardianAttackSelector`、没有 `HurtByTargetGoal` 的原版事实均保留。
- 远古的 1200 tick/50 格/6000 tick/等级 2/显示 1200 的挖掘疲劳、持久化与随机游走 interval 未改动。
- 注意：守卫者没有 `FloatGoal`，本档案也不添加 `FloatDriver`。

## 4. 苦力怕

- `CreeperSwellDriver` 只读写 `Creeper` 的膨胀方向（`getSwellDir`/`setSwellDir`）；`swell`、`oldSwell`、`maxSwell`、`explosionRadius`、`Creeper.tick` 的倒计时/引爆/药水云/雷击/点燃/充能、`causeFallDamage` 增加膨胀、`killedEntity` 头颅、`setTarget` 山羊过滤均保持原样。
- 膨胀规则占用 MOVE 时，Brain 停止水平移动；猫/豹猫规避（6 格、1.0/1.2，优先级 3）被暂停，近战空挥也被暂停。膨胀规则结束后按原版优先级恢复规避，再恢复接近与空挥。
- `CreeperMeleeDriver` 调用的仍是原版 `doHurtTarget`（苦力怕直接返回 true、不造成伤害），不会产生伪近战伤害。
- 接管/释放不重置 `swell`、`swellDir`、`ignited`、充能或药水状态；释放后原版 `SwellGoal`/`AvoidEntityGoal`/`MeleeAttackGoal` 恢复。
- 无目标时的浮水、游走、看向玩家、环顾保持原版；本档案只在有目标时接管。

## 5. 幻翼

- 只在 `attackPhase == SWOOP` 且有合法目标时接管；CIRCLE、无目标、创造/旁观目标、骑乘等情况下释放。`PhantomAttackStrategyGoal` 与 `PhantomAttackPlayerTargetGoal` 没有 Flag，接管期间仍在原版 GoalSelector 中运行，锚点、相位计时与目标扫描逻辑不变。
- `PhantomSweepDriver` 只在完整 AI tick 执行（原版 `PhantomSweepAttackGoal` 未覆写 `requiresUpdateEveryTick`）：
  - 每 20 tick 扫描 16 格内 `Cat`，逐只 `hiss()`；存在猫时中止并清目标、回 CIRCLE；
  - 目标必须存活且不是创造/旁观玩家；
  - 包围盒放大 0.2 与目标相交时调用原版 `doHurtTarget`、相位回 CIRCLE，非静默时触发等级事件 1039；
  - `horizontalCollision` 或 `hurtTime > 0` 时提前回 CIRCLE；
  - 结束/停止时清目标并回 CIRCLE；若因离开细节层/关闭配置等外部原因释放且相位仍为 SWOOP、目标仍可用，则保留目标和相位，让原版 Sweep Goal 在下一完整 tick 接回。
- 移动目标仍通过 `PhantomMoveControl` 的 `moveTargetPoint`；Brain 只写该点，不替换 `PhantomMoveControl`、`PhantomLookControl` 或 `travelFlying`。有界前导为最多 4 tick 目标速度、水平前导封顶 3 格且仅在水平距离 >2 格时启用；垂直前导封顶 ±1.5 格；直接接近线被方块阻挡或水平碰撞时抬高 1.5 格。命中判定始终由放大 0.2 的包围盒相交决定。
- 体型 0–64、尺寸缩放、攻击伤害 `6 + size`、生命/经验、64 格与 Y 排序扫描、8–11 秒俯冲间隔、锚点与海平面钳制、CIRCLE 半径/高度/步进、猫驱赶、`anchor_pos`/`size` NBT 全部未改。

## 6. 旋风人、监守者、嘎枝（原生 Brain 只读）

- 三类均通过独立 `NativeBrainProfile` 注册到 `NativeBrainProfiles`；不安装 GoalSelector 宿主、不禁用 Flag、不替换 Brain 的 Activity/Behavior/Memory/Sensor，也不调用任何 Brain 写 API 或 `setTarget`。
- 只读上下文补充：
  - 通用：`getPose()`、当前非 core Activity；
  - 旋风人：`BREEZE_JUMP_TARGET`、`BREEZE_JUMP_COOLDOWN`、`BREEZE_JUMP_INHALING`、`BREEZE_LEAVING_WATER`、`BREEZE_SHOOT`、`BREEZE_SHOOT_CHARGING`、`BREEZE_SHOOT_RECOVERING`、`BREEZE_SHOOT_COOLDOWN` 是否存在；
  - 监守者：`AngerLevel`、是否有愤怒对象、`ROAR_TARGET`、`NEAREST_ATTACKABLE`、`VIBRATION_COOLDOWN`、`DISTURBANCE_LOCATION`、`RECENT_PROJECTILE`、`TOUCH_COOLDOWN`、`IS_EMERGING`、`DIG_COOLDOWN`、`SONIC_BOOM_COOLDOWN`、`SONIC_BOOM_SOUND_COOLDOWN`、`SONIC_BOOM_SOUND_DELAY`；
  - 嘎枝：`canMove()`、`isActive()`、`isTearingDown()`、`isHeartBound()`、`getHomePos()`、心跳 `isProtector` 只读结果、`ATTACK_COOLING_DOWN`、`NEAREST_VISIBLE_ATTACKABLE_PLAYERS` 是否存在。
- 档案级开关 `enableBreeze`/`enableWarden`/`enableCreaking` 默认开启；关闭或全局 `enableNativeReadOnlyContext` 关闭时下一 tick 清理上下文并回到原版。
- **旋风人移动叠加**：`enableNativeMovementOverlay` 默认 `true`。只读 `TrialMemberContext` 写入 `NativeBrainContext`；叠加在通过姿势/跳跃/风弹/骑乘/水中/悬浮门控后，还必须确认实体是唯一试炼成员、当前位置在 45 格内且所有 `ContextConstraint` 允许。`NativeBrainManager` 在写入速度前再次检查当前与预测位置，叠加本身不会把成员带出硬约束；无试炼成员上下文、归属不明、约束不可满足或开关关闭时返回 `false`，保留只读上下文并让原版 Brain 继续移动。
- 监守者与嘎枝按方案严格只读，`canApplyOverlay` 始终为 `false`；不移动、不寻路、不写姿态/愤怒/绑定。
- 风弹、长跳、滑行、投射物反弹、圆环、试炼生成/成员/奖励/冷却/不祥流程，以及监守者愤怒/振动/音波/钻地/出现/咆哮，嘎枝心跳绑定/受伤转移/无敌/撕裂/冻结/攻击间隔全部保持原版。

## 7. 访问器与最小 Hook 登记

| 名称 | 用途 | 原因 |
| --- | --- | --- |
| `Guardian.randomStrollGoal` | 复现 `GuardianAttackGoal.stop()` 中触发随机游走 | protected 字段，无公开读取或触发入口 |
| `Guardian.setActiveAttackTarget(int)` | 复现 Beam 激活目标的同步 ID 设置与停止清理 | 包内方法，无公开 setter |
| `Phantom.attackPhase` | 只在 SWOOP 接管并在停止时恢复 CIRCLE | 包内字段，无公开读取 |
| `Phantom.moveTargetPoint` | 写 Brain 选择的俯冲移动目标 | 包内字段，`PhantomMoveControl` 直接读取 |
| `Phantom$AttackPhase` | 读取/比较 phase 枚举 | 枚举类型包内可见 |

本轮没有新增 Mixin；既有 `MobServerAiStepMixin`（原生叠加后置点）与 `WitchDrinkMixin` 未改。新增 AT 只暴露上述五个项，其他机制均通过公开 API 或既有访问器完成。

## 8. 配置与验证

新增服务端配置：`enableSpider`、`enableGuardian`、`enableCreeper`、`enablePhantom`、`enableBreeze`、`enableWarden`、`enableCreaking`，默认均为 `true`。关闭 `enableTacticalBrains` 时四类 GoalSelector 档案释放回原版；关闭 `enableNativeReadOnlyContext` 时三类原生只读上下文清理。

已执行：

- `.\gradlew compileJava --offline -I build/local-repo.init.gradle`：通过。
- `.\gradlew build --offline -I build/local-repo.init.gradle`：通过，产物 `build/libs/mobmind-1.0.0.jar`。
- 开发专用服务器启动冒烟：`Done (1.678s)`，新配置项写入并加载，日志无 Mixin/AT/枚举/MobMind 异常；未做游戏内逐实体生成与行为对照。

尚未完成：

- 自动化已覆盖：蜘蛛亮/暗亮度门控；守卫者 Beam -10 预热、0 激活、80 tick 后伤害并清目标、停止清理以及离水/入水门控；苦力怕 3/7 格膨胀方向与视线遮挡；幻翼 SWOOP 追踪与猫驱赶中止；监守者/嘎枝严格只读且不接受叠加、旋风人无试炼上下文不叠加、猪灵叠加位移；原生 Brain 无 Goal 接管与上下文捕获前后相等断言。
- 仍需人工或更完整对照：蜘蛛爬墙/扑击/洞穴蜘蛛毒与 Armadillo 规避；守卫者远古 home、挖掘疲劳与随机游走触发；苦力怕猫/豹猫规避、点燃/充能/爆炸与不重置 `swell`；幻翼命中/1039 事件/碰撞取消/CIRCLE 切换；旋风人风弹、长跳、滑行、试炼成员计数与目标选择。
- 旋风人/监守者/嘎枝已有 GameTest 覆盖试炼上下文捕获、叠加开关门控与受管原生对象的硬约束守卫；守卫通过限制速度和校正位置保证 45 格，不替换原生 Brain 行为，但相关原版行为手感仍需游戏内确认。
- 完整/降级切换、MoveControl 包装恢复、目标快照等通用基座已由验收用例补测；逐场景人工对照仍缺。
