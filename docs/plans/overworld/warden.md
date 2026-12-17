# 监守者优化方案

| 项目 | 内容 |
| --- | --- |
| 类型 | 种族 |
| 范围 | `warden`（监守者）；原生 Brain 适配（`NativeBrainAdapter`），只读上下文 |
| 维度 | 主世界 |
| 关联架构 | [怪物 AI 架构](../../architecture/mob-ai.md)（第 16 节） |
| 基线 | Minecraft 1.21.11 + NeoForge 21.11.48 命名源码 |

## 1. 优化结论

监守者使用原生 Brain 与愤怒/振动感知/音波体系。优化通过独立的 `NativeBrainAdapter` 只提供只读上下文：

- 适配器读取 Brain 已选目标、当前 Activity、愤怒等级、姿态与相关记忆；不做移动控制或行为接管；
- 不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag 接管；保留原生 Brain 的 Activity/Behavior/Memory/Sensor 与目标选择；
- 目标只读；不写 `ATTACK_TARGET` 等记忆；不新增目标或目标传播；
- 保留愤怒、振动感知、音波、近战、钻地、出现、咆哮、无敌/姿态等原版机制；
- 不做队伍/角色/首领协同，不改变数值、冷却、生成或掉落。

## 2. 原版机制与约束（源码核对）

### 2.1 原生 Brain 与调度

- `Warden extends Monster implements VibrationSystem`；属性：生命 500、速度 0.3、击退抗性 1.0、攻击击退 1.5、攻击 30、follow range 24，经验 5；`canRide` 为 false；`removeWhenFarAway` 为 false。
- `Warden.customServerAiStep` 先 `getBrain().tick(...)`，再 `super.customServerAiStep`，然后每 120 tick 施加黑暗、每 20 tick 执行 `angerManagement.tick` 并同步客户端愤怒等级，最后 `WardenAi.updateActivity`。振动监听由 `tick()` 中的 `VibrationSystem.Ticker.tick` 推进，不在 `customServerAiStep` 中。GoalSelector 不调度其实际行为。
- `getTarget()` 返回 `getTargetFromBrain()`；目标选择与目标写入来自 Brain、`hurtServer` 和愤怒管理。
- 活动（`WardenAi`）：`CORE`、`EMERGE`、`DIG`、`ROAR`、`FIGHT`、`INVESTIGATE`、`SNIFF`、`IDLE`；默认 `IDLE`；`updateActivity` 按 `EMERGE → DIG → ROAR → FIGHT → INVESTIGATE → SNIFF → IDLE` 选择首个有效活动。
- `CORE`：`Swim(0.8)`、`SetWardenLookTarget`、`LookAtTargetSink(45, 90)`、`MoveToTargetSink`。

### 2.2 生成、出现、钻地与咆哮

- `finalizeSpawn` 写入 `DIG_COOLDOWN` 1200 tick；`EntitySpawnReason.TRIGGERED` 时设置 `EMERGING` 姿态、`IS_EMERGING` 记忆 134 tick 并播放 `WARDEN_AGITATED`。监守者由幽匿尖啸体等原版机制触发，MobMind 不修改生成。
- `EMERGE`：`Emerging(134)`，记忆 `IS_EMERGING`，结束时移除记忆并退出出现姿态。
- `DIG`：`ForceUnmount` + `Digging(100)`；条件为 `ROAR_TARGET` 不存在且 `DIG_COOLDOWN` 不存在；`Digging` 要求 `ATTACK_TARGET` 与 `WALK_TARGET` 不存在，结束时移除实体（原版钻地消失）。
- `ROAR`：`Roar`；条件为 `ROAR_TARGET` 存在且 `ATTACK_TARGET` 不存在；时长 84 tick；开始时设置 `ROARING` 姿态并对咆哮目标增加 20 愤怒值，结束时把 `ROAR_TARGET` 设为攻击目标并清除该记忆。
- `SNIFF`：`Sniffing(84)`，记忆 `IS_SNIFFING`；`INVESTIGATE`：`GoToTargetLocation` 前往 `DISTURBANCE_LOCATION`，速度 0.7；`IDLE`：`SetRoarTarget(getEntityAngryAt)`、`TryToSniff`、随机游走 0.5 与闲置，`IS_SNIFFING` 存在时跳过游走。
- 钻地/出现时 `isInvulnerableTo` 对非 `BYPASSES_INVULNERABILITY` 来源返回 true，`isPushable` 为 false，`ignoreExplosion` 为 true，默认高度变为 1.0，无法骑乘。

