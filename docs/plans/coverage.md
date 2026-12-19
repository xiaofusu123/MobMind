# 敌对生物覆盖矩阵（1.21.11）

| 项目 | 内容 |
| --- | --- |
| 范围 | 敌对生物覆盖范围与各对象的优化结论 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 命名源码 |
| 方法 | 扫描 `net.minecraft.world.entity` 下类声明，按 `Monster` / `Enemy` 继承链统计具体敌对类 |
| 组织 | 按维度、Boss、组合与事件用文件夹分类：`overworld/`、`nether/`、`end/`、`boss/`、`composite/`、`events/`；每个种族一份文档，变种写入所属种族文档；事件单独成文 |

## 1. 结论

- 1.21.11 按 `Monster`/`Enemy` 继承链统计到具体敌对类 **41 个**。
- **39 个非 Boss 敌对类**已有种族文档（变种在所属种族文档内）：部分做 AI 优化，部分保持原版。
- **2 个 Boss（凋灵、末影龙）**也有专项文档，分别按 D-31、D-30 采用“原版构件编排”并已实现（两套 AI 默认开启，使用各自独立 Boss 编排层，不进入 Brain、团队、角色或首领关系层）；另有独立、默认关闭的 D-32“BOSS增强”世界游戏规则（默认 600/1000，只改上限，创建世界时可设置）。实现见 [Boss 实现记录](../implementation/boss.md)。
- 原生 Brain 组（猪灵、疣猪兽、旋风人、监守者、嘎枝）有专项文档，通过独立 `NativeBrainAdapter` 保留原生 Brain；监守者/嘎枝只提供只读上下文。
- 组合怪物（骑手 + 坐骑等）单列在 [composite/composite-mobs.md](composite/composite-mobs.md)，按已确认的原版 AI 缺陷做定向修复，其余保持原版；首轮实现与验证状态见[组合怪物实现记录](../implementation/composite-mobs.md)。
- 幻术师加入袭击生成（通过 NeoForge 扩展 `Raid.RaiderType` 追加 `MOBMIND_ILLUSIONER`），并优化其移动/法术/弓 AI。
- `camel_husk`、`zombie_nautilus` 不是 `Enemy`，属于坐骑/非敌对范围；作为组合成员在组合文档中记录，不纳入敌对类统计。

## 2. 按维度分类

### 2.1 主世界（`overworld/`）

| 种族文档 | 包含的实体/变种 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [pillager.md](overworld/pillager.md) | `pillager` | GoalSelector | 非巡逻、有目标、持弩的个体战斗；袭击共享小队中的 `HOLD_RANGE` 与 Boids 队形 |
| [vindicator.md](overworld/vindicator.md) | `vindicator` | GoalSelector | 非 Johnny、非巡逻的近战与门机制；袭击共享小队中的 `PRESSURE`/`FLANK` |
| [evoker.md](overworld/evoker.md) | `evoker` | GoalSelector/法术 | 移动/站位 + 法术等价驱动；袭击中支援跟随，不分配战斗角色 |
| [witch.md](overworld/witch.md) | `witch` | GoalSelector/药水 | 走位/治疗目标筛选/确定性自饮/投掷决策；袭击中支援跟随，迅捷自饮可用于跟随；不改属性、药水与投掷数值 |
| [ravager.md](overworld/ravager.md) | `ravager` | GoalSelector/大型 | 重型近战；袭击共享小队中仅 `PRESSURE` |
| [spider.md](overworld/spider.md) | `spider`、`cave_spider` | GoalSelector | 保留爬墙/跳跃/亮度规则 |
| [silverfish.md](overworld/silverfish.md) | `silverfish` | GoalSelector/方块 | 保持原版 |
| [guardian.md](overworld/guardian.md) | `guardian`、`elder_guardian` | GoalSelector/水下 | 水下导航与 Beam 状态机保留 |
| [creeper.md](overworld/creeper.md) | `creeper` | GoalSelector/引爆 | 接近/走位优化；膨胀/爆炸/掉落保持原版 |
| [phantom.md](overworld/phantom.md) | `phantom` | GoalSelector/飞行 | 仅 SWOOP 俯冲走位优化；CIRCLE/锚点/体型/伤害/猫驱赶不变 |
| [vex.md](overworld/vex.md) | `vex` | GoalSelector/飞行 | 保持原版 |
| [breeze.md](overworld/breeze.md) | `breeze` | **原生 Brain** | NativeBrainAdapter：只读上下文 + 试炼约束下的有界移动叠加（默认开启，可关闭） |
| [warden.md](overworld/warden.md) | `warden` | **原生 Brain** | NativeBrainAdapter：只读上下文 |
| [creaking.md](overworld/creaking.md) | `creaking` | **原生 Brain** | NativeBrainAdapter：只读上下文 |
| [zombie.md](overworld/zombie.md) | `zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin` | GoalSelector | 成人僵尸/尸壳近战、长矛、村庄移动、海龟蛋、首领随行、Boids；变种单列 |
| [skeleton.md](overworld/skeleton.md) | `skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton` | GoalSelector | 持弓骷髅/流浪者；Bogged/Parched 按实体间隔；凋灵骷髅近战 |
| [slime.md](overworld/slime.md) | `slime`、`magma_cube` | GoalSelector/跳跃 | 保持原版 |
| [illusioner.md](overworld/illusioner.md) | `illusioner` | GoalSelector/法术/弓 | 移动/站位 + 法术/弓等价驱动；加入袭击生成；支援跟随，不分配战斗角色 |
| [giant.md](overworld/giant.md) | `giant` | 无 AI/未使用 | 明确不覆盖 |

