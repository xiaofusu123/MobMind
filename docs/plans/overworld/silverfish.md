# 蠹虫优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `silverfish`（蠹虫） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [试炼刷怪笼](../events/trial-spawner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

蠹虫是钻入/唤醒同伴的环境型小怪，核心不是战斗站位。**本方案决定：保持原版，不建立 Brain 档案，不做 AI 优化。**

- 不改变 `SilverfishWakeUpFriendsGoal`（受击后搜寻并唤醒/破坏虫蚀方块）。
- 不改变 `SilverfishMergeWithStoneGoal`（无目标时钻入兼容宿主方块并 `discard`）。
- 不改变 `HurtByTargetGoal(this).setAlertOthers()`、生命 8、速度 0.25、攻击 1.0。
- 不做队伍/角色/目标传播；不把蠹虫当普通近战兵接管。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与 Goal

- `Silverfish extends Monster`。
- 属性：生命 8、移动速度 0.25、攻击伤害 1.0。
- `registerGoals`：
  - goal 1 `FloatGoal`、`ClimbOnTopOfPowderSnowGoal`；
  - goal 3 `SilverfishWakeUpFriendsGoal`；
  - goal 4 `MeleeAttackGoal(this, 1.0, false)`；
  - goal 5 `SilverfishMergeWithStoneGoal`；
  - targetSelector：`HurtByTargetGoal(this).setAlertOthers()`、`NearestAttackableTargetGoal<Player>(true)`。

### 2.2 唤醒同伴

`SilverfishWakeUpFriendsGoal`：

- `notifyHurt()` 在 `lookForFriends == 0` 时设置 `lookForFriends = adjustedTickDelay(20)`；该 Goal 未覆写 `requiresUpdateEveryTick()`，因此实际为 `reducedTickDelay(20) = 10` tick。
- `canUse`：`lookForFriends > 0`。
- `tick`：递减计时；到 0 时扫描相对位置 **y ∈ [-5, 5]、x ∈ [-10, 10]、z ∈ [-10, 10]** 的 `InfestedBlock`：
  - 允许 grief 时 `destroyBlock`（会按原版释放蠹虫/破坏方块效果）；
  - 不允许 grief 或按原版规则时把虫蚀方块换回宿主状态；
  - 若 `random.nextBoolean()` 为真则提前结束。

### 2.3 钻入宿主方块

`SilverfishMergeWithStoneGoal extend RandomStrollGoal(1.0, 10)`，Flag 仅 MOVE：

- `canUse`：无目标、`navigation.isDone()`、允许 grief，且 `random.nextInt(reducedTickDelay(10)) == 0` 时尝试相邻方向；若相邻方块是兼容宿主则 `doMerge = true`；否则回退 `super.canUse()`。
- `canContinueToUse`：`doMerge` 时立即结束，否则按 `super`。
- `start`：`doMerge` 时把相邻宿主方块转为虫蚀方块并 `discard()` 自己；否则按 `RandomStrollGoal` 正常游走。
- 无目标时的钻入/游走是原版行为；MobMind 不改。

### 2.4 目标与警报

- `HurtByTargetGoal(this).setAlertOthers()`：受击选攻击者，并警报附近同具体类（蠹虫）、尚无目标且未与攻击者结盟的同类；水平节点范围 follow range、垂直 ±10 格。
- `NearestAttackableTargetGoal<Player>(true)`：玩家（需要视线）。
- 蠹虫可由 `InfestedBlock` 释放/生成；生成/转换与方块交互保留原版。

## 3. 不优化范围与理由

- **范围**：`silverfish` 的全部 AI 与方块交互保持原版。
- **理由**：
  - 核心行为是受击唤醒同伴、破坏虫蚀方块、无目标时钻入宿主方块；这些由特殊 Goal 与方块交互完成，战斗站位优化收益低。
  - 接管会禁用 `MeleeAttackGoal`、游走与（通过 Brain）相关 Flag，但唤醒/钻入/方块修改的时机与 `discard()` 必须原样保留；没有明确收益。
  - 属性与目标选择简单，没有队伍/首领/事件协同需求。
- 不启用 Boids、Retreat、队伍、角色、侧翼、共享目标或新目标传播。

## 4. 保留项

- `SilverfishWakeUpFriendsGoal` 的计时、扫描范围、grief/恢复宿主规则与随机提前结束。
- `SilverfishMergeWithStoneGoal` 的 10 tick 间隔、`reducedTickDelay(10)` 采样、相邻宿主转换与 `discard()`。
- `HurtByTargetGoal.setAlertOthers()` 的同类警报、`MeleeAttackGoal(1.0, false)`、浮水/粉雪、玩家目标选择。
- 属性（8/0.25/1.0）、掉落、生成、虫蚀方块释放/生成关系。

## 5. 禁止项

- 不为蠹虫建立 Brain 档案，不接管 `goalSelector`，不禁用或替换原版 Goal 的 Flag。
- 不替换/删除 `SilverfishWakeUpFriendsGoal`、`SilverfishMergeWithStoneGoal`、`HurtByTargetGoal`。
- 不改变钻入/唤醒范围、方块破坏/恢复、计时、随机采样、`discard()`、生成关系。
- 不修改目标选择、受击警报、属性、掉落；不分配角色/队伍、不共享目标、不新增目标传播。

## 6. 验收

- 不注册蠹虫档案；不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复或 PathService 请求。
- 受击唤醒的计时/扫描范围/方块破坏与恢复/随机提前结束、钻入并 `discard`、目标/属性/掉落与同场景原版一致。
- 同具体类警报仍触发；不出现额外目标/警报。
- 不出现队伍/角色/目标传播；生成/异常/死亡/离开细节层不产生 MobMind 残留。

## 7. 参考

- 源码：`net.minecraft.world.entity.monster.Silverfish`、`Silverfish.SilverfishWakeUpFriendsGoal`、`Silverfish.SilverfishMergeWithStoneGoal`、`InfestedBlock`、`HurtByTargetGoal`、`NearestAttackableTargetGoal`、`RandomStrollGoal`。
- Wiki（交叉核对，行为以源码为准）：[Silverfish](https://minecraft.wiki/w/Silverfish)。
