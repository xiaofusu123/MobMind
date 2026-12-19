# MobMind 文档导航

| 项目 | 内容 |
| --- | --- |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 当前实现 | 末地与下界首轮、主世界僵尸类/骷髅类、主世界刌民、蜘蛛/洞穴蜘蛛、守卫者/远古守卫者、苦力怕、幻翼、旋风人/监守者/嘎枝原生 Brain 只读上下文、骑乘/多乘客组合怪物控制层，以及默认开启的末影龙/凋灵 Boss 原版构件编排与默认关闭的 D-32 BOSS增强生命上限已实现（D-32 为世界游戏规则，可在创建世界的游戏规则界面设置）；含完整/降级细节层、MoveControl 叠加、僵尸 Boids/首领随行、Native PathService（含安全前缀/可返回性）、可选的 Layered/异步寻路、骷髅视线站位、卫道士袭击门回退原版、原版队长与不祥旗帜继承、幻术师入袭击，以及袭击/巡逻/试炼刷怪笼只读事件上下文；袭击小队按 `袭击 + 波次 + 稳定编队` 维护共享穿村路线、无目标移动 Goal、去共同目标战斗角色与支援跟随，小队 Boids 提供局部队形/侧翼，安全移动按可返回路径与目标进入策略处理；试炼硬约束已覆盖 AI/PathService/Boids/同笼邻居，末影人传送等未覆盖档案释放回原版；旋风人叠加在默认开启的全局开关下仅在唯一试炼成员、45 格约束满足时启用；Layered 默认关闭，使用不可变区段快照、粗层走廊/细层 A*、有界 worker、区块版本与 30 秒 TTL 校验；GameTest 已注册 53 个 MobMind 用例（另有原版默认用例，共 54 个全部通过），覆盖事件/约束/叠加/激活/组合、通用接管基座、逐档案机制、小队共享路线/角色/女巫跟随自饮、安全移动/目标进入、PathService 退避、Layered 异步/快照版本与 Boss 专项，见下方实现记录 |
| 范围 | 41 个敌对类均有专项文档或保持原版结论（39 个非 Boss；2 个 Boss 采用方案二“原版构件编排”并已实现，另有默认关闭的 D-32 生命上限开关）；变种在所属种族内；组合怪物与事件单列；详见[覆盖矩阵](plans/coverage.md) |
| 目录分类 | 专项方案用文件夹分类：`plans/overworld/`（主世界）、`plans/nether/`（下界）、`plans/end/`（末地）、`plans/boss/`（Boss）、`plans/composite/`（组合怪物）、`plans/events/`（事件） |
| 实现记录 | [implementation/end-and-nether.md](implementation/end-and-nether.md)、[implementation/overworld-zombie-skeleton.md](implementation/overworld-zombie-skeleton.md)、[implementation/overworld-illagers.md](implementation/overworld-illagers.md)、[implementation/overworld-remaining.md](implementation/overworld-remaining.md)、[implementation/composite-mobs.md](implementation/composite-mobs.md)、[implementation/raid-squad.md](implementation/raid-squad.md)、[implementation/layered-pathfinding.md](implementation/layered-pathfinding.md)、[implementation/events.md](implementation/events.md)、[implementation/boss.md](implementation/boss.md) |
| 约束 | 方案文档只做设计决策；代码状态与实现记录单独维护 |

> 当前源码实现以 `ActivationEngine → BrainHostGoal → BrainAgent → MechanicsDriver/MovementOverlay` 为主；架构文档中的 `ControlBus`、`TacticSelect`、`Activity`、`Retreat` 等仍属于目标设计，尚未落地。

## 阅读顺序

1. [怪物 AI 架构](architecture/mob-ai.md)：系统怎么搭、边界在哪、什么必须保留。
2. [优化方向与调整方案](architecture/optimization-directions.md)：参数调优、性能、AI 行为与文档验收四个方向，以及阶段门槛（只定义方向，不改源码）。
3. [专项方案索引](plans/README.md)：按维度、组合与事件分类的目录、共同约束、首领关系与目标传播清单。
4. [敌对生物覆盖矩阵](plans/coverage.md)：全部敌对类的覆盖范围与结论。
5. 按维度、组合或事件进入对应文件夹阅读专项文档。

## 文档结构

