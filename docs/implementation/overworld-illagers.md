# 主世界刌民实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 掠夺者、卫道士、唤魔者、幻术师、劫掠兽、女巫；袭击角色组与幻术师入袭击 |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [怪物 AI 架构](../architecture/mob-ai.md)、[掠夺者](../plans/overworld/pillager.md)、[卫道士](../plans/overworld/vindicator.md)、[唤魔者](../plans/overworld/evoker.md)、[幻术师](../plans/overworld/illusioner.md)、[劫掠兽](../plans/overworld/ravager.md)、[女巫](../plans/overworld/witch.md)、[袭击](../plans/events/raid.md) |
| 状态 | 已编译、构建；开发专用服务器启动、枚举扩展与六类实体生成冒烟通过；GameTest 共 53 个 MobMind 用例（另有原版默认用例，共 54 个）全部通过；袭击小队/共享穿村/小队 Boids/安全移动见 [raid-squad.md](raid-squad.md)，Layered/异步寻路见 [layered-pathfinding.md](layered-pathfinding.md)，Boss 见 [boss.md](boss.md)；逐场景人工对照待补 |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `ai/profile/PillagerProfile` | 弩、主手、非巡逻、袭击队长与袭击/巡逻 Goal 前置；袭击角色仅 `HOLD_RANGE` |
| `ai/profile/VindicatorProfile` | 非 Johnny、非巡逻、地面导航、空手/斧、袭击队长前置；袭击角色 `PRESSURE`/`FLANK` |
| `ai/profile/EvokerProfile` | 唤魔者袭击/巡逻移动 Goal 排除；法术状态捕获；不分配角色 |
| `ai/profile/IllusionerProfile` | 任一持弓手有弓、袭击/巡逻移动 Goal 排除；不分配角色 |
| `ai/profile/RavagerProfile` | 非骑乘、非攻击/眩晕/咆哮状态启动、袭击队长前置；仅 `PRESSURE` |
| `ai/profile/WitchProfile` | 玩家/Raider 目标、袭击/巡逻移动 Goal 排除；不分配角色，参与小队支援/跟随 |
| `ai/driver/PillagerCombatDriver` | 避 Creaking 优先于弩攻击；中断时取消装填并重新计时 |
| `ai/driver/CrossbowAttackDriver` | `RangedCrossbowAttackGoal(1.0, 8.0F)` 等价状态机与装填/延迟/移动 |
| `ai/driver/VindicatorCombatDriver` | 避 Creaking 与近战协调；消费 `PRESSURE`/`FLANK`（`FLANK` 侧向由小队 Boids 施加）；不再持有 Brain 侧破门驱动 |
| `ai/driver/EvokerCombatDriver`、`SpellCastingDriver` | 施法锁定/注视/同步 ID 恢复；原版无 Flag 法术计时 Goal 保留 |
| `ai/driver/EvokerApproachDriver` | 施法者站位：12 格内且有视线时停步，否则安全接近；远离小队锚点时回到小队 |
| `ai/driver/IllusionerCombatDriver`、`IllusionerBowDriver` | 施法 > 避 Creaking > 弓；弓的 `RangedBowAttackGoal(0.5, 20, 15.0F)` 等价状态机 |
| `ai/driver/RavagerCombatDriver` | `MeleeAttackGoal(1.0, true)` 驱动并消费 `PRESSURE`；攻击/眩晕/咆哮期间暂停移动与攻击 |
| `ai/driver/WitchThrowDriver` | `RangedAttackGoal(1.0, 60, 10.0F)` 等价：60 tick、10 格停步、视线、无浪费投掷；有目标时在远离小队时回到小队锚点 |
| `ai/driver/WitchDrinkDriver`、`mixin/WitchDrinkMixin` | 只重定向 `Witch.aiStep` 的四个自饮随机 roll，按水域呼吸→抗火→治疗→迅捷的确定性优先级；跟随态可按原版流程饮用迅捷；饮用/消耗流程仍由原版执行 |
| `ai/goal/WitchHealTargetGoal`、`WitchTargeting` | 替换女巫治疗目标筛选：仅受伤 Raider、跳过满血或已有再生且 >4 血、低生命比例优先 |
| `ai/driver/AvoidanceDriver` | `AvoidEntityGoal` 等价：8 格、玩家/Creaking 规避、逃跑点、0.6/1.0 或 1.0/1.2 速度 |
| `ai/driver/FloatDriver` | 六类刌民的浮水/游泳 JUMP 复现 |
| `ai/illager/IllagerAccess` | 集中只读访问：巡逻标记、Johnny、法术计时/当前法术、wololo 目标；袭击移动 Goal、队长上下文与袭击门上下文判断 |
| `ai/raid/RaidSquadService`、`SharedRaidVillageGoal` | 成员台账与共享穿村路线、无目标移动 Goal、Goal 优先级、小队 Boids、支援锚点 |
| `ai/role/RaidRoleService`、`RaidRoleKind` | 只读袭击战斗角色：`raid + 波次 + 稳定编队`，20 tick 更新、40 tick 最短保持、队上限 6、总预算 16 |
| `raid/MobMindEnumParams`、`resources/META-INF/enumextensions.json` | 通过 NeoForge 可扩展枚举追加 `Raid.RaiderType.MOBMIND_ILLUSIONER`，波次表 `{0,0,0,0,0,1,0,1}` |
| `ai/ActivationEngine` | 新增只读 `isActive(Mob)` 供女巫自饮判定使用；不改变既有激活流程 |
| `MobMindConfig` | `enablePillager`、`enableVindicator`、`enableEvoker`、`enableIllusioner`、`enableRavager`、`enableWitch`、`enableRaidSquad`、`enableRaidRoles`、`enableRaidBoids`、`enableSafeMovement` |
| `META-INF/accesstransformer.cfg`、`mobmind.mixins.json` | 集中登记的窄访问器与 `WitchDrinkMixin` |

