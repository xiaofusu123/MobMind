# 末影人优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `ender_man`（末影人） |
| 维度 | 末地（归类）；主世界、下界、末地均可自然生成 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md) |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

末影人是**中立/愤怒、注视冻结、传送、搬放方块、白天清目标、水敏感**的特殊单位，大量行为由实体回调与目标选择器共同维护。**本方案只在目标存在且不处于注视冻结时优化战斗接近与站位：Brain 负责接近/绕障；`EndermanMeleeDriver` 保留原版近战；传送、搬放、注视冻结、白天清目标、水敏感与目标选择保持原版。**

- Brain 负责战斗接近、绕障与站位；不改寻路代价、移动速度、攻击伤害或攻击速度。
- `EndermanMeleeDriver` 等价保留 7 点近战伤害、攻击间隔与 `MeleeAttackGoal(this, 1.0, false)` 的接近/攻击语义。
- 注视冻结交给原版 `EndermanFreezeWhenLookedAt`：目标为玩家、距离 16 格内且被注视时释放 Brain，由原版停止导航并注视目标。
- 传送（目标选择、受击、白天清目标）、搬放方块、`setTarget` 的愤怒/速度修饰符、水系寻路代价 -1 与受水伤害保持原版。
- 不新增目标、警报或目标传播；不把中立个体变敌对；不分配角色、队伍、共享目标；不使用 Boids/Retreat。

## 2. 原版机制与约束（源码核对）

### 2.1 实体与目标状态

- `EnderMan extends Monster implements NeutralMob`；属性：`MAX_HEALTH 40`、`MOVEMENT_SPEED 0.3`、`ATTACK_DAMAGE 7`、`FOLLOW_RANGE 64`、`STEP_HEIGHT 1.0`；水系寻路代价为 -1；`isSensitiveToWater()` 返回 true。
- `setTarget`：目标为 null 时清 `targetChangeTime`、`DATA_CREEPY`、`DATA_STARED_AT` 并移除速度修饰符 `attacking`；目标非空时写入 `targetChangeTime = tickCount`、`DATA_CREEPY = true`，并添加 `attacking` 临时修饰符（`ADD_VALUE`，+0.15）；最后调用 `super.setTarget`。
- 持久愤怒时长使用 `TimeUtil.rangeOfSeconds(20, 39)`（20–39 秒）；服务端 `aiStep` 调用 `updatePersistentAnger`；`HurtByTargetGoal` 在 `UNIVERSAL_ANGER` 开启时不会因玩家伤害而启用。
- `isBeingStaredBy`：玩家未戴伪装物品、`isLookingAtMe(player, 0.025, true, false, eyeY)` 通过，且 NeoForge `CommonHooks.shouldSuppressEnderManAnger` 未抑制。

### 2.2 Goal 与目标选择

`registerGoals`：

- goal 0 `FloatGoal`；
- goal 1 `EndermanFreezeWhenLookedAt`（Flag JUMP、MOVE）；
- goal 2 `MeleeAttackGoal(this, 1.0, false)`；
- goal 7 `WaterAvoidingRandomStrollGoal(this, 1.0, 0.0F)`；
- goal 8 `LookAtPlayerGoal(Player, 8.0F)`、`RandomLookAroundGoal`；
- goal 10 `EndermanLeaveBlockGoal`、goal 11 `EndermanTakeBlockGoal`（两者都不设置 Goal Flag）；
- targetSelector：goal 1 `EndermanLookForPlayerGoal(this, this::isAngryAt)`、goal 2 `HurtByTargetGoal(this)`、goal 3 `NearestAttackableTargetGoal<Endermite>(true, false)`、goal 4 `ResetUniversalAngerTargetGoal(this, false)`。

没有门/破门 Goal；`HurtByTargetGoal` 未调用 `setAlertOthers`。

### 2.3 中立、愤怒与注视冻结

- `EndermanLookForPlayerGoal`：以被注视/已愤怒且非间接乘客为条件；`start` 设置 5 tick 的 `aggroTime`、清零 `teleportTime` 并调用 `setBeingStaredAt()`；目标仍满足条件时看向目标；被注视且距离平方 <16（4 格内）时 `teleport()`；距离平方 >256（16 格外）累计 30 tick 后 `teleportTowards(target)`。
- `EndermanFreezeWhenLookedAt`：目标为玩家、距离平方 ≤256（16 格内）且 `isBeingStaredBy` 时 `canUse`；`start` 调用 `navigation.stop()`；`tick` 看向目标；Flag 为 JUMP、MOVE。
- 目标选择器保留；本方案不替换这些规则，只在冻结条件成立时释放 Brain。