| 位置 | 内容 |
| --- | --- |
| [architecture/optimization-directions.md](architecture/optimization-directions.md) | 优化方向稿：参数调优、性能成本与预算、袭击小队/Boids 队形、安全移动、Retreat、Layered/异步（可选实现，性能待验收）、角色细化、文档与验收阶段 |
| [implementation/end-and-nether.md](implementation/end-and-nether.md) | 末地与下界首轮实现：代码边界、源码审计、驱动、访问器与验证状态 |
| [implementation/overworld-zombie-skeleton.md](implementation/overworld-zombie-skeleton.md) | 主世界僵尸与骷髅实现：档案、驱动、激活/释放、访问器、验证与未启用项 |
| [implementation/overworld-illagers.md](implementation/overworld-illagers.md) | 主世界刌民实现：六类档案与驱动、袭击角色组、幻术师枚举扩展、访问器/Mixin、验证与边界 |
| [implementation/overworld-remaining.md](implementation/overworld-remaining.md) | 主世界剩余种族实现：蜘蛛/守卫者/苦力怕/幻翼档案与驱动、旋风人/监守者/嘎枝只读原生 Brain 上下文、访问器与未启用项 |
| [implementation/composite-mobs.md](implementation/composite-mobs.md) | 组合怪物实现：五种原版组合的控制层、移动吸收、鸡骑士速度来源、骆驼 Brain 抑制、僵尸鹦鹉螺只读目标上下文、Mixin 登记与验证状态 |
| [implementation/events.md](implementation/events.md) | 事件实现：ContextService、袭击/巡逻/试炼刷怪笼只读 Provider、试炼硬约束与旋风人叠加接入、僵尸攻城/增援不建 Provider 的决策与验证状态 |
| [implementation/raid-squad.md](implementation/raid-squad.md) | 袭击小队实现：成员台账、共享穿村路线、无目标 Goal 优先级、去共同目标角色、支援跟随与女巫自饮、小队 Boids、安全移动与目标进入、测试与边界 |
| [implementation/layered-pathfinding.md](implementation/layered-pathfinding.md) | Layered/异步寻路实现：配置开关、不可变快照与区块版本、粗层/细层 A*、worker/预算、失败分类与退避、缓存、测试及尚未完成项 |
| [implementation/boss.md](implementation/boss.md) | Boss 专项实现：D-31 凋灵编排、D-30 末影龙编排、D-32 BOSS增强生命上限、Mixin/AT 边界与测试状态 |
| [architecture/mob-ai.md](architecture/mob-ai.md) | 原版基线、源码约束、总体架构、控制层、寻路服务、协同框架、扩展点、性能与验收框架 |
| `plans/overworld/` | 主世界种族：掠夺者、卫道士、唤魔者、幻术师、女巫、劫掠兽、蜘蛛、蠹虫、守卫者、苦力怕、幻翼、恼鬼、旋风人、监守者、嘎枝、僵尸、骷髅、史莱姆、巨人 |
| `plans/nether/` | 下界种族：猪灵、疣猪兽、烈焰人、恶魂 |
| `plans/end/` | 末地种族：潜影贝、末影人、末影螨 |
| `plans/boss/` | Boss：凋灵、末影龙（均为方案二“原版构件编排”已实现；共用默认关闭的 D-32 生命上限开关） |
| `plans/composite/` | 组合怪物：鸡骑士、僵尸马骑兵、蜘蛛骑士、骷髅陷阱骑兵、骆驼尸壳商队、僵尸鹦鹉螺骑兵、劫掠兽骑手、猪灵骑疣猪兽、炽足兽骑手 |
| `plans/events/` | 事件：袭击、巡逻、试炼刷怪笼与不祥试炼、僵尸攻城、僵尸增援 |

## 文档分工

| 文档 | 负责内容 | 不负责内容 |
| --- | --- | --- |
| [architecture/mob-ai.md](architecture/mob-ai.md) | 原版基线、源码约束、总体架构、控制层、寻路服务、协同框架、扩展点、性能与验收框架 | 某个怪物或事件的战术细节、参数和专项测试 |
| [architecture/optimization-directions.md](architecture/optimization-directions.md) | 参数调优、性能、AI 行为与文档验收四个优化方向、参数基线、阶段门槛与回退要求 | 具体实施代码、逐档案战术参数与实现记录 |
| [plans/README.md](plans/README.md) | 专项文档索引（按维度/Boss/组合/事件）、共同约束、首领关系与目标传播清单、共享参数 | 架构原理 |
| `plans/` 下的种族/Boss/事件文档 | 该对象的优化结论、原版机制与约束、优化内容或保持原版理由、保留项与禁止项、机制驱动、参数和验收 | 核心架构改动 |

## 专项目录

- [敌对生物覆盖矩阵](plans/coverage.md)（全部 41 个具体敌对类的覆盖状态）

### 主世界（`plans/overworld/`）

- [掠夺者](plans/overworld/pillager.md)
- [卫道士](plans/overworld/vindicator.md)
- [唤魔者](plans/overworld/evoker.md)
- [女巫](plans/overworld/witch.md)（A 优化：走位/治疗/自饮/投掷决策）
- [劫掠兽](plans/overworld/ravager.md)
- [蜘蛛](plans/overworld/spider.md)：`spider`、`cave_spider`
- [蠹虫](plans/overworld/silverfish.md)（保持原版）
- [守卫者](plans/overworld/guardian.md)：`guardian`、`elder_guardian`
- [苦力怕](plans/overworld/creeper.md)（接近/走位优化；爆炸与膨胀保持原版）
- [幻翼](plans/overworld/phantom.md)（SWOOP 俯冲走位优化；CIRCLE/锚点/体型/伤害不变）
- [恼鬼](plans/overworld/vex.md)（保持原版）
- [旋风人](plans/overworld/breeze.md)（原生 Brain）
- [监守者](plans/overworld/warden.md)（原生 Brain；只读上下文）
- [嘎枝](plans/overworld/creaking.md)（原生 Brain；只读上下文）
- [僵尸](plans/overworld/zombie.md)：`zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin`
- [骷髅](plans/overworld/skeleton.md)：`skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton`
- [史莱姆](plans/overworld/slime.md)：`slime`、`magma_cube`（保持原版）
- [幻术师](plans/overworld/illusioner.md)（优化 AI；加入袭击生成）
- [巨人](plans/overworld/giant.md)（未使用，不覆盖）

