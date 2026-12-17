# 末影螨优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `endermite`（末影螨） |
| 维度 | 末地（归类）；任意维度（末影珍珠产生；无自然生成） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

末影螨是小型、限时寿命的近战单位，没有传送或钻洞 AI。**本方案决定：保持原版，不建立 Brain 档案，不做 AI 优化。**

- 不改变 2400 tick 寿命与 `isPersistenceRequired()` 行为。
- 不改变目标选择、受击警报、生命 8/速度 0.25/攻击 2.0。
- 不做队伍/角色/目标传播；不把它当无限寿命的普通近战兵。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与 Goal

- `Endermite extends Monster`；`xpReward = 3`。
- 属性：生命 8、移动速度 0.25、攻击伤害 2.0。
- `registerGoals`：
  - goal 1 `FloatGoal`、`ClimbOnTopOfPowderSnowGoal`；
  - goal 2 `MeleeAttackGoal(this, 1.0, false)`；
  - goal 3 `WaterAvoidingRandomStrollGoal(1.0)`；
  - goal 7 `LookAtPlayerGoal(Player, 8.0)`、goal 8 `RandomLookAroundGoal`；
  - targetSelector：`HurtByTargetGoal(this).setAlertOthers()`、`NearestAttackableTargetGoal<Player>(true)`。
- 没有传送/钻洞 Goal；没有末影人式的传送或注视冻结。

### 2.2 寿命与持久化

- 常量 `MAX_LIFE = 2400`；`life` 从 0 开始，通过 NBT `Lifetime` 读写。
- `aiStep`（服务端逻辑）：`!isPersistenceRequired()` 时每 tick `life++`；`life >= 2400` 时 `discard()`。
- `isPersistenceRequired()` 由原版持久化/命令等规则决定；Brain 不修改。

### 2.3 目标与警报

- `HurtByTargetGoal(this).setAlertOthers()`：受击选攻击者，并警报附近同具体类（末影螨）、尚无目标且未与攻击者结盟的同类；水平范围 follow range、垂直 ±10 格。
- `NearestAttackableTargetGoal<Player>(true)`：玩家（需要视线）。
- 末影螨由末影珍珠等相关互动产生；生成/珍珠行为保留原版。

## 3. 不优化范围与理由

- **范围**：`endermite` 的全部 AI 与寿命逻辑保持原版。
- **理由**：
  - 只有简单近战/游走，寿命逻辑与 `discard()` 在实体回调中；没有需要协同的群体关系或特殊机制收益。
  - 引入 Brain 只能带来极小的移动收益，却要同时复现寿命、持久化与目标警报，风险高于收益。
  - 末影螨不是永久单位；原版寿命规则必须完整保留。
- 不启用 Boids、Retreat、队伍、角色、侧翼、共享目标或新目标传播。

## 4. 保留项

- `life`/`Lifetime`、2400 tick 上限、`isPersistenceRequired()` 与 `discard()`。
- `HurtByTargetGoal.setAlertOthers()`、玩家目标选择、`MeleeAttackGoal(1.0, false)`、游走/视线、浮水/粉雪。
- 属性（8/0.25/2.0）、经验 3、掉落、生成/末影珍珠相关生成。

## 5. 禁止项

- 不为末影螨建立 Brain 档案，不接管 `goalSelector`，不禁用或替换原版 Goal 的 Flag。
- 不删除/替换 `MeleeAttackGoal`、`HurtByTargetGoal`、寿命逻辑。
- 不修改生命/速度/攻击/寿命/掉落；不改变 `isPersistenceRequired()`。
- 不新增目标/传播/警报；不分配角色/队伍；不延长寿命、不把末影螨当作永久单位。

## 6. 验收

- 不注册末影螨档案；不出现 MobMind 的 Brain 接管、Flag 禁用、目标快照/恢复或 PathService 请求。
- 2400 tick 寿命、`isPersistenceRequired()` 分支、`discard()`、目标/受击同类警报、属性/经验/掉落与同场景原版一致。
- 不出现队伍/角色/目标传播；生成/死亡/离开细节层不产生 MobMind 残留。

## 7. 参考

- 源码：`net.minecraft.world.entity.monster.Endermite`、`MeleeAttackGoal`、`HurtByTargetGoal`、`NearestAttackableTargetGoal`、`Mob.isPersistenceRequired`。
- Wiki（交叉核对，行为以源码为准）：[Endermite](https://minecraft.wiki/w/Endermite)。