### 2.4 传送、受伤与白天清目标

- `customServerAiStep`：白天（`isBrightOutside()`）且 `tickCount >= targetChangeTime + 600`、`getLightLevelDependentMagicValue() > 0.5`、能看到天空，且随机判定通过时，`setTarget(null)` 并 `teleport()`。
- `teleport`：X/Z 各 ±32 格、Y ±32 格；从候选位置向下寻找可阻挡移动的方块，要求不是水；触发 NeoForge `EntityTeleportEvent.EnderEntity`，取消则不传送；成功后 `randomTeleport` 并播放传送音效/游戏事件。
- `teleportTowards`：目标方向 16 格外加水平 ±4、垂直 ±8 抖动，再走同一传送检查。
- `hurtServer`：非弹射物、非投掷药水的伤害中，若伤害来源实体不是 `LivingEntity` 且有 9/10 概率调用 `teleport()`；弹射物或投掷药水命中时循环尝试 `teleport()` 最多 64 次；水瓶按 `Potions.WATER` 走原版伤害。
- `isSensitiveToWater` 与 `PathType.WATER = -1` 的原版水敏感规则保留。
- 这些传送/清目标行为不在普通 Goal Flag 控制范围内；Brain 不生成、不取消、不重试传送，也不把白天清掉的目标恢复。

### 2.5 搬放方块与掉落

- `EndermanTakeBlockGoal`：无 carried block、grief 允许、随机间隔后，在 X/Z ±2、Y +0..2 找 `ENDERMAN_HOLDABLE` 方块；经 Clip 视线检查后移除并记录携带方块。
- `EndermanLeaveBlockGoal`：有 carried block、grief 允许、随机间隔后，在附近找可放置位置；要求下方非空气、非基岩、不在 `ENDERMAN_PLACE_ON_BLACKLIST`、碰撞形状完整、目标可存活且无实体占用；通过 NeoForge `onBlockPlace` 后放置并清除携带。
- 携带方块时 `requiresCustomPersistence` 为 true；`dropCustomDeathLoot` 用带 `ENDERMAN_LOOT_DROP` 附魔提供者的钻石斧生成掉落，再走原版掉落。
- 搬放方块受 gamerule/NeoForge grief 事件和放置事件控制，不被 Brain 改写；这两个 Goal 不设置 Goal Flag，Brain 接管不会停掉它们。

## 3. 优化内容

### 3.1 激活与释放

- 类型 `ender_man`，存活，非 noAI、非 `isImmobile()`，未被拴住；
- 非骑乘/被骑乘/载客（`isPassenger()` / `isVehicle()`）；
- 有合法目标（只读 `getTarget()`）；
- 不处于原版注视冻结条件（目标为玩家、距离平方 ≤256 且 `isBeingStaredBy(player)`）；
- 处于完整细节层或降级细节层，且驱动已通过机制验收。

目标消失、进入注视冻结、白天清目标、骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层或配置关闭时释放回原版。释放时保留当前目标/愤怒、传送与方块状态；不恢复被原版清掉的目标，不取消正在进行的传送/搬放。

### 3.2 战斗接近与站位

- Brain 使用原版 `PathNavigation` 接近目标、绕障与站位；保留水系寻路代价 -1 与地面移动；不新增水系穿行、桥/方块放置、传送或方块破坏。
- 不加入侧移、风筝、额外规避或攻击距离变化；不修改移动速度属性、步高或 follow range。
- 不接管无目标游走；无目标时释放，`WaterAvoidingRandomStrollGoal` 与视线 Goal 保持原版。
- 不把末影人改成普通地面寻路单位：Brain 仅负责战斗移动/站位；原版传送、方块交互与注视冻结不在 Brain 范围内。

### 3.3 近战驱动（`EndermanMeleeDriver`）

- 等价保留 `MeleeAttackGoal(this, 1.0, false)` 的接近、攻击距离与冷却语义：
  - 攻击伤害 `ATTACK_DAMAGE 7`、攻击速度/间隔按原版属性与 `MeleeAttackGoal` 规则；
  - 目标存在且可攻击时接近；到达攻击距离后调用原版 `doHurtTarget`；不增加击退、范围、伤害或攻击次数；
  - 目标失效、无法到达、死亡时停止并清理路径。