### 下界（`plans/nether/`）

- [猪灵](plans/nether/piglin.md)：`piglin`、`piglin_brute`（原生 Brain）
- [疣猪兽](plans/nether/hoglin.md)：`hoglin`、`zoglin`（原生 Brain）
- [烈焰人](plans/nether/blaze.md)（走位/站位优化；火球与近战保留）
- [恶魂](plans/nether/ghast.md)（飞行走位/朝向优化；火球与反射保留）

### 末地（`plans/end/`）

- [潜影贝](plans/end/shulker.md)（保持原版）
- [末影人](plans/end/enderman.md)（战斗接近优化；传送/冻结/搬放/清目标保持原版）
- [末影螨](plans/end/endermite.md)（保持原版）

### Boss（`plans/boss/`）

- [凋灵](plans/boss/wither.md)（方案二“原版构件编排”已实现，AI 默认开启；D-32 生命上限游戏规则默认关闭，开启时可改生命上限为 600，原版机制不变；含侧头分火、三头合击、受击反压、破障取线）
- [末影龙](plans/boss/ender-dragon.md)（方案二“原版构件编排”已实现，AI 默认开启；D-32 生命上限游戏规则默认关闭，开启时可改生命上限为 1000，原版机制不变；含多发连射、越顶吐息、火球接冲撞、掠翼与目标优先级）

### 组合怪物（`plans/composite/`）

- [组合怪物](plans/composite/composite-mobs.md)：鸡骑士、僵尸马骑兵、蜘蛛骑士、骷髅陷阱骑兵、骆驼尸壳商队、僵尸鹦鹉螺骑兵、袭击中的劫掠兽骑手、猪灵骑疣猪兽、炽足兽骑手

### 事件（`plans/events/`）

- [袭击](plans/events/raid.md)
- [巡逻](plans/events/patrol.md)
- [试炼刷怪笼与不祥试炼](plans/events/trial-spawner.md)
- [僵尸攻城](plans/events/zombie-siege.md)
- [僵尸增援](plans/events/zombie-reinforcements.md)

## 源码核对基线

本设计以 **Minecraft 1.21.11 服务端官方源码 + NeoForge 21.11.48 源码** 为准。关键判断均来自源码类与方法（例如 `Mob.serverAiStep`、`Mob.updateControlFlags`、`GoalSelector.tick`、`Raider`、`PatrollingMonster`、`TrialSpawner`），而不是只依赖 Wiki 或旧版本经验。Wiki 只用于交叉核对原版行为描述。

## 明确不做的事

- 不改变原版战斗目标选择、伤害、攻击距离/冷却、移动速度、掉落、装备、药水、生成和既有首领属性；唯一生成变更是按袭击方案在波次中追加幻术师；目标选择例外是女巫治疗目标筛选（D-24）、恶魂首次索敌垂直过滤在 `enableGhast` 开启时由 ±4 放宽到 ±16（关闭回退原版）、末影龙合法玩家目标选择/多发连射（D-30）与凋灵侧头目标分配/合击聚焦（D-31），后两者不改目标类型、不向其他实体传播。属性例外仅为 D-32：默认关闭的“BOSS增强”游戏规则开启时把凋灵/末影龙的最大生命值改为规则值（默认 600/1000），新生成的 Boss 以新上限满血开始；已存在且受伤的 Boss 不补满、不缩放，原本满血的 Boss 随上限变化同步到新满值，不改其他机制。
- MobMind 不生成、不晋升首领，只识别原版或整合包已经存在的首领/关系。
- 不在工作线程读取世界、实体或可变注册表。
- 不把 AI 状态写入 NBT，不做跨存档持久化。
- 凋灵按 D-31、末影龙按 D-30 使用各自独立 Boss 原版构件编排（已实现，AI 默认开启），不进入 Brain、团队、角色或首领关系层，见各自专项文档。D-32 的生命上限游戏规则独立于这两套 AI 方案，默认关闭。
- 当前不做数据包自定义档案，也不承诺稳定第三方扩展 API。
- 不合并组合怪物（骑手 + 坐骑）为单一 Agent；组合只按 [组合怪物方案](plans/composite/composite-mobs.md) 修复已确认的原版 AI 缺陷，其余保持原版。当前实现见[组合怪物实现记录](implementation/composite-mobs.md)。
