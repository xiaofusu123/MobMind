# MobMind

MobMind 是面向 **Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21** 的敌对生物 AI 增强模组。它保留原版目标选择、战斗数值、掉落、装备与特殊机制，重点改善怪物如何使用已有能力：接近路线、站位、队形、群体协同和 Boss 构件编排。

| 项目 | 内容 |
| --- | --- |
| Minecraft | 1.21.11 |
| NeoForge | 21.11.48 |
| Java | 21 |
| 当前版本 | 1.0.0 |
| 运行位置 | 服务端 |
| 许可证 | All Rights Reserved |

## 功能

- **通用接管基座**：完整 AI tick 边界接管/释放、Flag 守护、目标快照恢复、攻击冷却保守重置、异常回退、完整/降级细节层和可逆的 `MoveControl` 移动叠加。
- **GoalSelector 档案**：末影人、烈焰人、恶魂、僵尸类、骷髅类、刌民（掠夺者、卫道士、唤魔者、幻术师、劫掠兽、女巫）、蜘蛛/洞穴蜘蛛、守卫者/远古守卫者、苦力怕、幻翼。
- **战斗与安全移动**：近战、弓、弩、长矛、三叉戟、法术和投掷驱动；`SafeMovement` 优先使用可返回路径，追击目标时先尝试安全攻击边缘。
- **群体协同**：袭击小队、共享穿村路线、支援跟随、女巫跟随自饮、小队 Boids（分离、聚合、对齐、编队、侧翼）以及僵尸 Boids/首领随行。
- **事件上下文**：只读的袭击、巡逻、试炼刷怪笼上下文，提供 epoch 与移动硬约束。
- **原生 Brain 只读适配**：猪灵、猪灵蛮兵、疣猪兽、僵尸疣猪兽、旋风人、监守者、嘎枝；旋风人可在满足试炼约束时使用有界移动叠加。
- **组合怪物**：鸡骑士、蜘蛛骑士、袭击劫掠兽骑手、骆驼尸壳商队、僵尸鹦鹉螺骑兵的移动所有权修复。
- **Boss 编排**：末影龙与凋灵的原版构件编排；可选的世界游戏规则“BOSS增强”修改两个 Boss 的生命上限。
- **Layered 异步寻路**：可选、默认关闭的异步地面寻路后端；Native 仍是默认与回退。

## 安装

1. 安装对应版本的 NeoForge 21.11.48。
2. 将 `mobmind-1.0.0.jar` 放入服务端的 `mods/` 目录。
3. 启动服务器或单人世界。

客户端无需安装；模组只改变服务端 AI 行为。

## 配置

服务端配置位于 `config/mobmind-server.toml`。主要开关：

- `enableTacticalBrains`：GoalSelector 档案总开关。
- `enableEnderman`、`enableBlaze`、`enableGhast`、`enableZombie`、`enableSkeleton`、`enablePillager`、`enableVindicator`、`enableEvoker`、`enableIllusioner`、`enableRavager`、`enableWitch`、`enableSpider`、`enableGuardian`、`enableCreeper`、`enablePhantom`：逐档案开关。
- `enableRaidSquad`、`enableRaidRoles`、`enableRaidBoids`、`enableSafeMovement`：袭击协同与安全移动。
- `enableCompositeMobs` 及 `enableChickenJockey`、`enableSpiderJockey`、`enableRavagerRider`、`enableCamelHuskCaravan`、`enableZombieNautilusJockey`：组合怪物控制层。
- `enableNativeReadOnlyContext`、`enableBreeze`、`enableWarden`、`enableCreaking`、`enableNativeMovementOverlay`：原生 Brain 适配。
- `enableLayeredPathfinding`（默认 `false`）及 `layered*` 参数：异步寻路后端。
- `enableWitherBossAI`、`enableEnderDragonBossAI`：Boss 编排。

Boss 生命上限由世界游戏规则控制，可在创建世界时或通过 `/gamerule` 设置：

| 游戏规则 | 默认值 | 说明 |
| --- | --- | --- |
| `mobmind:boss_enhancement` | `false` | 是否启用 Boss 生命上限增强 |
| `mobmind:wither_max_health` | `600` | BOSS增强开启时的凋灵生命上限 |
| `mobmind:ender_dragon_max_health` | `1000` | BOSS增强开启时的末影龙生命上限 |

## 构建

需要 JDK 21。仓库自带 Gradle Wrapper：

```powershell
.\gradlew build
```

构建产物：

```text
build/libs/mobmind-1.0.0.jar
```

运行 GameTest：

```powershell
.\gradlew runGameTestServer
```

当前共注册 53 个 MobMind 用例，另有 1 个原版默认用例；1.0.0 本地验证结果为 54 个全部通过。

## 发布

- GitHub Releases：[MobMind Releases](https://github.com/xiaofusu123/MobMind/releases)
- 版本标签：`v1.0.0`
- 发布附件：`mobmind-1.0.0.jar`

## 文档

- [文档导航](docs/README.md)
- [怪物 AI 架构](docs/architecture/mob-ai.md)
- [优化方向与调整方案](docs/architecture/optimization-directions.md)
- [敌对生物覆盖矩阵](docs/plans/coverage.md)
- [实现记录](docs/implementation/)
- [专项方案索引](docs/plans/README.md)

## 边界

- 不新增目标选择或目标传播；目标仍由原版 `targetSelector` / 原生 Brain 产生。恶魂的首次索敌垂直过滤、女巫治疗目标筛选和 Boss 自身目标选择是文档中列出的窄例外。
- 不改变伤害、攻击距离、攻击冷却、移动速度属性、掉落、经验和生成规则。
- Boss 生命上限例外由“BOSS增强”世界游戏规则独立控制，默认关闭；规则值不变时不覆盖外部对 `MAX_HEALTH` 基点的修改。
- 不写 NBT，不保存跨存档 AI 状态，不新增客户端同步数据。
- 原生 Brain 生物不接入 GoalSelector `TacticalBrain`；Boss 使用独立编排层。
- `Retreat`、集火和跨兵种目标传播尚未实现。

## 许可证

模组代码按 `All Rights Reserved` 发布。NeoForge MDK 模板文件适用 [TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt) 中的 MIT 许可。