- Brain 只提交移动/站位意图；近战伤害由驱动调用原版 `doHurtTarget`，不重写伤害公式。
- 不把 `Enderman` 的中立/愤怒目标转换成攻击性目标；`setTarget` 的状态转换与速度修饰符保持原版。

### 3.4 注视冻结与传送

- 冻结条件生效时释放 Brain，由原版 `EndermanFreezeWhenLookedAt` 执行 `navigation.stop()` 与注视目标；不另写冻结驱动。
- `EndermanLookForPlayerGoal` 的使愤怒/传送条件、`HurtByTargetGoal`、`NearestAttackableTargetGoal<Endermite>`、`ResetUniversalAngerTargetGoal` 保持原版；Brain 不新增目标或传送。
- `hurtServer` 的传送尝试、`customServerAiStep` 的白天清目标/传送、`EntityTeleportEvent.EnderEntity` 取消、传送范围与落点检查保持原版。
- 白天清目标后 Brain 释放且不恢复旧目标；不覆盖 `setTarget` 的 `targetChangeTime`、`DATA_CREEPY`/`DATA_STARED_AT` 语义。

### 3.5 搬放方块与目标

- `EndermanTakeBlockGoal`/`EndermanLeaveBlockGoal` 继续运行；Brain 不改变 `ENDERMAN_HOLDABLE`、`ENDERMAN_PLACE_ON_BLACKLIST`、grief 事件、放置条件、掉落或持久化。
- 目标选择与受击规则保留：玩家（注视/愤怒）、末影螨、受击目标、愤怒重置；无 `setAlertOthers` 警报。
- 不新增目标、警报或目标传播；不把中立个体变敌对；不分配角色、队伍、侧翼或共享目标；不使用 Boids/Retreat。

### 3.6 不接管的状态

- 无目标、注视冻结、白天清目标、骑乘/被骑乘、被拴住、noAI、死亡/移除、离开细节层：释放回原版。
- 外部移动事件、方块交互事件或传送事件接管时不叠加移动；不覆盖 `customServerAiStep` 的白天清目标结果。
- 释放时保留携带方块、传送/愤怒状态与方块事件；不丢弃方块、不重复触发传送。

## 4. 保留项

- 目标选择：`EndermanLookForPlayerGoal`、`HurtByTargetGoal(this)`、`NearestAttackableTargetGoal<Endermite>`、`ResetUniversalAngerTargetGoal(this, false)`；无同类警报。
- `EndermanFreezeWhenLookedAt` 的 16 格注视冻结；`MeleeAttackGoal` 的近战；`WaterAvoidingRandomStrollGoal` 与视线 Goal。
- `setTarget` 对 `targetChangeTime`、`DATA_CREEPY`、`DATA_STARED_AT` 和 `attacking` 速度修饰符的更新；持久愤怒 20–39 秒。
- `customServerAiStep` 的白天清目标 + 传送条件；`teleport`/`teleportTowards` 的范围、落点检查与 NeoForge `EntityTeleportEvent.EnderEntity` 取消。
- `hurtServer` 的传送尝试（最多 64 次）与水瓶伤害；`isSensitiveToWater` 和水系寻路代价。
- `EndermanTakeBlockGoal`/`EndermanLeaveBlockGoal` 的选点、grief 检查、`ENDERMAN_HOLDABLE`/`ENDERMAN_PLACE_ON_BLACKLIST`、方块事件与穿透方块掉落。
- 属性、经验、NBT `carriedBlockState` 与持久愤怒字段、死亡掉落；`EndermanFreezeWhenLookedAt` 与 `MeleeAttackGoal` 在释放后恢复。

## 5. 禁止项

- 不修改属性、攻击伤害 7、攻击速度/间隔、移动速度、step height、follow range、经验或掉落。
- 不删除或替换 `EndermanFreezeWhenLookedAt`、`EndermanLookForPlayerGoal`、`EndermanTakeBlockGoal`、`EndermanLeaveBlockGoal`、`MeleeAttackGoal`；不改写 `setTarget`、`customServerAiStep`、`hurtServer`、`aiStep`。
- 不修改中立/愤怒规则、注视判定、16 格冻结、传送范围/落点/最多 64 次尝试、事件取消、白天清目标条件。
- 不修改水敏感、水系寻路代价、水瓶伤害、速度修饰符 `attacking`、持久愤怒 20–39 秒。
- 不修改搬放方块的范围、方块标签、grief 检查、放置条件、NeoForge 事件、掉落方式或持久化条件。
- 不新增目标、警报或目标传播；不把中立个体变得敌对；不创建/晋升首领；不分配角色、队伍、侧翼、共享目标；不使用 Boids/Retreat。
- 不覆盖或回填 `customServerAiStep` 清目标的结果；不在冻结条件成立时继续 Brain 移动。
- 不在 Brain 中新增传送、方块破坏/放置或旧目标恢复；不把末影人改成普通地面寻路单位。

