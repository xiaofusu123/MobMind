# 僵尸增援优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 事件 |
| 范围 | Java 版 `Zombie.hurtServer` 的增援/受击目标行为 |
| 维度 | 宿主僵尸所在维度（主要为主世界） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关种族 | [僵尸与尸壳](../overworld/zombie.md) |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 命名源码 |

## 1. 优化结论

僵尸增援是**原版受击回调里的战斗行为**，不是持续队伍，也不是 TeamBlackboard 的数据源。MobMind 的策略是：

- 保留 `Zombie.hurtServer` 的增援生成、概率、难度、位置、数量、目标继承和属性惩罚；
- 保留 `HurtByTargetGoal` 的受击警报（targetSelector）；
- 不把增援转成队伍、角色或共享目标；不新增 Provider/统计；
- 不增加新的增援、不改变生成规则、不在受击时接管目标传播；
- 接管正在战斗的僵尸时，使用目标快照保留它已有的目标（包括增援直接 `setTarget` 得到的目标），不能因旧 Goal `stop()` 把目标清掉。

## 2. 原版机制与约束（源码核对）

### 2.1 `Zombie.hurtServer`

源码关键流程（简化）：

```text
Zombie.hurtServer(level, source, amount):
  if (!super.hurtServer(...)) return false
  target = getTarget(); if null and source.getEntity() is LivingEntity → target = source.getEntity()
  if target != null
     && level.getDifficulty() == HARD
     && random.nextFloat() < getAttributeValue(SPAWN_REINFORCEMENTS_CHANCE)
     && level.isSpawningMonsters():
        create reinforcement of same EntityType with EntitySpawnReason.REINFORCEMENT
        up to 50 attempts:
           position: x/y/z each = caller ± random(7..40)
           SpawnPlacements.isSpawnPositionOk + checkSpawnRules(REINFORCEMENT)
           no living player within 7 blocks
           unobstructed + no collision + (canSpawnInLiquids || no liquid)
           reinforcement.setTarget(target)
           reinforcement.finalizeSpawn(level, difficulty, REINFORCEMENT, null)
           level.addFreshEntityWithPassengers(reinforcement)
           caller: existing reinforcement_caller_charge amount - 0.05 (permanent ADD_VALUE)
           callee: reinforcement_callee_charge - 0.05 (permanent ADD_VALUE)
           break
```

- 只在**困难**难度触发；概率读取 `Attributes.SPAWN_REINFORCEMENTS_CHANCE`（基础值 0–0.1，受首领/增援/临时/永久修饰符影响）。
- 生成的是**同 `EntityType`** 的 `Zombie`（`this.getType()`）；spawn reason 为 `REINFORCEMENT`。
- 每次成功召唤后，调用者的 `reinforcement_caller_charge` 变为原值减 0.05（没有则新建 -0.05），新生成的增援带 `reinforcement_callee_charge` -0.05（原版限制连锁）；两者都是永久 `ADD_VALUE` 修饰符。
- 新增援在加入世界前直接 `setTarget(target)` 继承目标；这是原版目标传播，发生在受击回调中，**不经过 Flag/Goal**。
- 目标取 `getTarget()`；为空时取伤害来源的实体（若为 `LivingEntity`）。
- 找不到合法位置时只是不生成，不改变其他状态。
- 受击逻辑不创建队伍、不记录成员列表、不持久化“增援关系”。

### 2.2 `HurtByTargetGoal` 警报（targetSelector）

`Zombie.addBehaviourGoals()` 中：

```java
this.targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers(ZombifiedPiglin.class));
```

- 受击者把最后攻击者设为自身目标；`alertSameType` 为真时在 `alertOthers()` 中按 follow range（基础 35，受属性修饰符影响）与 y±10 的包围盒，以受击者的 `getClass()` 过滤其他同类（`getEntitiesOfClass(this.mob.getClass(), ...)`），排除自己、已有目标者、与攻击者结盟者；
- `setAlertOthers` 的参数是**不被警报**的类型：对每个候选用 `getClass()` 与参数逐一比较，`ZombifiedPiglin` 类型被排除，因此不进入警报对象；其余同类通过 `alertOther` 调用 `setTarget(target)`；
- 该 Goal 位于 `targetSelector`，Brain 接管时保留，因此通常会继续生效；
- 被警报的僵尸可能随后成为 Brain 接管对象；接管时目标快照/恢复必须避免把刚设置的目标清掉。警报只会设置原本没有目标的同类，不覆盖已有目标。

### 2.3 首领与增援概率

`Zombie.handleAttributes`：

- 先调用 `randomizeReinforcementsChance`，把 `SPAWN_REINFORCEMENTS_CHANCE` 基础值设为 `random.nextDouble() * 0.1`；
- 首领（`difficulty * 0.05` 概率，见 [zombie.md](../overworld/zombie.md) 的 `leader_zombie_bonus` 识别）额外给 `SPAWN_REINFORCEMENTS_CHANCE` 加 +0.5–0.75，并给 `MAX_HEALTH` 加 +100%–400%、`setCanBreakDoors(true)`；
- 增援/受击通过 `reinforcement_caller_charge` / `reinforcement_callee_charge` 减 0.05；
- 这些属性状态是原版实体自身数据，MobMind 只读，不重写。

## 3. 优化内容

