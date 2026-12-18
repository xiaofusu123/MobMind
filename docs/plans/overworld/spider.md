# 蜘蛛优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `spider`、`cave_spider`（洞穴蜘蛛） |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [试炼刷怪笼](../events/trial-spawner.md) |
| 相关文档 | [组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

蜘蛛是可爬墙、会跳跃扑击、受光照影响的节肢动物；洞穴蜘蛛是其毒/小体型变种。**本方案对蜘蛛/洞穴蜘蛛做个体移动与近战优化**：更稳定的追击/绕障与爬墙路径，保留原版的亮度目标规则、跳跃扑击、药水效果与毒。

- 仅在亮度不是“明亮”时接管（`getLightLevelDependentMagicValue() < 0.5`）；明亮时释放回原版，由原版 `SpiderAttackGoal`/`SpiderTargetGoal` 处理目标清除与不选目标。
- 生物骑乘组合（蜘蛛骑士）由 [组合怪物](../composite/composite-mobs.md) 的修复处理：蜘蛛保留移动/攻击，骷髅骑手只射击；普通蜘蛛档案在被骑乘/载客时仍释放，不接管。
- `WallClimberNavigation` 继续负责爬墙；`LeapAtTargetGoal` 的跳跃扑击由 `SpiderLeapDriver` 等价复现；`SpiderAttackGoal` 的亮度随机清目标由“明亮时释放”保证。
- 不改目标选择、受击警报、随机药水、洞穴蜘蛛毒、属性与掉落；不分配角色/队伍/共享目标。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与属性

- `Spider extends Monster`；`CaveSpider extends Spider`。
- 属性：蜘蛛生命 16、移动速度 0.3；洞穴蜘蛛生命 12。
- 导航：`createNavigation` 返回 `WallClimberNavigation`；`tick` 中依据 `horizontalCollision` 设置/清除 climbing。
- `finalizeSpawn`（蜘蛛）：困难难度下 `random.nextFloat() < 0.1F * getSpecialMultiplier()` 时设置随机永久药水效果（速度/力量/再生/隐身，`SpiderEffectsGroupData`）；1% 概率生成普通骷髅骑手（见组合怪物）。
- `CaveSpider`：覆写 `doHurtTarget` 在命中后按难度施加中毒（普通初始时长 7、困难 15，内部以 `i * 20` tick 计，即 140/300 tick），覆写 `finalizeSpawn` 不生成蜘蛛骑士/随机药水。

### 2.2 Goal 与 Flag

`Spider.registerGoals()`：

| 优先级 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 1 | `FloatGoal` | JUMP | Core 复现 |
| 2 | `AvoidEntityGoal<>(Armadillo, 6.0, 1.0, 1.2, 仅当 Armadillo 未受惊)` | MOVE | ProfileAvoidance 等价复现 |
| 3 | `LeapAtTargetGoal(this, 0.4F)` | JUMP, MOVE | `SpiderLeapDriver` 等价复现（0.4 垂直、0.4 水平冲量） |
| 4 | `SpiderAttackGoal`（`MeleeAttackGoal(this, 1.0, true)`） | MOVE, LOOK | MeleeDriver 等价复现 |
| 5 | `WaterAvoidingRandomStrollGoal(0.8)` | MOVE | 无目标时释放回原版 |
| 6 | `LookAtPlayerGoal(Player, 8.0F)` / `RandomLookAroundGoal` | LOOK | 无目标时释放回原版 |

`SpiderAttackGoal`：

- `canUse`：`super.canUse() && !this.mob.isVehicle()`（被骑乘时不会使用）。
- `canContinueToUse`：当 `getLightLevelDependentMagicValue() >= 0.5F` 且 `random.nextInt(100) == 0` 时，`setTarget(null)` 并返回 false；否则按 `MeleeAttackGoal` 继续。

目标选择：

- `HurtByTargetGoal(this)`（没有 `setAlertOthers`，不警报同类）。
- `SpiderTargetGoal<Player>`、`SpiderTargetGoal<IronGolem>`：`canUse` 在 `getLightLevelDependentMagicValue() >= 0.5F` 时返回 false；否则走原版最近目标选择（需要视线）。
- 蜘蛛不会在明亮环境主动选目标；受击后仍由 `HurtByTargetGoal` 选攻击者，这是原版行为。

`LeapAtTargetGoal`：

- `canUse`：无控制乘客、有目标、目标距离平方在 [4, 16]（2–4 格）、在地面，且 `random.nextInt(reducedTickDelay(5)) == 0`。
- `canContinueToUse`：不在空中。
- `start`：水平方向 `normalize * 0.4 + 当前速度 * 0.2`，垂直速度 0.4。

### 2.3 目标与警报

- 蜘蛛不警报同类；受击选攻击者。
- 明亮时 `SpiderTargetGoal` 不选择新目标；`SpiderAttackGoal` 随机清除已有目标。
- 洞穴蜘蛛保留蜘蛛的目标规则与毒。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `spider` 或 `cave_spider`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（普通档案不接管；蜘蛛骑士由组合怪物文档处理）；
- 有合法目标（只读 `getTarget()`）；
- `getLightLevelDependentMagicValue() < 0.5F`；明亮时释放回原版；
- 处于完整细节层或降级细节层，驱动已通过机制验收。

目标消失、变亮、被骑乘/骑乘、死亡/移除或离开细节层时释放回原版。

### 3.2 Brain 行为

- **Core**：水域/熔岩/危险方块生存；复现 `FloatGoal`。
- **Chase/Position**：使用原版 `PathNavigation`（`WallClimberNavigation`，Native 后端）追击/绕障/爬墙；不进入 Flank；PathService 不支持爬墙/垂直移动时使用 Native。
- **安全移动**：普通接近/站位不得进入在该实体移动能力下无可返回路线的区域；目标在不可返回区域时先尝试边缘位置，边缘无法让目标进入原版近战/扑击范围时才允许进入（优先可返回路径，必要时无返回路径也进入，不因无返回路线停止追击）；没有前进路径才回退。判定必须保留爬墙/垂直移动能力，不按“水=陷阱”一刀切。
- **ProfileAvoidance**：等价复现 `AvoidEntityGoal<Armadillo>`：6 格触发、行走 1.0、7 格内冲刺 1.2，仅当 Armadillo 未受惊。
- **Leap**：`SpiderLeapDriver` 等价复现 `LeapAtTargetGoal(0.4)`：同一距离/地面/随机/无控制乘客条件与同一冲量；通过 Brain 的 Jump/Move 控制意图提交，不产生路径；不在空中重复触发。
- **Attack**：MeleeDriver 等价 `SpiderAttackGoal`（`MeleeAttackGoal(1.0, true)`）：
  - 攻击间隔 20 tick、追踪未见目标；
  - 使用原版 `doHurtTarget`（含洞穴蜘蛛毒与音效）；
  - 接管时取消已开始的攻击并按完整 20 tick 重新计时；
  - 不覆盖亮度规则（明亮时已释放）。
- **Look**：战斗视线由 Brain 负责；无目标时释放回原版。
- **随机药水 / 属性**：由原版 `finalizeSpawn` 与实体属性维护，Brain 不写。
- 不启用 Boids、Retreat、队伍、角色、共享目标、目标传播。

### 3.3 变种：洞穴蜘蛛

- 使用同一档案与参数；体型/生命（12）由原版属性决定。
- `CaveSpider.doHurtTarget` 的毒由原版调用保留；Brain 不重写毒伤/效果。
- 不生成蜘蛛骑士/不获得蜘蛛的随机药水（`CaveSpider.finalizeSpawn` 原版行为）；不因 Brain 增加/减少这些效果。

## 4. 保留项

- 亮度目标规则：`SpiderTargetGoal` 在 `>= 0.5F` 不选目标；`SpiderAttackGoal` 在明亮时随机清目标。
- `WallClimberNavigation` 爬墙、`LeapAtTargetGoal` 的 2–4 格/0.4 冲量、`SpiderAttackGoal` 的 `MeleeAttackGoal(1.0, true)`。
- `AvoidEntityGoal<Armadillo>` 参数与“未受惊”条件；`FloatGoal`；游走/视线 Goal。
- `HurtByTargetGoal(this)`（不警报同类）、蜘蛛/洞穴蜘蛛目标选择。
- 蜘蛛困难随机药水；洞穴蜘蛛毒、生命 12；属性、掉落、生成与蜘蛛骑士生成。
- 蜘蛛骑士（骑乘组合）由组合怪物文档修复（蜘蛛恢复移动/攻击）。

## 5. 禁止项

- 不删除/替换 `SpiderAttackGoal`、`LeapAtTargetGoal`、`SpiderTargetGoal`、`AvoidEntityGoal`、`WallClimberNavigation` 而不给等价驱动。
- 不修改亮度判定/随机清目标、爬墙/跳跃扑击、随机药水、毒效果、生命/速度/掉落、生成。
- 不新增目标/传播/警报；不分配角色、队伍、共享目标。
- 不把洞穴蜘蛛当普通蜘蛛忽略毒；不把蜘蛛骑士纳入普通档案。
- 不覆盖 `hasControllingPassenger`/`isVehicle` 语义；普通档案不在骑乘状态下接管；蜘蛛骑士的组合修复由组合怪物文档负责。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 爬墙 | `WallClimberNavigation` + `tick` climbing | 保留导航；PathService 支持爬墙否则 Native | 爬墙/垂直移动与原版一致 |
| 跳跃扑击 | `LeapAtTargetGoal(0.4)` | `SpiderLeapDriver` 等价复现 | 2–4 格、地面、随机条件、0.4 冲量一致 |
| 近战 | `SpiderAttackGoal`/`MeleeAttackGoal(1.0, true)` | MeleeDriver 等价复现；20 tick | 伤害/节奏/追踪一致 |
| 亮度目标 | `SpiderTargetGoal`/`SpiderAttackGoal` | 保留目标选择；明亮时释放回原版 | 明亮不选新目标、随机清目标保留 |
| 避 Armadillo | `AvoidEntityGoal(6, 1.0, 1.2, !scared)` | ProfileAvoidance | 6 格、速度、未受惊条件 |
| 随机药水 | `Spider.finalizeSpawn` | 保留 | 困难概率/效果不变 |
| 洞穴蜘蛛毒 | `CaveSpider.doHurtTarget` | 调用原版 | 毒时长/难度条件不变 |
| 受击目标 | `HurtByTargetGoal(this)` | 保留 | 不警报同类；选攻击者 |
| 蜘蛛骑士 | `Spider.finalizeSpawn` | 组合修复由组合怪物文档负责（蜘蛛保留移动/攻击） | 1% 骷髅骑手不变 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 近战攻击间隔 | 20 tick | 原版 `MeleeAttackGoal` |
| 近战速度修正 | 1.0 | 原版 `SpiderAttackGoal` |
| 跳跃扑击 | 0.4 冲量 / 距离平方 [4, 16] | 原版 `LeapAtTargetGoal` |
| 跳跃随机 | `nextInt(reducedTickDelay(5)) == 0` | 原版 |
| 避 Armadillo | 6 格 / 1.0 / 1.2（7 格内） | 原版 |
| 亮度阈值 | `getLightLevelDependentMagicValue() >= 0.5F` | 明亮：不选目标/清目标；Brain 释放 |
| 随机药水 | 困难难度 0.1 × 特殊倍率 | 原版 `SpiderEffectsGroupData` |
| 角色/队伍/Boids/Retreat | 关闭 | 不启用 |

## 8. 验收

- 亮度 >= 0.5 时不选新目标、原版随机清目标可触发；Brain 不接管明亮状态。
- 爬墙、跳跃扑击（2–4 格、地面、0.4 冲量）、近战节奏与原版一致；不提前/重复攻击。
- 普通移动不选择无可返回区域；目标在区域内时边缘接近优先，边缘无法进入攻击范围才允许进入（含无返回路径），没有前向路径才回退；爬墙能力不被安全判断误判为陷阱。
- 洞穴蜘蛛生命 12、毒效果与难度条件不变；不出现额外目标/警报。
- 困难难度随机药水、`HurtByTargetGoal(this)` 不警报同类的行为、目标选择保持不变。
- 蜘蛛骑士按组合怪物文档修复（蜘蛛保留移动/攻击）；蜘蛛被骑乘/载客时普通档案释放。
- 释放无残留；不出现队伍/角色/Boids/Retreat/目标传播；掉落/属性不变。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.spider.Spider`、`CaveSpider`、`WallClimberNavigation`、`LeapAtTargetGoal`、`MeleeAttackGoal`、`SpiderTargetGoal`、`SpiderAttackGoal`、`AvoidEntityGoal`、`HurtByTargetGoal`。
- Wiki（交叉核对，行为以源码为准）：[Spider](https://minecraft.wiki/w/Spider)、[Cave Spider](https://minecraft.wiki/w/Cave_Spider)。
