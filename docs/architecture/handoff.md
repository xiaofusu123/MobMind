# MobMind 怪物 AI 交接

| 项目 | 内容 |
| --- | --- |
| 交接日期 | 2026-12-18 |
| 最近更新 | 2026-12-18（首轮游戏内测试反馈后重写） |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 当前阶段 | 末地与下界首轮实现已落地；人工测试进行中；GameTest 与行为对照未建立 |
| 代码状态 | 已实现 GoalSelector 基座、末影人/烈焰人/恶魂档案、猪灵/猪灵蛮兵/疣猪兽/僵尸疣猪兽原生 Brain 适配；潜影贝/末影螨保持原版；当前目录不是 Git 仓库 |
| 本轮变更 | 重写本交接文档并补充恶魂垂直索敌的测试反馈；不改动代码 |
| 架构入口 | [怪物 AI 架构](mob-ai.md) |
| 实现记录 | [末地与下界实现记录](../implementation/end-and-nether.md) |
| 文档导航 | [文档导航](../README.md) |
| 专项索引 | [专项方案索引](../plans/README.md) |
| 覆盖矩阵 | [敌对生物覆盖矩阵](../plans/coverage.md) |

## 0. 一分钟接手

- 当前代码只覆盖**末地与下界首轮**：通用 GoalSelector 接入、末影人、烈焰人、恶魂，以及猪灵、猪灵蛮兵、疣猪兽、僵尸疣猪兽的只读原生 Brain 上下文。
- 用户已启动客户端进行首轮游戏内测试；目前记录的唯一反馈是**恶魂跨高度索敌困难**。核对结论：这是原版首次索敌的垂直 ±4 格过滤，MobMind 没有改动，用户确认**保持原版、不修改**。详见第 5 节。
- 猪灵/疣猪兽的原生 Brain 移动叠加仍默认关闭；当前只有只读上下文，不要把它误认为已有明显行为变化。
- 接手时先守三条：不新增目标选择/传播；不改变伤害、属性、掉落和生成；不把原生 Brain 生物塞进 GoalSelector 接管。

## 1. 阅读顺序

1. 本文；
2. [怪物 AI 架构](mob-ai.md)（重点：2.1 交替 tick、2.2 Flag 与 `stop()`、2.9 骑乘控制、4 决策表、第 16 节 Native Brain、第 17 节 Boss 边界）；
3. [末地与下界实现记录](../implementation/end-and-nether.md)（代码布局、源码审计、访问器与未完成验收）；
4. [恶魂方案](../plans/nether/ghast.md)（含本轮索敌反馈的落点）；
5. [专项方案索引](../plans/README.md) 与 [覆盖矩阵](../plans/coverage.md)，再按 `overworld/`、`nether/`、`end/`、`boss/`、`composite/`、`events/` 进入具体文档。

专项方案用文件夹分类：`plans/overworld/` 主世界、`plans/nether/` 下界、`plans/end/` 末地、`plans/boss/` Boss、`plans/composite/` 组合怪物、`plans/events/` 事件。文件头部的 `维度` 行记录实际生成维度。

## 2. 当前实现状态

### 2.1 已实现

| 范围 | 内容 |
| --- | --- |
| 通用基座 | `ActivationEngine`：完整 AI tick 边界激活/释放、每 tick Flag 守护、目标快照恢复、冷却保守重置、异常回退、关卡卸载清理；`BrainHostGoal`：无 Flag、每 tick 更新 |
| 末影人 | `EndermanProfile`、`FloatDriver`、`EndermanMeleeDriver`；保留注视冻结、传送、搬放方块、白天清目标、愤怒与水敏感 |
| 烈焰人 | `BlazeProfile`、`BlazeAttackDriver`、`BlazeMovementDriver`；保留 60/6/100/20 tick 攻击节奏、火球、近战、缓降与高度补偿 |
| 恶魂 | `GhastProfile`、`GhastFlightDriver`、`GhastLookDriver`；保留目标选择、`GhastShootFireballGoal`、64 格/视线、10/20 tick、-40、爆炸与反射 |
| 原生 Brain | 猪灵、猪灵蛮兵、疣猪兽、僵尸疣猪兽的只读上下文；有界移动叠加已实现但默认关闭 |
| 原版保留 | 潜影贝、末影螨不注册档案；Boss 保持原版 |
| 模板清理 | 已移除示例方块、物品、创造标签页、示例配置、示例语言项和客户端入口；配置改为服务端 `mobmind-server.toml` |