- 保留原版 `hurtServer` 增援逻辑和 `HurtByTargetGoal` 警报；不新增增援、不改变目标传播。
- 增援生成后按普通僵尸档案运行（见 [zombie.md](../overworld/zombie.md)），不建立增援专属 AI 或上下文。
- 接管已有目标的僵尸（包括增援直接 `setTarget` 得到目标、或受击警报得到目标的个体）时，按 [怪物 AI 架构](../../architecture/mob-ai.md) 的目标快照/恢复约束处理：旧 Goal `stop()` 后若目标被清空、快照目标仍合法且目标选择器没有选出新目标，则恢复快照目标；若已选出新目标则保留新目标。不调用 `setTarget` 新增或传播目标。
- 攻击/蓄力冷却按不低于原版的保守值重置；接管不得让攻击变快，也不得因重置而长期站桩。
- `hurtServer` 在 Brain 生效期间继续运行；Brain 不抑制它、不替换或清空属性实例。
- 不把增援纳入 TeamBlackboard，不做角色/共享目标/目标情报；不新增 Provider 或增援统计。

## 4. 保留项

- 原版 `Zombie.hurtServer`：困难难度门控、概率（`SPAWN_REINFORCEMENTS_CHANCE`）、`isSpawningMonsters`、同 `EntityType`、`REINFORCEMENT` 生成原因、50 次尝试、每坐标 ±7–40 的位置、生成位置/规则检查、7 格内无玩家、无阻挡/无碰撞/液体检查、目标继承（当前目标或伤害来源实体）、`finalizeSpawn`、加入世界。
- `reinforcement_caller_charge`（每次成功 -0.05）与 `reinforcement_callee_charge`（-0.05）及首领加值。
- `HurtByTargetGoal(this).setAlertOthers(ZombifiedPiglin.class)` 的目标选择、同类警报、范围与排除条件、不覆盖已有目标。
- 原版首领属性（`leader_zombie_bonus`）、装备、掉落与生成概率。
- 普通僵尸档案（通过机制验收后）及其个体战斗/移动/首领随行能力。
- 原版目标选择器与受击/增援回调的完整运行。

## 5. 禁止项

- 不修改增援的难度条件、概率、数量、距离、尝试次数、液体/碰撞/玩家距离条件。
- 不新增增援、不降低难度要求、不把增援变成队伍。
- 不把增援目标交给 TeamBlackboard 管理，不共享目标情报。
- 不修改 `SPAWN_REINFORCEMENTS_CHANCE`、`reinforcement_caller_charge`/`reinforcement_callee_charge`、首领加成。
- 不为了“让增援协同”而调用 `setTarget` 或让首领/队员分发目标。
- 不把增援来源当作持久事件上下文；它没有成员列表，也不形成持续关系；不新增 Provider/统计。
- 不抑制 `hurtServer`，不在接管/释放时清除或重加原版属性修饰符。
- 不因为看到受击警报的目标同步就再调用一次 `setTarget`；不新增目标传播或扩大警报范围。
- 不硬编码僵尸类型或事件名到 Brain/寻路/团队核心。

## 6. Provider 与队伍约束

- 不为增援实现 ContextProvider：它不是有成员列表的持续事件，无法可靠地给出“哪些僵尸是本次增援成员”，也不应伪造。
- 不新增增援统计；不把生成事件记录为成员关系或行为输入。
- 不把增援纳入 TeamBlackboard；增援生成后就是普通僵尸，按普通僵尸档案运行。
- 如果存档/其他机制保留了增援后的目标，Brain 只读该目标；不额外传播。
- 只有原版僵尸首领（若存在）才提供僵尸档案的群体随行锚点；增援本身不产生首领/角色/队伍关系。
- 不缓存增援成员引用，不跨维度/关卡保留增援上下文。

## 7. 验收与测试

- 困难难度：受击僵尸在概率通过时仍按原版生成增援，位置/数量/玩家距离/碰撞/液体条件不变；简单/普通不生成。
- 召唤成功后，调用者的 `reinforcement_caller_charge` 与增援的 `reinforcement_callee_charge` 按原版 -0.05；首领加值不被 MobMind 修改。
- 新增强援直接继承受击者目标；若随后被 Brain 接管，目标保留（不被 `stop()` 清空），且不出现额外目标传播；目标选择器已选出新目标时保留新目标。
- 受击警报仍按原版范围/条件触发：同类警报，`ZombifiedPiglin` 不被警报，已有目标者不被覆盖；Brain 不新增警报。
- 增援不创建队伍/角色/共享目标；普通僵尸档案的群集行为只来自原版首领和可选随行。
- 接管/释放不修改原版属性/增援状态；退出/重载后不持久化任何增援关系。
- 不存在增援 Provider/统计；`hurtServer` 在 Brain 控制期间运行不被抑制。
- 与 [zombie.md](../overworld/zombie.md) 的验收合并执行；通用目标快照/冷却重置测试通过。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.zombie.Zombie`（`hurtServer`、`handleAttributes`、`randomizeReinforcementsChance`、`addBehaviourGoals`）、`HurtByTargetGoal`（`setAlertOthers`/`alertOthers`/`alertOther`）、`Mob`。
- Wiki：[Zombie](https://minecraft.wiki/w/Zombie) 的 Reinforcements/Leader 小节。
