# 袭击事件优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 事件 |
| 范围 | Java 版 `Raid` 的只读 Provider、组织协同角色层，以及追加幻术师袭击生成 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关种族 | [掠夺者](../overworld/pillager.md)、[卫道士](../overworld/vindicator.md)、[幻术师](../overworld/illusioner.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

本方案范围内，袭击是 MobMind 开放“组织协同角色层”的原版事件上下文。设计结论：

- 只读 Provider 暴露 active raid、波次、该波队长、袭击状态、中心与成员归属信息，用于激活、队伍和角色判断。
- 组织协同角色层仅在以下条件同时成立时启用：实体处于 active raid；该波存在存活且由 `Raid.getLeader(wave)` 记录的既有队长；成员各自通过原版 `targetSelector` 锁定同一个共同目标；档案允许组织协同且已通过机制验收。
- 角色组以 **raid + 波次 + 共同目标** 为键。同一波次中目标不同的组各自成组、互不混合；每波每个共同目标一个角色组，组规模与总角色组数量受队伍规模上限和预算约束。
- 角色分配动作由 TeamService 执行，不要求队长自身有活跃 Brain；队长与成员的移动、攻击、目标和属性仍由各自的原版档案决定。
- 角色只缩小成员可选的 Tactic，不改变目标。波次变化即让旧角色失效。
- 角色层只在 active raid 时成立，不与巡逻、试炼等上下文混合成新层级；同一实体同时存在巡逻与袭击上下文时，袭击上下文优先（见 [patrol.md](patrol.md)）。
- 袭击波次在 `RAVAGER` 之后追加 `MOBMIND_ILLUSIONER`（见 2.4）：只追加幻术师，不改变原版既有类型的数量、顺序与首任队长选择；幻术师按原版 `Raider` 规则加入、受击警报与旗帜继承。幻术师档案不进入组织协同角色层。
- MobMind 不创建/晋升队长；除追加幻术师外，不改变既有袭击生成、波次、目标选择、掉落和队长属性；原版队长继承（拾取不祥旗帜）保持并可被重新识别。

## 2. 原版机制与约束（源码核对）

### 2.1 队长与波次

- `Raid` 以波次保存队长：`Map<Integer, Raider> groupToLeaderMap`；公开读取是 `Raid.getLeader(int wave)`。
- `Raid.spawnGroup`：每波按 `RaiderType` 顺序（VINDICATOR → EVOKER → PILLAGER → WITCH → RAVAGER → MOBMIND_ILLUSIONER〔MobMind 追加〕）生成；每波第一个 `canBeLeader()` 的袭击者被 `setPatrolLeader(true)` 并 `Raid.setLeader(i, raider)`。`Witch` 与 `Ravager` 重写 `canBeLeader()` 返回 false；`Illusioner` 继承 `PatrollingMonster` 的 true，但追加在 `RAVAGER` 之后，各波首任队长仍由原版类型产生。`setLeader` 写入该波队长、给队长戴上不祥旗帜并设置头部掉落率 2.0。因此同一时刻可能有多个波次的多个队长，不存在唯一的“全袭击唯一队长”。
- `Raider.isCaptain()`：头部物品匹配 `Raid.getOminousBannerInstance(...)` 且 `isPatrolLeader()`。`Raid.getLeader(wave)` 是波次队长的权威来源；`isCaptain()` 只作一致性校验，不能单独代替前者。
- `Raider.die`：`raid != null` 时，若 `isPatrolLeader()` 调用 `raid.removeLeader(getWave())`，玩家击杀会记录英雄，随后 `raid.removeFromRaid(...)`。
- `Raider.pickUpItem`：`hasActiveRaid()`、该波 `getLeader(getWave()) == null`、物品是不祥旗帜时，拾取并 `raid.setLeader(getWave(), this)` + `setPatrolLeader(true)`；该波已有队长时不走该分支。
- `Raider.ObtainRaidLeaderBannerGoal`（goal 1，MOVE）：`hasActiveRaid()`、袭击未结束、`canBeLeader()`、头部没有不祥旗帜、该波当前没有存活队长时，寻路拾取不祥旗帜（`cannotPickUpBanner()` 是这些条件的源码入口）。它是原版队长继承，不是 MobMind 选举。
- `Raider.aiStep`：`canJoinRaid()` 且当前无袭击时，每 20 tick 尝试加入 `getRaidAt(blockPosition)` 找到的 active raid（`Raids.canJoinRaid` 还要求存活、`canJoinRaid`、`noActionTime <= 2400`），调用 `raid.joinRaid(level, raid.getGroupsSpawned(), this, null, true)`；当前袭击中目标为玩家或铁傀儡时清零 `noActionTime`。该逻辑不是 Goal，不随 Flag 禁用。
- `PathfindToRaidGoal.tick`：每 20 tick 在 16 格内招募没有 active raid 且 `Raids.canJoinRaid` 的 `Raider`，调用 `raid.joinRaid(level, raid.getGroupsSpawned(), raider, null, true)`。这是原版成员扩编，不产生新的成员标记或目标。
- `Raid.updateRaiders`：实体已移除、维度不同、或距中心平方距离 ≥ 12544（112 格）时移出；`tickCount > 600` 后，在村庄外且 `noActionTime > 2400` 时累计 `ticksOutsideRaid`，达到 30 即移出；被移出的巡逻队长同时 `removeLeader`。

### 2.2 袭击中的其他原版行为

- `Raider.registerGoals`：goal 1 `ObtainRaidLeaderBannerGoal`（MOVE）、goal 3 `PathfindToRaidGoal`（MOVE）、goal 4 `RaiderMoveThroughVillageGoal`（MOVE，active raid 且目标为 null 时在 48 格内找未访问的 HOME POI 移动）、goal 5 `RaiderCelebration`（MOVE，`getTarget() == null && raid.isLoss()` 时庆典）；`super.registerGoals()` 还带有 `PatrollingMonster.LongDistancePatrolGoal`（goal 4，MOVE）。
- `Raider.HoldGroundAttackGoal` 位于掠夺者 goal 2、卫道士 goal 4；`canUse` 要求 `getCurrentRaid() == null`，因此**袭击中不运行**；它只在巡逻等非袭击上下文生效。不能把 Wiki 的“队长警报”当成袭击中的机制。
- 袭击中的目标警报来自 `Pillager`/`Vindicator`（以及同为 `Raider` 的唤魔者、幻术师、劫掠兽）的 `targetSelector`：`HurtByTargetGoal(this, Raider.class).setAlertOthers()`。构造参数 `Raider.class` 表示攻击者是 `Raider` 时不触发该 Goal；`setAlertOthers()` 无参数，表示不额外排除某类警报对象。触发后在 follow range、垂直 ±10 格内，以受击者的 `getClass()` 过滤其他同类袭击者（例如掠夺者只警报掠夺者），排除自己、已有目标者、与攻击者结盟者，并 `setTarget`。女巫使用 `HurtByTargetGoal(this, Raider.class)`，没有 `setAlertOthers`。该行为保留，MobMind 不新增。
- `Raid.spawnGroup` 在生成 `RAVAGER` 时按波次 `i = groupsSpawned + 1` 配骑手：`i == getNumGroups(NORMAL)`（5）时每只配 `Pillager`；`i >= getNumGroups(HARD)`（7）时该波第一只配 `Evoker`、其余配 `Vindicator`；其他波次不配骑手。骑手与原版 `joinRaid` 一起加入并 `startRiding`。`Ravager.updateControlFlags` 的 `RAIDERS` 例外使骑乘时劫掠兽自己的 Goal 仍运行。组合按 [组合怪物](../composite/composite-mobs.md) 的修复规则处理（骑手移动输出被吸收，劫掠兽保留移动/攻击）。
- 袭击结束/停止/胜利/失败、波次与队长变化、袭击者离开判定都在 `Raid` / `Raider` 原版逻辑中；Brain 只读。
- `Raider` 的袭击、巡逻、行军与庆典相关 Goal 都要求 MOVE Flag；Brain 接管 MOVE 后这些 Goal 被暂停。因此无目标、庆典、行军等状态必须释放回原版（或先具备等价驱动），不能直接接管。

### 2.3 可读取的上下文

| 数据 | 读取方式 | 说明 |
| --- | --- | --- |
| 当前袭击 | `Raider.getCurrentRaid()` | 可空 |
| 是否 active raid | `Raider.hasActiveRaid()` / `Raid.isActive()` | |
| 波次 | `Raider.getWave()`、`Raid.getLeader(wave)` | 队长按波次记录 |
| 袭击队长 | `Raid.getLeader(wave)`；`Raider.isCaptain()` | 前者权威；后者一致性校验 |
| 袭击状态 | `Raid.isStarted()`、`isStopped()`、`isOver()`、`isBetweenWaves()`、`hasFirstWaveSpawned()`、`getGroupsSpawned()`、`getTotalRaidersAlive()`、`getCenter()`、`getNumGroups(difficulty)` | 只读 |
| 队长身份持久性 | `Raider.isPatrolLeader()`、`Raider.getWave()`、`Raider.isCaptain()` | 用于重识别 |
| 目标 | `Raider.getTarget()` | 只读；不写入 |

上下文 Provider 只从携带 `currentRaid` 的实体或邻近实体读取，不逐实体扫描世界。成员集合若需要聚合同一波次，可从完整/降级细节层的活跃 Agent 列表/邻近查询获得，再用 `getWave()` 过滤；不要从 `Raid` 私有集合反射读取。

### 2.4 幻术师加入袭击生成（MobMind 追加）

- **接入方式**：`Raid.RaiderType` 实现 NeoForge `IExtensibleEnum`；在 `neoforge.mods.toml` 的 `enumExtensions` 中指向 `META-INF/enumextensions.json`，追加字段 `MOBMIND_ILLUSIONER`（字段名按 NeoForge 要求带模组 ID 前缀 `mobmind`）。使用未标记 `@ReservedConstructor` 的 `Supplier<EntityType<? extends Raider>>` 构造器（供应商返回 `EntityType.ILLUSIONER`），追加在 `RAVAGER` 之后；不修改现有枚举项的值、顺序或生成数量。
- **波次表**：`MOBMIND_ILLUSIONER` 的 `spawnsPerWaveBeforeBonus` 为 `{0,0,0,0,0,1,0,1}`。`Raid.getDefaultNumSpawns` 按波次取下标：普通难度第 5 波 1 只；困难难度第 5、7 波各 1 只；简单难度不生成。奖励波（`hasBonusWave()` 为真、`shouldSpawnBonusGroup`）按 `spawnsPerWaveBeforeBonus[numGroups]` 取值：简单（3）为 0，普通（5）与困难（7）为 1。
- **无额外奖励数量**：`getPotentialBonusSpawns` 的原生 `switch` 中 `EVOKER`/`default` 返回 0；新增 `MOBMIND_ILLUSIONER` 走 default，不增加随机奖励数量。
- **生成与加入**：沿用 `Raid.spawnGroup` 的现有流程：`EntityType.ILLUSIONER` 以 `EntitySpawnReason.EVENT` 创建，按原版 `canBeLeader()` 检查（因追加在现有类型之后，不改变原版首任队长），经 `joinRaid` 设置袭击、波次、队伍、最终 `finalizeSpawn`（主手弓）与 `applyRaidBuffs`，并加入波次与 Bossbar 总生命。不使用隐藏成员标记或额外存档字段。
- **队长继承**：`Illusioner.canBeLeader()` 保持继承的 true；当所在波次队长缺失时，它可通过原版 `ObtainRaidLeaderBannerGoal` 与 `pickUpItem` 继承旗帜成为队长（原版机制，不是 MobMind 选举）。追加顺序不改变原版各波的首任队长。
- **目标与警报**：幻术师作为 `Raider`，使用自己的 `targetSelector`（`HurtByTargetGoal(this, Raider.class).setAlertOthers()`、玩家、村民、铁傀儡），参与原版受击同类警报；MobMind 不新增目标或传播。
- **AI 接管**：幻术师档案（见 [幻术师](../overworld/illusioner.md)）只在有目标、持有弓且袭击/巡逻移动 Goal 未运行时接管；袭击移动、旗帜继承、加入/离开与 Bossbar 由原版运行。幻术师不进入组织协同角色层。
- **不改动**：不修改 `Raid.spawnGroup` 的既有 `RaiderType` 生成、劫掠兽骑手生成、`Raid.setLeader`/`removeLeader`、`Raid.updateRaiders`、掉落/附魔/袭击进度/胜利失败判定，也不改变既有 `Raid` 存档与网络结构。

## 3. 优化内容

### 3.1 角色组与成员

- 角色组键为 **raid + 波次 + 共同目标**：来自同一 `Raid`、同一 `getWave()`、同一共同目标（对象或 UUID 相同且目标存活）的成员组成一个角色组。
- 同一波次中目标不同的成员各自成组，不混合；每波每个共同目标最多一个角色组。组内成员上限为 6，加入/退出使用滞回；总角色组数量受预算约束，超出预算时不新建角色组。
- 成员必须同时满足：
  - 各自 `hasActiveRaid()` 且 `getCurrentRaid()` 指向同一 `Raid`；
  - `getWave()` 与组键一致；
  - 各自的目标相同且目标存活；
  - 目标由成员自己通过原版 `targetSelector` 选定；成员没有目标时不分配角色，也不替它寻找目标；
  - 处于完整细节层，档案允许组织协同；
- 不处于骑乘/被骑乘/载客状态（`isPassenger()`、`isVehicle()`）；骑乘中的实体按 [组合怪物](../composite/composite-mobs.md) 处理，不进入角色组；
  - 该波 `Raid.getLeader(wave)` 存在且存活。
- 如果队长没有目标、或队长目标与成员目标不同，这些成员不进入角色组，保持个体战斗；存在共同目标的成员仍可各自成组。
- 该波没有存活队长时不分配角色并释放回原版，让 `ObtainRaidLeaderBannerGoal` 与 `pickUpItem` 的队长继承运行。

### 3.2 角色分配与 Tactic

- 角色分配动作由 TeamService 执行，依据是只读 Provider 给出的 `Raid.getLeader(wave)`、波次、共同目标与成员集合；不要求队长自身有活跃 Brain，也不把角色写入队长的原版目标或属性。
- 角色由 `kind + sector + lane` 组成；类型按档案允许（远程通常 `HOLD_RANGE`/`PRESSURE`，近战可用 `PRESSURE`/`FLANK`）。
- TeamService 每约 20 tick 重算一次角色，带约 40 tick 最短保持和角色改进阈值，避免抖动；角色计算不生成路径。
- 角色只缩小成员可选的 Tactic；成员仍使用自己的目标，并各自做路径/位置验证。
- 没有可用路径/无法完成角色时，成员退回 `DIRECT`，把失败记录在黑板；不修改目标。
- 角色变更时成员清路径、取消在途请求、重置控制意图；旧 epoch 的结果丢弃。
- 队长自身也是原版生物：仍按自己的档案行动、攻击、受伤；角色分配不赋予其新的移动、攻击或目标能力。

### 3.3 激活前置条件

- 实体处于 active raid；该波 `Raid.getLeader(wave)` 存在且存活；**无队长时不启用角色层并释放回原版**，让旗帜继承/队长继承运行。
- 有合法共同目标；目标、队长或波次变化时按 epoch 失效（见 3.4）。
- 实体档案允许组织协同且已通过机制验收（掠夺者/卫道士的弩/近战驱动、门机制等）。
- 处于完整细节层；队列与预算允许。
- 不处于骑乘/被骑乘/载客状态；骑乘中的实体不接管、不分配角色，组合解散后按普通前置条件重新评估（见 [组合怪物](../composite/composite-mobs.md)）。
- 只在 active raid 时成立，不与巡逻、试炼、攻城等上下文混合。巡逻队长本身不构成角色层授权；同一实体同时处于巡逻与袭击时，按袭击上下文处理（巡逻上下文不阻止、也不授权角色层）。
- 没有共同目标时，Brain 仍可按种族档案做个体战斗，但角色层不启用；不得把“无共同目标”变成“由队长向成员写入目标”的理由。

### 3.4 生命周期与 epoch

以下任一变化都会使旧角色、旧路径和在途请求失效：

- 袭击开始、结束、停止、胜利/失败、状态变化（进入波次间、庆典等）；
- 波次变化（新波次生成或成员 `getWave()` 变化）；波次变化即旧角色失效；
- 该波队长变化（死亡、移除、旗帜继承产生新队长）；
- 成员加入/退出、成员死亡/离开关卡；
- 成员目标变化/null、共同目标变化（角色组键中的共同目标改变）；
- 细节层从完整切到降级、Brain 释放、档案禁用；
- 游戏重载/关卡卸载（黑板直接丢弃）。

### 3.5 明确不做

- 不做“队长目标同步/指令”；成员必须自己锁定目标，不通过 `setTarget` 写入。
- 不做“没有共同目标也包抄”。
- 不做跨波次队伍/角色；不因为多个波次同时在场而选出“总指挥”。
- 不把袭击角色层用于巡逻、前哨站、林地府邸或个人战斗。
- 幻术师不进入组织协同角色层；它作为袭击成员参与波次、目标选择、受击警报与队长继承，但不加入角色组。
- 不创建/晋升/任命队长；不修改原版既有类型的波次、生成、成员名单、队长来源或 `isCaptain` 状态；只按 2.4 追加 `MOBMIND_ILLUSIONER`。
- 除 2.4 追加 `MOBMIND_ILLUSIONER` 外，不改变原版既有袭击生成、波次组成、附魔/血量、掉落、袭击进度、Bossbar 公式、胜利/失败判定。
- 不在无目标、无队长、袭击结束、庆典/行军状态接管；这些状态由原版 Goal 处理。
- 不把劫掠兽骑手与坐骑当组合 Agent；不共享目标、队伍、角色，不修改 `Raid.spawnGroup` 的骑手生成或 `Ravager.updateControlFlags`；组合骑乘控制由 [组合怪物](../composite/composite-mobs.md) 负责。
- 不干预 `Raider.aiStep`、`PathfindToRaidGoal` 的袭击加入与招募，`Raider.die` 的移除、`Raider.pickUpItem` 的队长继承。

## 4. 保留项

| 原版行为 | 接管后的处理 |
| --- | --- |
| `Raider.aiStep` 袭击加入、`noActionTime`、`PathfindToRaidGoal` 招募、`Raider.die` 移除队长的联动 | 不干预 |
| 原版既有类型的 `Raid.spawnGroup` 波次生成、首任队长选择、`Raid.setLeader` 旗帜/掉落率 | 不改；追加 `MOBMIND_ILLUSIONER` 见 2.4；只读 |
| `Raid.spawnGroup` 的劫掠兽骑手生成、`Ravager.updateControlFlags` 的 `RAIDERS` 例外 | 不改；骑乘中的骑手与坐骑按组合怪物文档处理、不进入角色组 |
| `Raider.die` 移除该波队长、英雄记录 | 不改；以事件/epoch 感知 |
| `Raider.pickUpItem` 旗帜继承 | 不改；无队长时释放 Brain，让原版继承运行 |
| `ObtainRaidLeaderBannerGoal` | 无队长时可在原版运行；Brain 释放 |
| `PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal` | 无目标/无队长/结束/庆典状态释放 Brain，保持原版 |
| `HurtByTargetGoal` 受击警报 | targetSelector 保留；攻击者为 `Raider` 时不触发，警报同类 |
| `HoldGroundAttackGoal` | 袭击中本来不运行（`getCurrentRaid() != null`）；巡逻中保持原版，不接管 |
| 袭击成员的武器/装备/附魔/属性、袭击进度、Bossbar、胜利/失败、掉落 | 不改 |

## 5. 禁止项

- 不创建/晋升/任命袭击队长；不修改原版既有类型的波次、生成、成员名单、队长来源或 `isCaptain` 状态；只按 2.4 追加 `MOBMIND_ILLUSIONER`。
- 不通过 `setTarget` 把队长目标写给成员；不共享战斗目标；不新增目标选择或传播。
- 除 2.4 的 `MOBMIND_ILLUSIONER` 追加外，不改变原版既有袭击生成、波次组成、附魔/血量、掉落、袭击进度、Bossbar 公式、胜利/失败判定。
- 不在巡逻/非袭击上下文中使用袭击角色层；不把巡逻队长当袭击指挥官；不把巡逻/试炼等上下文与袭击混合成新层级。
- 不按距离/时间/队伍规模推断队长；不以“头上戴旗帜”单独判断（还要 `isPatrolLeader` / `Raid.getLeader`）；只以原版权威来源识别。
- 不在无目标/无队长/袭击结束/庆典状态接管；这些状态由原版 Goal 处理。
- 不干预 `Raider.aiStep`、`PathfindToRaidGoal` 的袭击加入与招募，`Raider.die` 的移除、`Raider.pickUpItem` 的队长继承。
- 不修改 `Raid.spawnGroup` 的劫掠兽骑手规则、`Ravager.updateControlFlags` 的 `RAIDERS` 例外；组合骑乘控制由 [组合怪物](../composite/composite-mobs.md) 负责；不把骑手与坐骑合并成组合 Agent。
- 不改变目标选择/传播、数值、冷却、掉落与生成；不硬编码怪物类型或事件名到 Brain/寻路/团队核心。
- 不伪造成员关系、共同目标或队长身份；成员目标只能来自各自的原版目标选择器。

## 6. Provider 设计与约束

### 6.1 输出

- `eventType`：raid（稳定标识，不写进 Brain 核心）。
- `raidRef`：当前 `Raid` 的关卡内身份（对象身份或等价内部 id；不暴露给网络/存档）。
- `active`：`Raid.isActive()`。
- `wave`：实体的 `getWave()`；`leader(wave)`：该波队长。
- `leaderAlive`：队长存在、未移除、存活。
- `state`：`isBetweenWaves()` / `hasFirstWaveSpawned()` / `isStopped()` / `isOver()` 等只读状态。
- `center`：`Raid.getCenter()`，供角色/距离判断（只读）。
- `constraints`：无额外半径约束（袭击成员离开由原版 `Raid.updateRaiders` 自行处理）；不允许 Brain 修改袭击成员状态。
- `version/epoch`：见 3.4 与 6.3。

### 6.2 读取与成员聚合

- 只从实体自身的 `getCurrentRaid()` 或邻近查询读取；成员汇总从完整/降级细节层的活跃 Agent 列表/邻近查询得到，再用 `getWave()` 与共同目标过滤。
- 不逐实体扫描世界；不从 `Raid` 私有集合反射读取；不按距离/时间猜测袭击成员。
- 成员的目标与波次每次读取都重新校验；成员被移出 `Raid`、目标失效或离开细节层后立即从上下文移除。

### 6.3 只读与上下文约束

- Provider 与角色层只读 `Raid`/`Raider` 的状态：不修改 `Raid` 的波次、生成、成员名单、队长或 Bossbar，不调用 `setTarget`（幻术师波次追加由 2.4 的独立生成层负责，不属于 Provider/角色层）。
- 角色分配由 TeamService 执行；不要求队长 Brain 活跃；队长自身仍按原版行为运行，不因承担角色分配而改变目标、攻击或属性。
- 上下文仅在 active raid 时成立；与巡逻/试炼/攻城重叠时不混合，袭击上下文优先（巡逻上下文不授权角色层，也不阻止袭击上下文）。
- 缓存按关卡/维度维护；不跨关卡复用；区块/关卡卸载时丢弃；epoch 按 3.4 递增并使旧角色、旧路径与在途请求失效。
- 不把队长或成员的任何外观特征当作身份或行为依据；只使用 `Raid.getLeader(wave)` 等原版来源。

## 7. 验收与测试

- Provider 只读：不修改 `Raid`、`Raider` 的状态；不调用 `setTarget`。
- 按波次识别队长：每个波次各自的 `getLeader(wave)`；不假设唯一队长；`isCaptain` 与 `getLeader` 不一致时以 `getLeader` 为准。
- 无队长时（死亡或尚未产生）：不分配角色；释放 Brain；原版 `ObtainRaidLeaderBannerGoal`/`pickUpItem` 能产生新队长；新队长被重新识别。
- 有队长但成员目标不同/无目标：对应成员不进入角色组、不写目标；个体行为继续或释放；同一波次不同目标组各自成组且不混合。
- 每波每个共同目标最多一个角色组；组规模上限 6 与预算生效，超限不新建组。
- 角色分配由 TeamService 执行；队长 Brain 不活跃时仍可分配角色，队长自身行为不变。
- 角色层只改 Tactic；不改变任何成员的目标、伤害、攻击节奏、装备。
- 袭击结束/停止/波次变化/成员离开：epoch 递增，角色失效，路径作废；波次变化即旧角色失效。
- 巡逻/非袭击：不触发角色层；巡逻队长不成为袭击指挥官；巡逻与袭击重叠时按袭击上下文处理。
- 袭击加入/招募/离开、行军、庆典、Bossbar、胜利/失败、掉落不受 Brain 影响。
- 幻术师按 2.4 生成：普通第 5 波 1 只、困难第 5/7 波各 1 只；奖励波普通/困难 1 只、简单 0 只；追加在 `RAVAGER` 之后；不改变既有类型数量/顺序与首任队长；`MOBMIND_ILLUSIONER` 经原版 `joinRaid`/`applyRaidBuffs` 加入 Bossbar 与波次；队长缺失时可通过原版旗帜继承；幻术师不进入角色组。
- 袭击中的劫掠兽骑手与其坐骑按组合怪物文档处理（骑手生成规则、`Ravager.updateControlFlags` 的 `RAIDERS` 例外不变）；骑乘中的实体不进入角色组、不共享目标；下马/组合解散后按普通档案重新评估。
- 受击警报仍由原版目标选择触发：攻击者为 `Raider` 时不触发；警报同类袭击者、范围与条件不变。
- 无头/戴旗/命名/血量等外观不参与队长识别；只用原版权威来源。
- 通用接管测试（Flag 守护、目标快照、冷却重置、释放残留）通过。

## 8. 参考

- 源码：`net.minecraft.world.entity.raid.Raid`（`spawnGroup`、`setLeader`、`removeLeader`、`getLeader`、`isActive`、`isOver`、`updateRaiders` 等）、`Raider`（`registerGoals`、`aiStep`、`die`、`pickUpItem`、`isCaptain`、`HoldGroundAttackGoal`、`ObtainRaidLeaderBannerGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`）、`Raids`、`HurtByTargetGoal`、`Pillager`、`Vindicator`、`Evoker`、`Illusioner`、`Ravager`、`Witch`。
- Wiki：[Raid](https://minecraft.wiki/w/Raid)、[Raid captain](https://minecraft.wiki/w/Raid_captain)、[Patrol](https://minecraft.wiki/w/Patrol)。
- 注意：Wiki 的“袭击队长警报 8 格内其他袭击者”在 1.21.11 源码中对应的是 `HoldGroundAttackGoal`，其 `canUse` 要求 `getCurrentRaid() == null`（非袭击、巡逻上下文）；袭击中的目标警报来自 `HurtByTargetGoal`，不是该 Goal。本文以源码为准。