## 6. 机制驱动清单

| 机制 | 原版实现 | 接管后处理 | 验收 |
| --- | --- | --- | --- |
| 战斗接近 | `MeleeAttackGoal(this, 1.0, false)` | Brain 接近/绕障；`EndermanMeleeDriver` 保留攻击 | 伤害 7、间隔、距离与目标规则一致 |
| 注视冻结 | `EndermanFreezeWhenLookedAt`（16 格/被注视） | 满足条件释放 Brain，原版执行 | 停导航并注视；不继续移动 |
| 传送/愤怒 | `EndermanLookForPlayerGoal`、`hurtServer`、`customServerAiStep` | 不重写；Brain 不发起/取消/恢复 | ±32 范围、事件取消、64 次尝试、愤怒 20–39 秒一致 |
| 白天清目标 | `customServerAiStep` 的随机条件 | Brain 不恢复目标；释放 | 清目标后不再移动；不覆盖新目标 |
| 搬放方块 | Take/LeaveBlockGoal（无 Flag） | 继续运行；不修改 gamerule/事件 | 选点、放置条件、掉落、持久化一致 |
| 目标选择 | `EndermanLookForPlayerGoal`/`HurtByTargetGoal`/末影螨/重置 | 保留 | 中立/愤怒/受击目标一致；无警报 |
| 无目标游走/视线 | 游走/视线 Goal | 释放回原版 | 无目标行为不变 |
| 释放 | 原版 Goal 恢复 | 清 Brain 路径；保留目标/传送/方块状态 | 无旧宿主/旧路径残留 |

## 7. 参数

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| 生命 / 速度 / 攻击 / 步高 / follow range | 40 / 0.3 / 7 / 1.0 / 64 | 不改 |
| 攻击间隔 | 原版 `MeleeAttackGoal` 与属性 | 不改 |
| 注视冻结距离 | 16 格（平方 256） | 原版；条件成立时释放 |
| 传送范围 | X/Z ±32、Y ±32；最多 64 次尝试 | 不改 |
| 白天清目标 | `targetChangeTime + 600`、亮度 >0.5、可见天空、随机门 | 不改 |
| 水系寻路代价 | -1 | 不改 |
| 角色 / 队伍 / 侧翼 / Boids / Retreat | 关闭 | 不启用 |

## 8. 验收

- 目标为玩家、16 格内且被注视时进入原版冻结：停止导航并注视；不继续 Brain 移动；停止注视后恢复战斗接近。
- 同场景对照原版：目标为玩家、16 格内且被注视时冻结；愤怒计时 20–39 秒；`attacking` 速度修饰符在设置/清除目标时出现/消失。
- 传送：±32 格、落点检查、事件取消、最多 64 次尝试、白天清目标后传送与原版一致；目标快照不会回填被 `customServerAiStep` 清掉的目标。
- 水敏感、水瓶伤害、水系寻路代价、搬放方块与 `ENDERMAN_HOLDABLE`/`ENDERMAN_PLACE_ON_BLACKLIST` 规则不变；方块事件与掉落保持不变。
- 近战造成 7 点伤害、攻击间隔与原版一致；Brain 不新增攻击范围/次数；目标选择包含玩家、末影螨、受击与愤怒重置；无同类警报。
- 不出现队伍、角色、共享目标或目标传播；不把中立个体变得敌对；释放/死亡/骑乘/离开细节层无旧路径或旧宿主残留。

## 9. 参考

- 源码：`net.minecraft.world.entity.monster.EnderMan`、`EndermanFreezeWhenLookedAt`、`EndermanLookForPlayerGoal`、`EndermanTakeBlockGoal`、`EndermanLeaveBlockGoal`、`NeutralMob`、`EntityTeleportEvent.EnderEntity`、`MeleeAttackGoal`。
- Wiki（交叉核对，行为以源码为准）：[Enderman](https://minecraft.wiki/w/Enderman)。
