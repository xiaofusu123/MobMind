# 专项方案索引

| 项目 | 内容 |
| --- | --- |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 |
| 架构入口 | [怪物 AI 架构](../architecture/mob-ai.md) |
| 文档结构 | 优化结论 → 原版机制与约束 → 优化内容（或“不优化范围与理由”） → 保留项/禁止项 → 机制驱动 → 参数 → 验收 → 参考（保持原版的文档可省略不适用的章节） |
| 目录分类 | `overworld/` 主世界、`nether/` 下界、`end/` 末地、`boss/` Boss、`composite/` 组合怪物、`events/` 事件 |

本目录用**文件夹**分类：种族文档放入对应**维度**文件夹（按主题归类：僵尸、骷髅等归主世界，末影人、末影螨归末地），**Boss** 单独放在 `boss/`，**组合怪物**单独放在 `composite/`，**事件**文档放在 `events/`。种族文档内部再分变种，事件文档内部再分事件成员/状态。文件夹是归类，文档头部的 `维度` 行记录实际生成维度。

**覆盖范围**：1.21.11 源码中按 `Monster`/`Enemy` 继承链统计到 41 个具体敌对类；39 个非 Boss 敌对类已有种族文档（变种归入所属种族文档），2 个 Boss（凋灵、末影龙）也有专项文档，分别按 D-31、D-30 采用“原版构件编排”并已实现（两套 AI 默认开启）。原生 Brain 组有独立适配器方案（保持原生 Brain）。组合怪物单列在 `composite/composite-mobs.md`；幻术师加入袭击生成。Boss 另有默认关闭的 D-32 世界游戏规则（凋灵 600、末影龙 1000，只改上限，创建世界时可设置）。完整清单见 [覆盖矩阵](coverage.md)。

## 1. 按维度与组合分类

### 1.1 主世界（`overworld/`）

| 文档 | 包含变种 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [pillager.md](overworld/pillager.md) | `pillager` | GoalSelector | 非巡逻、有目标、持弩的个体战斗；袭击共享小队中的 `HOLD_RANGE` 与 Boids 队形 |
| [vindicator.md](overworld/vindicator.md) | `vindicator` | GoalSelector | 非 Johnny、非巡逻的近战与门机制；袭击共享小队中的 `PRESSURE`/`FLANK` |
| [evoker.md](overworld/evoker.md) | `evoker` | GoalSelector/法术 | 移动/站位优化；法术状态由等价驱动保留；袭击中支援跟随，不分配战斗角色 |
| [witch.md](overworld/witch.md) | `witch` | GoalSelector/药水 | 走位/治疗目标筛选/确定性自饮/投掷决策；袭击中支援跟随，迅捷自饮可用于跟随；不改属性、药水与投掷数值 |
| [ravager.md](overworld/ravager.md) | `ravager` | GoalSelector/大型 | 重型近战；袭击共享小队中仅 `PRESSURE`，Boids 队形 |
| [spider.md](overworld/spider.md) | `spider`、`cave_spider` | GoalSelector | 保留爬墙/跳跃/亮度规则；洞穴蜘蛛单列参数 |
| [silverfish.md](overworld/silverfish.md) | `silverfish` | GoalSelector/方块 | 保持原版 |
| [guardian.md](overworld/guardian.md) | `guardian`、`elder_guardian` | GoalSelector/水下 | 水下导航与 Beam 状态机保留 |
| [creeper.md](overworld/creeper.md) | `creeper` | GoalSelector/引爆 | 接近/走位优化；`CreeperSwellDriver` 保留膨胀方向；爆炸保持原版 |
| [phantom.md](overworld/phantom.md) | `phantom` | GoalSelector/飞行 | 仅 SWOOP 俯冲走位优化；CIRCLE/锚点/体型/伤害/猫驱赶不变 |
| [vex.md](overworld/vex.md) | `vex` | GoalSelector/飞行 | 保持原版 |
| [breeze.md](overworld/breeze.md) | `breeze` | **原生 Brain** | NativeBrainAdapter：只读上下文 + 有界移动叠加 |
| [warden.md](overworld/warden.md) | `warden` | **原生 Brain** | NativeBrainAdapter：只读上下文，不接管移动 |
| [creaking.md](overworld/creaking.md) | `creaking` | **原生 Brain** | NativeBrainAdapter：只读上下文，不接管移动 |
| [zombie.md](overworld/zombie.md) | `zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin` | GoalSelector | 成人僵尸/尸壳近战、长矛、村庄移动、海龟蛋、首领随行、Boids；变种单列 |
| [skeleton.md](overworld/skeleton.md) | `skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton` | GoalSelector | 持弓骷髅/流浪者；Bogged/Parched 按实体间隔；凋灵骷髅近战单列 |
| [slime.md](overworld/slime.md) | `slime`、`magma_cube` | GoalSelector/跳跃 | 保持原版 |
| [illusioner.md](overworld/illusioner.md) | `illusioner` | GoalSelector/法术/弓 | 移动/站位优化；法术与弓由等价驱动保留；加入袭击生成；支援跟随，不分配战斗角色 |
| [giant.md](overworld/giant.md) | `giant` | 无 AI/未使用 | 不覆盖 |