### 2.3 愤怒、目标与攻击

- `AngerManagement`：`MAX_ANGER = 150`，每 20 tick 执行一次 `tick` 并让每个嫌疑人愤怒值减 1；等级阈值 `CALM 0`、`AGITATED 40`、`ANGRY 80`；`DEFAULT_ANGER = 35`。
- 愤怒来源：受击增加 `AngerLevel.ANGRY.getMinimumAnger() + 20`（即 100）；振动/投射物按 `PROJECTILE_ANGER = 10`、距离 30 格、`RECENT_PROJECTILE` 100 tick 等规则增加；推挤 `doPush` 增加 35，并有 20 tick `TOUCH_COOLDOWN`；`hurtServer` 在无目标且来源为直接伤害或 5 格内时调用 `setAttackTarget`。
- 目标：`getTarget()` 只读自 Brain。愤怒达到阈值后，`IDLE`/`INVESTIGATE`/`SNIFF` 的 `SetRoarTarget(getEntityAngryAt)` 把愤怒对象设为 `ROAR_TARGET`；`ROAR` 结束时把 `ROAR_TARGET` 转为 `ATTACK_TARGET`；`hurtServer` 在无目标且来源为直接伤害或 5 格内时直接 `setAttackTarget`；`Sniffing` 对 `NEAREST_ATTACKABLE` 增加愤怒。`setAttackTarget` 清除 `ROAR_TARGET`、写入 `ATTACK_TARGET`、清除不可达记忆并设置音波冷却 200 tick；`StopAttackingIfTargetInvalid` 在目标不愤怒或不能作为目标时停止；`onTargetInvalid` 对不能作为目标的目标清怒，并设置钻地冷却。
- 近战：`FIGHT` 中 `MeleeAttack(18)`；`doHurtTarget` 设置音波冷却 40 tick；`SetWalkTargetFromAttackTargetIfTargetOutOfReach(1.2)` 与 `SetEntityLookTarget` 为原版行为。
- 音波：`SonicBoom` 要求 `ATTACK_TARGET` 存在且无 `SONIC_BOOM_COOLDOWN`，范围水平 15 格/垂直 20 格；伤害 10，冷却 40 tick，持续 60 tick，34 tick 后播放音效；结束或 `doHurtTarget` 都会设置音波冷却 40 tick。
- 黑暗：每 120 tick 对 20 格内玩家施加 260 tick 黑暗效果；属于原版实体效果。

### 2.4 振动感知

- `VibrationSystem.Listener` 由 `tick()` 推进；监听半径 16 格，监听事件标签 `WARDEN_CAN_LISTEN`；`dampensVibrations` 为 true。
- 不可在以下状态接收振动：noAI、死亡、`VIBRATION_COOLDOWN` 存在、钻地/出现、世界边界外；接收后写入 40 tick 的 `VIBRATION_COOLDOWN`，并处理投射物与扰动位置。
- 振动、`VIBRATION_COOLDOWN`、`DISTURBANCE_LOCATION`、`RECENT_PROJECTILE` 均由原版 `Warden`/`VibrationSystem` 维护。

## 3. 优化内容

### 3.1 `NativeBrainAdapter` 只读上下文

- 按实体/档案注册，仅服务端；完整或降级细节层按架构规则；异常时停用并保持原版。
- 只读读取：`getTarget()`/`getTargetFromBrain()`、`getBrain().getActiveNonCoreActivity()`、`getAngerLevel()`、`getEntityAngryAt()`、`getPose()`（含 `DIGGING`/`EMERGING`/`ROARING`/`SNIFFING`），以及以下只读记忆：
  - 目标：`ATTACK_TARGET`、`ROAR_TARGET`、`NEAREST_ATTACKABLE`；
  - 愤怒/振动：`VIBRATION_COOLDOWN`、`DISTURBANCE_LOCATION`、`RECENT_PROJECTILE`、`TOUCH_COOLDOWN`；
  - 出现/钻地/音波：`IS_EMERGING`、`DIG_COOLDOWN`、`SONIC_BOOM_COOLDOWN`、`SONIC_BOOM_SOUND_COOLDOWN`、`SONIC_BOOM_SOUND_DELAY`；
  - 个体状态：类型、存活、noAI、死亡/移除。
