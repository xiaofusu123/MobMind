# 试炼刷怪笼与不祥试炼优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 事件 |
| 范围 | Java 版 `trial_spawner` / 不祥试炼的只读上下文 |
| 维度 | 主世界（试炼密室） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

试炼刷怪笼提供的是**按刷怪笼分组的只读上下文**，不是首领/指挥关系。MobMind 把它用于：

- 读取每个刷怪笼当前的存活成员 UUID、已登记玩家、是否不祥、状态/冷却等；
- 给成员提供“同笼”关系，仅在成员种族档案开启 Boids 队形/分离时作为邻居来源；
- 给成员施加**硬性活动半径约束**；
- 不分配角色、不共享目标、不创造首领，不改变刷怪笼的生成/奖励/冷却/不祥试炼机制；不祥状态只读，不自动触发行为。

**硬约束结论**：原版 `TrialSpawner` 在成员实体不存在、不存活、跨维度或距离刷怪笼超过 47 格时不再把其计入 `currentMobs`（视为已击败/已离开）。Brain 如果让成员撤退/绕侧翼到 47 格外，会提前结束试炼或改变刷怪笼的计数。因此成员必须被约束在 **45 格**内（相对原版 47 格留 2 格安全余量）；若当前档案/行为无法保证半径，则该上下文不接管/释放，而不是放宽约束。

## 2. 原版机制与约束（源码核对）

### 2.1 状态数据（`TrialSpawnerStateData`）

- 字段（包级可见）：`detectedPlayers`（已登记玩家 UUID 集）、`currentMobs`（存活成员 UUID 集）、`cooldownEndsAt`、`nextMobSpawnsAt`、`totalMobsSpawned`、下一 spawnData、loot table 等。
- 公开读取：`TrialSpawner.getStateData()`，以及 `TrialSpawnerStateData.pack()` 返回的 `Packed` record（public record），其中有 `detectedPlayers()`、`currentMobs()`、`totalMobsSpawned()` 等访问器。**无需反射读取私有集合**。
- `TrialSpawnerBlockEntity.getTrialSpawner()` 是 public；`TrialSpawner.isOminous()`、`getState()`、`getStateData()` 是 public。
- 原版 `current_mobs` NBT 是 UUID 集合；`registered_players` 对应 `detectedPlayers`。
- `getState()` 的枚举值为 `INACTIVE`、`WAITING_FOR_PLAYERS`、`ACTIVE`、`WAITING_FOR_REWARD_EJECTION`、`EJECTING_REWARD`、`COOLDOWN`。

### 2.2 成员跟踪与 47 格

`TrialSpawner.tickServer`：

```text
this.data.currentMobs.removeIf(uuid -> shouldMobBeUntracked(level, pos, uuid));
```

`shouldMobBeUntracked` 判定成员“已离开/已击败”的条件：

- 实体不存在（`level.getEntity(uuid) == null`）；
- 不存活；
- 不在同一维度；
- `entity.blockPosition().distSqr(pos) > 47²`（`MAX_MOB_TRACKING_DISTANCE = 47`）。

`tickServer` 中若有成员被移出 `currentMobs`，还会把 `nextMobSpawnsAt` 重置为 `level.getGameTime() + activeConfig().ticksBetweenSpawn()`。`currentMobs` 被清空后，刷怪笼可能提前满足 `haveAllCurrentMobsDied()` 并进入奖励状态；这会改变事件节奏、奖励和玩家体验。

另外：

- `TrialSpawner.spawnMob` 使用 `EntitySpawnReason.TRIAL_SPAWNER` 生成实体；成功加入世界后返回实体 UUID，由状态机写入 `currentMobs`；生成的 Mob 会被 `setPersistenceRequired()`。`currentMobs` 记录的是 UUID，成员可以通过 `level.getEntity(uuid)` 解析。
- `TrialSpawnerStateData.isReadyToSpawnNextMob` 用 `currentMobs.size() < calculateTargetSimultaneousMobs(players)` 判断；`haveAllCurrentMobsDied()` 用 `currentMobs.isEmpty()`。
- 刷怪笼生成基于玩家数量缩放；`detectedPlayers` 存在状态数据里，用于计算额外玩家（`countAdditionalPlayers`）。
- 刷怪笼完成/奖励/冷却（默认 36000 tick，可通过 `target_cooldown_length` 配置）、不祥转换（`applyOminous`）都是原版流程；MobMind 不修改。

### 2.3 不祥试炼（`Ominous Trial`）