### 2.2 下界（`nether/`）

| 种族文档 | 包含的实体/变种 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [piglin.md](nether/piglin.md) | `piglin`、`piglin_brute` | **原生 Brain** | NativeBrainAdapter：只读上下文 + 有界移动叠加 |
| [hoglin.md](nether/hoglin.md) | `hoglin`、`zoglin` | **原生 Brain** | NativeBrainAdapter：只读上下文 + 有界移动叠加 |
| [blaze.md](nether/blaze.md) | `blaze` | GoalSelector/悬浮 | 走位/站位优化；三连火球/近战/缓降/高度补偿保持原版 |
| [ghast.md](nether/ghast.md) | `ghast` | GoalSelector/飞行 | 飞行走位/朝向优化；`enableGhast` 开启时首次索敌垂直过滤 ±16（关闭回退 ±4）；蓄力/爆炸/反射保持原版 |

### 2.3 末地（`end/`）

| 种族文档 | 包含的实体/变种 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [shulker.md](end/shulker.md) | `shulker` | GoalSelector/附着 | 保持原版 |
| [enderman.md](end/enderman.md) | `ender_man` | GoalSelector/中立 | 战斗接近优化；传送/冻结/搬放/白天清目标保持原版 |
| [endermite.md](end/endermite.md) | `endermite` | GoalSelector | 保持原版 |

### 2.4 Boss（`boss/`）

| 文档 | 包含实体 | AI 家族 | 优化结论 |
| --- | --- | --- | --- |
| [wither.md](boss/wither.md) | `wither` | GoalSelector + 实体回调 | 方案二“原版构件编排”已实现（AI 默认开启）：默认属性、三头参数与终局保留；含侧头分火、三头合击、受击反压与破障取线；D-32 游戏规则可把生命上限设为 600 |
| [ender-dragon.md](boss/ender-dragon.md) | `ender_dragon` | `EnderDragonPhaseManager` | 方案二“原版构件编排”已实现（AI 默认开启）：默认属性、阶段 ID 与终局保留；含多目标多发连射、越顶吐息、火球接冲撞、掠翼与受击回应目标优先；D-32 游戏规则可把生命上限设为 1000 |

### 2.5 组合怪物（`composite/`）

| 文档 | 范围 | 维度 | 优化结论 |
| --- | --- | --- | --- |
| [composite-mobs.md](composite/composite-mobs.md) | 骑乘/同组生成组合 | 主世界、下界 | 组合原版 AI 缺陷定向修复；普通档案在骑乘状态释放 |

## 3. 按事件分类（`events/`）

| 事件文档 | 范围 | 优化结论 | 相关对象 |
| --- | --- | --- | --- |
| [raid.md](events/raid.md) | 袭击、波次队长、旗帜继承、共享穿村移动、小队与战斗角色、幻术师入袭击 | 只读 Provider；共享路线/支援跟随/Boids 队形/战斗角色不要求共同目标；追加幻术师生成 | 掠夺者、卫道士、唤魔者、幻术师、劫掠兽、女巫；劫掠兽骑手 |
| [patrol.md](events/patrol.md) | 巡逻队/巡逻队长 | 保持原版；只读上下文，不授权角色 | 掠夺者、卫道士 |
| [trial-spawner.md](events/trial-spawner.md) | 试炼刷怪笼、不祥试炼 | 只读 per-spawner 上下文；47 格硬约束（安全余量 45 格） | 骷髅、旋风人等试炼成员 |
| [zombie-siege.md](events/zombie-siege.md) | 僵尸攻城 | 不建立专属 Provider/模式；使用普通僵尸档案 | 僵尸 |
| [zombie-reinforcements.md](events/zombie-reinforcements.md) | 僵尸增援 | 保留原版；不转队伍 | 僵尸及继承其回调的变种 |

事件实现细节与验证状态见 [事件实现记录](../implementation/events.md)。

## 4. 范围外

| 实体 | 原因 |
| --- | --- |
| `camel_husk`、`zombie_nautilus` | 非 `Enemy` 的坐骑/非敌对变体；在组合文档中记录，不在敌对覆盖范围 |
| 其他非敌对生物/动物/村民 | 不属于 MobMind 敌对 AI 范围 |

## 5. 共同门槛

无论哪个种族/事件，都必须满足：

- 归属清晰的 AI 家族（GoalSelector / 原生 Brain）；
- 被停掉的 Goal 清单与实体回调审计；
- 攻击/移动/特殊机制驱动；
- 原版目标传播/警报/首领/事件关系保留；
- 所属协同层级与可用上下文；
- 机制、路径、性能与回退验收；
- 原生 Brain 走独立适配器，不与 GoalSelector Brain 混用；
- 凋灵按 D-31、末影龙按 D-30 使用各自独立 Boss 原版构件编排层，不进入普通 Brain/团队/角色，不建立普通档案/适配器，不改阶段 id 和除 D-32 规定外的一切属性；D-32 默认关闭，开启时覆盖两者 `MAX_HEALTH` 并让新生成 Boss 以新上限满血开始（已受伤的已存在 Boss 不补满），不改变原版其他机制或 AI；
- 组合怪物不合并为单一 Agent，普通档案在骑乘状态释放；组合修复仅修正已确认的原版 AI 缺陷。

## 6. 参考

- 源码：`net.minecraft.world.entity` 下的 `Monster`、`Enemy`、`Mob` 继承链及各类 `registerGoals`/`Brain` 使用。
- [专项索引](README.md)、[怪物 AI 架构](../architecture/mob-ai.md)、[凋灵](boss/wither.md)、[末影龙](boss/ender-dragon.md)。