- 上下文只用于档案判断、观测与验收；不写 Memory，不改变目标、活动、姿态、愤怒、振动或传感器。

### 3.2 不做移动控制或接管

- 适配器不提供移动叠加，不注册 `MoveControl`/`PathNavigation`/`LookControl` 的修改钩子，不发起路径请求，不修改位置、速度、朝向或跳跃。
- 适配器不改变 `customServerAiStep` 的调用顺序，不替换或重排 `WardenAi` 的活动/行为，不调用 `WardenAi.updateActivity` 或 `WardenAi.setDigCooldown`。
- 不调用 `setAttackTarget`、`increaseAngerAt`、`clearAnger`、`setPose`、`setHealth`、`remove`、`SonicBoom.setCooldown` 等会改变实体状态的方法。
- 适配器只向档案与验收提供只读上下文，不提供行为增强或移动入口。

### 3.3 状态与生命周期

- 钻地/出现/咆哮/嗅探：姿态与 `IS_EMERGING`、`ROAR_TARGET`、`DISTURBANCE_LOCATION` 等记忆由原版 Behavior 维护；适配器只读，不改写、不取消、不延长。
- 愤怒/无敌/姿态：`AngerManagement`、`isInvulnerableTo`、`isPushable`、`ignoreExplosion` 与原版姿态由实体维护；适配器只读取等级、姿态与目标。
- 死亡、移除、维度卸载、细节层关闭或异常：适配器清理只读上下文；不持久化、不跨维度、不保留实体引用。

## 4. 保留项

- 原生 Brain 的 Activity/Behavior/Memory/Sensor、`EMERGE`/`DIG`/`ROAR`/`FIGHT`/`INVESTIGATE`/`SNIFF`/`IDLE` 活动、目标选择与 `getTargetFromBrain()`。
- 愤怒管理：`MAX_ANGER = 150`、每 20 tick 减 1、`CALM/AGITATED/ANGRY` 阈值、受击/振动/投射物/推挤的愤怒来源、每类来源的冷却与距离。
- 目标写入：`hurtServer` 的 `setAttackTarget`、`setAttackTarget` 的 200 tick 音波冷却与记忆清理、`StopAttackingIfTargetInvalid` 的清怒与钻地冷却。
- 音波：伤害 10、水平 15/垂直 20 格、冷却 40 tick、持续 60 tick、34 tick 音效延迟；`doHurtTarget` 设置 40 tick 音波冷却。
- 近战 `MeleeAttack(18)`、`SetWalkTargetFromAttackTargetIfTargetOutOfReach(1.2)`、`SetEntityLookTarget`。
- 钻地 100 tick、出现 134 tick、咆哮 84 tick、嗅探 84 tick、钻地冷却 1200 tick、`DIG_COOLDOWN` 与 `IS_EMERGING` 记忆。
- 钻地/出现期间的无敌、不可推动、免疫爆炸、高度 1.0、无法骑乘；`getDefaultDimensions` 与姿态联动。
- 振动：监听半径 16、`WARDEN_CAN_LISTEN`、40 tick `VIBRATION_COOLDOWN`、黑暗 260 tick/半径 20/每 120 tick。
- 生成：幽匿尖啸体触发、`TRIGGERED` 出现姿态、`DIG_COOLDOWN` 初始化与原有生成/消失规则。
- 生命 500、速度 0.3、攻击 30、击退抗性 1.0、攻击击退 1.5、follow range 24、经验 5、音效与动画。

## 5. 禁止项

- 不套用 `TacticalBrain`、宿主 Goal 或 Flag 接管；不把原生 Brain 替换成 GoalSelector Brain；不把原生 Brain 生物伪装成 Goal 生物。
- 不替换或改写 Activity/Behavior/Memory/Sensor；不写 `ATTACK_TARGET`、`ROAR_TARGET`、`DISTURBANCE_LOCATION`、`VIBRATION_COOLDOWN`、`DIG_COOLDOWN`、`SONIC_BOOM_COOLDOWN` 等记忆；不调用 `setTarget`；不新增目标或传播。
- 不做移动控制或接管：不做移动叠加、不发起路径请求、不修改位置/速度/朝向/跳跃、不替换导航或移动控制。
- 不改变愤怒、振动感知、音波、近战、钻地、出现、咆哮、无敌、姿态、生成、黑暗效果或任何数值与冷却。
- 不调用 `setAttackTarget`、`increaseAngerAt`、`clearAnger`、`setPose`、`SonicBoom.setCooldown`、`WardenAi.setDigCooldown` 等方法修改实体。
- 不创建队伍/角色/首领；不共享目标；不改幽匿尖啸体/生成/消失机制。
- 不写 NBT、不跨维度保留上下文、不持久化适配器状态。