- 玩家带有 Bad Omen 被非不祥试炼刷怪笼检测到时，Bad Omen 转为 Trial Omen（按等级换算持续时间），该刷怪笼变为 ominous（`TrialSpawner.isOminous` / 方块状态 `ominous`）。
- 不祥试炼的主要变化：更强的装备/武器、额外弹射物、更多生物/额外同时数量、更好的奖励；这些在生成数据/配置/弹射物逻辑中实现，**不是通过给生物换一套 AI**。
- 转换为不祥时 `TrialSpawnerStateData.resetAfterBecomingOminous` 会移除现有 `currentMobs` 实体（先触发装备掉落）、清空 `currentMobs`、重置 `totalMobsSpawned`、按需清空 `nextSpawnData` 并重设下一生成时间与冷却结束时间；Brain 不应在转换瞬间依赖旧成员关系。
- 因此不祥试炼的 AI 增强只能来自普通成员档案；MobMind 不新增“不祥 AI 模式”，不把不祥状态自动转换为角色、撤退或其他行为。

### 2.4 其他与 AI 无关的规则

- 试炼刷怪笼激活需要配置范围内（默认 14 格）玩家、生成时的视线检查（`Block.VISUAL` 碰撞）、`spawner_blocks_work` 与难度/游戏规则等条件；这些不是 Brain 的职责。
- 刷怪笼的生成/奖励/冷却/不祥状态是服务端事件状态，Brain 只读。
- 试炼刷怪笼中的生物成员身份没有 per-entity 标签，只有刷怪笼侧 UUID 集合；源码不对多个刷怪笼的 `currentMobs` 做去重，同一实体可能同时被多个刷怪笼记录（命令/自定义刷怪笼等），此时归属无法从原版状态唯一确定。

## 3. 优化内容

- 只读上下文：暴露 per-spawner 的成员 UUID、已登记玩家、是否不祥、刷怪笼状态与冷却字段；成员关系只反映 `currentMobs`，成员被移出后立即失效。
- 硬约束：`maxDistance = 45` 格（原版 47 格跟踪距离，留 2 格安全余量）。PathService 请求必须携带“离刷怪笼不超过该半径”的约束；Boids/直接控制/撤退也不能把成员带出。若当前档案/行为无法保证半径，则在该上下文不接管/释放。
- 同笼关系：用于 Boids 队形/分离的邻居来源，**只在成员种族档案开启 Boids 时使用**；邻居优先同笼/同关卡活跃成员，具体权重与上限按档案与架构；不改变目标。
- 不分配首领/角色/侧翼；不共享目标、不调用 `setTarget`、不选择目标；不因试炼刷怪笼存在而创造首领。
- 不提升种族档案的协同上限；本事件只提供成员关系与硬约束。
- 同一实体被多个刷怪笼记录且无法确定归属时，对该实体**不接管，也不施加试炼半径约束**；不按距离远近或任意选一个刷怪笼。
- 不祥状态只读：作为只读上下文属性输出，不自动触发角色、撤退或任何行为。

## 4. 保留项

- 原版刷怪笼生成（`TRIAL_SPAWNER` 生成原因、`currentMobs` UUID 记录、`setPersistenceRequired`）、普通/不祥配置、生成数据与装备、弹射物、奖励与冷却、`target_cooldown_length`。
- 原版成员跟踪与 47 格判定：实体不存在、不存活、跨维度、超出 47 格时移出；移出成员后对下一生成时间的重置。
- 原版 `detectedPlayers`、玩家数量缩放、`isReadyToSpawnNextMob`、`haveAllCurrentMobsDied`、状态机转换。
- 不祥转换：Bad Omen → Trial Omen、`applyOminous`、`resetAfterBecomingOminous` 的实体清理与状态重置、方块状态 `ominous`。
- 成员的原版目标选择、战斗、装备与属性；按各自种族档案执行。
- 档案既有的 Boids 队形/分离行为（仅在档案开启时）。
- 刷怪笼不充当首领/队长；不建立队伍关系。

## 5. 禁止项

- 不分配首领/角色/侧翼扇区；不把刷怪笼当队长。
- 不共享目标、不调用 `setTarget`、不选择目标。
- 不修改刷怪笼生成、奖励、冷却、不祥转换、成员计数规则；不改不祥试炼的装备/弹射物/数量/奖励。
- 不按“在试炼房间内”/距离/时间推断成员；只读 `currentMobs`。
- 不在成员被移出 `currentMobs` 后继续视为成员；上下文必须反映原版集合。
- 不放宽 45 格约束；不让 Brain 的追击/撤退/侧移/Boids 把成员带出该半径。
- 同一实体被多个刷怪笼记录且归属不明时，不接管、不施加约束；不按距离或偏好任选归属。
- 不把不祥状态作为自动行为触发器；不新增不祥 AI 模式。
- 不通过反射读取 `TrialSpawnerStateData` 私有集合；只使用公开 `getStateData()`/`pack()`/状态访问器。
- 不硬编码怪物类型或事件名到 Brain/寻路/团队核心；不把试炼成员身份当作袭击角色授权。

