# 组合怪物优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 组合（骑乘/多乘客） |
| 范围 | 原版骑乘或同组生成的敌对组合：鸡骑士、僵尸马骑兵、蜘蛛骑士、骷髅陷阱骑兵、骆驼尸壳商队、僵尸鹦鹉螺骑兵、袭击中的劫掠兽骑手、猪灵骑疣猪兽、炽足兽骑手 |
| 维度 | 主世界（多数组合）、下界（猪灵骑疣猪兽、炽足兽骑手） |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 相关事件 | [袭击](../events/raid.md) |
| 相关文档 | [僵尸](../overworld/zombie.md)、[骷髅](../overworld/skeleton.md)、[蜘蛛](../overworld/spider.md)、[劫掠兽](../overworld/ravager.md)、[袭击](../events/raid.md)、[猪灵](../nether/piglin.md)、[疣猪兽](../nether/hoglin.md) |
| 实现记录 | [组合怪物实现记录](../../implementation/composite-mobs.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

组合怪物是原版由两个或更多实体组成的骑乘/同组战斗组合，不是新实体类型。原版在被敌对生物骑乘时存在可复现的 AI 缺陷：坐骑自身攻击被禁用、骑手移动覆盖坐骑移动、原生 Brain 坐骑与骑手导航互争、骑手速度/目标没有被正确使用等（见 [MC-305575](https://bugs.mojang.com/browse/MC-305575)、[MC-262182](https://bugs.mojang.com/browse/MC-262182)、[MC-236303](https://bugs.mojang.com/browse/MC-236303)、[MC-159073](https://bugs.mojang.com/browse/MC-159073)、[MC-262614](https://bugs.mojang.com/browse/MC-262614)、[MC-264700](https://bugs.mojang.com/browse/MC-264700)、[MC-302857](https://bugs.mojang.com/browse/MC-302857)、[MC-271156](https://bugs.mojang.com/browse/MC-271156)、[MC-159865](https://bugs.mojang.com/browse/MC-159865)）。

**本方案对下列原版组合修复已确认的 AI 缺陷，其余保持原版；普通种族档案在骑乘状态仍释放，组合修复由独立的组合控制层处理。**

### 1.1 修复项

- **蜘蛛骑士**：蜘蛛保留自己的移动、近战与扑击；骷髅骑手只保留射击、瞄准与物品使用/装备，不再控制蜘蛛移动。修复蜘蛛被骑乘后失去攻击的问题（MC-236303、MC-305575）。
- **劫掠兽骑手**：劫掠兽保留自己的移动与攻击；掠夺者/唤魔者/卫道士骑手只保留攻击、施法、装填与视线，不再通过共享导航停下、拖慢或操纵劫掠兽的冲锋（MC-159073）。
- **骆驼尸壳商队**：前座骑手（先是尸壳，尸壳离开后为干枯者）拥有移动；骆驼尸壳的自身 Brain 在非玩家骑手控制时不执行游走/跟随/自行移动；干枯者作为第二乘客只保留弓攻击与视线。修复骆驼仍执行自身 AI、移动缓慢的问题（MC-264700、MC-262614）。
- **僵尸鹦鹉螺骑兵**：溺尸拥有常态移动；僵尸鹦鹉螺保留原版 Brain 的冲刺攻击，并被修复为在被敌对骑手骑乘时以骑手当前目标作为冲刺目标；抑制它在骑乘期间的非冲刺游走/目标选择（MC-302857）。冲刺期间按原版临时接管移动，结束后交还骑手。
- **鸡骑士**：骑手（婴儿僵尸类）拥有移动；鸡沿用原版被骑乘行为；移动速度来源改为骑手当前的 `MOVEMENT_SPEED`（不修改属性）。修复鸡骑士沿用鸡的速度、远比婴儿僵尸慢的问题（MC-271156、MC-159865）。
- **僵尸马骑兵、骷髅陷阱骑兵、炽足兽骑手、猪灵骑疣猪兽**：没有已确认到需要修复的 AI 缺陷，保持原版；其中的 WAI 行为（如水下下车、炽足兽不跟随菌钓竿）保持不变。

### 1.2 修复边界

- 不把组合合并成单一 Agent/Brain；不新增组合专属 Brain 档案、队伍、战斗角色或首领。作为例外，袭击方案按“一个移动单位”把劫掠兽骑手组合计入共享小队编队；这不合并目标、不共享目标，也不让骑手成为第二个寻路者。
- 不新增目标选择或目标传播；不调用 `setTarget` 选择或传播目标；不写攻击目标记忆。僵尸鹦鹉螺只读取骑手**已有**目标作为冲刺攻击上下文，不把目标写回 Brain，不向其他实体传播。
- 不改变属性、伤害、攻击间隔、攻击距离、掉落、装备、生成、事件进度与存档；不写 NBT，不发送自定义网络包。
- 组合修复只对本文列出的原版组合启用；命令/整合包的自定义组合不套用（MC-262182/MC-305575 的通用影响不扩展到任意骑乘组合）。
- 普通种族档案仍在 `isPassenger()` / `isVehicle()` 状态释放；组合修复是独立的兼容层，不依赖普通 Brain，也不改变普通档案的目标与行为。
- 组合修复只修正“谁控制移动/攻击/速度/目标上下文”的原版缺陷，不增加新的战斗能力。

## 2. 原版机制与约束（源码核对）

### 2.1 控制权与移动委托

- `Entity.startRiding` 建立骑手与坐骑关系；`Mob.getControllingPassenger()` 返回第一个乘客，前提是该乘客是 `Mob`、未 noAI 且 `canControlVehicle()` 为真。
- `Entity.canControlVehicle()` 返回 `!getType().is(EntityTypeTags.NON_CONTROLLING_RIDER)`。1.21.11 中该标签只有 `slime` 和 `magma_cube`；大多数敌对生物（僵尸、骷髅、掠夺者、唤魔者、卫道士等）可以作为控制乘客。
- **关键事实**：`Mob.getNavigation()` 与 `Mob.getMoveControl()` 在 `getControlledVehicle() instanceof Mob` 时返回该坐骑的导航/移动控制；`Entity.getControlledVehicle()` 返回当前 `vehicle`，前提是 `vehicle.getControllingPassenger() == this`。因此**作为控制骑手的 Mob，其 AI 通过坐骑的 `PathNavigation`/`MoveControl` 驱动坐骑**；骑手自己的导航不再独立作用于自身。
- `Mob.updateControlFlags()`：`flag = !(getControllingPassenger() instanceof Mob)`；控制乘客是 Mob 时，坐骑自己的 Goal Flag 被禁用。`Ravager.updateControlFlags()` 覆写为“控制乘客是 Mob 且类型属于 `EntityTypeTags.RAIDERS` 时仍启用 MOVE/JUMP/LOOK/TARGET”，所以袭击骑手不会禁用劫掠兽自己的 Goal。
- 某些坐骑覆写 `getControllingPassenger()`：
  - `AbstractHorse`、`AbstractNautilus`：已备鞍且第一个乘客是玩家时返回玩家，否则走 `super`（Mob 乘客可控制）；
  - `Strider`：已备鞍且第一个乘客是手持 `WARPED_FUNGUS_ON_A_STICK` 的玩家时返回玩家，否则走 `super`。
- `Mob.requiresCustomPersistence()` 返回 `isPassenger()`；骑乘状态的持久化/消失规则保留原版。
- 坐骑不使用原生 Brain 时（鸡、马、蜘蛛、炽足兽、劫掠兽等），Goal Flag 被禁用的坐骑自身 Goal 不运行；骑手的 AI 通过 2.1 的导航/移动委托驱动坐骑。
- 坐骑使用原生 Brain 时（`Camel`/`CamelHusk`、`ZombieNautilus`），`customServerAiStep` 会继续 tick Brain；即使 Mob 骑手控制移动，坐骑自身的 Brain 行为仍可能运行并与骑手争用导航（MC-264700）。`ZombieNautilus` 的 Brain 目标选择也不参考骑手（MC-302857）。

### 2.2 移动速度来源

- 普通 `MoveControl` 使用**坐骑自身**的 `MOVEMENT_SPEED` 计算移动；`getRiddenSpeed(Player)` 只在玩家骑乘时使用。
- 当前 Mob 骑手控制坐骑时，实际移动使用坐骑的速度而不是骑手的速度；这使鸡骑士借用鸡的速度、而不是婴儿僵尸的速度（MC-271156、MC-159865）。本方案只在鸡骑士修复这一回归；其他组合保留坐骑速度（马的可变速度、骆驼/蜘蛛/劫掠兽/鹦鹉螺/炽足兽的自身速度）。
- 骑手/坐骑的属性数值不修改；鸡骑士的速度修复只改变移动时使用的速度来源。

### 2.3 组合生成与绑定（源码事实）

#### 2.3.1 鸡骑士（婴儿僵尸类 + `chicken`）

- `Zombie.finalizeSpawn`：`ZombieGroupData.isBaby` 且 `canSpawnJockey` 为真时，5% 概率骑上附近未被骑乘的 `Chicken`（`inflate(5.0, 3.0, 5.0)`）；否则 5% 概率创建 `Chicken`（`EntitySpawnReason.JOCKEY`）、`finalizeSpawn`、`setChickenJockey(true)`、`startRiding(chicken, false, false)` 并加入世界。
- `Husk`、`Drowned`、`ZombieVillager`、`ZombifiedPiglin` 调用 `super.finalizeSpawn`，在各自生成数据允许时适用；`Strider.spawnJockey` 给僵尸猪灵传入 `ZombieGroupData(baby, false)`，僵尸猪灵不会叠加鸡骑士。
- `Chicken.isChickenJockey`（NBT `IsChickenJockey`）：不下蛋，基础经验 10；`Chicken` 是 Animal。
- 原版中骑手控制鸡的移动；鸡的 GoalSelector 被 `updateControlFlags` 禁用。鸡骑士的移动速度使用鸡的速度（MC-271156）。

#### 2.3.2 僵尸马骑兵（`zombie` + `zombie_horse`）

- `ZombieHorse.finalizeSpawn`：仅 `NATURAL` 时创建 `Zombie`（创建原因为 `JOCKEY`），`finalizeSpawn` 使用坐骑的生成原因，主手设置铁长矛，`zombie.startRiding(this, false, false)`。
- `ZombieHorse` 是 `AbstractHorse`/Animal；自然生成出现在主世界部分生物群系的怪物生成表中；`isMobControlled` 以第一个乘客是 Mob 判断。
- 僵尸马骑兵由僵尸骑手控制移动；`ZombieHorse` 的 Goal Flag 被禁用。原版无已确认的 AI 缺陷；本方案不改变其移动/攻击/速度。

#### 2.3.3 蜘蛛骑士（`skeleton` + `spider`）

- `Spider.finalizeSpawn`：`random.nextInt(100) == 0`（1%）时创建普通 `Skeleton`（`JOCKEY`），`snapTo`，用蜘蛛的生成原因 `finalizeSpawn`，然后 `skeleton.startRiding(this, false, false)`。
- `CaveSpider.finalizeSpawn` 直接返回，不生成蜘蛛骑士。
- 原版 Java 中骨架骑手的 AI 通过共享导航控制蜘蛛移动；蜘蛛的 Goal Flag 被禁用，`SpiderAttackGoal.canUse` 还要求 `!mob.isVehicle()`，`LeapAtTargetGoal` 等也被停用。因此蜘蛛失去近战/扑击，只剩运输作用（MC-236303、MC-305575）。蜘蛛的亮度目标规则、困难随机药水与骷髅的弓/装备规则仍在原版目标/生成路径中。

#### 2.3.4 骷髅陷阱骑兵（`skeleton` + `skeleton_horse`）

- `ServerLevel.tickThunder` 以原版条件创建 `SkeletonHorse`（`EVENT`、`setTrap(true)`、`setAge(0)`）；`SkeletonHorse.isTrap` 为真时添加优先级 1 的 `SkeletonTrapGoal`；`trapTime >= 18000` 时 `discard()`。
- `SkeletonTrapGoal` 触发时生成视觉落雷；在触发马上生成 `Skeleton` 并骑乘，再生成 3 匹 `SkeletonHorse` 各带一个 `Skeleton`；骨架使用 `TRIGGERED`、`invulnerableTime = 60`、持久化、头盔为空给铁头盔、主手/头盔按 `MOB_SPAWN_EQUIPMENT` 附魔。
- 原版中骨架骑手控制骷髅马移动（共享导航）；骷髅马自身的 Goal Flag 被禁用。没有已确认到需要修复的 AI 缺陷；本方案保持原版。
- 历史上的 MC-259778（给陷阱马备鞍后无法移动）已在 23w13a 修复，1.21.11 不存在该缺陷。

#### 2.3.5 骆驼尸壳商队（`husk` + `camel_husk` + `parched`）

- `Husk.finalizeSpawn`：`HuskGroupData` 且 `triedToSpawnCamelHusk` 为假、生成原因为 `NATURAL` 时，检查 `CAMEL_HUSK` 生成空间碰撞；通过后以 10% 概率给尸壳主手设置铁长矛，创建 `CamelHusk`（`NATURAL`）并让尸壳 `startRiding(camelhusk, true, true)`，再创建 `Parched`（`NATURAL`）作为第二乘客 `parched.startRiding(camelhusk, false, false)`。
- `CamelHusk` 是 `Camel`/Animal；前座乘客（尸壳，若离开则为干枯者）控制移动；`Camel` 使用原生 Brain（`CamelAi`）。`Camel.customServerAiStep` 无论乘客是谁都会 `brain.tick`，因此 Mob 骑手控制时骆驼自身的游走/跟随/移动行为仍可能运行并干扰骑手导航（MC-264700）；移动缓慢（MC-262614）与此共同出现。
- 干枯者是骷髅变种（弓），作为第二乘客不控制骆驼；其弓/视线保留原版。
- 骆驼尸壳的 `isMobControlled`、`canBeLeashed`、不能繁殖、`chargeSpeedModifier = 4.0` 等保留。

#### 2.3.6 僵尸鹦鹉螺骑兵（`drowned` + `zombie_nautilus`）

- `Drowned.finalizeSpawn`：生成原因为 `NATURAL` 或 `STRUCTURE`、主手三叉戟、`nextFloat() < 0.5F`、非婴儿且生物群系不是 `MORE_FREQUENT_DROWNED_SPAWNS` 时，创建 `ZombieNautilus`（`JOCKEY`）；`STRUCTURE` 时给鹦鹉螺持久化；`snapTo`、用溺尸的生成原因 `finalizeSpawn`，然后 `drowned.startRiding(zombieNautilus, false, false)`。
- `ZombieNautilus` 是 `AbstractNautilus`；使用原生 Brain（`ZombieNautilusAi`）。`AbstractNautilus.getControllingPassenger` 在已备鞍且第一个乘客是玩家时返回玩家，否则走 `super`（Mob 乘客可控制）。`ZombieNautilusAi` 在骑乘期间仍会 tick；其 `StartAttacking`/`NautilusAi::findNearestValidAttackTarget` 使用自身的 `ANGRY_AT`/随机目标，不参考骑手的目标，导致被敌对骑手（溺尸）骑乘时仍表现为中立、直到自身被激怒或命中才冲刺（MC-302857、MC-302974）。
- 原版 Wiki 说明僵尸鹦鹉螺被敌对骑手控制时由骑手控制移动，且它可以在被骑乘时自行冲刺并临时接管骑手移动；本方案保留冲刺和临时接管，只修复目标上下文与非冲刺 AI 干扰。
- 僵尸鹦鹉螺的 `isMobControlled`、`canBeLeashed`（被敌对骑手骑乘时不可拴）等保留。

#### 2.3.7 袭击中的劫掠兽骑手（`ravager` + 掠夺者/唤魔者/卫道士）

- `Raid.spawnGroup`：波次 `i = groupsSpawned + 1`，每生成一只 `RAVAGER`：`i == getNumGroups(Difficulty.NORMAL)`（5）时每只配 `Pillager`；`i >= getNumGroups(Difficulty.HARD)`（7）时该波第一只配 `Evoker`（`k == 0`）、其余配 `Vindicator`；骑手与原版 `joinRaid` 一同加入，`snapTo(pos)` 后 `startRiding(ravager, false, false)`。
- `Ravager.updateControlFlags` 的 `RAIDERS` 例外保证骑乘时劫掠兽自己的 Goal 仍运行；但骑手自己的 Goal 也通过共享导航驱动/停止劫掠兽（`Mob.getNavigation()` 委托），因此掠夺者装填弩、唤魔者施法、卫道士近战移动会停下或拖慢劫掠兽冲锋（MC-159073）。
- 原版 `RandomStrollGoal`、`PathfindToRaidGoal` 与 `StrollThroughVillageGoal` 另有 `hasControllingPassenger()` 检查，即使 Flag 已启用也会在有骑手时拒绝启动；坐骑拥有移动权时组合层必须让这些检查对活跃的劫掠兽骑手组合放行，否则创造模式等无战斗目标场景会原地不动。该放行不改变真实控制乘客、上车/下车或 Flag 规则。
- `Raid.getLeader(wave)`、波次、队长与旗帜关系不变；劫掠兽与骑手各自保留目标选择。
- 袭击编队把劫掠兽骑手组合计为一个单位：由组合控制层确认的移动所有者占一个编队槽，骑手不另占槽、不参与独立导航；共享穿村路点和 Boids 队形只作用于移动所有者，骑手的攻击/施法/装填/视线继续按自己的档案运行。目标不合并、不传播。

#### 2.3.8 猪灵骑疣猪兽（`piglin` + `hoglin`）

- `PiglinAi`：`RIDE` 活动（优先级 10）使用 `Mount.create(0.8F)`、`DismountOrSkipMounting.create(8, PiglinAi::wantsToStopRiding)`，记忆为 `RIDE_TARGET`。
- `babySometimesRideBabyHoglin`：仅幼年猪灵，按 `RIDE_START_INTERVAL`（10–40 秒）采样，把 `RIDE_TARGET` 设为 `NEAREST_VISIBLE_BABY_HOGLIN`，有效期 `RIDE_DURATION`（10–30 秒）。
- `Mount`：未骑乘且距离 `RIDE_TARGET` 1 格内时 `startRiding`，否则前往；`Piglin.startRiding` 在幼年猪灵、目标为 `HOGLIN` 时取顶层乘客（最多 3 层）。
- `PiglinBrute` 没有 `RIDE` 活动；猪灵与疣猪兽都是原生 Brain 生物。没有已确认到需要修复的 AI 缺陷；本方案保持原版。

#### 2.3.9 炽足兽骑手（`strider` + `zombified_piglin` / 幼年 `strider`）

- `Strider.finalizeSpawn`（非幼年）：1/30 概率创建 `ZombifiedPiglin`（`JOCKEY`），`spawnJockey` 使用 `ZombieGroupData(getSpawnAsBabyOdds, false)`（禁止鸡骑士），主手设置 `WARPED_FUNGUS_ON_A_STICK`，坐骑设置鞍并必掉鞍；否则 1/10 概率创建幼年 `Strider`（`JOCKEY`、`setAge(-24000)`）作为骑手。
- `spawnJockey`：骑手 `snapTo`、`finalizeSpawn(..., JOCKEY, ...)`、`startRiding(this, true, false)`。
- `Strider` 是 Animal；`getControllingPassenger` 仅在已备鞍且第一个乘客是持有 `WARPED_FUNGUS_ON_A_STICK` 的玩家时返回玩家，否则走 `super`（Mob 乘客按 `canControlVehicle` 判断）；`isMobControlled` 以第一个乘客是 Mob 判断。
- 骑手控制移动；原版 MC-178450 的“不跟随菌钓竿”为 WAI，保持原版；没有需要修复的 AI 缺陷。

### 2.4 非骑乘的关联关系

- 唤魔者与恼鬼是 owner/召唤关系，不是骑乘组合；见 [唤魔者](../overworld/evoker.md)、[恼鬼](../overworld/vex.md)。
- 袭击中的波次队长、旗帜继承与角色层见 [袭击](../events/raid.md)；试炼刷怪笼成员见 [试炼刷怪笼](../events/trial-spawner.md)。
- 多部位 Boss（凋灵、末影龙）不在组合范围：凋灵按 D-31、末影龙按 D-30 采用原版构件编排并已实现（默认关闭），见 [凋灵](../boss/wither.md)、[末影龙](../boss/ender-dragon.md)与[Boss 实现记录](../../implementation/boss.md)；不按骑乘组合处理。
- 上述关系不构成“组合实体”，不能据此合并目标、队伍或控制权。

## 3. 组合 AI 修复内容

### 3.1 组合策略表

| 组合 | 移动所有者 | 速度来源 | 坐骑攻击 | 骑手/其他乘客 | 本次修复 |
| --- | --- | --- | --- | --- | --- |
| 鸡骑士 | 骑手（婴儿僵尸类） | **骑手** `MOVEMENT_SPEED` | 鸡无常驻攻击 AI（保持原版被动） | 骑手攻击/装备/使用物品；鸡的蛋/经验行为保留 | 速度来源修复（MC-271156/MC-159865） |
| 僵尸马骑兵 | 骑手（僵尸） | 僵尸马自身速度 | 僵尸马被动（保持原版） | 僵尸长矛/近战；骑手控制移动 | 无 |
| 蜘蛛骑士 | **蜘蛛** | 蜘蛛自身速度 | 蜘蛛近战、扑击（恢复） | 骷髅只射击/瞄准/物品，不移动 | 恢复蜘蛛攻击与移动权（MC-236303/MC-305575） |
| 骷髅陷阱骑兵 | 骑手（骷髅） | 骷髅马自身速度 | 骷髅马被动（保持原版） | 骷髅弓、装备、附魔；骑手控制移动 | 无 |
| 骆驼尸壳商队 | **前座骑手**（尸壳；其后为干枯者） | 骆驼尸壳自身速度 | 骆驼尸壳被动（保持原版） | 前座尸壳长矛/近战；第二乘客干枯者只射箭/瞄准；均不操纵移动 | 抑制骆驼自身 Brain 竞争（MC-264700/MC-262614） |
| 僵尸鹦鹉螺骑兵 | 骑手（溺尸）常态移动；**冲刺期间由鹦鹉螺临时接管** | 僵尸鹦鹉螺自身速度 | 鹦鹉螺冲刺（保留），目标使用骑手当前目标 | 溺尸三叉戟/近战；骑手控制常态移动 | 骑手有目标时允许冲刺；抑制非冲刺自身移动（MC-302857） |
| 劫掠兽骑手 | **劫掠兽** | 劫掠兽自身速度 | 劫掠兽近战/咆哮/眩晕/踩踏 | 掠夺者/唤魔者/卫道士只攻击/施法/装填/视线，不移动 | 抑制骑手移动（MC-159073） |
| 猪灵骑疣猪兽 | 原版（原生 Brain） | 原版 | 原版 | 原版 | 无 |
| 炽足兽骑手 | 骑手（僵尸猪灵/幼年炽足兽） | 炽足兽自身速度 | 炽足兽被动 | 原版 | 无 |

### 3.2 通用修复规则

#### 3.2.1 单一移动所有者

- 每个组合在任何时刻只有一个移动所有者；非所有者的**移动输出**被吸收（其 `PathNavigation` / `MoveControl` 调用不再作用于坐骑），但攻击、施法、装填、视线、装备与物品使用继续运行。
- 骑手拥有移动权时：沿用原版 `Mob.getNavigation()` / `Mob.getMoveControl()` 对坐骑的委托，由骑手 AI 驱动坐骑；不额外接管。
- 坐骑拥有移动权时：坐骑自己的移动/攻击 Goal（或原生 Brain 的对应行为）保持运行，骑手的移动输出被吸收；不把骑手目标写给坐骑。
- 移动所有者的切换只发生在原版状态变化（上/下车、前座乘客离开、骑手死亡、骆驼尸壳前座换人、冲刺开始/结束）；切换时清理非所有者的移动意图，不改变目标。
- 组合修复不运行普通 Brain 档案；普通档案仍在骑乘状态释放。组合修复只重新分配原版已有的移动/攻击输出，不是第二套行为调度器。
- Boids/安全移动若作用于组合，只作用于当前移动所有者；不能同时给坐骑和骑手叠加转向力，也不能借组合把骑手目标传给坐骑。Boids 不能单独把组合推入无可返回区域。

#### 3.2.2 骑手只攻击（非移动所有者）

- 适用：蜘蛛骑士的骷髅；劫掠兽骑手的掠夺者/唤魔者/卫道士；骆驼尸壳的第二乘客干枯者。
- 骑手的原版攻击/施法 Goal 保留（弩装填/发射、弓蓄力/发射、法术施放、近战命中、装备与药水使用）；仅其导航/移动控制输出不作用于坐骑。
- 骑手不再因为“想保持距离/停下施法/装填”而停止或拖慢坐骑；也不改变骑手自己的攻击间隔、伤害、弹道或装填时间。
- 骑手的视线、头部朝向与瞄准保留；需要移动的 Tactic/追击不提交给坐骑。

#### 3.2.3 坐骑拥有移动权

- **蜘蛛骑士**：组合上下文允许蜘蛛自己的 Goal 生效（包括 `SpiderAttackGoal` 与 `LeapAtTargetGoal`），不再因 `SpiderAttackGoal.canUse` 的 `!isVehicle()` 或 `updateControlFlags` 被停用；骷髅骑手的移动输出被吸收。蜘蛛的目标选择、亮度规则、随机药水、洞穴蜘蛛毒按原版保留。
- **劫掠兽骑手**：保留 `Ravager.updateControlFlags` 的 `RAIDERS` 例外；劫掠兽自己的 Goal 继续运行。骑手移动输出被吸收，修复掠夺者装填时劫掠兽停止追击的问题（MC-159073）。
- **骆驼尸壳商队**：移动归前座骑手（继续使用原版共享导航委托）；骆驼的自身 Brain 在非玩家骑手控制时只保留原版的被动行为/交互，不执行 `CamelAi` 的游走、跟随、随机坐下等移动/目标行为；干枯者不移动。前座骑手离开后，若干枯者成为控制乘客，则移动权交给干枯者。
- **僵尸鹦鹉螺骑兵**：常态移动归溺尸；鹦鹉螺的 Brain 只保留冲刺攻击及其必要冷却/目标用途，抑制 `ZombieNautilusAi` 的游走/跟随/非冲刺移动与自身目标选择。冲刺开始时按原版由鹦鹉螺临时接管移动，冲刺结束后交还溺尸；不改变冲刺的伤害、速度、冷却或音效。

#### 3.2.4 速度来源

- **仅鸡骑士**：鸡的移动使用骑手当前的 `MOVEMENT_SPEED`（包含婴儿僵尸的速度修饰符）作为速度来源，修复 MC-271156/MC-159865；不修改鸡或骑手的属性。
- 其他组合保留坐骑速度（僵尸马/骷髅马的可变速度、骆驼、蜘蛛、劫掠兽、僵尸鹦鹉螺、炽足兽）；不以骑手速度替换。
- 速度来源的切换只影响移动输出；不改变伤害、攻击间隔、击退抗性、跳跃、鞍/装备或移动速度属性。

#### 3.2.5 目标上下文

- 每个实体仍只用自己的 `targetSelector` / 原生 Brain 目标选择；组合修复不调用 `setTarget` 新增目标、不传播目标、不把骑手目标写给坐骑，也不把坐骑目标写给骑手。
- **僵尸鹦鹉螺骑兵**是唯一例外：被敌对骑手骑乘且骑手已有合法目标时，鹦鹉螺的冲刺攻击使用骑手当前目标作为上下文（只读）；不写入 `ATTACK_TARGET`/`ANGRY_AT`，不改变骑手目标，不向其他实体传播。骑手没有目标时不冲刺。
- 目标变化、失效、死亡时，组合修复随原版目标更新或释放；不保留过期目标；不通过组合上下文恢复任何被原版清掉的目标。

#### 3.2.6 生命周期、激活与回退

- 组合修复由原版状态激活：`isPassenger()` / `isVehicle()` / `getControllingPassenger()` / `getFirstPassenger()` / `getControlledVehicle()`；不使用隐藏标记或 NBT。
- 只在服务端运行；上/下车、乘客顺序变化、骑手死亡、坐骑死亡/移除、换维度、区块卸载、配置关闭或异常时清理组合上下文，恢复双方原版 AI 与移动输出。
- 组合修复不持久化、不跨维度、不写 NBT、不做客户端同步。
- 同一实体不得同时运行普通 Brain 档案与组合修复；骑乘状态由组合修复独占，普通档案按 [怪物 AI 架构](../../architecture/mob-ai.md) 释放。
- 组合修复按组合档案启用，可单独关闭；关闭后回到原版行为。

### 3.3 各组合修复细节

#### 3.3.1 蜘蛛骑士（移动权归蜘蛛）

- 激活：蜘蛛 + 第一乘客为骷髅（原版蜘蛛骑士）。本方案只处理原版 `Spider.finalizeSpawn` 产生的蜘蛛骑士；命令/整合包的自定义组合不启用（见 1.2）。
- 处理：吸收骷髅骑手的导航/移动输出，保留其弓、瞄准、物品与装备；允许蜘蛛的 `SpiderAttackGoal`、`LeapAtTargetGoal` 与 `SpiderTargetGoal` 按原版运行；蜘蛛的亮度规则与困难随机药水保留。
- 问题追踪把“蜘蛛被骑乘后失去近战”标为 Won't Fix（MC-236303）；本方案按 1.13.2 与 Bedrock 的“蜘蛛/骷髅同时攻击”意图恢复蜘蛛攻击与移动权，数值与原版一致。
- 交接：骷髅死亡/下车后，蜘蛛恢复普通原版行为；蜘蛛死亡后，骷髅恢复自身 AI。
- 验收：蜘蛛仍可近战/扑击并命中，骷髅仍可射击/装填；蜘蛛在明亮环境仍按原版不选目标/清目标；不改变双方属性/掉落/生成。

#### 3.3.2 劫掠兽骑手（移动权归劫掠兽）

- 激活：劫掠兽 + 第一乘客为掠夺者/唤魔者/卫道士（原版 `Raid.spawnGroup` 配置）。
- 处理：吸收骑手的导航/移动输出；骑手仍装填/发射弩、施放法术、近战命中、瞄准；保留劫掠兽自己的 `MeleeAttackGoal`、咆哮/眩晕/踩踏与 `updateControlFlags` 的 RAIDERS 例外。
- 交接：骑手死亡/下车后劫掠兽继续自己的 AI；劫掠兽死亡后骑手恢复自身 AI。
- 验收：掠夺者装填弩时劫掠兽不再停下/减速（MC-159073）；唤魔者施法不停止劫掠兽移动；卫道士近战不拖动劫掠兽；骑手攻击节奏/伤害不变。

#### 3.3.3 骆驼尸壳商队（移动权归前座骑手）

- 激活：骆驼尸壳 + 第一乘客为尸壳（原版商队）；第二乘客为干枯者。
- 处理：保留前座骑手的导航/移动输出（原版委托）；抑制骆驼尸壳 Brain 的游走/跟随/随机坐下等移动/目标行为；吸收第二乘客干枯者的移动输出，保留其弓/瞄准/物品。
- 交接：前座尸壳离开/死亡后，若干枯者成为控制乘客，移动权交给干枯者；干枯者也离开后骆驼恢复被动原版 AI；骆驼自身 Brain 在无 Mob 控制时恢复。
- 验收：骆驼尸壳不再执行自身跟随/游走（MC-264700），移动速度与无人干扰的原版骆驼一致（MC-262614）；干枯者仍能射击；前座/第二乘客/控制权切换按原版。

#### 3.3.4 僵尸鹦鹉螺骑兵（冲刺目标来自骑手）

- 激活：僵尸鹦鹉螺 + 控制乘客为敌对 Mob（原版为溺尸），且骑手有合法目标。
- 处理：常态移动归骑手；抑制僵尸鹦鹉螺 Brain 的非冲刺移动与自身目标选择；保留 `ChargeAttack` 的冲刺参数/音效/冷却/伤害；冲刺目标读取骑手当前目标（只读，不写记忆）；冲刺期间由鹦鹉螺临时接管移动。
- 问题追踪对 MC-302857 给出 Works As Intended；本方案按 1.21.11 更新说明（敌对生物骑乘时僵尸鹦鹉螺敌对）与 Wiki 的“被骑乘时可自行冲刺”意图，将其作为行为缺陷修复，并保留冲刺的原有数值。
- 交接：骑手无目标或目标失效时不冲刺；骑手下车/死亡后恢复鹦鹉螺原版 Brain 目标选择与行为。
- 验收：僵尸鹦鹉螺在敌对骑手有目标时能冲刺并命中（修复 MC-302857 的中立表现）；不写目标记忆、不调用 `setTarget`；冲刺伤害/冷却/临时接管与原版一致；骑手三叉戟/近战不变。

#### 3.3.5 鸡骑士（骑手速度来源）

- 激活：原版鸡骑士（鸡 + 婴儿僵尸类骑手）。
- 处理：移动权仍归骑手（原版委托）；鸡的自身 GoalSelector 保持原版被禁用；鸡的移动输出使用骑手 `MOVEMENT_SPEED` 作为速度来源；不改变鸡/骑手属性。
- 验收：鸡骑士移动速度与同样条件下的婴儿僵尸一致（MC-271156）；鸡的 `IsChickenJockey`、不下蛋、10 经验、生成概率保留；骑手攻击/装备/使用物品不变。

#### 3.3.6 保持原版的组合

- 僵尸马骑兵、骷髅陷阱骑兵、炽足兽骑手、猪灵骑疣猪兽：不改变移动所有者、速度来源、攻击或目标；保持原版。
- 原版的 WAI 行为保留：僵尸马骑兵水下下车（MC-303514）、炽足兽不跟随菌钓竿（MC-178450）等。

## 4. 保留项

- 所有组合的生成/绑定条件、概率、数量、装备、附魔、鞍、经验与持久化（`EntitySpawnReason.JOCKEY` / `TRIGGERED` / 原生成原因）。
- `Chicken.isChickenJockey` 的下蛋/经验；`ZombieHorse` 自然生成骑兵；`Spider` 的 1% 骷髅骑士；`SkeletonHorse` 陷阱的落雷/4 骑手/18000 tick；`Husk` 的骆驼尸壳+干枯者商队；`Drowned` 的僵尸鹦鹉螺骑兵；`Raid.spawnGroup` 的劫掠兽骑手规则。
- `Entity.canControlVehicle`、`EntityTypeTags.NON_CONTROLLING_RIDER`、`Mob.getControllingPassenger`、`Mob.updateControlFlags`、`Ravager.updateControlFlags` 的 RAIDERS 例外、`AbstractHorse`/`AbstractNautilus`/`Strider` 的控制乘客覆写。
- 所有组合的原版攻击/施法/装填/弹道/伤害/冷却/视线/装备/药水/掉落；不因组合修复改变。
- 每个实体的原版目标选择；骑手与坐骑各自的目标（僵尸鹦鹉螺冲刺只读骑手目标）。
- 原版持久化与乘骑/下车规则；组合修复不写 NBT、不跨维度。
- 所有 WAI 行为与 `Ravager.updateControlFlags` 的 RAIDERS 例外。

## 5. 禁止项

- 不把组合合并成单个 Agent/Brain/组合档案；不共享目标、战斗角色或首领；不把一方的目标用 `setTarget` 写给另一方。袭击方案可将劫掠兽骑手组合作为一个共享移动单位计入编队，但目标、攻击和骑手移动输出仍分开处理。
- 不写 `ATTACK_TARGET`/`ANGRY_AT` 等目标记忆；不新增目标选择/传播；不让骑手目标成为坐骑的持久目标；唯一例外是僵尸鹦鹉螺冲刺只读骑手已有目标。
- 不修改 `getControllingPassenger`、`canControlVehicle`、`NON_CONTROLLING_RIDER` 标签或原版控制边界的判定；组合修复通过吸收/恢复移动输出实现，不改变实体类型/标签。
- 不修改属性、移动速度属性、伤害、攻击间隔/距离、冷却、掉落、装备、药水、生成、事件进度与存档；鸡骑士速度修复只改变有效速度来源；僵尸鹦鹉螺冲刺的伤害/冷却/速度不变。
- 不删除原版攻击/施法/装填/咆哮/眩晕/踩踏/冲刺等机制；不允许以“组合修复”为名禁用其攻击或换用近似伤害公式。
- 不给非敌对坐骑（鸡、马、骆驼、鹦鹉螺、炽足兽）新增 Brain/Profile 或新能力；不改其驯服、繁殖、鞍、拴绳、骑乘/交互规则。
- 不新增/替换 `startRiding`、不强制组合生成、不修改组合概率/数量/装备/附魔/鞍/经验/持久化；组合修复不修改 `Raid.spawnGroup` 的骑手规则、波次、队长或旗帜继承（幻术师袭击追加见袭击文档）。
- 不把组合修复扩展到命令/整合包的自定义组合；不修改 `SkeletonTrapGoal`/`ServerLevel.tickThunder` 的触发；不修改 `Husk`/`Drowned`/`Strider`/`ZombieHorse` 的骑手生成逻辑。
- 不写 NBT、不跨维度持久化组合上下文、不创建隐藏标记、不做客户端同步。
- 不在骑乘/被骑乘/载客状态下运行普通 Brain 档案；不让普通档案与组合修复同时控制同一实体；组合修复关闭后回到原版行为。

## 6. 机制驱动清单

| 修复/机制 | 原版实现 | 组合处理 | 验收 |
| --- | --- | --- | --- |
| 移动权委托 | `Mob.getNavigation()/getMoveControl()` 返回 `getControlledVehicle()` 的导航/移动控制 | 保留移动所有者的委托；吸收非所有者的移动输出 | 只有所有者移动坐骑；骑手攻击仍可运行 |
| 蜘蛛骑手移动 | `Mob.updateControlFlags` 禁用坐骑 Goal；`SpiderAttackGoal.canUse` 的 `!isVehicle()`；骷髅共享导航 | 允许蜘蛛自己的 Goal/攻击；吸收骷髅移动输出 | 蜘蛛近战/扑击与骷髅射击同时工作（MC-236303） |
| 劫掠兽骑手 | `Ravager.updateControlFlags` 保留 RAIDER 例外；骑手共享导航 | 吸收骑手移动输出；保留劫掠兽 Goal | 装填/施法/近战不停止劫掠兽冲锋（MC-159073） |
| 骆驼尸壳 Brain | `Camel.customServerAiStep` 无 Mob 控制判断地 tick Brain | Mob 控制期间抑制 `CamelAi` 的移动/目标行为 | 不游走/跟随，车体按骑手导航移动（MC-264700/MC-262614） |
| 僵尸鹦鹉螺冲刺 | `ZombieNautilusAi` 的 `ChargeAttack`/目标选择 | 抑制非冲刺自身移动/目标；冲刺读取骑手已有目标；冲刺临时接管移动 | 敌对骑手有目标时可冲刺（MC-302857）；不写记忆 |
| 鸡骑士速度 | `MoveControl` 使用坐骑 `MOVEMENT_SPEED` | 仅鸡骑士改用骑手 `MOVEMENT_SPEED` | 与婴儿僵尸速度一致（MC-271156/MC-159865） |
| 原版生成/装备 | 各 `finalizeSpawn` / `Raid.spawnGroup` / `SkeletonTrapGoal` | 不改 | 生成/装备/披挂/持久化与源码一致 |
| 攻击/施法/装填 | 各原版 Goal/驱动 | 保留，不改数值 | 伤害/间隔/弹道/音效/冷却不变 |
| 目标选择 | `targetSelector` / 原生 Brain | 保留；仅鹦鹉螺冲刺只读骑手目标 | 不新增目标/传播；不覆盖目标选择器结果 |
| WAI 行为 | 水下下车、菌钓竿不跟随等 | 不改 | 与源码/原版一致 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 鸡骑士速度来源 | 骑手当前 `MOVEMENT_SPEED` | 不修改属性；仅鸡骑士 |
| 其他组合速度来源 | 坐骑自身 `MOVEMENT_SPEED` | 保留坐骑速度 |
| 蜘蛛骑士移动所有者 | 蜘蛛 | 骷髅只攻击 |
| 劫掠兽骑手移动所有者 | 劫掠兽 | 骑手只攻击/施法/装填 |
| 骆驼尸壳移动所有者 | 前座骑手（尸壳→干枯者） | 骆驼 Brain 在 Mob 控制期间不移动 |
| 僵尸鹦鹉螺移动所有者 | 溺尸（冲刺期间鹦鹉螺临时接管） | 冲刺目标读取骑手当前目标 |
| 目标来源 | 各自原版目标；仅鹦鹉螺冲刺读取骑手目标 | 不写目标记忆 |
| 组合修复范围 | 本文件列出的原版组合 | 自定义组合不启用 |

## 8. 验收

- **通用**：每个组合只有一个移动所有者；非所有者不产生坐骑移动；所有者的移动/攻击与原版一致；目标选择器不被覆盖；不出现 `setTarget` 新增/传播目标；不写目标记忆；属性/伤害/冷却/掉落/装备/生成/事件不变；释放/异常/换维度无残留。
- **鸡骑士**：速度与同条件婴儿僵尸一致；原版 5%/5% 生成、`IsChickenJockey`、不下蛋、10 经验、装备与骑手攻击保留。
- **蜘蛛骑士**：蜘蛛可近战/扑击并命中；骷髅可射击/装填/瞄准；蜘蛛明亮时仍按原版不选目标/清目标；蜘蛛/骷髅目标各自独立；不出现额外目标/警报。
- **劫掠兽骑手**：掠夺者装填弩、唤魔者施法、卫道士近战时劫掠兽仍继续冲锋/追击（MC-159073）；`RAIDERS` 例外保留；骑手攻击/施法/装填时间与伤害不变；袭击波次/队长/旗帜不变。
- **骆驼尸壳商队**：骆驼尸壳不执行自身跟随/游走/随机坐下（MC-264700）；由前座骑手导航移动，速度与正常骆驼一致（MC-262614）；干枯者仍射箭；前座/第二乘客切换与控制权按原版；骆驼尸壳被动、不可繁殖、拴绳规则不变。
- **僵尸鹦鹉螺骑兵**：敌对骑手有目标时鹦鹉螺可冲刺（MC-302857）；冲刺伤害/冷却/临时移动接管与原版一致；不写 Brain 目标记忆、不调用 `setTarget`；骑手下车/死亡后恢复鹦鹉螺自身目标选择；骑手三叉戟/近战不变。
- **僵尸马骑兵/骷髅陷阱/炽足兽骑手/猪灵骑疣猪兽**：行为与同场景原版一致；WAI 行为保留。
- **组合释放**：骑手/坐骑死亡、下车、换维度、区块卸载、配置关闭或异常后，双方恢复原版 AI/移动，无旧宿主、旧移动吸收或旧目标上下文残留。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.zombie.Zombie`、`Husk`、`Drowned`、`net.minecraft.world.entity.animal.equine.ZombieHorse`、`SkeletonHorse`、`SkeletonTrapGoal`、`net.minecraft.world.entity.animal.nautilus.ZombieNautilus`、`AbstractNautilus`、`ZombieNautilusAi`、`NautilusAi`、`net.minecraft.world.entity.animal.camel.CamelHusk`、`Camel`、`CamelAi`、`net.minecraft.world.entity.monster.Strider`、`net.minecraft.world.entity.monster.spider.Spider`、`CaveSpider`、`net.minecraft.world.entity.monster.skeleton.Skeleton`、`Parched`、`net.minecraft.world.entity.monster.Ravager`、`net.minecraft.world.entity.raid.Raid`、`net.minecraft.world.entity.monster.piglin.Piglin`、`PiglinAi`、`net.minecraft.world.entity.monster.hoglin.Hoglin`、`net.minecraft.world.entity.ai.behavior.Mount`、`Entity`、`Mob`、`LivingEntity`、`net.minecraft.world.entity.animal.chicken.Chicken`、`AbstractHorse`、`ServerLevel`。
- Wiki（交叉核对，行为以源码为准）：[Chicken Jockey](https://minecraft.wiki/w/Chicken_Jockey)、[Spider Jockey](https://minecraft.wiki/w/Spider_Jockey)、[Skeleton Horseman](https://minecraft.wiki/w/Skeleton_Horseman)、[Zombie Horse](https://minecraft.wiki/w/Zombie_Horse)、[Camel Husk](https://minecraft.wiki/w/Camel_Husk)、[Zombie Nautilus](https://minecraft.wiki/w/Zombie_Nautilus)、[Ravager](https://minecraft.wiki/w/Ravager)、[Piglin](https://minecraft.wiki/w/Piglin)、[Hoglin](https://minecraft.wiki/w/Hoglin)、[Strider](https://minecraft.wiki/w/Strider)、[Raid](https://minecraft.wiki/w/Raid)、[Java Edition 1.21.11](https://minecraft.wiki/w/Java_Edition_1.21.11)、[Mounts of Mayhem](https://minecraft.wiki/w/Mounts_of_Mayhem)。
- 问题追踪（用于核对症状与意图，不直接决定实现）：[MC-305575](https://bugs.mojang.com/browse/MC-305575)、[MC-262182](https://bugs.mojang.com/browse/MC-262182)、[MC-236303](https://bugs.mojang.com/browse/MC-236303)、[MC-159073](https://bugs.mojang.com/browse/MC-159073)、[MC-262614](https://bugs.mojang.com/browse/MC-262614)、[MC-264700](https://bugs.mojang.com/browse/MC-264700)、[MC-302857](https://bugs.mojang.com/browse/MC-302857)、[MC-302974](https://bugs.mojang.com/browse/MC-302974)、[MC-271156](https://bugs.mojang.com/browse/MC-271156)、[MC-159865](https://bugs.mojang.com/browse/MC-159865)、[MC-259778](https://bugs.mojang.com/browse/MC-259778)、[MC-303514](https://bugs.mojang.com/browse/MC-303514)、[MC-178450](https://bugs.mojang.com/browse/MC-178450)。
