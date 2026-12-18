# 僵尸优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | 僵尸类：`zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin` |
| 维度 | 主世界（归类）；主世界、下界（僵尸猪灵变种） |
| 变种 | 尸壳、溺尸、僵尸村民、僵尸疣猪兽；差异见 2.5 和 3.9–3.11 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [增援](../events/zombie-reinforcements.md)、[攻城](../events/zombie-siege.md)、[试炼刷怪笼](../events/trial-spawner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

僵尸类的优化限定在“怎样使用原版已有能力”：更稳定的追击/绕障、保守的前置量截击、长矛使用、夜间村庄移动、海龟蛋处理、既有僵尸首领的有界随行，以及同档案 Boids 的队形/分离与安全移动。

- 仅在有合法目标且满足档案前置条件时接管；目标消失或前置条件失效即释放回原版。无目标时的游走、避日、繁殖、转换等保持原版。
- 成人 `zombie`/`husk` 共用近战/长矛/村庄/首领随行/Boids 队形档案；`drowned`、`zombie_villager`、`zombified_piglin` 在同一文档内单列差异方案。
- 不启用角色分工、侧翼、包抄、共享战斗目标或攻击节奏控制；Boids 可提供有限队形/聚合/分离，但不承担包抄指令；不创建或晋升首领。
- 保留原版目标选择、受击警报、破门、增援、首领属性、转换、长矛和村庄移动等机制。
- 攻城僵尸、增援僵尸使用普通僵尸档案，不建立额外 AI 模式，也不伪造成员标记。

## 2. 原版机制与约束（源码核对）

### 2.1 目标选择

`Zombie.addBehaviourGoals()` 在 `targetSelector` 中注册：

- `HurtByTargetGoal(this).setAlertOthers(ZombifiedPiglin.class)`：受击后把攻击者设为目标，并把目标同步给附近**同具体类**（`getEntitiesOfClass(this.mob.getClass(), ...)`，例如尸壳只警报尸壳）、尚无目标且未与攻击者结盟的僵尸；水平范围是 follow range、垂直 ±10 格。`setAlertOthers` 的参数是**不警报**的类型，因此 `ZombifiedPiglin` 不在警报对象内。这是目标选择器内部的警报。
- `NearestAttackableTargetGoal`：玩家（需要视线）、`AbstractVillager`（不要求视线）、铁傀儡、幼年海龟。
- `ZombifiedPiglin` 重写目标选择：`HurtByTargetGoal(this).setAlertOthers()`、仅在 `isAngryAt` 时选择玩家、`ResetUniversalAngerTargetGoal`。

MobMind 保留目标选择器：目标选择、换目标、受击警报继续由原版驱动；Brain 只读目标。

### 2.2 行为 Goal 与 Flag

`Zombie.registerGoals()` 先加入海龟蛋（4）和氛围视线（8），`addBehaviourGoals()` 再加入以下 Goal：

| 优先级 | Goal | Flag | MobMind 处理 |
| --- | --- | --- | --- |
| 1（动态） | `BreakDoorGoal`（仅 `canBreakDoors` 时） | 无 | 空 Flag，继续运行；不清掉该 Goal；路径保留 `navigation.canOpenDoors` 状态 |
| 2 | `SpearUseGoal` | MOVE, LOOK | 由 SpearDriver 等价复现 |
| 3 | `ZombieAttackGoal` | MOVE, LOOK | 由 MeleeDriver 等价复现；攻击间隔 20 tick |
| 4 | `ZombieAttackTurtleEggGoal` | MOVE, JUMP | 由 TurtleEggDriver 等价复现 |
| 6 | `MoveThroughVillageGoal` | MOVE | 由 VillageMoveDriver 等价复现（仅夜间、靠近村庄、POI 语义） |
| 7 | `WaterAvoidingRandomStrollGoal` | MOVE | 无目标时释放回原版 |
| 8 | `LookAtPlayerGoal` / `RandomLookAroundGoal` | LOOK | 无目标时释放回原版；战斗视线由 Brain 独占 |

`Zombie.setCanBreakDoors()` 同时设置 `navigation.setCanOpenDoors`，并动态添加/移除无 Flag 的 `BreakDoorGoal`。

### 2.3 实体回调

- `hurtServer`：受伤成功且存在当前目标或攻击者时，在**困难难度**、`SPAWN_REINFORCEMENTS_CHANCE` 随机通过、关卡允许生成怪物的条件下，尝试 50 次在 7–40 格内生成同类型增援；增援以当前目标/攻击者为目标（`setTarget`），调用者与增援分别获得 `reinforcement_caller_charge` 和 `reinforcement_callee_charge`（各 -0.05，永久修正）。该逻辑在受击回调中，不随 Flag 禁用而停止。
- `tick`：在水下连续 600 tick 后开始 300 tick 的溺尸转换；转换期间实体状态继续变化。
- `doHurtTarget`：空手且着火时，按难度概率点燃目标。
- `finalizeSpawn`/`handleAttributes`：随机装备、可破门概率（局部难度 × 0.1）、随机 follow range、首领概率（局部难度 × 0.05）。
- `ZombieVillager` 的治愈转换、`ZombifiedPiglin` 的愤怒速度修饰符都在实体回调中，不由 Goal Flag 控制。

### 2.4 僵尸首领识别（源码级）

`Zombie.handleAttributes` 在 `random.nextFloat() < difficulty * ZOMBIE_LEADER_CHANCE`（`ZOMBIE_LEADER_CHANCE = 0.05`）时：

- 在 `SPAWN_REINFORCEMENTS_CHANCE` 上添加 `LEADER_ZOMBIE_BONUS_ID`（`minecraft:leader_zombie_bonus`）修饰符：`ADD_VALUE`，+0.5 ~ +0.75；
- 在 `MAX_HEALTH` 上添加同名修饰符：`ADD_MULTIPLIED_TOTAL`，+1.0 ~ +4.0（即 40–100 血）；
- 调用 `setCanBreakDoors(true)`。

结论：

- 可靠的识别依据是属性修饰符 ID `minecraft:leader_zombie_bonus`（`Zombie.LEADER_ZOMBIE_BONUS_ID` 是私有常量；Provider 用字符串 ID 读取并在测试里固定）。
- 不能用当前血量、名字、旗帜外观或“能破门”单独判定；普通僵尸也有 10% 级别的破门概率，血量会随战斗变化。
- 首领是普通 `Zombie` 实体；其生命/增援/破门是原版属性状态，Brain 只读，不写、不清、不额外添加。

### 2.5 变种差异（源码核对）

| 变种 | 原版差异（只列与 AI/机制相关的） | MobMind 影响 |
| --- | --- | --- |
| `husk` | `isSunSensitive() = false`；空手命中可施加饥饿；`convertsInWater() = true`，水下转换回 `Zombie`；`finalizeSpawn` 可生成骆驼尸壳/干枯者等关联生成 | 与基础僵尸共用档案；保留日光免疫、饥饿、转换与关联生成，不需额外攻击驱动 |
| `drowned` | `AmphibiousPathNavigation` + `DrownedMoveControl`；Goal：去水(1)、三叉戟(2，`RangedAttackGoal` 间隔 40、射程 10)、近战(2，`okTarget` 限制)、上岸(5)、上浮(6)、随机游走(7)；目标选择含玩家（`okTarget`）、村民、铁傀儡、蝾螈、幼年海龟；不拾取长矛；`finalizeSpawn` 可能生成僵尸鹦鹉螺骑乘 | 需要三叉戟驱动、水陆寻路、`okTarget` 目标规则与骑乘排除 |
| `zombie_villager` | 不新增 Goal；`tick` 处理 3600–6000 tick 的村民治愈转换；持有 `VillagerData`、`GossipContainer`、`MerchantOffers`；转换后 `refreshBrain` | AI 相同；转换状态须排除并在转换中释放 |
| `zombified_piglin` | 重写 `addBehaviourGoals`：`SpearUseGoal`、`ZombieAttackGoal`、随机游走；目标选择 `HurtByTarget.setAlertOthers()`、仅对愤怒玩家、`ResetUniversalAngerTargetGoal`；`SPAWN_REINFORCEMENTS_CHANCE = 0`；`convertsInWater = false`；`customServerAiStep` 在愤怒时加/移除速度修饰符 | 需要中立/愤怒上下文、长矛驱动、速度修饰符与不增援规则 |

首领/增援在变种上的边界：

- 首领属性修饰符来自 `Zombie.handleAttributes`；`Drowned`、`ZombieVillager`、`ZombifiedPiglin` 是否出现该修饰符取决于原版生成路径与事件，不能用类型名推断首领。
- 只有普通 `Zombie`（及继承其 `hurtServer` 的变种）会有相应受击回调；`ZombifiedPiglin` 的 `SPAWN_REINFORCEMENTS_CHANCE` 初始为 0，但首领修饰符仍可能由原版加值。识别只看原版修饰符，不额外补写。
- 变种不改变“不生成/晋升首领”的原则。

## 3. 优化内容

### 3.1 通用前置条件

成人人形僵尸档案只在以下条件同时成立时接管：

- 类型为 `zombie` 或 `husk`（变种按其小节另行限制），成人，存活，非 noAI，非 Immobile，非骑乘/被骑乘，未被拴住；
- 不处于溺水转换、治愈转换等转换过程；
- 目标存在且合法；处于完整细节层或降级细节层（按架构细节层规则）；
- 档案已通过机制与路径验收。

主手持有带 `kinetic_weapon` 的长矛时走 SpearDriver；否则走近战驱动。无目标时释放回原版。

### 3.2 近战战斗

- **Core**：水域/熔岩/危险方块的生存移动；视线；必要的 `ProfileAvoidance`。
- **Chase/DIRECT**：使用原版 `PathNavigation` 跟随路径；直线/安全线检查后请求路径；不进入 Flank。
- **安全移动**：普通追击/接近不得选择没有返回路线的区域；目标位于不可返回区域时，按 [袭击方案](../events/raid.md) 第 4 节同类规则处理——先尝试边缘射程，边缘无法命中才允许进入，不因无返回路线停止追击；不存在前进路径时才回退。该规则按实体自身移动能力判定，不按“水=禁止”一刀切。
- **前置量截击**：仅当目标可见且移动时，按目标速度做小幅提前；提前量不超过约 0.5 秒/1 格，并且必须仍然可达；丢失视线/路径失败立即回退到当前位置追击。
- **Attack**：MeleeDriver 等价原版 `ZombieAttackGoal`/`MeleeAttackGoal`：
  - 每 20 tick 最多一次攻击；
  - 需要近战距离与视线；
  - 使用原版 `doHurtTarget`/挥击/音效；
  - 接管时取消已开始的攻击，并按完整 20 tick 重新计时，不能提前攻击；
  - 攻击时按原版接近/站立，不额外增加侧移或“攻击冻结”特权（僵尸默认不允许攻击侧移）。
- **目标**：只读 `getTarget()`；目标变化/消失时立即取消攻击、清路径和在途请求。
- **Look**：Core LookBehavior 仅在没有战斗视线需求时使用；攻击/追踪期间看向目标。
- 不启用 Retreat、队伍、角色、目标共享。

### 3.3 长矛（SpearDriver）

等价复现 `SpearUseGoal` 的语义：

- 仅当主手带 `kinetic_weapon` 时使用；
- 目标距离不超过 10 格时开始蓄力（`approachDistanceSq = 10²`）；目标进入 2 格内（`targetInRangeRadiusSq = 2²`）或蓄力结束后后撤；
- 蓄力时长从 `KineticWeapon.computeDamageUseDuration` 计算，经 `reducedTickDelay`（减半向上取整），不缩短；
- 后撤位置由 `LandRandomPos.getPosAway` 生成，距离按原版 6–7 / 9–11 格参数计算；后撤最长时间 `MAX_FLEEING_TIME = reducedTickDelay(100) = 50 tick`；
- 通过控制意图表达接近/后撤，不直接操作导航；命中、伤害、弹道继续调用原版；使用原版 `startUsingItem`/`stopUsingItem`；
- 持矛时由 SpearDriver 处理攻击，禁用普通近战驱动的重复攻击。

### 3.4 夜间村庄移动（VillageMoveDriver）

- 复现 `MoveThroughVillageGoal` 的选点语义：仅夜间、靠近村庄 6 格、选择已占用村庄 POI、可结合破门能力；
- 作为 Wander/Patrol 的档案点来源，不改变目标选择；
- 只在原版 `MoveThroughVillageGoal` 的条件等价成立时使用；不新增“白天找村庄”行为。

### 3.5 海龟蛋（TurtleEggDriver）

- 复现 `ZombieAttackTurtleEggGoal`（`RemoveBlockGoal`，海龟蛋、搜索范围 3、速度 1.0、`acceptedDistance = 1.14`）的选点、接近、破坏进度与音效；
- 保留原版 MOVE/JUMP 语义与方块破坏规则；Brain 不直接修改方块。

### 3.6 僵尸首领随行

- 识别：`minecraft:leader_zombie_bonus` 修饰符。
- 群体：16 格加入 / 24 格退出、滞回，完整细节层。
- 移动层只提供指向首领的有界聚拢/队形分量；没有首领不启用。Boids 队形可以与这一锚点叠加，但不得压过安全覆盖、攻击/使用物品冻结或首领自身行为。
- 不分配战斗角色、不共享战斗目标、不改变攻击节奏、不跟随首领目标；Boids 不承担侧翼/包抄指令，只做队形/分离/聚合。
- 首领自身按普通僵尸档案运行；属性/增援/破门不修改；不要求首领自身有活跃 Brain，只要求其满足档案类型和细节层条件。

### 3.7 Boids 队形与分离

- 只在档案开启 Boids 且存在首领/群体关系时，在 MoveControl 输出后叠加有界的分离、聚合和队形转向力；其中聚合可由既有首领锚点提供目标，不能因此改变攻击目标；
- 对同档案/同关卡活跃成员快照读取，邻居上限 6；
- 安全覆盖或攻击冻结时禁用；不产生路径、不抢占决策、不改属性；Boids 不能把成员推入无可返回区域，也不能决定目标在区域内的进入；
- 不承担侧翼/包抄指令；侧向修正必须在门、窄道、水域、悬崖边减弱或关闭，避免与导航争夺移动。

### 3.8 不接管的状态

- 婴儿僵尸、鸡骑士/僵尸骑手（jockey）、乘船/矿车的僵尸、正在乘骑或被骑乘的僵尸、被拴住的僵尸：普通档案不接管并保持原版；鸡骑士/僵尸马骑兵/僵尸鹦鹉螺骑兵由 [组合怪物](../composite/composite-mobs.md) 的修复规则处理。
- 理由：小体型/高速、骑乘/载具、附身状态会改变导航/攻击/AI 入口；这些是状态而不是新种族，不进入成人档案。

### 3.9 变种：溺尸

**准入条件**：

- `drowned`，成人；不在僵尸鹦鹉螺等载具上；不被拴住；非 noAI；
- 目标存在且通过原版 `okTarget` 规则（`!level.isBrightOutside() || target.isInWater()`，按原版调用点）；Brain 不自行改判；
- 主手持三叉戟与否决定用 TridentDriver 还是近战驱动；不拾取长矛；
- 完整/降级细节层；水陆导航驱动已验收。

**优化内容**：

- 个体追击/站位/绕障；不分配角色、不共享目标、不随首领目标；安全移动按自身两栖能力判断，不把水一概视为陷阱；
- **TridentDriver** 等价 `DrownedTridentAttackGoal`：`RangedAttackGoal` 间隔 40、射程 10、使用物品/投掷三叉戟语义；`performRangedAttack` 调用原版（含三叉戟物品跌落/回收规则）；接管时若正在使用物品，取消并按完整间隔重新计时；
- **水域**：继续使用原版 `AmphibiousPathNavigation` 与 `DrownedMoveControl`，保留去水/上岸/上浮目标语义；PathService 不替换这些水上移动控制；安全路径按两栖移动能力检查返回性，不套陆地避水规则；
- **目标/攻击门槛**：`DrownedAttackGoal` 的 `okTarget` 条件必须保留，不能在原版不攻击的日光/非水中目标上开战；
- **不转换**：`convertsInWater() = false`，不套用普通僵尸的溺尸转换；
- **特殊目标**：蝾螈、幼年海龟等原版目标规则保留；`HurtByTargetGoal(this, Drowned.class).setAlertOthers(ZombifiedPiglin.class)` 保留。

### 3.10 变种：僵尸村民

- 继承 `Zombie` 的 AI 和目标选择，不新增 Goal；使用与成人僵尸相同的近战/长矛/村庄/首领随行/Boids 档案。
- 只在 `!isConverting()` 时接管；转换开始/进行时释放，转换完成并替换为村民实体后清理宿主。
- 不修改 `VillagerData`/`gossips`/`offers`/`villagerXp`/`conversionStarter`；不干扰 `tick` 的转换进度；不新增目标；不修改铁傀儡/玩家/村民目标规则。
- 保留首领属性/增援/破门等继承语义（只读识别）。
- 不与村民交易/治愈事件耦合；Brain 只做战斗移动/近战/长矛。

### 3.11 变种：僵尸疣猪兽

- 继承 `Zombie`；重写 `addBehaviourGoals`：`SpearUseGoal`、`ZombieAttackGoal`、`WaterAvoidingRandomStrollGoal`；没有普通僵尸的村庄/海龟蛋 Goal。
- `targetSelector`：`HurtByTargetGoal(this).setAlertOthers()`、只在 `isAngryAt` 时选择玩家、`ResetUniversalAngerTargetGoal`；中立/愤怒机制决定是否战斗。
- `SPAWN_REINFORCEMENTS_CHANCE = 0`、`convertsInWater = false`；`customServerAiStep` 在愤怒时添加/移除速度修饰符；
- 仅在原版已愤怒/已有合法目标时进入战斗接管；不主动把中立个体变成敌对；保留 `resetUniversalAnger`/`isAngryAt` 和速度修饰符；不修改 `HurtByTargetGoal` 警报；
- 需要 SpearDriver 与中立/愤怒上下文审计；无增援/无溺水转换的差异按原版保留；
- 不分配角色/不共享目标；不与猪灵/疣猪兽的原版关系混淆。

### 3.12 攻城与增援

本方案不识别攻城成员或增援来源；它们使用普通僵尸档案。见 [zombie-siege.md](../events/zombie-siege.md)、[zombie-reinforcements.md](../events/zombie-reinforcements.md)。

## 4. 保留项

- 原版 `targetSelector` 的目标选择、受击警报、换目标；`HurtByTargetGoal` 的同类警报。
- 困难难度下 `BreakDoorGoal` 的破门条件、240 tick 破坏时间、空 Flag 运行与 `navigation.canOpenDoors` 状态。
- `hurtServer` 的增援生成规则、次数、范围、目标继承与属性修正；不转为 TeamBlackboard 队伍。
- 僵尸首领属性、40–100 血、增援加成、必破门；原版生成与继承。
- 装备、附魔、掉落、伤害、攻击距离、移动速度、药水、生成概率与经验。
- 转换（溺水、治愈）、着火、日光免疫（尸壳）、三叉戟投掷/回收、中立愤怒与速度修饰符。

## 5. 禁止项

- 不调用 `setTarget` 选择或传播新目标；接管时只可恢复被旧 Goal 清掉的既有目标。
- 不改变攻击距离/冷却、移动速度属性、伤害、掉落、装备、药水、生成概率。
- 不生成首领、不晋升首领、不修改首领属性/增援/破门能力。
- 不给普通僵尸分配角色、侧翼扇区、包抄指令、目标共享或攻击节奏控制。
- 不把增援/攻城转成 TeamBlackboard 队伍，不增加隐藏攻城标记。
- 不把“有首领”当作新怪物；首领自身仍按原版行动，Brain 不赋予新能力。
- 不把水陆寻路简化成陆地寻路；不修改三叉戟伤害/投掷间隔/射程；不在白天/目标不在水时新增追击或攻击。
- 不修改 `VillagerData`/`gossips`/`offers`/`villagerXp`/`conversionStarter`；不在转换中接管。
- 不硬编码怪物类型或事件名到 Brain/寻路/团队核心；差异通过档案、Provider 与驱动表达。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 近战攻击 | `ZombieAttackGoal` / `MeleeAttackGoal` | MeleeDriver 等价复现；20 tick 间隔；不加速 | 攻击间隔、伤害、距离、视线与接管冷却 |
| 长矛 | `SpearUseGoal` | SpearDriver 等价复现；蓄力/后撤/冷却不缩短 | 蓄力、后撤距离、后撤时长、不重复近战 |
| 破门 | `BreakDoorGoal`（空 Flag）+ `navigation.canOpenDoors` | 空 Flag 仍可运行；Brain 使用 Native 路径并保留导航开门状态；不要清掉破门 Goal | 困难难度下能破门，门破坏时间 240 tick；简单/普通不能 |
| 受击警报 | `HurtByTargetGoal`（targetSelector） | 保留；接管时快照/恢复目标，不覆盖新目标 | 受击后警报/目标保留 |
| 增援 | `Zombie.hurtServer` | 保留；不替换、不转队伍 | 困难难度增援概率/规则不变 |
| 首领属性 | `handleAttributes` 修饰符 | 只读识别，不写属性 | 首领仍 40–100 血、增援加成、必破门 |
| Boids 队形/分离 | MoveControl 输出后的 `MovementOverlay` | 档案开启 + 首领/群体关系；分离、聚合、队形有限转向 | 队形更稳定；不产生路径、不写目标、不单独进入无可返回区域 |
| 安全移动 | PathNavigation/PathService | 普通移动避开无可返回区域；目标在内先边缘、边缘打不到再进入；无前进路径才回退 | 不因无返回路线停追；目标不被清理；不把部分路径当完整到达 |
| 着火/转换 | `tick`/`doHurtTarget` | 保留；转换/死亡/移除时释放 | 转换过程与释放无残留 |
| 水/岩浆/危险方块 | Core Swim/AvoidBlock | Core 必须覆盖 | 安全覆盖攻击冻结 |
| 视线/观战 | Core Look + 原版 LookAt | 战斗优先；无目标时释放回原版 | LookBehavior 不抢战斗视线 |
| 海龟蛋 | `ZombieAttackTurtleEggGoal` | TurtleEggDriver 等价复现 | 选点、接近、破坏进度与音效 |
| 夜间村庄移动 | `MoveThroughVillageGoal` | VillageMoveDriver 等价复现 | 只夜间、村庄范围内、POI 语义 |
| 战斗之外游走 | `WaterAvoidingRandomStrollGoal` | 无目标时释放，原版处理 | 无目标行为不变 |
| 溺尸三叉戟 | `DrownedTridentAttackGoal` | TridentDriver 等价复现；40 tick / 10 格 | 投掷/回收与原版一致；不提前 |
| 僵尸村民转换 | `ZombieVillager.tick` | 转换中释放；数据不改 | 治愈转换完成并保留数据 |
| 僵尸疣猪兽愤怒 | `ZombifiedPiglin` 目标选择/速度修饰符 | 保留；只读愤怒/目标 | 中立/愤怒规则不变 |

## 7. 参数

| 参数 | 取值/起点 | 说明 |
| --- | --- | --- |
| 近战攻击间隔 | 20 tick | 原版 `MeleeAttackGoal`；不可调低 |
| 破门时间 | 240 tick | 原版 `BreakDoorGoal` 最小值；不可调低 |
| 前置量截击 | ≤ 0.5 秒 / ≤ 1 格 | 仅目标可见且移动；可配置关闭 |
| 长矛接近/入范围 | 10 / 2 格 | `SpearUseGoal` 构造参数 |
| 长矛后撤距离 | 6–7 / 9–11 格 | 原版 `LandRandomPos.getPosAway` 参数 |
| 长矛后撤最长时间 | 50 tick | `reducedTickDelay(100)` |
| 首领随行加入/退出半径 | 16 / 24 格 | 滞回 |
| Boids 邻居上限 | 6 | 仅同档案/同关卡快照 |
| 单 Agent 路径请求间隔 | 10 tick | 失败退避按架构 |
| 激活半径 | 16 / 32 / 32+滞回 | 完整/降级/释放 |
| 溺尸三叉戟间隔/射程 | 40 tick / 10 格 | 原版 `DrownedTridentAttackGoal`；不可调低/扩大 |
| 溺尸目标规则 | `okTarget` | 白天仅在目标位于水中等原版条件成立时可选；不自行改判 |
| 僵尸村民治愈转换 | 3600–6000 tick | 原版；Brain 不修改 |

## 8. 验收

- 近战：攻击频率不高于原版（20 tick），伤害来源/距离/音效一致；接管时若原攻击正在冷却，20 tick 内不得攻击。
- 长矛：蓄力/后撤/冷却与原版一致；持矛时不触发近战驱动的重复攻击。
- 破门：困难难度下仍能破门，门破坏时间 240 tick；简单/普通不破门。
- 受击警报仍触发附近同类（按原版范围与条件），且不会变成 TeamBlackboard 队伍。
- 增援：困难难度仍由 `hurtServer` 触发；增援生成时对攻击者的目标继承不被接管破坏。
- 首领：仍由原版生成且修饰符存在；不新增/清除/修改首领属性；有首领时只有有限移动锚点，不出现角色/包抄/目标跟随。
- Boids：只有档案开启且存在首领/群体关系时提供分离/聚合/队形；不产生路径、不改目标、不承担包抄指令、不单独进入无可返回区域；门/窄道/水域/崖边减弱或关闭。
- 安全移动：普通追击不选择无可返回区域；目标在区域内时边缘射程优先，边缘无法命中才允许进入（含无返回路径），无前进路径才回退；不把部分路径当完整到达；溺尸按两栖能力判断，不套陆地避水。
- 目标选择器仍能选玩家/村民/铁傀儡/幼年海龟；Brain 不调用 `setTarget` 发起选择。
- 僵尸不出现角色、侧翼、包抄、共享战斗目标或攻击节奏控制。
- 无目标时释放回原版，游走行为不变。
- 转换/死亡/离开细节层时立即释放，无旧宿主/旧路径残留；Flag 守护、目标快照、冷却重置按架构通用测试通过。
- 尸壳：阳光免疫、空手饥饿、水中转回僵尸仍按原版；共用成人档案，不因 Brain 增加/减少这些效果。
- 溺尸：三叉戟间隔 40 tick、射程 10、投掷/回收规则不变；`okTarget` 仍限制目标；水陆导航/去水/上岸/上浮语义保留；骑乘僵尸鹦鹉螺时不接管；不套用普通僵尸的转换。
- 僵尸村民：治愈转换可完成并保留 `VillagerData`/gossips/offers/xp；转换中释放；Brain 不改写这些数据。
- 僵尸疣猪兽：只在原版已愤怒/有目标时战斗接管；`ResetUniversalAngerTargetGoal`、速度修饰符、长矛、无增援/无溺水转换保留；不把中立个体变敌对。
- 变种不因 Brain 获得角色/共享目标/首领晋升；首领识别仍只看原版修饰符。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.zombie.Zombie`、`Husk`、`Drowned`、`ZombieVillager`、`ZombifiedPiglin`、`ZombieAttackGoal`、`MeleeAttackGoal`、`BreakDoorGoal`、`SpearUseGoal`、`MoveThroughVillageGoal`、`RemoveBlockGoal`、`Mob`、`GoalSelector`、`HurtByTargetGoal`。
- Wiki（交叉核对，行为以源码为准）：[Zombie](https://minecraft.wiki/w/Zombie)、[Drowned](https://minecraft.wiki/w/Drowned)、[Zombie Villager](https://minecraft.wiki/w/Zombie_Villager)、[Zombified Piglin](https://minecraft.wiki/w/Zombified_Piglin)、[Zombie siege](https://minecraft.wiki/w/Zombie_siege)。
