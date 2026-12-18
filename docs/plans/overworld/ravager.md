# 劫掠兽优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `ravager`（劫掠兽） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md) |
| 相关文档 | [组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

劫掠兽是大型、高击退、可被袭击者骑乘的袭击单位，不是“大号卫道士”。**本方案对未骑乘的劫掠兽做重型近战优化**：更稳定的大型生物追击/绕障与站位；保留全部原版特殊状态、伤害、击退、方块破坏与袭击关系。

- 仅对未骑乘/非乘客、有合法目标的劫掠兽接管；骑乘中的劫掠兽（袭击骑手）由 [组合怪物](../composite/composite-mobs.md) 的修复处理：劫掠兽保留移动/攻击，骑手只保留攻击/施法；普通档案释放。
- 特殊状态（攻击、眩晕、咆哮）由实体回调原样处理；Brain 不重写咆哮、眩晕、击退、音效与踩踏破坏，并在不可移动/无视线时停止移动。
- 在袭击共享小队且成员有自身目标时允许作为 `PRESSURE` 角色；不要求共同目标；不启用 `FLANK`。`PRESSURE` 必须由前压站位/接近驱动实际消费，不再只声明。
- 不删除 `MeleeAttackGoal`、`FloatGoal`、游走/视线 Goal 而不给等价驱动；不改变袭击队长、波次、旗帜继承或目标选择。
- Boids 可用于小队分离/聚合的有限队形（不承担 `FLANK`、不改目标），不能替代大型生物寻路或单独把人推入无可返回区域。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与属性

- `Ravager extends Raider`。
- 属性：最大生命 100、移动速度 0.3、击退抗性 0.75、攻击伤害 12、攻击击退 1.5、follow range 32、step height 1.0。
- 构造函数 `setPathfindingMalus(PathType.LEAVES, 0.0F)`，允许树叶路径。
- `Ravager` 可以被袭击者骑乘；骑乘控制见 `updateControlFlags` 与 [组合怪物](../composite/composite-mobs.md)。

### 2.2 Goal 与 Flag

`Ravager.registerGoals()` 先调用 `super.registerGoals()`（`Raider`/`PatrollingMonster`），再加入：

| 优先级 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 0 | `FloatGoal` | JUMP | Core 浮水/游泳复现 |
| 4 | `MeleeAttackGoal(this, 1.0, true)` | MOVE, LOOK | MeleeDriver 等价复现；追踪未见目标 |
| 5 | `WaterAvoidingRandomStrollGoal(0.4)` | MOVE | 无目标时释放回原版 |
| 6 | `LookAtPlayerGoal(this, Player.class, 6.0F)` | LOOK | 无目标时释放回原版 |
| 10 | `LookAtPlayerGoal(this, Mob.class, 8.0F)` | LOOK | 无目标时释放回原版 |

`targetSelector`：

- 2：`HurtByTargetGoal(this, Raider.class).setAlertOthers()`：忽略来自 `Raider` 的伤害来源，受击警报同具体类（劫掠兽）且尚无目标、未与攻击者结盟的同类；水平范围 follow range、垂直 ±10 格。
- 3：`NearestAttackableTargetGoal<Player>(true)`。
- 4：`NearestAttackableTargetGoal<AbstractVillager>(true, 目标非幼年)`。
- 4：`NearestAttackableTargetGoal<IronGolem>(true)`。

`Raider.registerGoals()` 的 `ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration` 保留；它们运行时不接管劫掠兽。

### 2.3 特殊状态与回调

- 常量：`ATTACK_DURATION = 10`、`STUN_DURATION = 40`；咆哮计时 `roarTick` 在眩晕结束后设为 20，`roarTick == 10` 时执行 `roar()`，`roarTick` 归零过程在 `aiStep` 中处理。
- `aiStep`：处理 `roarTick`、`attackTick`、`stunnedTick` 递减；`stunnedTick` 归零时播放 `RAVAGER_ROAR` 并设 `roarTick = 20`；处理踩踏/破坏方块（受原版 grief 规则约束）；`isImmobile()` 在 `attackTick > 0 || stunnedTick > 0 || roarTick > 0` 时为真，并在不可移动时把移动速度设为 0。
- `hasLineOfSight`：`stunnedTick > 0 || roarTick > 0` 时为假。
- `doHurtTarget`：设置 `attackTick = 10`、广播事件 4、播放 `RAVAGER_ATTACK`，再调用 `super.doHurtTarget`。
- `roar()`：对 4 格内除劫掠兽外的存活生物按原版 grief 规则造成 `mobAttack` 6 点伤害并击退；`applyRoarKnockbackClient` 为客户端效果。
- 受击时按原版概率设置 `stunnedTick = 40`（需 `roarTick == 0` 等原版条件）。
- `updateControlFlags` 覆写：`flag = !(getControllingPassenger() instanceof Mob) || getControllingPassenger().getType().is(EntityTypeTags.RAIDERS)`，并设置 TARGET Flag；该原版规则保留（骑乘时参见组合怪物）。

### 2.4 袭击与骑乘

- 劫掠兽参与袭击波次，按原版 `Raid.spawnGroup` 生成；`Ravager` 重写 `canBeLeader()` 返回 false，不会成为袭击队长；队长身份与旗帜由原版 `Raid.getLeader(wave)`/`setLeader`/`removeLeader` 维护。
- 袭击中的骑手（掠夺者/唤魔者/卫道士）由 [组合怪物](../composite/composite-mobs.md) 的修复处理（骑手移动输出被吸收，劫掠兽保留移动与攻击）；劫掠兽的骑乘/被骑乘状态不进入普通 Brain。

## 3. 优化内容

### 3.1 激活与释放

- 类型为 `ravager`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客；`getControllingPassenger()`/`isVehicle()` 为原版无骑手组合状态（普通档案在袭击骑手存在时释放；组合修复见组合怪物）；
- 有合法目标（只读 `getTarget()`）；
- 无目标时不进入本 Brain；村庄内由 [袭击方案](../events/raid.md) 的共享穿村 Goal 负责行进，村外由原版 `PathfindToRaidGoal` 负责；
- 不处于需要原版处理的袭击移动 Goal（拾旗、前往袭击、穿过村庄、庆典、巡逻）；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失、目标/上下文失效、骑乘/被骑乘、袭击移动 Goal 接管、死亡/移除或离开细节层时释放回原版。

### 3.2 Brain 行为

- **Core**：水域/熔岩/危险方块生存；复现 `FloatGoal`；在 `isImmobile()`（攻击/眩晕/咆哮）期间不提交移动，并尊重原版 `hasLineOfSight` 的假值。
- **Chase/DIRECT**：使用原版 `PathNavigation`（Native 后端）进行大型生物追击、绕障与站位；保留 step height 1.0、碰撞/大体积与树叶路径权重；PathService 不支持这些语义时使用 Native。普通接近不得进入无可返回路线；目标在不可返回区域时按 [袭击方案](../events/raid.md) 第 4 节处理，边缘射程优先，边缘无法命中再允许进入。
- **Attack**：MeleeDriver 等价 `MeleeAttackGoal(this, 1.0, true)`：
  - 攻击间隔 20 tick；
  - 保留追踪未见目标的行为与近战距离/视线检查；
  - 调用原版 `doHurtTarget`（含 `attackTick = 10`、音效、伤害、击退）；
  - 接管时取消已开始的攻击并按完整间隔重新计时；
  - 不在 `isImmobile()` 时追击/攻击；特殊状态由实体回调处理，Brain 不重写咆哮/眩晕/击退/音效/踩踏。
- **Look**：视线由 Brain 与原生状态共同约束；眩晕/咆哮/攻击时按原版 `hasLineOfSight` 与 `isImmobile` 处理。
- **角色**：在袭击共享小队且成员有自身目标时允许 `PRESSURE`；不要求共同目标；不启用 `FLANK`；角色只缩小站位策略，不改目标，且必须由驱动消费。
- Boids 可用于小队分离/聚合，不承担 `FLANK`；不替代导航、不改目标、不能单独进入无可返回区域。不启用 Retreat、目标共享、目标传播或首领创建。

### 3.3 保留的特殊机制

- 咆哮/眩晕/攻击动画/音效/击退/方块破坏由 `Ravager.aiStep`、`doHurtTarget`、`roar()`、`hurtServer` 等原版回调继续执行；Brain 不移除这些回调，也不在 Brain 中重写。
- 骑乘时 `Ravager.updateControlFlags` 的 `RAIDERS` 例外与 `getControllingPassenger` 语义保留；骑乘组合按 [组合怪物](../composite/composite-mobs.md) 修复（劫掠兽保留移动/攻击，骑手只攻击/施法）。

## 4. 保留项

- 属性 100 血/12 伤害/1.5 攻击击退/0.75 击退抗性/速度 0.3/follow range 32/step height 1.0。
- `STUN_DURATION = 40`、`ATTACK_DURATION = 10`、`roarTick = 20` 相关时序、`isImmobile` 与 `hasLineOfSight` 覆写。
- `MeleeAttackGoal(1.0, true)`、`FloatGoal`、`WaterAvoidingRandomStrollGoal(0.4)`、`LookAtPlayerGoal` 与 `Raider` 继承 Goal。
- 目标选择（`HurtByTargetGoal(this, Raider.class).setAlertOthers()`、玩家、非幼年村民、铁傀儡）、受击警报、袭击加入/离开、队长与旗帜继承。
- 方块破坏/踩踏、grief 规则、树叶路径权重、掉落/装备/生成。
- `Ravager.updateControlFlags` 的 `RAIDERS` 例外与骑乘控制。

## 5. 禁止项

- 不删除或替换 `MeleeAttackGoal`、`FloatGoal`、游走/视线 Goal、`Raider` 的袭击 Goal 而不给等价驱动。
- 不改变 100 血/12 伤害/1.5 击退/0.75 抗性/40 tick 眩晕/10 tick 攻击动画/20 tick 咆哮等数值与时序。
- 普通档案不接管骑乘中的劫掠兽；组合修复由组合怪物文档负责；不重写 `updateControlFlags` 的原版规则；不覆盖 `getControllingPassenger`/`canControlVehicle`。
- 不修改袭击队长/波次/旗帜继承/目标选择/受击警报；不新增目标传播或角色授权。
- 不把劫掠兽当普通 1 格宽生物做导航/碰撞/门；不新增目标/队伍/共享目标；不创建或晋升首领。
- 不在 Brain 中重写咆哮/眩晕/击退/方块破坏效果；不在 `isImmobile()` 时提交移动。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 近战 | `MeleeAttackGoal(1.0, true)` | MeleeDriver 等价复现；20 tick；追踪未见目标 | 伤害/击退/节奏/距离一致；不更快 |
| 浮水 | `FloatGoal` | Core 复现 | 水中不溺水 |
| 视线 | `LookAtPlayerGoal`/`hasLineOfSight` 覆写 | Brain 尊重眩晕/咆哮的假视线 | 眩晕/咆哮时看不到目标 |
| 咆哮 | `Ravager.roar()`/`aiStep` | 原版回调保留 | 4 格、6 伤害、击退、grief 规则 |
| 眩晕 | `stunnedTick = 40`/`aiStep` | 原版回调保留；Brain 不移动 | 40 tick、速度归零、结束后咆哮 |
| 攻击动画/音效 | `attackTick = 10`/`doHurtTarget` | 调用原版 `doHurtTarget` | 动画、事件 4、`RAVAGER_ATTACK` |
| 踩踏/破坏方块 | `aiStep`/`destroyBlock` | 原版回调保留 | grief 规则、踩踏效果 |
| 袭击 | `Raider` Goal/`Raid` | 原版；袭击移动 Goal 运行时不接管 | 队长/旗帜/波次/加入离开不变 |
| 骑乘 | `updateControlFlags` 的 `RAIDERS` 例外 | 骑乘时释放；组合修复由组合怪物文档负责 | 骑乘控制/骑手规则不变 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 近战攻击间隔 | 20 tick | 原版 `MeleeAttackGoal`；不可调低 |
| 近战速度修正 | 1.0 | 原版 |
| 眩晕时长 | 40 tick | 原版 `STUN_DURATION` |
| 攻击动画 | 10 tick | 原版 `ATTACK_DURATION` |
| 咆哮计时 | 20 tick | 眩晕结束后设置；`roarTick == 10` 触发 |
| 咆哮范围/伤害/击退 | 4 格 / 6 / `strongKnockback` | 原版 `roar()` |
| 袭击角色 | 仅 `PRESSURE` | 袭击共享小队且成员有自身目标时；必须有驱动消费 |
| Boids 队形 | 有限分离/聚合 | 不承担 `FLANK`；不替代大型生物寻路；不单独进入无可返回区域 |
| Retreat | 关闭 | 不启用 |

## 8. 验收

- 眩晕 40 tick、攻击动画 10 tick、咆哮 20 tick、6 伤害/4 格击退/音效/方块破坏与同场景原版一致；不会重复或提前触发。
- 攻击伤害 12、击退 1.5、生命 100、速度 0.3、抗性 0.75、跟随 32、step height 1.0 不变；20 tick 攻击节奏不加快。
- 眩晕/咆哮/攻击动画期间 Brain 不移动、不攻击；`hasLineOfSight` 假值不被 Brain 覆盖。
- 被袭击者骑乘时按组合怪物文档修复：劫掠兽保留移动/攻击，骑手只保留攻击/施法；普通 Brain 不接管；骑乘/下车时释放/恢复；`RAIDERS` 例外不变。
- 袭击队长/旗帜/波次/加入离开、`HurtByTargetGoal` 警报、目标选择不变。
- 大体积路径/树叶/step height/碰撞正常；不卡墙、不穿门；PathService 不支持就用 Native。
- 不出现无实际消费的 `PRESSURE`、`FLANK`、目标传播、共享目标、Retreat 或首领晋升；Boids 仅用于队形/间距，不独立决定进入区域；释放无残留。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.Ravager`、`net.minecraft.world.entity.raid.Raider`、`Raid`、`MeleeAttackGoal`、`FloatGoal`、`HurtByTargetGoal`、`Mob.updateControlFlags`（`Ravager` 覆写）、`EntityTypeTags.RAIDERS`、`Ravager.aiStep`/`hurtServer`/`doHurtTarget`。
- Wiki（交叉核对，行为以源码为准）：[Ravager](https://minecraft.wiki/w/Ravager)、[Raid](https://minecraft.wiki/w/Raid)。