### 1.2 下界（`nether/`）

| 文档 | 包含变种 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [piglin.md](nether/piglin.md) | `piglin`、`piglin_brute` | **原生 Brain** | NativeBrainAdapter：只读上下文 + 有界移动叠加 |
| [hoglin.md](nether/hoglin.md) | `hoglin`、`zoglin` | **原生 Brain** | NativeBrainAdapter：只读上下文 + 有界移动叠加 |
| [blaze.md](nether/blaze.md) | `blaze` | GoalSelector/悬浮 | 走位/站位优化；`BlazeAttackDriver` 保留火球/近战；高度/缓降不变 |
| [ghast.md](nether/ghast.md) | `ghast` | GoalSelector/飞行 | 飞行走位/朝向优化；`enableGhast` 开启时首次索敌垂直过滤 ±16（关闭回退 ±4）；`GhastShootFireballGoal` 保留；反射/爆炸不变 |

### 1.3 末地（`end/`）

| 文档 | 包含变种 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [shulker.md](end/shulker.md) | `shulker` | GoalSelector/附着 | 保持原版 |
| [enderman.md](end/enderman.md) | `ender_man` | GoalSelector/中立 | 战斗接近/站位优化；传送/冻结/搬放/白天清目标保持原版 |
| [endermite.md](end/endermite.md) | `endermite` | GoalSelector | 保持原版 |

### 1.4 Boss（`boss/`）

| 文档 | 包含实体 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [wither.md](boss/wither.md) | `wither` | GoalSelector + 实体回调 | 方案二“原版构件编排”已实现（AI 默认开启）：默认保留属性，三头参数与终局保留；含侧头分火、三头合击、受击反压与破障取线；D-32 游戏规则可把生命上限设为 600 |
| [ender-dragon.md](boss/ender-dragon.md) | `ender_dragon` | `EnderDragonPhaseManager` | 方案二“原版构件编排”已实现（AI 默认开启）：默认保留属性，阶段 ID 与终局保留；含多目标多发连射、越顶吐息、火球接冲撞、掠翼与受击回应目标优先；D-32 游戏规则可把生命上限设为 1000 |

### 1.5 组合怪物（`composite/`）

| 文档 | 范围 | 维度 | 优化结论 |
| --- | --- | --- | --- |
| [composite-mobs.md](composite/composite-mobs.md) | 骑乘/同组生成组合 | 主世界、下界 | 修复骑乘组合的原版 AI 缺陷；其余保持原版；普通档案在骑乘状态释放 |

## 2. 按事件分类（`events/`）

| 文档 | 范围 | 优化结论 | 相关种族/组合 |
| --- | --- | --- | --- |
| [raid.md](events/raid.md) | 袭击、波次队长、旗帜继承、共享穿村移动、小队与战斗角色、幻术师入袭击 | 只读 Provider；按波次识别队长；共享路线/支援跟随/Boids 队形/战斗角色不要求共同目标；波次追加幻术师生成 | 掠夺者、卫道士、唤魔者、幻术师、劫掠兽、女巫；组合中的劫掠兽骑手 |
| [patrol.md](events/patrol.md) | 巡逻队/巡逻队长 | 保持原版；只读上下文，不授权角色 | 掠夺者、卫道士 |
| [trial-spawner.md](events/trial-spawner.md) | 试炼刷怪笼、不祥试炼 | 只读 per-spawner 上下文；47 格硬约束（安全余量 45 格） | 骷髅、旋风人等试炼成员 |
| [zombie-siege.md](events/zombie-siege.md) | 僵尸攻城 | 不建立专属 Provider/模式；使用普通僵尸档案 | 僵尸 |
| [zombie-reinforcements.md](events/zombie-reinforcements.md) | 僵尸增援 | 保留原版；不转队伍 | 僵尸及继承其回调的变种 |