## 2. 激活、释放与共享基座

- 公共门槛沿用 `ActivationEngine`：存活、非 noAI、非拴绳、非骑乘/被骑乘/载客、存在合法目标、目标非创造/旁观玩家、完整 tick 边界、距离与容量门槛。六类刌民还要求 `enableTacticalBrains` 与各自档案开关。
- 六类刌民在 `createDrivers` 中都先加入 `FloatDriver`，再挂接各自战斗驱动；这样 `FloatGoal` 的 JUMP Flag 被禁用后仍保留浮水/游泳。施法锁定期间浮水不受影响。
- 袭击上下文统一使用 `IllagerAccess.hasUsableRaidContext`：无当前袭击时为个体战斗；当前袭击必须 active、未结束且该波 `Raid.getLeader(wave)` 存活。无队长时释放回原版，让 `ObtainRaidLeaderBannerGoal`/`Raider.pickUpItem` 的旗帜继承继续工作。
- `IllagerAccess.isVanillaRaidMoveGoalRunning` 检查 `ObtainRaidLeaderBannerGoal`、`PathfindToRaidGoal`、`RaiderMoveThroughVillageGoal`、`RaiderCelebration`、`LongDistancePatrolGoal` 是否正在运行；正在运行时 Brain 释放，由原版接管路线。
- 掠夺者与卫道士另外检查巡逻上下文（`PatrollingMonster.isPatrolling()` 且不处于 active raid），非袭击巡逻中的个体完全保持原版；卫道士还排除 Johnny。按袭击方案的上下文优先级，active raid 优先于原版 `setPatrolLeader` 写下的 `patrolling=true` 标记（袭击队长与已加入袭击的原巡逻成员因此仍可按档案接管）。幻术师/唤魔者/劫掠兽/女巫按方案只检查袭击/巡逻移动 Goal 的运行状态。
- 释放沿用通用流程：还原 Flag、停止导航、移除宿主 Goal、调用驱动 `stop()`、恢复旧 Goal。攻击/装填/拉弓中断时按完整周期重新计时；不把旧 `stop()` 丢失的状态当作已冷却。