### 2.2 尚未实现或尚未验证

- 没有 GameTest、机制等价测试和性能基准；当前验证为构建通过、开发服务器启动通过、用户人工测试。
- 原生 Brain 移动叠加未做逐档案原版对照，默认关闭。
- TeamService/角色、Boids、Retreat、自定义 PathService/Layered 后端尚未接入。
- 完整细节层/降级细节层当前统一为 32 格激活半径加 25% 释放滞回，尚未实现完整 16 格与降级 32 格的差异。
- 主世界、组合怪物、事件及其余原生 Brain 生物尚未实现；Boss 不计划实现。

### 2.3 已定方案但尚未落地的决策

| 决策 | 当前状态 |
| --- | --- |
| D-21 Native Brain 适配 | 猪灵/猪灵蛮兵/疣猪兽/僵尸疣猪兽已做首轮只读上下文；旋风人/监守者/嘎枝未实现 |
| D-22 组合怪物修复 | 未实现；见[组合怪物方案](../plans/composite/composite-mobs.md) |
| D-23 幻术师加入袭击并优化 | 未实现；见[袭击方案](../plans/events/raid.md)与[幻术师方案](../plans/overworld/illusioner.md) |
| D-24 女巫优化 | 未实现；见[女巫方案](../plans/overworld/witch.md) |
| D-25 烈焰人/恶魂/苦力怕/末影人/幻翼 | 末影人、烈焰人、恶魂已完成首轮；苦力怕、幻翼未实现 |
| D-26 Boss 保持原版 | 不建立 Brain/适配器；无代码改动 |

## 3. 接手时必须遵守的边界

1. 不新增目标选择或目标传播；`setTarget` 只用于恢复接管前已有的目标，以及按原版条件复现原版传播。女巫治疗目标筛选、僵尸鹦鹉螺冲刺只读骑手目标是未来专项的既定窄例外，不要扩展。
2. 不改变伤害、攻击距离/冷却、属性、掉落、装备、药水、生成和首领属性；袭击幻术师追加与鸡骑士速度来源是仅有的既定例外（均尚未实现）。
3. 不创建或晋升首领，不把普通个体变成队伍/角色成员；当前没有团队层。
4. 不写 NBT，不做跨存档状态；不在工作线程读取世界、实体或可变注册表；服务端权威，无客户端依赖。
5. 原生 Brain 生物不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag 接管；不替换 Activity/Behavior/Memory/Sensor，不写目标记忆。
6. 凋灵、末影龙保持原版，不建立档案、适配器、Provider 或 Boss 关系层。
7. 访问器与窄 hook 保持最小集合并登记；不要新增未登记的 hook。

## 4. 当前实现的源码级要点

### 4.1 接管时序