事件实现状态、Provider 边界与验证记录见 [事件实现记录](../implementation/events.md)。

## 3. 共同约束

以下约束由多个专项共享；各文档不重复展开。

### 3.1 目标上下文与无目标例外

- 没有等价机制的无目标行为保持原版：巡逻、庆典、避日、村庄游走、逃跑、随机游走等。
- 档案只在实体有合法目标、满足前置条件时接管；目标消失或上下文结束即释放。
- 需要在无目标上下文接管的档案，必须先在该种族/事件文档中给出等价驱动。
- 袭击的共享穿村移动 Goal 已作为无目标例外实现：它只负责行进，不进入 Brain、不读取/写入攻击目标；村外仍由原版 `PathfindToRaidGoal` 招募和接近。其余无目标行为继续按原版。

### 3.2 接管时的目标与冷却

- 接管前快照已有目标；旧 Goal 的 `stop()` 清空目标后，如果目标选择器尚未选出新目标且快照目标仍合法，恢复旧目标。
- 不覆盖目标选择器刚选出的新目标。
- 接管时取消已开始的攻击/蓄力，并按原版完整间隔重新计时；不得利用丢失的冷却更快出手。
- 这适用于所有使用原版攻击 Goal 的档案（近战、弓、弩、长矛）。

### 3.3 Flag 守护与完整 tick 边界

- `Mob.updateControlFlags()` 每 5 tick 重新设置 MOVE/LOOK/JUMP；接管期间必须在每个实体 AI tick 前重新保证禁用。
- 接管/释放只在完整 AI tick 边界；半 tick 不改变 Flag，不启动新宿主。
- 以上见架构 D-03、D-18。

### 3.4 协同层级上限

- 个体型：不进入队伍，不获得角色/侧翼。
- 群体随行：只在有档案认可的原版首领/关系时，提供有限移动锚点/共享移动任务；不共享战斗目标，不分配角色。
- 袭击小队（移动组织）：只在 active raid + 波次时成立；不要求共同攻击目标或目标存在，可包含无目标与支援单位；共享穿村路点、支援跟随和 Boids 队形只改变移动，不写目标。
- 战斗角色：只在袭击小队、成员有自身合法目标、档案允许且 Brain 接管时生效；该波队长存活仍是 Brain 释放/旗帜继承的原规则，不要求共同目标；角色必须有驱动消费，只缩小站位/移动策略，不改目标/数值/攻击节奏。
- 队长只承担旗帜与继承，不是指挥官；无队长时 Brain 释放以让旗帜继承，但无目标共享移动 Goal 不被阻塞。组合单位按一个移动所有者计入编队。
- 各档案的上限见各自文档。

### 3.5 原生 Brain 与 Boss

- 原生 Brain 生物（猪灵、疣猪兽、旋风人、监守者、嘎枝）不套用 GoalSelector `TacticalBrain` 或宿主 Goal/Flag 接管；通过独立 `NativeBrainAdapter` 保留原生 Brain，目标只读，不写攻击目标记忆。
- 凋灵按 D-31、末影龙按 D-30 采用各自独立 Boss 原版构件编排并已实现（均默认开启），不进入 `TacticalBrain`/`NativeBrainAdapter`、队伍、角色或首领关系；默认不改属性与构件参数，也不注册 Provider。D-32 的默认关闭 BOSS增强世界游戏规则把两个 Boss 的 `MAX_HEALTH` 上限按规则设为 600/1000，并让新生成的 Boss 以新上限满血开始；已受伤的已存在 Boss 不补满，原本满血的 Boss 随上限变化同步到新满值；不改其他机制，也不启用/停用 D-30/D-31 的 AI。见 [凋灵](boss/wither.md)、[末影龙](boss/ender-dragon.md)、[Boss 实现记录](../implementation/boss.md) 与架构第 17 节。