## 6. Provider 设计与约束

- `eventType`：trial_spawner。
- 读取方式：
  - 通过 `TrialSpawnerBlockEntity`（方块实体）取得 `getTrialSpawner()`；
  - `getStateData().pack()` 读取 `currentMobs`、`detectedPlayers`、`totalMobsSpawned`、冷却时间等；
  - `isOminous()`、`getState()` 作为只读属性；
  - 成员 UUID 通过 `level.getEntity(uuid)` 解析；只处理已加载且仍在集合内的实体。
- 索引与缓存：
  - 试炼刷怪笼索引通过 `TrialSpawnerBlockEntity` 生命周期登记维护：方块实体创建/加载时登记，移除、区块卸载或关卡卸载时注销；不做全图扫描，不逐实体扫描世界。
  - 每次读取用 `pack()` 的集合与刷怪笼状态；成员/玩家/状态变化递增 epoch；
  - 缓存不跨维度/关卡；区块卸载立即丢弃；不为未加载刷怪笼保留实体引用；重载后重建。
- 硬约束：
  - `maxDistance = 45` 格（原版跟踪距离 47 格的安全余量）；
  - 对成员：PathService 请求必须带“离刷怪笼不超过该半径”的约束；Boids/直接控制/retreat 也不能把成员带出；
  - 若当前档案/行为无法保证半径，则在该上下文不接管/释放，而不是放宽约束。
- 生命周期与失效：
  - 刷怪笼状态变化、成员集合变化、玩家集合变化、不祥转换、完成/冷却、区块卸载 → epoch 递增；
  - 成员死亡/移除/离开，或原版将其移出 `currentMobs` → 从上下文移除；
  - 不持久化上下文；重载后重建。
- 多笼归属：
  - 实体同时出现在多个刷怪笼的 `currentMobs` 中且归属无法唯一确定时，不接管、不施加试炼半径约束；不伪造单一归属。
- 只读与上下文边界：
  - Provider 不改写刷怪笼或实体状态；不触发 `applyOminous`/状态转换；不写方块状态。
  - 只读 `currentMobs`；不把试炼成员身份当作袭击角色授权；与其他上下文重叠时按档案规则处理，不混合成新层级。
  - 不祥状态只读，不自动触发行为。

## 7. 验收与测试

- Provider 读取的 `currentMobs` 与刷怪笼 `pack()` 一致；不伪造/补写成员。
- 成员超过 47 格后，原版 `currentMobs` 移除；Provider 同步失效；MobMind 不把已移除成员当成员。
- Brain 移动（追击/撤退/侧移/Boids）不会把任何成员带出 45 格约束半径；压力场景下验证全部成员保持在范围内。
- 不祥转换/冷却/完成时上下文 epoch 递增，旧角色/路径请求失效；不依赖转换前的成员关系。
- 不分配首领/角色、不共享目标、不修改刷怪笼状态、不改变生成/奖励/冷却/不祥机制。
- 同一实体被多个刷怪笼记录且归属不明时，不接管、不施加约束。
- 同笼 Boids 只在档案开启时使用；未开启 Boids 的档案不因试炼上下文产生队形/分离。
- 不祥状态只读；不因不祥自动启用角色/撤退/其他行为。
- 刷怪笼与其它上下文重叠时（例如同笼成员同时在袭击中），按档案规则处理；不得把试炼成员身份当袭击角色授权。
- 性能：无每实体世界扫描；索引通过 `TrialSpawnerBlockEntity` 生命周期登记维护；缓存有上限；区块卸载清理。
- 通用接管测试（Flag 守护、目标、冷却、释放）通过。

## 8. 参考

- 源码：`net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity`、`net.minecraft.world.level.block.entity.trialspawner.TrialSpawner`、`TrialSpawnerStateData`（`pack()`/`currentMobs`/`shouldMobBeUntracked`/`MAX_MOB_TRACKING_DISTANCE=47`）、`TrialSpawnerState`。
- Wiki：[Trial Spawner](https://minecraft.wiki/w/Trial_Spawner)、[Ominous Trial](https://minecraft.wiki/w/Ominous_Trial)。