- `LevelTickEvent.Pre` 只在即将到来的 AI tick 为完整 tick 时激活/释放；完整 tick 由下一 tick 的 `tickCount + id` 奇偶判断。
- 激活时快照 `GoalSelector.disabledFlags`、当前目标和“是否有带 MOVE/LOOK/JUMP 的运行中 Goal”。
- 添加无 Flag 宿主并禁用 MOVE/LOOK/JUMP；完整 tick 的 `GoalSelector.tick()` 清理阶段会停止旧 Flag Goal。
- 宿主 `start()` 在旧 Goal `stop()` 后恢复目标，但只在当前目标为空、快照目标仍合法且此前确有控制 Goal 被停止时恢复。
- 每个 Pre 再次禁用 MOVE/LOOK/JUMP，覆盖 `Mob.updateControlFlags()` 每 5 tick 的重设。
- 释放时停止驱动、移除宿主、清空 Brain 路径、恢复 Flag；骑乘/载客关系变化时改用与 `Mob.updateControlFlags()` 等价的当前规则。
- 驱动启动按完整原版间隔重新计时；异常在下一个完整 tick 释放回原版。

### 4.2 档案与驱动

| 实体 | 驱动 | 保留/注意 |
| --- | --- | --- |
| `ender_man` | `FloatDriver`、`EndermanMeleeDriver` | 7 点伤害、原版近战间隔、目标选择、冻结、传送、搬放、白天清目标、水敏感；目标恢复时保留 `targetChangeTime` 与 `hasBeenStaredAt` 状态 |
| `blaze` | `BlazeAttackDriver`、`BlazeMovementDriver` | 60/6/100/20 tick、`SmallFireball`、火球散布、近战、缓降、高度补偿、`HurtByTargetGoal.setAlertOthers()` |
| `ghast` | `GhastFlightDriver`、`GhastLookDriver` | `GhastShootFireballGoal` 不重写；`GhastMoveControl`/`travelFlying` 不改；目标选择保持原版（包括垂直 ±4 过滤） |
| `piglin`、`piglin_brute` | 无 Goal 驱动 | 只读上下文；不安装宿主、不禁用 Flag、不写记忆；叠加默认关闭 |
| `hoglin`、`zoglin` | 无 Goal 驱动 | 只读上下文；不安装宿主、不禁用 Flag、不写记忆；叠加默认关闭 |
| `shulker`、`endermite` | 无档案 | 保持原版，不接管 |

访问器/窄 hook 的逐项理由见[实现记录第 5 节](../implementation/end-and-nether.md)。核心事实：攻击冷却保存在 Goal 私有字段；原生 Brain 在 `customServerAiStep` 中继续 tick；`GoalSelector` 的 `disabledFlags` 无法通过公开 API 读回。

### 4.3 原版行为核对

- `Mob.serverAiStep` 的完整/半 tick 分支、`updateControlFlags` 每 5 tick 重设、Flag 禁用触发 Goal `stop()` 副作用：见架构 2.1/2.2。
- 原生 Brain 的 Activity/Behavior/Memory/Sensor 生命周期：见架构第 16 节。
- 恶魂目标选择的垂直 ±4 过滤：见第 5 节与[恶魂方案](../plans/nether/ghast.md)。

## 5. 本轮测试反馈：恶魂垂直索敌（保持原版，不改动）

| 项目 | 内容 |
| --- | --- |
| 反馈 | 恶魂在目标与自身高度差较大时难以索敌，表现为“得要同一水平面才能索到敌”。 |
| 源码核对 | 1.21.11 的 `Ghast.registerGoals()` 中，`targetSelector` 只有 `NearestAttackableTargetGoal<Player>`，过滤条件为 `Math.abs(target.getY() - this.getY()) <= 4.0`。该条件在首次索敌时生效；`TargetGoal.canContinueToUse()` 之后不再检查 y 差，但目标丢失后重新索敌仍受 ≤4 格限制。 |
| 代码核对 | `src` 中没有对 `targetSelector` 的修改；`setTarget` 只出现在末影人的目标快照恢复路径。`GhastProfile` 只会在已有目标后接管飞行与朝向，不新增或修改恶魂目标。 |
| 结论 | 这是原版行为，不是 MobMind 接管导致的回归；用户确认保持原版，**不改动代码**。 |
| 文档落点 | [恶魂方案](../plans/nether/ghast.md) 的 2.2、4、5、8 节已写明该边界；[实现记录](../implementation/end-and-nether.md) 第 8 节记录本次测试反馈。 |
| 后续验收 | 首次索敌时 y 差 >4 不锁定；锁定后高度变化不会仅因 y 差失败；丢失视线导致目标中断后，重新索敌仍受 ≤4 格限制；MobMind 不写恶魂目标。 |