### 3.6 变种放入所属种族文档

- 一个种族一份文档；变种（如 `husk`、`drowned`、`stray`、`bogged`、`cave_spider`、`magma_cube`）在该种族文档内部单列差异与专属参数。
- 不按变种拆成独立文档；事件仍单独成文。

### 3.7 组合怪物

- 骑手 + 坐骑等组合不合并成单一 Agent/Brain；普通种族档案在骑乘/载客状态释放。
- 组合按已确认的原版 AI 缺陷做定向修复（移动所有者、坐骑攻击、原生 Brain 干扰、速度来源、僵尸鹦鹉螺冲刺目标）；其余保持原版，详见 [组合怪物](composite/composite-mobs.md) 与[组合怪物实现记录](../implementation/composite-mobs.md)。

### 3.8 安全移动

- 所有受管地面移动者的普通行进、游走、站位与接近段不得进入在其自身能力下无可返回路线的区域；无返回路线不是用于“停追”的理由，仅约束普通移动/搜索目标。
- 攻击目标在不可返回区域时：先在边缘可达位置争取让目标进入原版攻击范围；边缘仍无法命中才考虑进入，优先有返回路径，必要时也接受无返回路径；只有连进入路径都不存在时才回退，目标不清除。
- 部分路径只能作为安全前缀，不能当作完整到达；返回性必须按实体既有能力（步高、跳跃、浮水、爬墙、开门等）验证，不能只按水深判断，也不新增传送、搭方块、挖方块或速度修改。
- Boids 可在档案和群体关系允许时承担分离、聚合、对齐、队形和侧翼偏置（不再只做拥挤分离）；但不能单独决定进入不可返回区域，也不能替代导航。水生/飞行/攀爬/传送/原生 Brain/骑乘组合按各自能力或适配器处理。

## 4. 首领与关系来源（1.21.11 源码核对）

| 关系 | 权威读取方式 | 识别注意事项 | 相关文档 |
| --- | --- | --- | --- |
| 僵尸首领 | `Zombie` 的 `SPAWN_REINFORCEMENTS_CHANCE` / `MAX_HEALTH` 属性上的 `minecraft:leader_zombie_bonus` 修饰符 | 首领生成时同时获得增援加成、生命乘算加成、破门能力；`canBreakDoors` 单独不足以判定（普通僵尸也有 10% 可破门）；不能用当前血量/名称/外观；修饰符 ID 是私有常量，读取时用字符串 ID 并加固定测试 | [zombie](overworld/zombie.md) |
| 巡逻队长 | `PatrollingMonster.isPatrolLeader()`；`Raider.isCaptain()` 需要不祥旗帜 + 巡逻领导者 | 巡逻成员不一定有 `patrolTarget`（由队长广播）；`isPatrolling()` 是 protected，读取需要窄访问器或等价判定 | [patrol](events/patrol.md)、[pillager](overworld/pillager.md)、[vindicator](overworld/vindicator.md) |
| 袭击队长 | `Raider.getCurrentRaid()` + `Raid.getLeader(wave)` + `Raider.isCaptain()` | 队长是**按波次**存在的；`Raid.setLeader` 同时给队长戴不祥旗帜并标记 `patrolLeader`；`Raider.die` 会移除该波队长；原版另有拾取旗帜的继承 | [raid](events/raid.md) |
| 试炼刷怪笼成员 | `TrialSpawnerBlockEntity.getTrialSpawner().getStateData().pack().currentMobs()` | 这是刷怪笼的成员 UUID 集合，不是实体上的标记；通常没有首领 | [trial-spawner](events/trial-spawner.md) |
| 僵尸攻城 | 无 per-entity 标记；`VillageSiege` 直接创建普通 `Zombie`，spawn reason 为 `EVENT` | spawn reason 不持久化在实体上；不能按距离/夜晚/外观推断 | [zombie-siege](events/zombie-siege.md) |
| 僵尸增援 | `Zombie.hurtServer` 的受击逻辑；`HurtByTargetGoal` 的警报 | 增援生成时直接 `setTarget` 攻击者；`setAlertOthers` 只警报同具体类且参数是被排除的类型；不是持久队伍 | [zombie-reinforcements](events/zombie-reinforcements.md) |
| 组合控制 | `Mob.getControllingPassenger()` / `Entity.canControlVehicle()` / `EntityTypeTags.NON_CONTROLLING_RIDER` | 1.21.11 该标签只有 slime、magma_cube；多数敌对生物可作为控制乘客；`Ravager.updateControlFlags` 对 RAIDERS 有例外 | [composite-mobs](composite/composite-mobs.md) |
| Boss 本体 | `EntityType.WITHER` / `EntityType.ENDER_DRAGON`；末影龙战斗由 `EndDragonFight.getDragonUUID()` 绑定 | 凋灵按 D-31、末影龙按 D-30 设计；D-32 的默认关闭生命上限开关独立。二者都不作为团队/角色首领来源；不通过血量、名称或阶段推断成员关系 | [wither](boss/wither.md)、[ender-dragon](boss/ender-dragon.md) |