## 6. 适配器约束

- 通用边界见 [怪物 AI 架构](../../architecture/mob-ai.md) 第 16 节，本节只补充监守者的专用约束。
- 采用独立的 `NativeBrainAdapter`：不套用 GoalSelector 的 `TacticalBrain`、宿主 Goal 或 Flag，不替换原生 Brain 的 Activity/Behavior/Memory/Sensor；目标只读，不写 `ATTACK_TARGET` 等目标记忆，不新增目标或传播。
- 只允许只读上下文；不做移动控制、不做移动叠加、不做行为接管。只读接口限于 `getTarget()`、`getTargetFromBrain()`、`getActiveNonCoreActivity()`、`getAngerLevel()`、`getPose()`、只读记忆访问与实体状态读取。
- 不调用 Brain 写 API（`setMemory`、`setMemoryWithExpiry`、`eraseMemory`、`setActiveActivity*`）、不调用 `setTarget`，也不调用 `setAttackTarget`、`increaseAngerAt`、`clearAnger`、`SonicBoom.setCooldown` 等实体方法。
- 不改变 `customServerAiStep` 与 `tick` 的调用顺序；不注册移动、寻路或传感器修改钩子；不修改姿态、动画或客户端同步。
- 同一实体不得同时启用 GoalSelector 宿主接管；死亡、移除、维度切换、细节层关闭或异常时清理上下文，并用原版 Brain 继续运行。
- 不使用隐藏标记、角色或队伍；不伪造愤怒/振动关系；不写 NBT、不跨维度；不改变生成、掉落或装备。
- 验收须覆盖只读性（无记忆/目标/愤怒/姿态写入、无移动请求）、原版行为对照（愤怒、振动、音波、近战、钻地、出现、咆哮、姿态）和适配器关闭/异常回退。

## 7. 验收

- 目标：仍来自 `getTargetFromBrain()`；`canTargetEntity`、愤怒到 `ROAR_TARGET` 再到 `ATTACK_TARGET` 的转换与 `setAttackTarget` 触发条件同原版；适配器不调用 `setTarget` 或 `setAttackTarget`。
- 愤怒：受击、振动、投射物、推挤、咆哮和自然衰减的数值、冷却与时序同原版；等级阈值不变；适配器不改写 `AngerManagement`。
- 振动：监听半径 16、`WARDEN_CAN_LISTEN`、40 tick 冷却、不可监听状态与 `tick()` 中的监听时序同原版；适配器不修改振动数据。
- 音波/近战：伤害 10、水平 15/垂直 20 格、音波冷却 40 tick、`setAttackTarget` 200 tick、`MeleeAttack(18)`、`doHurtTarget` 40 tick 冷却同原版；攻击频率不高于原版。
- 钻地/出现/咆哮/嗅探：100/134/84/84 tick、`DIG_COOLDOWN` 1200 tick、姿态与记忆转换、钻地结束时移除实体同原版；适配器不取消或延长。
- 无敌/姿态：钻地/出现期间对非 bypass 来源无敌、不可推动、免疫爆炸、高度 1.0；咆哮/嗅探姿态同原版；适配器不修改。
- 生成：幽匿尖啸体触发、`TRIGGERED` 出现姿态与初始化同原版；不改变生成/消失。
- 团队：不出现角色、队伍、首领、共享目标或隐藏标记。
- 生命周期：关闭、死亡、移除、维度切换、细节层关闭或异常后无上下文残留；原版 Brain 继续运行。
- 只读断言：无 Brain 记忆写入、无目标/愤怒/姿态写入、无移动控制或路径请求、无 GoalSelector 接管、无 NBT 写入。

## 8. 参考

- 源码：`net.minecraft.world.entity.monster.warden.Warden`、`WardenAi`、`AngerManagement`、`AngerLevel`、`VibrationSystem`、`SonicBoom`、`Digging`、`Emerging`、`Roar`、`Sniffing`、`Brain`。
- Wiki：[Warden](https://minecraft.wiki/w/Warden)。