后续接手人不要把这条规则当成待修复回归。若用户以后明确要求放宽或移除，必须同步修改[恶魂方案](../plans/nether/ghast.md)的 2.2、4、5、8 节，并更新[实现记录](../implementation/end-and-nether.md)，然后重新构建和测试。

## 6. 验证与遗留风险

已完成的验证：

- `gradlew build --offline` 通过，产物为 `build/libs/mobmind-1.0.0.jar`。
- 开发专用服务器两次启动成功，生成 `run/config/mobmind-server.toml`，日志没有 Mixin、AT 或 MobMind 异常。
- 用户已启动客户端进行首轮人工测试，并反馈恶魂垂直索敌问题（结论见第 5 节）。

尚未完成/需要重点验证：

- 没有 GameTest；完整/半 tick、Flag 守护、目标快照恢复、冷却重置、冻结/传送、烈焰人 60/6/100/20、恶魂目标边界都需要最小对照测试。
- **释放时的旧 Goal 冷却未显式迁移**：Brain 驱动按保守值重新计时，但旧 Goal 恢复后仍按其暂停前的私有字段运行。需要验证不会出现 Brain 攻击后旧 Goal 立即接手的加速窗口，尤其是末影人/烈焰人的近战分支和配置关闭时。
- 目标快照恢复只在当前目标为空时回填，不会覆盖非空的新目标；仍需验证 `targetSelector` 有意清空目标（如末影人白天清目标、愤怒重置）或烈焰人目标中断时不会被误恢复。
- 原生 Brain 移动叠加从未在游戏内开启过对照；开启前必须按档案逐项验证交易、打猎、骑乘、僵尸化、繁殖、`AVOID`、攻击节奏和抛起。
- 当前没有完整/降级细节层差异、团队/角色、Boids、Retreat、自定义 PathService；不要把现有首轮基座当作架构全部完成。

## 7. 下一步

1. 继续用游戏内测试收集末影人、烈焰人、恶魂的实际行为问题；记录现象、场景和日志，不要直接把原版保留项当回归。
2. 建立最小 GameTest/对照测试，先覆盖当前三个 GoalSelector 档案，再覆盖原生 Brain 只读上下文与叠加门控。
3. 原生 Brain 移动叠加：按档案完成原版对照后再逐项启用，默认继续保持关闭，除非用户明确要求并接受风险。
4. 在现有末地/下界范围内补齐剩余验收后，再按文档推进主世界、组合怪物、事件和剩余原生 Brain 生物。
5. 任何行为改动都先改专项方案、再改代码、再更新实现记录与交接文档；恶魂 ±4 过滤目前属于“保留项”，不要擅自修改。

## 8. 关键参考

- [怪物 AI 架构](mob-ai.md)
- [末地与下界实现记录](../implementation/end-and-nether.md)
- [专项方案索引](../plans/README.md)
- [敌对生物覆盖矩阵](../plans/coverage.md)
- [恶魂优化方案](../plans/nether/ghast.md)
- [末影人优化方案](../plans/end/enderman.md)
- [烈焰人优化方案](../plans/nether/blaze.md)
- [猪灵优化方案](../plans/nether/piglin.md)
- [疣猪兽优化方案](../plans/nether/hoglin.md)
- [潜影贝优化方案](../plans/end/shulker.md)
- [末影螨优化方案](../plans/end/endermite.md)
- 源码基线：Minecraft 1.21.11 服务端 + NeoForge 21.11.48 命名源码（Gradle 缓存中的 `sourcesAndCompiledWithNeoForge_*.jar`）。