## 5. 原版目标传播 / 移动任务传播清单

MobMind 不新增传播，但以下原版机制必须保留或由驱动等价复现：

| 机制 | 所在位置 | 1.21.11 行为 | 接管后的处理 |
| --- | --- | --- | --- |
| 受击后的同类警报 | `targetSelector` 中的 `HurtByTargetGoal` | 受击者把攻击者设为目标，并通知 follow range 水平、±10 格内同具体类、尚无目标且未与攻击者结盟的同类；`setAlertOthers(X)` 的 X 被排除 | `targetSelector` 保留，因此通常自动保留；不要清空目标或干涉 |
| `goalSelector` 中的目标警报 | 某些 `Raider` 的 `HoldGroundAttackGoal` | 非袭击、正在巡逻、目标存在、未 aggressive 且最后受击者不是玩家时，停止导航并让 8 格内的 `Raider` 同步目标 | 巡逻不接管，保持原版 |
| 增援继承攻击者目标 | `Zombie.hurtServer` | 困难难度、概率通过时在 50 次尝试中生成同类增援，`setTarget` 攻击者 | 回调不被 Flag 影响，保留；接管时目标快照要防止误清 |
| 巡逻目标同步 | `PatrollingMonster.LongDistancePatrolGoal` | 队长到达/选中新巡逻点后，把巡逻点写给 16 格内可加入巡逻的同伴；失败后 200 tick 冷却 | 原版已有；巡逻不接管 |
| 袭击队长旗帜继承 | `Raider.ObtainRaidLeaderBannerGoal` + `Raider.pickUpItem` | 袭击中当前波次无队长时，袭击者寻路拾取不祥旗帜，成为新队长并写入 `Raid` | 机制驱动必须保留；无队长时释放回原版 |
| 试炼刷怪笼成员跟踪 | `TrialSpawner.tickServer` | 存活成员超过 47 格、死亡/移除/跨维度后不再计入 `currentMobs` | 只读上下文 + 硬约束；不得把成员带出 47 格 |
| 骑乘控制 | `Entity.startRiding` / `Mob.getControllingPassenger` / `updateControlFlags` | 乘客与坐骑的控制权分离；控制骑手通过 `Mob.getNavigation()/getMoveControl()` 委托驱动坐骑；多数 Mob 可成为控制乘客；`Ravager` 对 RAIDERS 有例外 | 按组合怪物文档的修复规则处理；普通档案在骑乘状态释放 |

袭击中的跨兵种本地喊话/集火暂不实现：不新增目标传播，不写 `setTarget`。后续如要讨论，必须作为独立例外明确目标合法性、范围与回退。

## 6. 共享参数起点

| 参数 | 起点 | 说明 |
| --- | --- | --- |
| 完整/降级/释放半径 | 16 / 32 / 32+滞回 | 见架构 |
| 角色更新/最短保持 | 20 / 40 tick | 仅袭击小队战斗角色 |
| 群体随行邻近/退出半径 | 16 / 24 格 | 群首领随行；袭击小队按事件/波次/编队台账维护 |
| 共享穿村路点检查 | 20 tick | 仅袭击、村内、无目标；路点安全可达且可返回 |
| 小队编队上限 | 6 | 袭击共享移动/角色；超出拆稳定编队 |
| 失败退避上限 | 30 秒 | 路径失败 |
| 单 Agent 路径请求间隔 | 10 tick | 失败退避 |

专有参数以各文档为准。
