# 凋灵优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | Boss |
| 范围 | `wither`（`EntityType.WITHER`，凋灵；类 `WitherBoss`） |
| 维度 | 主世界、下界、末地（不限制维度；通常由凋灵头颅建造或命令生成） |
| 状态 | 方案二“原版构件编排”与 D-32 生命上限配置已实现（AI 默认开启）；实现与验证见 [Boss 实现记录](../../implementation/boss.md) |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 17 节、D-26、D-31、D-32） |
| 相关文档 | [末影龙](ender-dragon.md)、[组合怪物](../composite/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 核对日期 | 2026-12-18：1.21.11 源码与 Minecraft Wiki |

## 1. 优化结论

本方案采用**方案二：原版构件编排**。凋灵的攻击构件只有 `WitherSkull`；与末影龙不同，它没有一个可以更换的“第二套火力”。因此本方案不新增弹种、爆炸或攻击效果，而是**重新组织已有的三头、目标选择、飞行与受击后的破块窗口**。

本方案的初版设计为：

- **侧头分火**：侧头在多个合法目标之间优先分散，不把全部火力重复压在同一目标上。
- **三头合击**：在主头原版节拍对齐时，把三个头各自的普通攻击集中到同一个合法目标上；每头只发一发。
- **受击反压**：受到攻击后，下一次有条件成立的合击优先使用原版受击响应已经选中的主目标。
- **破障取线**：实际受伤使破块计时生效时，主动利用这段原版窗口接近遮挡并恢复视线，而不是在掩体后无效绕行。

硬边界：

- **不改属性**：默认保留生命 300、移动/飞行速度 0.6、护甲 4、follow range 40、经验 50 等；不添加属性修饰符、药水、装备或状态效果。唯一例外是 D-32：开关开启时把 `MAX_HEALTH` 设为规则上限（默认 600），并让新生成凋灵以新上限满血开始（已受伤的已存在凋灵不补满），其他属性与机制不变。
- **不改构件参数**：`WitherSkull` 的伤害、效果、发射位置、危险标记与概率；主头 40 tick、20 格与视线；侧头 20 格随机索敌、30 格锁定、`10 + random(10)` 与 `40 + random(20)` 的更新；空闲 `>15` 的蓝色颅骨、±10/±5/±10 随机点；无敌 220 tick、破块 20 tick、回血 20 tick、二分之一生命的力量阶段全部保留。
- **保留混乱**：侧头的随机目标、随机空闲蓝颅骨、主头的 40 tick 节拍仍是原版基线；合击是有条件的短暂窗口，不把凋灵改成时刻同步的炮台。
- **不新增阶段与同步**：不改 `DATA_TARGET_A/B/C`、`DATA_ID_INV` 的含义，不写新的同步字段；不新增阶段、实体、粒子、声音、客户端内容或 NBT。
- **不进入普通 AI 层**：不注册 `TacticalBrain` 档案、普通 Profile、`NativeBrainAdapter`、队伍、角色、首领关系或 Context Provider；使用独立的凋灵编排层。
- **可回退**：配方/策略由凋灵专用配置开关控制，关闭后不写新的目标/发射决策，不保留释放前已开始的等待、瞄准或合击状态。

### 1.1 BOSS增强开关与生命上限游戏规则

本设置与末影龙共用，由 D-32 定义；**它不是凋灵方案（D-31）或末影龙方案（D-30）AI 的总开关**，也不启用或停用这些 AI。

| 世界游戏规则 | 默认 | 说明 |
| --- | --- | --- |
| `mobmind:boss_enhancement` | `false` | 界面名“BOSS增强”；控制生命上限覆盖 |
| `mobmind:wither_max_health` | `600` | BOSS增强开启时凋灵的最大生命值 |
| `mobmind:ender_dragon_max_health` | `1000` | BOSS增强开启时末影龙的最大生命值 |

- **关闭时**：凋灵保持原版 300、末影龙保持原版 200；两个生命值规则不生效。
- **开启时**：把对应 Boss 的 `Attributes.MAX_HEALTH` 基点设为规则值（凋灵默认 600）；**新生成**的凋灵以该上限满血开始；已存在且受伤的凋灵不补满、不按比例重算；原本满血的已存在凋灵在上限变化时同步到新满值。关闭时若当前生命高于还原后的上限，收缩到新上限。
- **原版机制不变**：不改体型、部位、三头结构、飞行物理、阶段与阶段机、AI、目标、伤害、护甲、速度、掉落、经验、Bossbar 或终局；原本按最大生命计算的规则（例如凋灵半血力量阶段）仍使用原版公式，只是以新的上限为基准。
- **凋灵的无敌阶段**：原版 `makeInvulnerable()` 仍按 `getMaxHealth()/3` 设置生成起始生命并按原版回血；D-32 开启时，新生成凋灵在加入世界后会以规则上限满血开始。关闭 BOSS增强时保留原版起始与回血行为。
- **配置位置**：世界游戏规则（创建世界的“游戏规则”界面，或游戏内 `/gamerule`），随世界存档保存；不写服务端配置，不新增客户端专用开关。数值范围 1–100000，无效值回退默认。
- **切换**：只按 D-32 更新已加载 Boss 的 `MAX_HEALTH` 基点；不写 NBT，不新增属性修饰符、实体、同步字段或客户端内容。
- **状态**：已实现。开启“BOSS增强”不会改变 D-30/D-31 的 AI 开关状态。

## 2. 原版机制与约束（源码核对）

### 2.1 实体、属性与生成

- `WitherBoss extends Monster implements RangedAttackMob`；`xpReward = 50`。
- `createAttributes()`：生命 300、移动速度 0.6、飞行速度 0.6、follow range 40、护甲 4。
- 构造函数设置 `FlyingMoveControl(this, 10, false)`、`setHealth(getMaxHealth())`；`createNavigation` 返回 `FlyingPathNavigation`（`setCanOpenDoors(false)`、`setCanFloat(true)`）。
- `makeInvulnerable()`：设置 `Invulnerable` 为 220 tick、Bossbar 进度 0、生命降到最大生命的三分之一。`WitherSkullBlock` 用头颅摆放生成 `EntityType.WITHER` 时调用该方法；`Invul` 写入 `ValueOutput`，读档时恢复。
- `checkDespawn`：和平难度且类型不允许在和平中生成时 `discard()`，否则把 `noActionTime` 清零；不按距离自然消失。
- `addEffect` 恒为 false（不吃任何状态效果），并单独免疫 `WITHER` 效果；`canRide`、`canUsePortal` 为 false；`makeStuckInBlock` 为空实现。
- 死亡时 `dropCustomDeathLoot` 额外生成 `NETHER_STAR` 物品实体并设置延长寿命。

### 2.2 GoalSelector 与目标选择

`registerGoals`：

| goal 顺序 | Goal | Flag | 说明 |
| --- | --- | --- | --- |
| 0 | `WitherDoNothingGoal` | MOVE、LOOK、JUMP | 仅在 `getInvulnerableTicks() > 0` 时可用；空 tick |
| 2 | `RangedAttackGoal(this, 1.0, 40, 20.0F)` | MOVE、LOOK | 只能攻击 `getTarget()`（主头）；`requiresUpdateEveryTick` 为 true |
| 5 | `WaterAvoidingRandomFlyingGoal(this, 1.0)` | MOVE | `HoverRandomPos` 8/7 或 `AirAndWaterRandomPos` 8/4/-2 |
| 6 | `LookAtPlayerGoal(this, Player.class, 8.0F)` | LOOK | 无目标时看向玩家 |
| 7 | `RandomLookAroundGoal` | LOOK | 随机环视 |

`targetSelector`：

- goal 1 `HurtByTargetGoal(this)`：受击后把攻击者设为目标；没有排除类型，也没有 `setAlertOthers` 警报。
- goal 2 `NearestAttackableTargetGoal<>(this, LivingEntity.class, 0, false, false, LIVING_ENTITY_SELECTOR)`：随机间隔 0，不要求视线，不要求可达；候选必须不属 `EntityTypeTags.WITHER_FRIENDS` 且 `attackable()`。

`RangedAttackGoal(this, 1.0, 40, 20.0F)` 的间隔最小值与最大值都是 40，因此主头攻击间隔固定为 40 tick；攻击半径 20 格，距离平方不大于 400 且连续 5 tick 有视线时停止导航，否则以速度系数 1.0 追向目标；只有有视线时才调用 `performRangedAttack(target, f1)`。`stop()` 清空目标引用并把 `attackTime` 重置为 -1（丢失剩余冷却）。`EntityTypeTags.WITHER_FRIENDS` 同时被目标选择、伤害判定与侧头候选排除使用。

### 2.3 实体回调（核心战斗）

- **自定义飞行追击**（`aiStep`）：先把 `deltaMovement` 的 Y 分量乘 0.6；服务端读取 `DATA_TARGET_A`（主目标 id）对应的实体；自身低于目标，或未力量化且低于目标上方 5 格时，增加上升分量；水平距离平方大于 9 时，加速向目标水平靠近。水平速度平方大于 0.05 时设置 `YRot`；随后调用 `super.aiStep()`，再接头部转向、粒子和无敌阶段粒子。
- **头部转向**：两个侧头（头 1、2）分别读取 `DATA_TARGET_B/C`，有目标时以最大 40°/tick 俯仰、10°/tick 偏航转向目标眼睛高度，没有目标时偏航回到 `yBodyRot`（10°/tick）。头部 0 是主头，位置为自身中心、Y + 3.0 × 体型；侧头位于 `yBodyRot + 180 * (head - 1)` 方向 1.3 × 体型，Y + 2.2 × 体型。
- **无敌阶段**（`customServerAiStep`）：当 `getInvulnerableTicks() > 0` 时，不执行 `super.customServerAiStep`；每 tick 递减 1，Bossbar 进度设为 `1 - j / 220`；归零时以 7.0 威力、无火焰的 `MOB` 爆炸（`Level.ExplosionInteraction.MOB`）并触发全局事件 1023；无敌期间每 10 tick `heal(10.0F)`。
- **战斗阶段**（`customServerAiStep`）：先执行 `super.customServerAiStep`（目标选择与 Goal），随后：
  - 对侧头 `i = 1、2`，当 `tickCount >= nextHeadUpdate[i - 1]` 时：把下次更新设为 `tickCount + 10 + random(10)`；在 NORMAL/HARD 难度且 `idleHeadUpdates[i - 1]++ > 15` 后，向自身 ±10（X/Z）、±5（Y）的随机点发射一颗危险颅骨并清零计数。
  - 侧头若有 `DATA_TARGET_B/C` 目标：目标存在、`canAttack`、距离平方不大于 900（30 格）且有视线时，向该目标发射，下次更新设为 `tickCount + 40 + random(20)` 并清零空闲计数；否则把该侧头目标清为 0。
  - 侧头若无目标：用 `TARGETING_CONDITIONS`（`forCombat().range(20.0)` + `LIVING_ENTITY_SELECTOR`）在包围盒外扩 `(20, 8, 20)` 内取附近 `LivingEntity`，随机选一只写入侧头目标。
  - 每 tick 把 `DATA_TARGET_A` 同步为 `getTarget()` 的 id（否则 0）。
  - `destroyBlocksTick`：大于 0 时递减；归零且 `EventHooks.canEntityGrief` 允许时，按自身包围盒（半宽 `floor(width / 2 + 1)`，高 `floor(height)`）破坏满足 `canEntityDestroy`、非 `WITHER_IMMUNE` 且 NeoForge `onEntityDestroyBlock` 允许的方块，命中时触发事件 1022。
  - 每 20 tick `heal(1.0F)`；每 tick 把 Bossbar 进度设为 `health / maxHealth`。
- **攻击发射**（`performRangedAttack`）：生成 `WitherSkull`，owner 为自身，方向为目标点减头部位置后归一化，初始位置为对应头部位置；播放事件 1024（非静音时）。主头（head 0）对活体目标的危险概率为 `random.nextFloat() < 0.001F`；侧头锁定目标时 `isDangerous = false`，侧头空闲随机点射击时显式传 `true`。
- **受伤**（`hurtServer`）：`isInvulnerableTo`、`WITHER_IMMUNE_TO` 伤害标签、伤害来源为 `WitherBoss`、无敌 tick 大于 0 且不带 `BYPASSES_INVULNERABILITY` 时均返回 false；`isPowered()` 时 `AbstractArrow` 与 `WindCharge` 直接无效；攻击者类型属于 `WITHER_FRIENDS` 时无效。成功受伤后，若 `destroyBlocksTick <= 0` 则设为 20，并把两个 `idleHeadUpdates` 各加 3，再走 `super.hurtServer`。
- **力量阶段**：`isPowered()` 为 `health <= maxHealth / 2`；影响箭矢/风弹免疫、`aiStep` 的上升条件及金色粒子。

### 2.4 事件与关系

- 没有 owner、队伍、袭击或原版首领继承关系；也不是 `Raider`。
- `WITHER_FRIENDS` 只用于友方豁免（不互相伤害、不被其选为目标），不作为 MobMind 的队伍来源。
- `TARGETING_CONDITIONS` 的 20 格与 `LIVING_ENTITY_SELECTOR` 是原版侧头索敌规则，不产生跨实体目标传播。

### 2.5 可编排事实与 Wiki 核对

- 侧头本来就各自持有独立目标，最多可同时攻击三个不同实体；主头目标来自 `targetSelector`。原版不保证三个头会在同一节拍攻击同一目标，也没有天然“三头合击”窗口。
- 侧头索敌成功后会锁定到 30 格且要求视线；主头以 40 tick 为固定间隔。这些范围与节拍是本次设计的硬约束。
- 成功受伤会设置 20 tick 的破块计时并增加两个空闲计数；本方案的“破障取线”只读取这一已有状态，不创建新的破块能力。
- 中文 Minecraft Wiki 的[凋灵](https://zh.minecraft.wiki/w/%E5%87%8B%E7%81%B5)页面（2026-12-18 查阅）所述的三头独立攻击、主头约 2 秒、侧头约 2–3 秒、空闲蓝色颅骨、受伤后更频繁发射和 20 格目标范围与源码一致；源码用整数 tick（`10 + random(10)`、`40 + random(20)`）表达，设计以源码为准。

## 3. 优化内容：原版构件编排

### 3.1 可调用构件与边界

| 构件 | 原版内容 | 本方案允许的用法 |
| --- | --- | --- |
| 主头目标与射击 | `targetSelector`、`RangedAttackGoal(40 tick, 20 格, 视线)` | 目标不改；作为合击的原版节拍锚点 |
| 侧头目标与射击 | 20 格索敌、30 格锁定、视线、独立更新 | 分火、加入合击；不新增目标类型与射程 |
| `WitherSkull` | 原版伤害、效果、速度、发射位置、危险标记 | 只使用原版弹种与参数 |
| 空闲危险颅骨 | NORMAL/HARD、空闲计数 `>15`、随机点 | 原样保留；不改随机点，不增加数量 |
| 飞行 | `aiStep` 的上升、水平接近和朝向 | 升降/取线；不改速度、加速度与碰撞规则 |
| 受击响应 | `destroyBlocksTick`、`idleHeadUpdates += 3` | 只读状态；破障取线；不额外触发 |
| 无敌/力量阶段 | 220 tick、回血、力量化 | 全部保留；不在无敌期发动合击/破障 |

- **属性固定**：默认不改生命、速度、护甲、跟随范围、经验、掉落、Bossbar 与免疫；D-32 开启时只覆盖 `MAX_HEALTH`。
- **单个构件固定**：不改颅骨的伤害、效果、速度、发射位置、危险标记/概率；不改爆炸、回血或免疫；不改任何头的冷却、射程、锁定时间、空闲蓝颅骨触发和随机点。
- **只组合已有能力**：三头合击不增加颅骨数量；分火不增加目标类型；受击反压不增加目标记忆；破障取线不增加破块范围/计时。
- **目标**：主头继续由原版 `targetSelector` 决定；侧头只能在原版合法集合（`LIVING_ENTITY_SELECTOR`、排除 `WITHER_FRIENDS`）内选择。设计只改本 Boss 的侧头目标数据，不向其他实体写目标。
- **服务端**：不新增阶段、实体、弹射物、粒子、声音、方块、物品、状态效果、同步字段、网络包或 NBT。

### 3.2 侧头分火

**目标：** 保持主头锁定原版目标的同时，让两个侧头优先覆盖其他合法目标，减少无意义的重复火力。

- **候选集不变**：继续使用原版 20 格扫描与 `LIVING_ENTITY_SELECTOR`；不把非敌对照部、其他凋灵或 `WITHER_FRIENDS` 加入候选；目标锁定、30 格和视线条件不变。
- **选择时点**：除 3.3 合击窗口和 3.4 受击反压的临时焦点分配外，只在侧头原本会重新索敌时选择，不在目标仍有效时强制切走；不改变 `nextHeadUpdate`、`idleHeadUpdates` 或锁定刷新间隔。
- **偏好**：存在多个合法候选时，优先选择“未被另一个侧头选中”的目标；如果还可以选择主头当前目标之外的目标，则优先选择该目标。多个候选用原版随机逻辑挑选，不按血量、装备或是否受伤加权。
- **回退**：候选不足时允许两个侧头选择同一目标，也允许侧头选择主头目标，行为回到原版随机；只有一个合法目标时与原版一致。
- **不改变**：主头目标、20/30 格与视线、空闲蓝色颅骨、向其他实体传播目标；也不新增目标 ID 字段。

### 3.3 三头合击

**目标：** 把三个头本来就会发射的普通颅骨在一个短窗口内组织成一次集中打击，不增加弹药、不改变攻击间隔。

**触发：**

- 凋灵不处于无敌阶段，主头有合法目标。
- 三个头都能按各自原版条件攻击同一个目标：主头目标合法；两个侧头也在自己的 20/30 格与视线规则内。
- 以主头本次自然开火时刻为锚点，三个头的原版下一次发射时间落在同一短窗口内；窗口内没有其他合击。
- 若任一头不能合法参与、目标已失效或无法在窗口内对齐，不发动合击，继续原版/分火行为。

**执行：**

1. 主头仍按原版 40 tick 节拍开火，不延迟、不提前、不重置 `attackTime`。
2. 进入窗口时，只有在主目标对侧头满足原版范围与视线时，才把侧头目标数据临时设为主目标；不提前做新的 20 格扫描，不把不合法目标加入锁定。若条件不满足，该侧头不参与合击。侧头原本已到期时可以等待到窗口，但等待不得使其下一次攻击比原版更早。
3. 三个头在窗口内各发射最多一发原版 `WitherSkull`；不追加数量，不借用空闲蓝颅骨，不新增射击事件。
4. 窗口结束后恢复独立更新与分火；所有头的冷却、冷却刷新和空闲计数继续按原版规则。

**保留与限制：**

- 主头 0.1% 危险概率、侧头锁定目标时的 `isDangerous = false` 以及空闲蓝颅骨的随机点与 `true` 标记全部不改。
- 每个窗口每个头最多一发；不能把同一头的一次到点变成连射，也不能因为等待而延长到下一次原版更新之后。
- 目标必须始终是合法主目标；不在窗口中途改追其他目标，不改主目标 ID，不向其他实体传播。
- 不新增阶段、同步字段、音效、粒子或专用动画；只使用现有的头部转向、事件 1024 与颅骨弹道。

### 3.4 受击反压

**目标：** 利用原版 `HurtByTargetGoal` 已经建立的主目标和受伤后增加的压迫节奏，让下一次有条件成立的合击优先回应攻击者。

- 凋灵成功受伤后，主目标仍由原版 `HurtByTargetGoal`/`targetSelector` 决定；本设计不额外写目标、不创建永久仇恨记忆。
- 若该主目标仍然合法，下一次合击以它为目标，侧头在该窗口内暂时不执行分火偏好。
- 如果主目标失效、超出侧头条件或无法对齐，回退到原版目标/分火；不强制转移目标。
- 不新增“攻击者优先”的独立目标类型或额外攻击；现有 `idleHeadUpdates += 3` 和破块计时保持原样。

### 3.5 破障取线

**目标：** 利用受到伤害后才生效的原版破块窗口，恢复被掩体阻挡的视线，而不是在掩体后保持无效距离。

- **触发条件**：主目标当前无视线；`destroyBlocksTick > 0`（由真实受伤触发）；周围存在会被原版规则破坏的阻挡方块；凋灵不在无敌阶段。
- **行为**：在保留原版飞行速度、加速度、碰撞与移动限制的前提下，优先靠近/贴着当前遮挡，使已有的破块计时清开路径；视线恢复后回到正常攻击，侧头等待窗口按原版处理。
- **不增加**：不设置 `destroyBlocksTick`、不改变 20 tick、不增加破块范围、不绕过 `mobGriefing`/NeoForge 事件/方块保护标签，也不为触发效果制造自伤。
- **回退**：没有真实受伤或不满足破块条件时按原版航线；阻挡无法破坏或计时结束时回到原版飞行/攻击，不无限等待，不传送到目标背后。
- **边界**：不改目标，不增加新路径，不用传送/搭方块/挖方块，不改速度属性；只影响飞行意图。

### 3.6 明确不采用

- 不新增第四个头、额外颅骨、连射弹量、新弹种、新爆炸或新状态效果。
- 不缩短或重置主头 40 tick、侧头 10–20/40–60 间隔；不为合击另设会降低下一次间隔的冷却；不让单个头在一次窗口内多发。
- 不修改 `WitherSkull` 的伤害、效果、危险标记、发射位置、速度或概率。
- 不把空闲蓝色颅骨改成定点轰炸；不改变其困难度门槛、空闲计数、随机点或 `isDangerous`。
- 不新增目标类型、玩家专属目标规则、目标传播或永久仇恨；不按血量、装备或是否受伤加权。
- 不修改无敌 220 tick、生成爆炸、回血、破块计时/范围、力量阶段、Bossbar、掉落、经验或免疫。
- 不建立 Brain 档案、队伍、角色、首领关系或 Context Provider；不把凋灵接入普通怪物协同。
- 不写 NBT、不新增客户端内容或同步字段；关闭后不残留等待/合击目标。
- 不采用以自伤换效果的战术，也不为触发破块主动要求玩家攻击。

## 4. 保留项

- 实体：`WitherBoss`、生命 300（D-32 开启时按配置，默认 600）、移动/飞行速度 0.6、护甲 4、follow range 40、经验 50、Bossbar、`NETHER_STAR` 掉落、免疫状态效果、不能骑乘/传送门、`makeStuckInBlock` 空实现。
- Goal：`WitherDoNothingGoal`、`RangedAttackGoal(1.0, 40, 20.0F)`、`WaterAvoidingRandomFlyingGoal(1.0)`、`LookAtPlayerGoal(Player, 8.0)`、`RandomLookAroundGoal`。
- 目标选择：`HurtByTargetGoal(this)`、`NearestAttackableTargetGoal<LivingEntity>(..., LIVING_ENTITY_SELECTOR)`；主目标仍由 `targetSelector` 产生。
- 三头：`DATA_TARGET_A/B/C` 与同步、主目标每 tick 同步、头部位置与转向、主头 40 tick 间隔与 20 格/视线门槛、侧头 20 格随机索敌、30 格锁定、视线、`10 + random(10)` 初始更新、`40 + random(20)` 锁定刷新。
- 攻击：`WitherSkull` 的伤害、效果、发射位置/方向、所有者、危险标记（主头 0.1%，侧头锁定目标为 false，空闲随机点为 true）、事件 1024。
- 防御与生存：无敌 220 tick、生成爆炸 7.0、无敌回血、战斗每 20 tick 回 1、破块计时 20 tick 与包围盒、无敌/力量状态判定、`WITHER_FRIENDS`/`WITHER_IMMUNE_TO`、伤害与免疫规则。
- 阶段：无额外阶段；`isInvulnerableTo`/`getInvulnerableTicks`、`isPowered` 与所有既有阈值不改；不新增 AI 状态。
- 目标与传播：无新增目标类型、无跨实体目标传播、无队伍/角色/首领关系；侧头数据仍只影响该凋灵自身。

## 5. 禁止项

- 默认不修改属性、体型、位置/碰撞、伤害、护甲、药水、掉落、经验、生成、Bossbar 或免疫；D-32 仅允许改两个 Boss 的 `MAX_HEALTH` 基点，不改本方案限定的原版机制。
- 不修改 `WitherSkull` 和 `WitherBoss` 的原版战斗计算；不新增/替换攻击组件、弹射物、爆炸、状态效果或方块破坏。
- 不增加主头/侧头的射击次数或缩短冷却；不构造共享冷却、额外发数或单头连射；合击只合并本来到点的射击，不额外制造射击时点。
- 不修改 `HurtByTargetGoal`、`NearestAttackableTargetGoal`、`RangedAttackGoal` 的参数或目标选择规则；不调用 `setTarget` 给其他实体写目标。
- 不新增目标类型、用户下发的隐藏标记或永久仇恨；不把目标优先级变成跨实体传播。
- 不在无敌阶段发动合击/破障，不改变 220 tick、破块计时、回血或力量阶段。
- 不修改空闲蓝色颅骨的触发条件、随机点或 `isDangerous`；不新增蓝色颅骨的定点/跟踪命中。
- 不写 NBT、不保存目标/合击状态、不新增客户端资源、网络包或新阶段。
- 不把凋灵接入普通 Brain、Team、角色、Provider 或任何首领识别来源。

## 6. 机制驱动与回退

- 新增**凋灵专用编排层**（建议名 `WitherChoreographer`），服务端按 Boss 运行；它只维护侧头目标偏好、合击窗口、受击反压和破障移动意图，不成为第二套实体 AI。
- **不改目标选择器，不改原版 Goal 参数，不关闭原版 Flag**。本层读取当前主目标、侧头目标数据、`nextHeadUpdate`、`idleHeadUpdates` 与受击后的破块状态；通过窄钩子影响侧头目标、等待、发射调用与飞行意图。
- **复用原版执行**：颅骨仍由 `performRangedAttack` 生成，目标与发射位置仍用原版方法；不复制伤害、速度、冷却或状态公式。合击只协调原版允许的发射，不写自己的伤害/弹道。
- **只在安全边界开始/结束**：无敌阶段不进入，目标失效、死亡、关闭或异常时撤销等待/合击意图；已经生成的颅骨自然存续，不补发、不改冷却。
- **不写 NBT**：所有窗口、偏好和瞬态状态只在内存；重载后从当前原版目标与计时重新判断，不恢复进行中的合击。
- **回退**：关闭后停止分火偏好、受击反压和破障取线，移除等待的合击意图；不重置任何头冷却，不删除原版 Goal，不改变状态。本方案的 AI 配置默认开启，按 Boss 生效；方案一和方案二不叠加。它与 D-32 的生命上限开关相互独立：D-32 不启用或停用本方案。

## 7. 参数起点

以下为实现采用的起点；窗口/偏好为固定常量，不单独暴露配置；它们不改属性或构件参数；D-32 的生命上限配置另列，不混入这些参数。

| 参数 | 起点 | 说明 |
| --- | --- | --- |
| 合击对齐窗口 | 10 tick | 以主头自然开火为锚点；三头须在窗口内合法参与 |
| 合击每头发数 | 1 发 | 每个头每次最多一发，不增加弹量 |
| 合击目标 | 主头当前合法目标 | 侧头仅在自身 20/30 格与视线条件内加入 |
| 主头攻击间隔 | 40 tick | 原版固定，不延迟/提前/重置 |
| 侧头初始更新 | 10 + random(10) tick | 原版固定 |
| 侧头锁定刷新 | 40 + random(20) tick | 原版固定 |
| 侧头分火偏好 | 优先不重复其他侧头/主头目标 | 候选不足时回退原版随机 |
| 受击反压次数 | 下一次合法合击窗口 | 不形成永久仇恨；主目标仍来自原版受击/选择 |
| 破障取线 | 仅 `destroyBlocksTick > 0` 时 | 使用原版破块计时与规则，不新增范围/触发 |
| 默认开关 | `enableWitherBossAI=true` | 默认开启；与 D-32 相互独立 |

## 8. 验收

实现后至少验证以下各项；实现与已验证范围见 [Boss 实现记录](../../implementation/boss.md)。

### 8.1 原版回归

- 属性、速度、护甲、follow range、经验、Bossbar、掉落、免疫、骑乘/传送门与和平难度行为在 BOSS增强关闭时与原版一致；开启时按 D-32 更换 `MAX_HEALTH` 上限（默认 600），新生成凋灵以新上限满血开始，已受伤的已存在凋灵不补满、不缩放，原本满血的凋灵随上限变化同步到新满值。
- 主头 40 tick、20 格与视线；侧头 20 格随机索敌、30 格锁定、视线、`10 + random(10)`、`40 + random(20)`；空闲 `>15` 的蓝颅骨和 ±10/±5/±10 随机点全部与基线一致。
- 三个 `DATA_TARGET` 字段、主目标每 tick 同步、头部位置与转向、`WitherSkull` 的伤害/效果/危险标记/概率与原版一致。
- 220 tick 无敌、每 10 tick 无敌回血、生成爆炸、20 tick 破块、战斗回血、力量阶段、Bossbar、经验与掉落不受影响。
- 无新增阶段、实体、同步字段、NBT、客户端资源或目标类型；关闭后不留下合击等待/分火偏好。

### 8.2 分火

- 分火只在本 Boss 的原版目标选择时点换目标；合击/受击反压窗口内只允许在 3.3/3.4 的合法条件下临时聚焦主目标。不忽略 20/30 格和视线。
- 多合法目标时，侧头优先不重复；唯一合法目标时允许同时集中；候选不足时回退原版随机。
- 不按血量、装备或是否受伤加权；不写其他实体目标；不改变空闲蓝颅骨行为。

### 8.3 三头合击

- 仅在三头都能按各自原版规则合法攻击主目标、且原版发火时间落在窗口内时发生；任一条件不成立时不强行合击。
- 主头仍是原版 40 tick，不延迟/提前/重置；侧头等待不得使其下一次攻击早于基线。
- 每头每次窗口最多一发，不新增颅骨、事件或危险标记；主头 0.1%、侧头锁定 false 与本方案外空闲 true 保持不变。
- 窗口目标为主头合法目标；目标失效/死亡/无敌/配置关闭时取消；结束后恢复独立侧头/空闲蓝颅骨。

### 8.4 受击反压与破障

- 受击后只影响下一次合法合击的目标偏好；不新增目标存储、永久仇恨或攻击次数；`HurtByTargetGoal` 仍按原版设置目标。
- 受击反压目标失效时回退到原版目标/分火，不强制写入不合法目标。
- 破障只在 `destroyBlocksTick > 0` 的真实受伤状态运行；不额外设置计时、不扩大范围、不绕过方块保护/`mobGriefing`/NeoForge 事件。
- 破障不改速度、不传送、不新增路径；获得视线或失败时回退；不为了触发效果制造自伤。

### 8.5 回退与测试

- 运行中关闭：停止新的分火偏好、合击等待和破障移动；已有 `WitherSkull` 自然存续；不重置任何计时、不补发。
- 目标失效、凋灵死亡、无敌阶段、区块/维度卸载或异常时清理瞬态状态，不产生残留启动的合击或卡死。
- 实现时新增对应 GameTest/对话测试，覆盖三头合法范围、主头 40 tick、侧头间隔、空闲蓝颅骨、合击上限/取消、分火回退、受击反压、破障条件、关闭回退，以及对原版目标选择/无敌/破块/回血的回归；性能上不得引入每 tick 全服扫描或新寻路。
- 实现时另行验证 D-32：默认关闭的世界游戏规则；开启后凋灵最大生命为规则值（默认 600）、新生成凋灵满血、已受伤的已存在凋灵不被补满、满血凋灵随上限变化同步；关闭后回到 300 且超上限生命收缩；其他属性、无敌/回血/力量阶段、AI、伤害、掉落与终局不变；值非法时回退默认；独立于 D-30/D-31 的 AI 开关。
- 实现与测试状态见 [Boss 实现记录](../../implementation/boss.md)。

## 9. 参考

- 源码：`net.minecraft.world.entity.boss.wither.WitherBoss`（`WitherDoNothingGoal`、`registerGoals`、`aiStep`、`customServerAiStep`、`hurtServer`、`performRangedAttack`、`makeInvulnerable`、`isPowered`）、`net.minecraft.world.level.block.WitherSkullBlock`、`net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull`、`RangedAttackGoal`、`WaterAvoidingRandomFlyingGoal`、`LookAtPlayerGoal`、`RandomLookAroundGoal`、`HurtByTargetGoal`、`NearestAttackableTargetGoal`、`FlyingPathNavigation`、`FlyingMoveControl`、`EntityTypeTags.WITHER_FRIENDS`、`DamageTypeTags.WITHER_IMMUNE_TO`。
- 本次重点核对方法：`WitherBoss.customServerAiStep`（无敌/侧头计时、空闲蓝颅骨、目标锁、破块、回血、Bossbar）、`WitherBoss.aiStep`（自定义飞行与主目标同步）、`WitherBoss.hurtServer`（受伤后破块计时/空闲计数）、`WitherBoss.performRangedAttack`（头部位置与危险标记）、`WitherBoss.makeInvulnerable`、`WitherBoss.isPowered`、`WitherSkull.onHit`。
- Wiki：中文 Minecraft Wiki 的[凋灵](https://zh.minecraft.wiki/w/%E5%87%8B%E7%81%B5)（2026-12-18 查阅）；另保留英文 [Wither](https://minecraft.wiki/w/Wither) 作为交叉参考。源码与 Wiki 冲突时以 1.21.11 源码为准。
