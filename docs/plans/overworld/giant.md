# 巨人优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `giant`（巨人，未使用实体） |
| 维度 | 主世界（归类）；未使用（无生成） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

巨人（`giant`）是未使用的遗留实体：只有属性和光照寻路权重，没有注册 AI Goal 或 Brain。**本方案明确不覆盖：不建立 Brain 档案，不做 AI 优化，也不为它补充任何 AI 行为。**

- 不添加 Goal、Brain、目标选择、移动或攻击模板；不修改属性。
- 不创造生成、掉落、装备或刷怪蛋规则；不把巨人伪装成可用怪物。
- 只作为 [覆盖矩阵](../coverage.md) 中的“未使用/不覆盖”项保留，原版空白行为不变。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与属性

- `Giant extends Monster`；`createAttributes` 设置 `MAX_HEALTH 100`、`MOVEMENT_SPEED 0.5`、`ATTACK_DAMAGE 50`、`CAMERA_DISTANCE 16`；`xpReward` 继承 `Monster` 的 5。
- 只有 `getWalkTargetValue` 覆盖：返回 `level.getPathfindingCostFromLightLevels(pos)`，即按光照计算寻路权重。
- `Mob.registerGoals()` 为空，`Giant` 没有覆盖 `registerGoals`，因此 `goalSelector` 与 `targetSelector` 都是空的；也没有 Brain provider/`makeBrain` 或 `customServerAiStep` 中的 AI 逻辑。
- 默认的 `GroundPathNavigation` 仍然存在，但没有任何 Goal 使用它；实体不会自行寻路或攻击。

### 2.2 类型、生成与掉落

- `EntityType.GIANT` 为 `MobCategory.MONSTER`，尺寸 3.6 × 12，眼高 10.44，riding offset -3.75，client tracking range 10，并标记 `notInPeaceful()`。
- `SpawnPlacements` 为巨人注册了 `ON_GROUND` 与 `Monster::checkMonsterSpawnRules` 的生成放置检查；原版没有把它放进生物群系生成列表，也没有刷怪蛋，因此正常游戏中不自然生成，只能通过命令或整合包等方式创建。
- 战利品表为空（`VanillaEntityLoot` 添加空 `LootTable.lootTable()`）；没有设置装备、`finalizeSpawn` 或额外掉落逻辑。
- `Giant` 没有攻击、目标、移动或特殊状态逻辑可被 MobMind 增强或等价复现。

## 3. 不优化范围与理由

- **范围**：`giant` 的全部行为保持原版空白状态；不建立档案或任何 AI 覆写。
- **理由**：
  - 原版巨人没有 AI Goal、目标选择或 Brain，也没有可用来表达“优化后行为”的原版机制；凭空添加目标、移动或攻击会创造原版没有的新能力。
  - 它的属性、空战利品表和实体类型参数可以被命令或整合包直接观察，改写这些会改变既有命令/数据包/整合包行为。
  - 覆盖矩阵把它归类为“未使用/不覆盖”；该结论以 1.21.11 + NeoForge 21.11.48 源码为准，不为巨人预留 AI 档案。
- 不启用 Boids、Retreat、队伍、角色、共享目标或新目标传播。

## 4. 保留项

- 属性：生命 100、速度 0.5、攻击 50、camera distance 16、`xpReward` 5。
- 空的 `goalSelector`/`targetSelector`、没有 Brain、没有 `customServerAiStep` 逻辑；默认 `GroundPathNavigation` 存在但未被使用。
- `getWalkTargetValue` 的光照寻路权重。
- `EntityType` 的怪物分类、3.6 × 12 尺寸、眼高 10.44、riding offset -3.75、client tracking range 10、`notInPeaceful()`。
- `SpawnPlacements` 注册、没有生物群系生成条目/刷怪蛋、空战利品表、无默认装备。
- 命令或整合包创建巨人时仍表现为原版“无 AI”实体。

## 5. 禁止项

- 不为巨人建立 Brain 档案，不注册巨人类档案，不添加 Goal、目标选择器或 `Brain`。
- 不添加攻击、移动、游走、追逐、逃跑或目标传播逻辑；不把巨人接入 `TacticalBrain`。
- 不修改生命、速度、攻击、camera distance、经验或其他属性；不修改 `getWalkTargetValue`。
- 不修改 `EntityType` 的分类、尺寸、眼高、riding offset、client tracking range、`notInPeaceful()`。
- 不添加生物群系生成条目、刷怪蛋、战利品表、装备或 `finalizeSpawn` 规则。
- 不把巨人伪装成普通怪物、首领或队伍成员；不分配角色、侧翼、共享目标。

## 6. 验收

- 不注册巨人档案；巨人不会出现 MobMind 的 Brain 接管、Goal 添加、Flag 禁用、目标快照/恢复或 PathService 请求。
- `summon giant` 或整合包创建的巨人仍为原版无 AI 行为：没有目标、没有移动、没有攻击。
- 属性（100、0.5、50、camera distance 16）、空的 GoalSelector、无 Brain、`getWalkTargetValue` 的光照权重保持一致。
- `EntityType` 参数、`SpawnPlacements` 注册、生物群系生成列表、刷怪蛋与空战利品表不被 MobMind 修改。
- 覆盖矩阵保持“未使用/不覆盖”；不出现队伍、角色、共享目标或目标传播。
- 不因巨人存在而影响僵尸等其它种族档案；不产生任何路径请求、目标快照或旧宿主残留。

## 7. 参考

- 源码：`net.minecraft.world.entity.monster.Giant`、`Monster`、`Mob`、`EntityType`、`SpawnPlacements`、`VanillaEntityLoot`。
- Wiki：[Giant](https://minecraft.wiki/w/Giant)。
