# 僵尸攻城优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 事件 |
| 范围 | Java 版 `VillageSiege` 生成的普通僵尸 |
| 维度 | 主世界（村庄） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关种族 | [僵尸与尸壳](../overworld/zombie.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

**不为僵尸攻城建立 per-entity 模式或专属 Provider，也不新增“攻城专用”AI。** 1.21.11 源码中，攻城僵尸就是普通 `Zombie`；生成时使用的 `EntitySpawnReason.EVENT` 不持久化在实体上，也没有成员列表。它们使用与普通僵尸完全相同的 AI。

因此：

- 不推断“这只僵尸正在攻城”；不按离村庄距离、时间、人数、外观加隐藏标记，也不伪造成员标记；
- 不按攻城事件给僵尸分配角色、包抄、目标传递或额外首领；
- 攻城僵尸使用普通僵尸档案（如该档案通过机制验收）；有原版僵尸首领时按 [zombie.md](../overworld/zombie.md) 的识别规则处理，不创建/晋升首领；
- 原版攻城的生成规模、位置、时间、增援、照明/村庄条件和 `VillageSiegeEvent` 保持原样；
- 事件级信息（例如“当前有攻城事件”）只用于调试/日志/性能，不喂给行为，不作为个体行为授权。

## 2. 原版机制与约束（源码核对）

### 2.1 触发与生成

`VillageSiege.tick`（Java 版 `CustomSpawner`）：

- 只在非白天且 `spawnMonsters` 条件允许时处理；否则重置为 `SIEGE_DONE` 并清除 `hasSetupSiege`；
- 在 `dayTime % 24000 == 18000`（午夜）时以 10% 概率决定当夜是否攻城（`random.nextInt(10) == 0`）；
- 决定后每 tick 尝试 `tryToSetupSiege`，直到成功或条件不再满足；
- `tryToSetupSiege` 遍历非旁观玩家：玩家所在位置必须是 logical village，且生物群系不在 `BiomeTags.WITHOUT_ZOMBIE_SIEGES`；以玩家为中心、半径 32 格随机选起点（10 次尝试），在该点附近按生成规则找位置；成功时发布 NeoForge `VillageSiegeEvent`，可被取消（取消时本次设置失败并返回）；
- 成功后 `zombiesToSpawn = 20`、`nextSpawnTime = 0`；`tick` 在 `nextSpawnTime` 为 0 时将其置为 2 并立即尝试生成一只，之后每 tick 递减，即约每 3 tick 尝试生成一只；`zombiesToSpawn` 在每次 `trySpawn` 调用后递减，不因该次是否找到位置而回退；找不到位置时不会补足数量；
- `findRandomSpawnPos` 在起点周围 16×16 水平范围（坐标各 ±8、10 次尝试）找 `Heightmap.Types.WORLD_SURFACE` 位置，并要求该位置仍是村庄且 `Monster.checkMonsterSpawnRules(EntityType.ZOMBIE, level, EntitySpawnReason.EVENT, blockpos, random)` 通过；
- `trySpawn` 只创建 `EntityType.ZOMBIE`（不是尸壳/溺尸等）；`create(level, EntitySpawnReason.EVENT)` 后 `finalizeSpawn(..., EVENT, null)`，再 `snapTo` 并 `addFreshEntityWithPassengers`；不保存该僵尸的引用；
- spawn reason 只用于生成时的回调/事件，不写入实体持久数据；源码没有给僵尸写“siege”标记，也没有保存成员列表；
- 攻城僵尸与普通僵尸一样可以被增援、首领生成/属性、照明、村庄目标等影响；原版没有独立的攻城 AI 状态。

### 2.2 无 per-entity 标记

- `VillageSiege` 只保存 `hasSetupSiege`、`siegeState`、`zombiesToSpawn`、`nextSpawnTime`、`spawnX/Y/Z` 等**事件级/生成器级**状态；不保存每只僵尸的引用。
- `Zombie` 没有“siege”字段或 NBT 标签；`finalizeSpawn` 的 `EntitySpawnReason.EVENT` 不是持久状态。
- 生成后，僵尸可以被增援、转换、死亡、被其他实体替换；成员关系没有稳定数据源。
- `VillageSiegeEvent` 是事件级（设置/取消），不是 per-entity 成员事件；它在设置攻城时发布，不提供每只僵尸的归属。

### 2.3 与其他原版事件的关系

- 攻城僵尸仍可用原版 `VillageSiege` 生成时的 `finalizeSpawn` 获得普通僵尸的装备、属性、首领概率等；
- 攻城中的僵尸仍可触发 `Zombie.hurtServer` 的增援与 `HurtByTargetGoal` 的警报；
- 攻城是 Java 版机制；Wiki 记载 Bedrock 已因 bug 移除，本方案只针对 Java 1.21.11。

## 3. 优化内容

- **无专项 AI 优化**：不建立攻城 per-entity 模式，不新增攻城专属 Provider；攻城僵尸按普通僵尸档案运行（见 [zombie.md](../overworld/zombie.md)）。
- 不伪造成员标记，不把攻城僵尸从普通僵尸档案中拆出；原版僵尸首领仍按原版属性修饰符识别，不由攻城事件产生。
- 保留原版攻城生成/事件/首领/增援/光照/村庄规则。
- 事件级信息只用于调试/日志/性能；不喂给行为，不建立实体成员关系。

## 4. 保留项

- `VillageSiege` 的触发条件（非白天、`spawnMonsters`）、午夜 10% 概率、`hasSetupSiege`/`siegeState`/`zombiesToSpawn`/`nextSpawnTime` 状态机。
- 玩家/村庄/群系检查（`BiomeTags.WITHOUT_ZOMBIE_SIEGES`）、半径 32 格起点、10 次尝试、16×16 生成范围、`WORLD_SURFACE` 高度图、村庄与 `Monster.checkMonsterSpawnRules(..., EVENT, ...)` 检查。
- 生成数量 20、约 3 tick 的尝试间隔、`EntitySpawnReason.EVENT`、只生成普通 `ZOMBIE`、`finalizeSpawn` 与 `snapTo`。
- NeoForge `VillageSiegeEvent` 的发布与可取消语义。
- 攻城僵尸沿用普通僵尸的原版装备/属性/首领概率/增援/受击警报/村庄目标选择。
- 普通僵尸档案（在通过机制验收后）及其个体行为。
- 事件级调试/日志/性能信息。

## 5. 禁止项

- 不增加 `siege` 标记/NBT/同步数据/隐藏 AI 模式；不伪造或补写成员标记。
- 不按离村庄距离、夜晚、人数、时间、生成点、外观推断“攻城成员”。
- 不给攻城僵尸角色、包抄、目标共享、额外首领或攻击节奏控制。
- 不修改 `VillageSiege` 的触发概率、生成数量、生成间隔、生成位置、照明/群系/游戏规则条件。
- 不通过 `setTarget`/生成/替换实体来“补齐”攻城成员。
- 不把 `VillageSiegeEvent` 当作 per-entity 上下文 Provider；不把事件级信息喂给行为。
- 不为攻城建立 per-entity 模式或专属 Provider；不从攻城事件创建首领或晋升首领。
- 不改变普通僵尸的数值、冷却、掉落、生成与目标选择/传播；不硬编码怪物类型或事件名到核心。

## 6. Provider 决策与约束

- **不实现 `VillageSiege` per-entity ContextProvider**：没有可靠成员关系，返回成员集合会违反架构“不可伪造/不可推断”的约束（见 [怪物 AI 架构](../../architecture/mob-ai.md)）。
- 攻城僵尸的血缘/生成来源不进入 Brain：它们按普通僵尸档案运行，只使用该档案已有的上下文与首领识别规则。
- 事件级信息（如“当前有 `VillageSiege` 设置”）可以用于调试/日志/性能，但不得作为个体行为授权，也不得据此输出成员集合或首领关系；事件级 ≠ 成员级。
- 不建立隐藏的实体成员关系；不缓存僵尸引用作为攻城成员；不跨维度/关卡保留事件级状态。
- 不把攻城与袭击/试炼/巡逻等上下文混合；若攻城僵尸同时具有其他上下文，按对应 Provider 与档案规则处理。

## 7. 验收与测试

- 攻城僵尸与普通僵尸使用同一档案/同一行为；不出现“距村近/午夜/在村庄内”就自动启用特殊行为。
- 攻城生成仍为普通 `Zombie`，`VillageSiegeEvent` 仍可取消；生成数量/间隔/位置/光照检查符合原版。
- 攻城僵尸仍可触发原版增援、受击警报、首领属性；MobMind 不新增/清除这些状态。
- 不写 NBT/不产生同步数据；卸载/重启后无残留攻城模式。
- 不存在 `VillageSiege` per-entity Provider；不伪造成员标记；事件级信息不改变行为。
- 通用接管测试与普通僵尸档案验收通过；核心中不存在攻城事件名分支。

## 8. 参考

- 源码：`net.minecraft.world.entity.ai.village.VillageSiege`（`tick`、`tryToSetupSiege`、`trySpawn`、`findRandomSpawnPos`）、`net.minecraft.world.entity.monster.zombie.Zombie`（`finalizeSpawn`、`hurtServer`）、`VillageSiegeEvent`。
- Wiki：[Zombie siege](https://minecraft.wiki/w/Zombie_siege)、[Zombie](https://minecraft.wiki/w/Zombie)。