## 3. 掠夺者

- 主手必须同时是 `CrossbowItem` 且在 `PILLAGER_USABLE_CROSSBOWS` 标签内；空手、其他物品或失去弩即释放。
- `CrossbowAttackDriver` 直接复现 `RangedCrossbowAttackGoal(1.0, 8.0F)`：8 格平方 64、`seeTime`、`updatePathDelay` 1–2 秒、速度 1.0/0.5、装填读取 `CrossbowItem.getChargeDuration(itemStack, mob)`、装填后 `20 + rand(20)`、READY 且有视线才发射。
- 接管、目标变化和避 Creaking 时取消装填/已装填状态（清 `CHARGED_PROJECTILES`），随后必须完整重新装填；不会利用旧装填状态提前射击。
- 避 Creaking 触发时停止并取消弩攻击；规避结束后重新开始一轮弩周期。
- 满足小队角色条件时只分配 `HOLD_RANGE`；档案不再声明未消费的 `PRESSURE`。弩的无视线/超射程接近条件由 `CrossbowAttackDriver` 读取该角色，角色只改变移动时机，不改变目标、装填或攻击数值；接近路径走 `SafeMovement`。

## 4. 卫道士

- 非 Johnny、非巡逻、地面导航、主手为空或 `AxeItem`；剑、弓、弩等其他主手物品释放回原版。
- 原版同时有 `VindicatorBreakDoorGoal`（MOVE，优先级 2）和 `RaiderOpenDoorGoal`（无 Flag，优先级 3）。[中文 Wiki《卫道士》“行为 → 袭击”](https://zh.minecraft.wiki/w/%E5%8D%AB%E9%81%93%E5%A3%AB#%E8%A2%AD%E5%87%BB_2)写明：普通/困难袭击中生成的卫道士能破坏木门/铜门，Java 版袭击中也能像村民一样开门。Wiki 引用的 MC-199286 将这两种行为都作为原版能力记录；本实现不新增、也不删除这两种门能力。
- `VindicatorCombatDriver` 只协调“避 Creaking（1）> 近战（5）”。Brain 在袭击门上下文释放回原版；`IllagerAccess.isInRaidDoorContext` 复现 `DoorInteractGoal.canUse` 的条件：袭击 active、`horizontalCollision`、存在未完成的导航路径，路径下两个节点或头顶两格内有 `DoorBlock.isWoodenDoor` 的门（该方法按 `canOpenByHand` 判定，因此包括木门和铜门）。
- 释放后由原版两个 Goal 竞争：`VindicatorBreakDoorGoal` 的 1/5 检查通过时会启动并抢占 MOVE，使 `MeleeAttackGoal.stop()` 清空导航，从而阻止无 Flag 的 `RaiderOpenDoorGoal`；否则 `RaiderOpenDoorGoal` 开门。原版的 1/5、`getDoorBreakTime()` 240 tick、普通/困难谓词、`CommonHooks.canEntityDestroy`、破坏进度/音效/事件/移除和 `navigation.setCanOpenDoors(level.isRaided(...))` 全部未改。Brain 不再注册自己的 `BreakDoorDriver`，避免与无 Flag 开门 Goal 的 tick 顺序冲突。
- 因此在 Easy 难度或非袭击场景，卫道士仍不能破门；Normal/Hard 袭击中是否破门由原版概率决定，可能先开门。Brain 释放只发生在实际门上下文，离开门后重新接管。
- 近战为 `MeleeAttackDriver(1.0, false)`：20 tick 间隔、`followingTargetEvenIfNotSeen=false`、原版 `doHurtTarget`（含斧的盾牌禁用、伤害与音效）。
- 袭击角色：同编队内第一位角色候选 `PRESSURE`，后续成员 `FLANK`；`PRESSURE` 由近战驱动持续前压，`FLANK` 由小队 Boids 施加侧向偏置，两者均使用安全接近路径，不改变目标/攻击冷却/伤害。无共同目标也按成员自身目标计算。

## 5. 唤魔者

- 原版 `EvokerSummonSpellGoal`、`EvokerAttackSpellGoal`、`EvokerWololoSpellGoal` 全部保留继续运行；本模组不写 `spellCastingTickCount`、`nextAttackTickCount`、`attackWarmupDelay`、`currentSpell`，不复制 `performSpellCasting()`。
- `SpellcasterCastingSpellGoal` 带 MOVE/LOOK，被 Flag 禁用停掉后由 `SpellCastingDriver` 补回：停止导航、按 `EvokerCastingSpellGoal` 注视目标或 wololo 羊、结束时清同步法术 ID。接管瞬间的当前法术在创建驱动时捕获，驱动启动后用捕获值恢复同步；之后不再改写法术状态。
- 三个原版法术的预热折半、施法 tick、间隔、音效、尖牙、恼鬼和羊变色均未改动。
- 施法期间不提交水平移动；施法结束后检查避玩家/避 Creaking（8 格、0.6 行走、1.0 冲刺），否则使用 `EvokerApproachDriver` 保持约 12 格施法距离并有视线；超过或失去视线时通过安全移动接近，远离小队锚点时回到小队。
- 不分配战斗角色，不启用 Retreat；无目标时由共享穿村 Goal 跟随小队，有目标时参与小队 Boids 支援队形；骑乘、被拴住、无目标进入 Brain 或袭击/巡逻移动 Goal 运行时释放 Brain。

## 6. 幻术师

- 任一持弓手持有 `BowItem`；施法启动后优先于避 Creaking 与弓。
- 原版 `IllusionerMirrorSpellGoal`、`IllusionerBlindnessSpellGoal` 保留；`SpellCastingDriver` 只补回施法姿态/注视/同步 ID 的视觉状态，不改隐身 1200 tick、失明 400 tick、预热 10 tick、施法 20 tick、间隔 340/180 tick 或困难难度/目标变化条件。
- `IllusionerBowDriver` 等价 `RangedBowAttackGoal(0.5, 20, 15.0F)`：15 格、0.5 速度、1.6F 箭速、难度精度、20 tick 拉弓与 20 tick 间隔、`seeTime`/侧移、原版 `performRangedAttack`。接管或施法/规避抢占时重置完整箭矢周期，施法期间不拉弓、不射击、不侧移。
- 通过 `Raid.RaiderType.MOBMIND_ILLUSIONER` 加入袭击：追加在 RAVAGER 之后，波次表 `{0,0,0,0,0,1,0,1}`，无额外奖励生成；不改变既有类型的数量、顺序、首任队长、Bossbar 或掉落。幻术师仍按 `Raider` 规则受击警报、加入波次并可通过原版旗帜继承成为队长，但不分配战斗角色；作为无目标成员参与共享穿村，有目标时参与小队支援跟随（远离小队时回到锚点）。

## 7. 劫掠兽

- 仅在未骑乘/非乘客、非攻击动画/眩晕/咆哮状态、无原版袭击/巡逻移动 Goal 且袭击队长存活（或无袭击）时启动。`isImmobile()` 是 protected；启动门槛用公开的 `getAttackTick()/getStunnedTick()/getRoarTick()` 覆盖其三个原版不可移动来源，基类条件仅死亡且由公共存活门槛排除。
- `MeleeAttackDriver(1.0, true)` 保留追踪未见目标和 20 tick 攻击间隔，调用原版 `doHurtTarget`，因此攻击动画、音效、12 点伤害、1.5 击退、100 血/0.75 抗性/0.3 速度/32 跟随/1.0 step height 均不变。
- 攻击/眩晕/咆哮期间驱动不提交移动和攻击；咆哮、眩晕计时、击退、踩踏/破坏方块和 `hasLineOfSight` 覆写由原版实体回调继续执行。
- 袭击角色只允许 `PRESSURE`，由近战驱动消费，不分配 `FLANK`；无共同目标时也按自身目标计算。骑乘中的劫掠兽由组合控制层作为单一移动单位，骑手不占小队槽位；普通档案在骑乘时仍释放 Brain。

## 8. 女巫

- 档案仅在女巫当前目标为 Player 或 Raider、且无原版袭击移动 Goal 时接管；有袭击时同样要求该波队长存活。Java 原版不会主动把铁傀儡/雪傀儡加入目标（中文 Wiki 将主动索敌铁傀儡/雪傀儡标注为基岩版），袭击中也不会因此出现铁傀儡目标；若铁傀儡等通过 `HurtByTargetGoal` 反击成为目标，当前档案会释放回原版，由原版 `RangedAttackGoal` 处理。饮用状态、主手药水、`DATA_USING_ITEM`、`SPEED_MODIFIER_DRINKING`、治疗冷却不因 Brain 接管/释放被改写。
- 治疗目标通过 `WitchTargeting.install` 在实体进入关卡时替换原版 `NearestHealableRaiderTargetGoal`：保留 500 tick（折半 250）随机搜索、50% 门槛、100 tick 冷却和 `attackPlayersGoal.canAttack` 联动；只选 active raid 中受伤的 Raider，跳过满血或已有再生且生命 >4 的目标，按生命比例升序、距离、实体 ID 稳定排序。
- `WitchThrowDriver` 复现 `RangedAttackGoal(1.0, 60, 10.0F)`：60 tick 间隔、10 格停步、`seeTime>=5`、30/30 注视、`performRangedAttack` 原版投掷。目标失效、无视线、正在饮用或 Raider 已不需要治疗时不投掷、不消耗药水、不播放音效，并把计时设为下一 tick 重试，不开启新的 60 tick 冷却。
- 自饮：`Witch.aiStep` 的四个随机比较改由 `WitchDrinkMixin` 按调用点 ordinal 0–3 重定向到 `WitchDrinkDriver`；Brain 活跃时返回 0，使原版 `random < chance && condition` 只取决于条件；Brain 未活跃但处于共享路线跟随态且无 `Speed`、与路点/小队明显分离时，仅迅捷分支解锁并返回 0，水/火/治疗仍按原条件与原随机。药水选择后的使用时间、消耗、效果、音效、粒子和临时速度修饰符仍由原版代码执行。
- 不分配战斗角色；无目标时由共享穿村 Goal 跟随小队，有目标时由 `WitchThrowDriver` 在远离小队锚点时回到小队，同时保持原版投掷与治疗筛选。

## 9. 袭击角色层与幻术师生成

- `RaidRoleService` 从 `RaidSquadService.squads(level)` 获取 `Raid + 波次 + 稳定编队` 小队，每 20 tick 重算；仅接受 Brain 活跃、完整细节层、非骑乘/载具、自身合法目标、存活队长且非队长本人的成员；队长本人不分配角色。
- 每队角色组上限 6、总预算 16；已有同队/同角色成员优先保留，角色最短保持 40 tick；角色或自身目标变化使 epoch 递增，成员离开编队/队长消失/目标失效时 `roleOf` 立即返回空。目标变化不重排整队。
- 角色只由档案声明允许的集合选择：掠夺者仅 `HOLD_RANGE`，卫道士 `PRESSURE`/`FLANK`，劫掠兽仅 `PRESSURE`；唤魔者、幻术师、女巫不进入战斗角色层，只参与小队移动/支援。
- 小队不保存或共享目标情报：每个成员仍只使用自己的当前目标；目标 UUID 只用于角色有效性校验。
- 当前实现没有替换或改写任何原版袭击生成逻辑；`Raid.spawnGroup`、`Raid.setLeader`、`Raider.aiStep`、`Raider.die`、`Raider.pickUpItem` 均保持原样。唯一生成变更是 NeoForge 枚举扩展追加的 `MOBMIND_ILLUSIONER`。
- 旗帜继承也保持原版：当前袭击无存活队长时 Brain 释放，原版 `Raider.ObtainRaidLeaderBannerGoal` 会主动寻路捡起该波缺失的不祥旗帜；`isVanillaRaidMoveGoalRunning` 包含该 Goal，Brain 不会在它运行期间抢回。只有 `canBeLeader()==true` 的掠夺者、卫道士、唤魔者、幻术师会主动捡旗（女巫/劫掠兽 `canBeLeader()==false`）；只匹配 `Raid.getOminousBannerInstance(...)` 的不祥旗帜，普通旗帜不匹配。拾取后由 `Raider.pickUpItem` 调用 `raid.setLeader(wave, this)` 与 `setPatrolLeader(true)`，新队长随后被 Brain/角色层重新识别。
- 追加项由服务器启动日志验证：`Raid.RaiderType values: [VINDICATOR, EVOKER, PILLAGER, WITCH, RAVAGER, MOBMIND_ILLUSIONER]`；开发服务器生成六类实体时无枚举/访问器/Mixin 异常。

## 10. 访问器与 Mixin 登记

| 名称 | 用途 | 原因 |
| --- | --- | --- |
| `PatrollingMonster.isPatrolling()` | 掠夺者/卫道士巡逻排除 | protected，无公开读取；只读 |
| `Vindicator.isJohnny` | Johnny 排除 | 包内字段，无公开 getter |
| `SpellcasterIllager.spellCastingTickCount` | 施法姿态/结束判定 | protected；只读，不写入 |
| `SpellcasterIllager.getCurrentSpell()`、`SpellcasterIllager$IllagerSpell` | 接管瞬间捕获并恢复同步法术 ID | 原方法/枚举为 protected，原版 stop 会清空字段 |
| `Evoker.getWololoTarget()` | 施法期间注视 wololo 羊 | 包内方法 |
| `Witch.healRaidersGoal` | 替换治疗目标 Goal 并维持 `aiStep` 冷却联动 | private；替换后仍只驱动原版冷却语义 |
| `WitchDrinkMixin` | 只重定向四个自饮随机调用点 | 自饮在实体回调而非 Goal 中；不能用 Flag 驱动替换，最小化到随机判定 |

## 11. 配置与验证

新增服务端配置：`enablePillager`、`enableVindicator`、`enableEvoker`、`enableIllusioner`、`enableRavager`、`enableWitch`、`enableRaidSquad`、`enableRaidRoles`、`enableRaidBoids`、`enableSafeMovement`，默认均为 `true`。关闭 `enableTacticalBrains` 时全部档案释放回原版；关闭 `enableRaidSquad` 时小队台账/共享穿村/支援与角色停止；`WitchHealTargetGoal` 回退到原版最近目标选择。

已执行：

- `./gradlew compileJava`：通过。
- `./gradlew build`：通过，产物 `build/libs/mobmind-1.0.0.jar`。
- 卫道士袭击门上下文修复后再次 `compileJava`/`build` 通过；按用户叫停测试的要求未再启动游戏复测。
- 开发专用服务器启动：`Done (1.1–1.5s)`，配置项正常写入，Mixin/AT/枚举扩展加载无异常。
- 服务器启动日志的 `Raid.RaiderType.values()` 确认 `MOBMIND_ILLUSIONER` 已追加在 `RAVAGER` 之后。
- 通过 RCON 在开发服务器生成 `witch`、`pillager`、`vindicator`、`evoker`、`illusioner`、`ravager`；生成命令均返回成功，服务器日志无实体进入事件、访问器、Mixin 或枚举异常。没有在线玩家时 forceload 区块的实体 tick 不会可靠推进（实测 `tickCount` 停滞），因此该次结果只证明实体生成/加载链路，不能当作 AI 行为验收；后续女巫隔离测试在有玩家在线时验证了被铁傀儡伤害后的原版反击路径。

尚未完成：

- 自动化已覆盖：女巫治疗候选谓词（满血/受伤/再生>4/再生≤4）、确定性自饮、跟随态迅捷自饮、唤魔者法术驱动捕获/恢复/结束清理、幻术师施法期间弓不启动且施法结束后重新拉弓、不同目标/无目标/支援单位同队、角色与目标/队长解耦、共享穿村路线与目标出现/消失切换、安全移动与目标进入；原有角色上限测试按新编队语义更新。
- 仍需人工或更完整对照：弩完整周期与装填中断、女巫 60 tick 投掷/自饮与治疗目标实际选择、唤魔者 10/10/20 预热与 40/100/60 施法、劫掠兽眩晕/咆哮/攻击动画、卫道士袭击门上下文释放后原版 1/5 破门与 `RaiderOpenDoorGoal` 开门竞争、队长继承与旗帜拾取、幻术师波次生成。
- 骑乘组合修复已由 `CompositeControl` 实现（见[组合怪物实现记录](composite-mobs.md)）；六类普通档案仍在骑乘时释放。
- Retreat 仍未实现；Layered/异步寻路已实现为默认关闭的可选后端，性能/逐语义对照待补（见 [layered-pathfinding.md](layered-pathfinding.md)）；小队 Boids 与安全移动已启用（见 [raid-squad.md](raid-squad.md)）。

## 12. 已知实现选择与边界

- 唤魔者的 12 格站位与 10 tick 重试是本次 Brain 移动优化的实现选择；专项方案只规定移动/站位优化，没有给出该数值。它只通过原版 PathNavigation 接近，不改变施法距离、法术目标或效果。
- 治疗目标替换是 D-24 的窄例外：只收紧女巫的 `Raider` 治疗候选，战斗目标（受击/玩家）仍由原版目标选择器决定。
- 女巫自饮未建立独立 `MechanicsDriver` 状态机，而是保留原版 aiStep 流程、只重定向四个随机判定；这避免了复制使用时间/效果/同步状态，也避免与实体回调竞争。文件名保留 `WitchDrinkDriver` 以对应方案术语。
- 劫掠兽的启动不可移动判断使用公开 tick 计数器；由于原版 `isImmobile()` 的基类实现仅为死亡，其他五类在公共存活门槛之外没有额外的不可移动来源。
- 角色组没有跨实体目标情报共享与独立黑板缓存对象；当前由 `RaidRoleService` 的每关卡只读映射承担 Provider/角色存储，不写入实体、不写 NBT。
- 幻术师入袭击是静态枚举扩展，未提供独立开关；关闭 `enableIllusioner` 只关闭其 Brain 档案，不改变其仍可按原版波次生成/作为袭击成员。
- 原版 `PatrollingMonster.setPatrolLeader(true)` 同时把 `patrolling` 置真，袭击队长也会带该标记；本实现按袭击方案“袭击上下文优先”把它视为非巡逻上下文，而不是按标记本身永久排除队长。非袭击巡逻队的行为不变。
- 卫道士不在 Brain 内自行复现破门：无 Flag 的 `RaiderOpenDoorGoal` 在 goal 更新阶段会先于 Brain 宿主执行，Brain 内维护 240 tick 进度会被它与导航路径的交互破坏。按专项方案的门上下文回退分支，改为释放回原版两个 Goal 的竞争；原版破门的 1/5 概率、240 tick 与难度限制保持不变。

## 13. 本轮重构加固

- `AvoidanceDriver.reissueNavigation` 修正为规避状态有效且存在路径时恢复导航；卫道士被 Creaking 规避抢占后不再丢失规避路径。
- 卫道士/劫掠兽的 `TacticSource` 通过 `TacticSnapshot` 一次取得 tactic 与 epoch，避免同一 tick 重复校验角色。
- `RaidRoleService` 的 role epoch 按成员单调递增；角色短时失效后重新获得不会从 1 重新开始。
