# 袭击事件优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 事件 |
| 范围 | Java 版 `Raid` 的只读 Provider、共享穿村移动、小队编队、战斗角色、支援跟随，以及追加幻术师袭击生成 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关种族 | [掠夺者](../overworld/pillager.md)、[卫道士](../overworld/vindicator.md)、[唤魔者](../overworld/evoker.md)、[幻术师](../overworld/illusioner.md)、[劫掠兽](../overworld/ravager.md)、[女巫](../overworld/witch.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |
| 方案性质 | 原版风格优化；不改属性、伤害、攻击节奏、生成、掉落和胜利条件；集火另案讨论，同步齐射不考虑 |

## 1. 优化结论

- **攻击目标不变，新增共享移动任务**：成员仍只通过原版 `targetSelector` 获得攻击目标；MobMind 只组织“下一步去哪里”，不新增攻击目标、不传播目标、不调用 `setTarget`。
- **共享穿村路点**：同一袭击波次的成员不再各自随机选择 HOME POI，而是共享一条源自原版穿村意图的路点序列；有目标时各自战斗，目标消失后恢复共享路线。
- **无目标时使用独立移动 Goal**：不扩大 Brain 的“必须有目标”激活条件，不复制整套原版袭击 Goal；村外继续由原版 `PathfindToRaidGoal` 负责接近与招募。
- **小队与攻击目标解耦**：小队按 `raid + 波次 + 稳定编队` 维持，成员可以各自持有不同目标或没有目标；女巫、唤魔者、幻术师和原版劫掠兽骑手组合都进入小队，不再因共同目标、目标变化或骑乘关系被排除。
- **战斗角色必须有执行者**：角色只改变战斗中的站位/接近方式，不改变目标、伤害、攻击距离、攻击间隔或属性。掠夺者只保留 `HOLD_RANGE`；卫道士为 `PRESSURE`/`FLANK`；劫掠兽为 `PRESSURE`；支援单位不分配战斗角色，只占支援站位。
- **女巫、唤魔者、幻术师跟随小队**：无目标时跟随共享路线，有目标时在自身原版攻击范围内行动。女巫的治疗筛选继续只选需要治疗的 Raider；迅捷自饮按原版能力用于跟随，不修改基础属性、药水效果或使用时间。
- **Boids 承担局部队形与包抄**：不再只做分离；可作为移动输出后的有限转向力完成分离、聚合、对齐和侧翼偏置，不替代寻路，不修改目标，不能独自把人推入陷阱。
- **安全移动统一处理**：普通行进不选择没有返回路线的区域；攻击目标在不可返回区域时，先尝试边缘射程，边缘仍无法命中才考虑进入（优先有返回路线的路径，必要时也接受无返回路径），不因“可能回不来”停止追击。
- **队长仍然只是队长**：维持 `Raid.getLeader(wave)` 的旗帜、继承和识别语义；不把队长变成指挥官，不要求它拥有活跃 Brain，不把它的目标写给成员。
- **幻术师继续按原版波次生成**：只追加幻术师，不改变既有类型数量、顺序和首任队长；幻术师不分配战斗角色，但参加小队共享移动与支援站位。
- **明确不做**：不改目标选择与传播，不做同步齐射；集火后续单独讨论。不创建/晋升首领，不改 `Raid` 生成、波次、Bossbar、掉落或胜负判定。

## 2. 原版机制与约束（源码核对）

### 2.1 队长与波次

- `Raid` 以波次保存队长：`Map<Integer, Raider> groupToLeaderMap`；公开读取是 `Raid.getLeader(int wave)`。
- `Raid.spawnGroup`：每波按 `RaiderType` 顺序（VINDICATOR → EVOKER → PILLAGER → WITCH → RAVAGER → MOBMIND_ILLUSIONER〔MobMind 追加〕）生成；每波第一个 `canBeLeader()` 的袭击者被 `setPatrolLeader(true)` 并 `Raid.setLeader(i, raider)`。`Witch` 与 `Ravager` 重写 `canBeLeader()` 返回 false；`Illusioner` 继承 `PatrollingMonster` 的 true。
- `Raider.isCaptain()`：头部物品匹配 `Raid.getOminousBannerInstance(...)` 且 `isPatrolLeader()`。`Raid.getLeader(wave)` 是波次队长的权威来源；`isCaptain()` 只作一致性校验。
- `Raider.die`：`raid != null` 时，若 `isPatrolLeader()` 调用 `raid.removeLeader(getWave())`，然后移除该袭击成员。
- `Raider.pickUpItem`：active raid、该波没有队长、物品是不祥旗帜时，拾取并 `raid.setLeader(getWave(), this)` + `setPatrolLeader(true)`；这是原版旗帜继承，不是 MobMind 选举。
- `Raider.aiStep`：`canJoinRaid()` 且当前无袭击时，每 20 tick 尝试加入附近 active raid；这是非 Goal 回调，不随 Flag 禁用。
- `Raid.updateRaiders`：实体已移除、维度不同、或距中心平方距离 ≥ 12544（112 格）时移出；离开 30 次检查后移出并移除队长。

### 2.2 袭击中的原版行为

- `Raider.registerGoals`：goal 1 `ObtainRaidLeaderBannerGoal`（MOVE）、goal 3 `PathfindToRaidGoal`（MOVE，村庄外接近并招募）、goal 4 `RaiderMoveThroughVillageGoal`（MOVE，active raid 且无目标时在 48 格内选 HOME POI 穿行）、goal 5 `RaiderCelebration`（MOVE，失败时庆祝）。`PatrollingMonster` 的 `LongDistancePatrolGoal` 也位于 goal 4。
- `RaiderMoveThroughVillageGoal` 每个实体独立选 POI；到达或没有未访问 POI 后结束，不构成统一进攻任务。`PathfindToRaidGoal` 仅在村庄外运行，并每 20 tick 在 16 格内招募没有 active raid、符合 `Raids.canJoinRaid` 的 `Raider`。
- `Raider.HoldGroundAttackGoal` 位于掠夺者 goal 2、卫道士 goal 4；`canUse` 明确要求 `getCurrentRaid() == null`，因此**袭击中不运行**；它只在非袭击巡逻中共享目标。不能把 Wiki 的“巡逻队长警报”当成袭击机制。
- 袭击中的目标警报来自各 Raider 的 `targetSelector`：`HurtByTargetGoal(this, Raider.class).setAlertOthers()` 在受击时选择攻击者，并只向附近**同具体类**、无目标且未与攻击者结盟的同类传播。构造参数 `Raider.class` 是被忽略的受击来源。该机制保留，不扩张为集火。
- `Raid.spawnGroup` 在生成 `RAVAGER` 时按波次配骑手：普通难度第 5 波每只配 `Pillager`，困难难度第 7 波起第一只配 `Evoker`、其余配 `Vindicator`；`Ravager.updateControlFlags` 的 `RAIDERS` 例外使骑乘时劫掠兽自己的 Goal 仍运行。骑手与坐骑保持各自目标，组合移动由 [组合怪物](../composite/composite-mobs.md) 处理。
- 当前 `ActivationEngine` 只在实体有目标时允许 Brain 接管；无目标的袭击者不会被 Brain 接管。袭击移动 Goal、旗帜继承、庆典、加入/离开和 Bossbar 都在 Brain 之外继续运行。
- 袭击结束/停止/胜利/失败、波次与队长变化、袭击者离开判定都在 `Raid` / `Raider` 原版逻辑中，本方案只读它们，不写 `Raid` 状态。

### 2.3 可读取的上下文

| 数据 | 读取方式 | 说明 |
| --- | --- | --- |
| 当前袭击 | `Raider.getCurrentRaid()` | 可空 |
| active / stopped / over / 波次间 | `Raid.isActive()`、`isStopped()`、`isOver()`、`isBetweenWaves()` | 只读 |
| 波次与队长 | `Raider.getWave()`、`Raid.getLeader(wave)` | 队长以该波次为准 |
| 队长身份 | `Raider.isPatrolLeader()`、`isCaptain()` | 只用于一致性校验 |
| 袭击中心与状态 | `Raid.getCenter()`、`isStarted()`、`getGroupsSpawned()`、`getTotalRaidersAlive()` | 只读；中心可随村庄区块变化 |
| 成员自己的目标 | `Raider.getTarget()` | 只读；不向别人共享或写入 |
| 原版移动 Goal 状态 | `ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal` | 判断 Brain/新 Goal 是否让路 |

Provider 只从携带 `currentRaid` 的实体或邻近实体读取，不逐实体扫描世界，不读取 `Raid` 私有集合做反射。

### 2.4 幻术师加入袭击生成（MobMind 追加；本方案不改）

- **接入方式**：`Raid.RaiderType` 实现 NeoForge `IExtensibleEnum`，在 `neoforge.mods.toml` 的 `enumExtensions` 中指向 `META-INF/enumextensions.json`，追加字段 `MOBMIND_ILLUSIONER`；追加在 `RAVAGER` 之后，不修改既有枚举项的值、顺序或生成数量。
- **波次表**：`spawnsPerWaveBeforeBonus` 为 `{0,0,0,0,0,1,0,1}`。普通难度第 5 波 1 只；困难难度第 5、7 波各 1 只；简单难度不生成。奖励波在普通/困难各 1 只，简单 0 只。
- **无额外奖励数量**：`getPotentialBonusSpawns` 的原生 `switch` 中 `EVOKER`/`default` 返回 0；新增项走 default。
- **生成与加入**：沿用 `Raid.spawnGroup` 流程：`EntityType.ILLUSIONER` 以 `EVENT` 创建，按原版 `canBeLeader()` 检查（追加顺序不改变既有首任队长），经 `joinRaid` 设置袭击、波次、队伍、最终 `finalizeSpawn` 与 `applyRaidBuffs`，加入波次与 Bossbar。
- **队长继承**：`Illusioner` 继承的 `canBeLeader()` 为 true；队长缺失时可通过原版 `ObtainRaidLeaderBannerGoal` 与 `pickUpItem` 继承。
- **目标与警报**：幻术师使用自己的 `targetSelector`（受击警报、玩家、村民、铁傀儡），参与原版同类受击警报；本方案不新增目标或传播。
- **AI**：幻术师继续由 [幻术师方案](../overworld/illusioner.md) 的档案在“有目标、持弓、原版袭击/巡逻移动 Goal 未运行”时接管；不分配战斗角色，但作为小队成员参与共享移动和支援跟随。
- **不改动**：不修改 `Raid.spawnGroup` 的既有类型生成、劫掠兽骑手生成、`Raid.setLeader`/`removeLeader`、`Raid.updateRaiders`、掉落、附魔、袭击进度、Bossbar、胜利/失败判定或存档结构。

## 3. 优化内容

### 3.1 共享穿村路点

- 共享路点以 **raid + 波次** 为键，点是原版同类的 `HOME` POI；由服务在 48 格内选点，而不是每个实体独立随机选择。
- 选择路点时只接受安全可达、仍可继续前往下一处且有返回路线的位置；不可达、已被处理或没有安全路线的点跳过。若所有点都处理过，可重新选择或回到袭击中心附近集结，避免旧逻辑“访问完就永久停住”。没有可用 POI 时，不虚构新目标，回到中心附近待命。
- 成员没有攻击目标时向共享点移动；目标出现时由原版战斗接管；目标消失后回到共享路线。目标不写、不共享。
- 共享路线和原版一样只负责行进，不破坏建筑、不破坏方块、不自动打开未具备能力的门、不改变村民/铁傀儡的目标规则。
- 波次、袭击中心、袭击结束/胜利/失败/庆典状态变化时，旧路点立即失效；某个路点变化不应重排其他稳定小队。
- 该路线是内部临时状态，不写 NBT、不做客户端同步。路线失效条件与角色/路径 epoch 统一处理。
- 村外仍由 `PathfindToRaidGoal` 接近并招募；本方案不让共享路点抢占村外招募。若后续希望从村外就整队，必须等价复刻招募和入村逻辑，不能只调高优先级。

### 3.2 无目标移动 Goal

- 新增一个只负责“共享穿村路点”的 MOVE Goal，覆盖所有 `Raider`（含女巫、唤魔者、幻术师、劫掠兽，以及有 `currentRaid` 的整合包子类）；它不替换 Brain，也不要求实体有目标。
- 运行条件：实体存活、在 active raid、当前波次、**在村庄内**、没有攻击目标、当前没有更高优先级的移动/战斗/施法/门/旗帜行为。袭击失败庆典、袭击结束、波次间没有可行动任务时让路。
- 优先级语义必须满足：`ObtainRaidLeaderBannerGoal` 优先；任何正在生效的袭击战斗、施法、门、目标移动或原版移动任务优先；共享穿村 Goal 高于原版 `RaiderMoveThroughVillageGoal` 和随机游走。注意女巫的 `WaterAvoidingRandomStrollGoal` 是 priority 2，不能直接把新 Goal 套用 `RaiderMoveThroughVillageGoal` 的 priority 4；实现必须在 Raider 层级统一保证这一语义，并逐子类验收优先级，不能为了新 Goal 调高目标选择或攻击 Goal。
- 它只提交路径/移动，不写 `setTarget`，不修改 `Raid`、Bossbar、波次或掉落；目标出现后停止，目标再次消失且仍满足条件时恢复共享路线。
- 无目标移动不依赖队长存在，也不依赖 Brain；但无存活队长时 Brain 仍按既有规则释放，让原版旗帜继承运行。共享穿村 Goal 在这些状态不阻塞旗帜继承。

### 3.3 小队与编队

- 成员台账由实体在拥有 active raid 时自注册/离开时注销，或由统一的 Raider 级接入点维护；**不再只从 `ActivationEngine.activeMobs` 取有 Brain 的成员**，不每 tick 扫描世界，不通过读取 `Raid` 私有行员表来推断。
- 小队键为 `raid + 波次 + 稳定编队`，不使用攻击目标作为键，也不要求队长存活。成员可以各自有不同目标或没有目标；目标变化、目标消失和队长更替不重排整个小队。
- 单队建议沿用当前上限 6、总组预算 16；超过上限时按稳定槽位拆成多个编队并优先填未满队伍，不把成员静默丢弃。小队变更使用加入/退出滞回。
- 原版劫掠兽骑手组合按**一个战斗单位**计入编队：由组合控制层确认的移动所有者（劫掠兽）占一个槽；骑手不另占编队或角色槽。骑手仍按自己的档案攻击、施法、装填，骑手与坐骑的目标不合并、不共享。普通档案在骑乘时继续释放，组合移动边界见 [组合怪物](../composite/composite-mobs.md)。
- 每名成员保留自身 `getTarget()`；小队不保存或传播共同目标。成员所属支援/战斗站位只由自身目标、编队和事件上下文计算。
- 小队移动与战斗角色是两层：
  - **编队/支援移动**：所有具备事件关系的成员都可用，包括无目标成员与支援单位；
  - **战斗角色**：只有被档案允许且当前由 Brain 接管的成员参与；无存活队长时，Brain 的原有释放规则仍优先让旗帜继承发生。
- 队长仍是旗帜身份，不指挥小队；小队不要求队长在场才能存在，但 Brain 级战斗接管的释放条件、旗帜继承顺序保持原版。

### 3.4 战斗角色与执行

- 角色不再以“共同目标”为分配前提；同一小队中目标不同的成员各自按自身目标使用角色站位。无目标成员不分配战斗角色，不替它找目标。
- 小队内的站位/动作选择由档案声明，不由队长写入目标。角色变化时递增 epoch、清路径、取消在途请求。
- 建议的角色集合与消费方式：

| 类型 | 允许的战斗角色 | 实际消费 |
| --- | --- | --- |
| 掠夺者 | `HOLD_RANGE` | 弩驱动按站位保持原版 8 格射程/视线并跟随小队；**不再声明 `PRESSURE`**，除非给出独立的原版等价行为和测试 |
| 卫道士 | `PRESSURE`、`FLANK` | `PRESSURE` 作为前压站位；`FLANK` 通过 Boids 侧向偏置或经过安全验证的侧翼位置实现，不使用原文中的未经校验侧向坐标 |
| 劫掠兽 | `PRESSURE` | 前压/突破站位；不启用 `FLANK`；骑乘组合以移动所有者计入 |
| 唤魔者、幻术师、女巫 | 无战斗角色 | 只参与小队移动与支援站位；使用各自原版目标/攻击，目标不共享 |

- `HOLD_RANGE`/`PRESSURE`/`FLANK` 只有被驱动实际读取才有资格保留；未被消费的角色声明必须在使用前实现或删除。
- 角色只能缩小成员可选的移动/站位策略，不能修改目标、攻击距离、伤害、攻击间隔或属性；没有安全路径或无法完成站位时可退回个体行为，并把失败写入黑板/诊断数据。
- 队长本人不作为指挥官，也不被分配战斗角色；它仍按自己的原版档案和目标存在。角色选择使用编队组成，而不是原按“共享目标组中的序号”分角色。

### 3.5 支援跟随与女巫迅捷自饮

- 女巫、唤魔者、幻术师在小队中承担**支援移动**而非战斗角色：无目标时跟随共享路线/小队锚点，有目标时留在离目标和小队都有效的支援站位；它们仍用各自的原版目标选择器和攻击/法术驱动。
- 女巫治疗候选继续只选 active raid 中受伤且需要治疗的 `Raider`；保留半血以下用 Healing、否则用 Regeneration 的原版规则，不恢复对满血/已恢复目标的浪费投掷。`WitchHealTargetGoal` 的筛选和冷却语义不变。
- 允许女巫使用**迅捷自饮**来跟随：当处于跟随/支援状态且没有 `Speed` 时，若小队/共享路点已明显拉开距离，可按原版自饮流程饮用迅捷药水。药水种类、等级、持续时间、饮用时间、饮用期间的减速和效果都不变；不修改基础速度、不新增药水。
- 由于现有确定性自饮重定向只挂在 Brain 活跃分支上，而无目标跟随 Goal 不走 Brain，实现必须让“跟随态分离”的迅捷自饮的触发走非 Brain 路径（或扩大同一限定的自饮判定范围）。非跟随状态的普通女巫不新增该触发。
- 移动层面保留分段推进：先到者在路点等待，等后到成员后进入下一路点；接战后取消等待。等待不是降低个体速度或改属性。
- 三人不分配战斗角色，但进入小队优先采用分离/聚合的 Boids，不做包抄偏置，不改变治疗/施法/射击目标。

### 3.6 Boids 承担队形与包抄

- Boids 的定位扩展为 MoveControl 输出后的有限转向力：可承担分离、聚合、对齐（按需）和侧翼偏置，不再只承担拥挤分离。它仍不是寻路、目标选择或攻击机制。
- 只对档案声明且有既有群体关系的实体启用；本方案先用于袭击小队，之后可复用给僵尸首领随行等群体随行。Boids 不改路径节点、不发起路径请求、不写目标、不改属性。
- 队形邻居来自该小队/编队的成员台账（及必要时的受限邻居快照），不做无界世界实体查询；每 tick 读取固定上限邻居。
- 现有安全门控（碰撞、液体、支撑、火焰、使用物品、骑乘、上下文硬约束）全部保留；新增的安全条件是：
  - Boids 不得把成员推入普通移动不能进入的不可返回区域；
  - 目标在不可返回区域内时，是否进入由第 4 节的目标追击策略决定，Boids 本身不能单独决定进入；
  - 攻击冻结、施法、装填和狭窄门/梯等需要精确跟随的节点可减弱或关闭 Boids，不能因侧向修正卡在门框、卡在角落或反复倒退；
  - 任何 Boids 修改若需要覆盖物理位移而与安全层冲突，则拒绝该次叠加。
- `FLANK` 不再使用未校验的“目标侧向固定坐标”；优先由 Boids 侧向偏置实现，需要显式路径时走同一安全移动服务并验证目标点可站立、可达。这样可减少卡墙、落坑和“侧翼点在水里”的情况。

### 3.7 生命周期与 epoch

以下变化会使对应共享路线、角色、Boids 意图和路径请求失效：

- 袭击开始、结束、停止、胜利/失败、进入庆典或波次间；
- 波次变化、袭击中心变化、当前波次队长变化（死亡/移除/旗帜继承）；
- 新成员加入、成员死亡/离开、小队拆分/合并、编队重新计算；
- 成员自己的目标变化/null（只使该成员的战斗角色/站位失效，不重排小队）、目标失效；
- 细节层切换、Brain 释放、档案禁用、实体离开关卡；
- 关卡卸载/重载。所有状态临时化，不写 NBT。

共享路线、编队和角色状态按关卡/维度维护，清理时不得留下旧请求或旧 Boids 力。

### 3.8 明确不做

- 不创建/晋升/任命队长；不把队长目标写给成员；不要求共同目标、不共享目标、不做集火或同步齐射。
- 不新增攻击目标类型、不新增“攻占村庄/清除名单”任务、不改变胜利、失败、Bossbar、掉落或生成。
- 不修改既有类型的波次数量/顺序、劫掠兽骑手规则、旗帜/队长继承；不修改幻术师的追加生成。
- 不在巡逻/试炼/攻城/增援中套用袭击小队；巡逻/试炼/攻城/增援的上下文规则保持各自文档。
- 不修改属性、速度、伤害、攻击距离、攻击间隔、药水、掉落、装备、方块交互或移动物理；不新增传送、搭方块、挖方块、开门或攀爬。
- 不把 Boids 用作第二个寻路器，也不让 Boids 单独决定跨入不可返回区域。
- 不采用旧版“必须共同目标才有组织”的限制；但 **攻击目标选择仍由原版负责**，这一点不因小队去目标化而改变。

## 4. 路径与目标在不可返回区域

本节的“移动能力”指该实体原版已有的步高、跳跃、浮水、爬墙、开门等；不新增能力，不按怪物类型硬编码“水域一律禁区”。

### 4.1 普通移动

- 共享穿村路点、巡逻/游走、支援站位、创建/追击前的接近段：只使用**可返回**的路径。如果路径将进入一个在当前移动能力下无法离开的区域，则跳过该路点/站位或停在安全前缀，不强行进入。
- 路径必须能到预期目标点；原版 `Path.canReach() == false` 的部分路径不能被当作完整到达。若只取安全前缀，必须明确标记为“安全前缀”，不能冒充到达。
- “不可返回”不能只用 `getPathfindingMalus(WATER)` 或一个水深阈值判断；应按返回路径和局部移动能力验证。当前原版前向寻路不保证返回，验证应保守，无法证明能返回就按不可返回处理。

### 4.2 攻击目标在区域内

| 情况 | 行为 |
| --- | --- |
| 目标在区域外，或在普通移动/搜索阶段 | 不进入不可返回区域 |
| 目标在区域内，边缘可达位置足以让目标落入该实体原版攻击范围 | 留在边缘攻击；不为继续深入而进入 |
| 目标在区域内，边缘位置无法让它进入攻击范围 | 考虑进入：优先有返回路线的进入路径；若只有无返回路径，也沿可达路径进入，不停止追击 |
| 即使进入也没有到达目标的路径 | 才恢复非追击行为/小队路线；保持目标不变，等待目标离开或出现新路径 |

- 进入后目标死亡/离开而实体无法返回，是允许的代价；不通过传送、搭方块、破坏方块、额外跳跃或速度修改救援。
- 不因无返回路线清理目标，也不为“安全”把能攻击的目标永久放弃。
- 判定以每个个体为准：能在边缘投射/攻击的单位留在边缘，不会因为同队近战需要进入就整队进入。
- Boids 的队形/包抄只能在上述策略允许的范围内移动，不能自行把整队推入坑内。
- 同一规则可推广到受管地面怪物；水生、飞行、攀爬、传送、原生 Brain 等按能力或类型另列，不能套用陆地规则。

## 5. 保留项

| 原版行为 | 方案中的处理 |
| --- | --- |
| `Raider.aiStep` 袭击加入、`noActionTime`、`PathfindToRaidGoal` 招募、`Raider.die` 移除队长 | 不干预 |
| 既有类型的 `Raid.spawnGroup` 波次生成、首任队长、旗帜掉落率和 `isCaptain` | 不改；仅保留既有幻术师追加 |
| 劫掠兽骑手生成、`Ravager.updateControlFlags` 的 RAIDERS 例外 | 不改；组合按组合怪物方案处理 |
| `Raider.pickUpItem` 旗帜继承、`ObtainRaidLeaderBannerGoal` | 不改；无队长时 Brain 让路 |
| `PathfindToRaidGoal`、原版 `RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal` | 村外接近/招募、失败庆典、巡逻保持；村内无目标移动由新 Goal 协调，原 Goal 在让路状态可运行 |
| `HurtByTargetGoal` 受击警报 | 保留；不新增目标传播、不改成集火 |
| `HoldGroundAttackGoal` | 袭击中本来不运行；巡逻中保持原版 |
| 武器、装备、附魔、属性、袭击进度、Bossbar、胜利/失败、掉落 | 不改 |
| `Witch` 治疗筛选、`WitchDrinkDriver` 的确定性优先级、药水/使用时间/投掷/自体速度修饰符 | 保留；仅允许既有迅捷自饮用于跟随 |
| 所有单位的目标选择 | 保留；不写、不共享 |

## 6. Provider、成员台账与服务边界

- **Provider 仍只读**：输出当前 Raid、波次、队长、状态、中心、成员自己的目标和必要 epoch；不调用 `setTarget`，不修改 `Raid`、实体、Bossbar 或波次。
- **共享移动/编队服务**存储临时路线、小队、角色和 Boids 意图；不持久化、不写实体目标、不复制目标情报。它不叫“TeamBlackboard 目标情报”，也不做目标共享。
- **成员台账**：来自实体自注册/离开事件或 Raider 层统一接入；不依赖 Brain 活跃目标，不从私有集合反射，不按距离或外观猜测。组合单位使用组合控制层确认的移动所有者。
- 小队/角色/路线均按 `raid + 波次` 与 epoch 失效；角色 epoch 与共享移动 epoch 分开，避免目标变化不必要地清掉整个编队路线。
- 无目标 Goal 不阻塞原版旗帜继承、目标和战斗 Goal；Boids 不获得目标或路径决策权。所有状态在关卡卸载、实体离开、档案释放时清理。

## 7. 验收与测试

- **共享路线**：同一波次无目标时，六个 Raider 类型（包括女巫/唤魔者/幻术师/劫掠兽）按同一安全路线前进；目标出现即回到原版战斗，目标消失后继续；不再因缺少共同目标或访问完 POI 后永久停在村内某点；不可达/无返回路点被跳过。
- **无目标 Goal 边界**：村外 `PathfindToRaidGoal` 仍接近并招募；旗帜继承、失败庆典和 `/raid` 加入/离开不被新 Goal 阻挡；女巫随机游走等有更高优先级的原版 Goal 不被简单的新 priority 4 压制。
- **小队/角色**：目标不同或无目标成员留在同一小队；目标变化不移除小队；`HOLD_RANGE`/`PRESSURE`/`FLANK` 均有实际执行者；Pillager 不声明未执行的 `PRESSURE`；无队友目标写入，无队长目标传递；普通成员/支援/无目标成员的编队覆盖完整。
- **骑乘单位**：劫掠兽骑手组合只占一个编队单位；骑手不额外移动，骑手攻击/装填/施法仍运行；不同骑乘目标和奖励波不影响编队统计。
- **支援**：全员满血时女巫仍跟随；女巫在跟随状态下按原版流程使用迅捷自饮，基础属性、药水效果和使用时间不变；治疗筛选仍跳过满血/不需要的目标；唤魔者/幻术师在有目标/无目标时均不脱离队伍。
- **Boids**：能够维持队形并产生侧翼偏置；不产生新路径、不写目标、不改变攻击节奏；被碰撞/液体/地面/物品/骑乘/试炼硬约束拦截时不会强行推入；不会把成员单独推入不可返回区域。
- **路径**：普通移动不选择无返回区域；目标在区域外时不进入；目标在区域内时边缘可攻击则留边，边缘不可攻击则允许进入，无返回路径也可进入，只有无前向路径才回退；目标不被清掉；路径分类不会把部分路径当完整路径。
- **原版边界**：波次生成、首任队长、旗帜继承、Bossbar、奖励波、幻术师追加、掉落、胜利/失败、劫掠兽骑手生成、目标选择和原版警报全部保持原版。
- **约束**：不改基础属性、伤害、攻击距离/间隔、药水效果、生成、掉落；无 NBT/客户端状态；所有新服务可释放回原版。集火、同步齐射不在本轮测试范围。

## 8. 参考

- 源码：`net.minecraft.world.entity.raid.Raid`（`spawnGroup`、`setLeader`、`removeLeader`、`getLeader`、`isActive`、`isOver`、`updateRaiders`）、`Raider`（`registerGoals`、`aiStep`、`die`、`pickUpItem`、`isCaptain`、`ObtainRaidLeaderBannerGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`HoldGroundAttackGoal`）、`PathfindToRaidGoal`、`Raids`、`HurtByTargetGoal`、`Pillager`、`Vindicator`、`Evoker`、`Illusioner`、`Ravager`、`Witch`。
- 架构：[怪物 AI 架构](../../architecture/mob-ai.md)、[优化方向与调整方案](../../architecture/optimization-directions.md)。
- Wiki（交叉核对，行为以源码为准）：[Raid](https://minecraft.wiki/w/Raid)、[Raid captain](https://minecraft.wiki/w/Raid_captain)、[Patrol](https://minecraft.wiki/w/Patrol)。
- 注意：Wiki 的“袭击队长警报 8 格内其他袭击者”在 1.21.11 源码中对应巡逻用 `HoldGroundAttackGoal`，其 `canUse` 要求 `getCurrentRaid() == null`；袭击中的目标警报来自 `HurtByTargetGoal`，不是该 Goal。本文以源码为准。
