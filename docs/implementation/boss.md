# Boss 专项实现记录

| 项目 | 内容 |
| --- | --- |
| 范围 | 凋灵（D-31）、末影龙（D-30）与 BOSS增强生命上限（D-32） |
| 基线 | Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 |
| 设计依据 | [怪物 AI 架构](../architecture/mob-ai.md)、[凋灵](../plans/boss/wither.md)、[末影龙](../plans/boss/ender-dragon.md) |
| 状态 | 已实现并编译；`gradlew build` 通过；`runGameTestServer` 注册 53 个 MobMind 用例（另有 1 个原版默认用例），共 54 个全部通过；逐场景人工对照与长时间性能观察待补 |

## 1. 代码边界

| 位置 | 职责 |
| --- | --- |
| `boss/BossEnhancement` | D-32：按世界游戏规则设置凋灵/末影龙的 `MAX_HEALTH` 基点；新生成的 Boss 以新上限满血开始，已受伤的已存在 Boss 不补满；关闭时还原 300/200 |
| `boss/BossRules` | D-32：注册世界游戏规则 `mobmind:boss_enhancement`、`mobmind:wither_max_health`、`mobmind:ender_dragon_max_health`，提供按世界读取的入口 |
| `boss/WitherChoreographer` | D-31：侧头分火筛选、三头合击窗口、受击反压标记、受击后破障取线意图；全部状态为 `WeakHashMap` 瞬态 |
| `boss/DragonChoreographer` | D-30：合法玩家目标优先级、多发扫射窗口、越顶吐息、火球接冲撞、掠翼扫击与关闭回退；配方内部枚举，不注册新阶段 |
| `mixin/WitherBossMixin` | 读取/恢复侧头目标、预读 `nextHeadUpdate`、包装原版 20 格扫描列表、追踪主/侧头发射、观察 `hurtServer` 成功、读取 `destroyBlocksTick`、在 `aiStep` 中替换目标坐标 |
| `mixin/EnderDragonMixin` | 在 `aiStep` 头部应用 D-32 与清理状态；在成功 `hurt` 后记录受击回应玩家 |
| `mixin/EnderDragonPhaseManagerMixin` | 只读通知阶段切换，用于强制阶段清理与 HOLDING 周期重置 |
| `mixin/DragonStrafePlayerPhaseMixin` | 在阶段 `setTarget` 选择合法主目标/初始化窗口；在开火后接管 `setPhase(HOLDING)` 调用；覆盖两个路线配方的飞行目标；配方 tick 入口 |
| `mixin/DragonHoldingPatternPhaseMixin` | 在一条原版环图路径完成后、且原版未选择降落/扫射时，给 B/C/D 提供机会；A 仍只由原版扫射机会触发 |
| `META-INF/accesstransformer.cfg` | 新增 `AbstractDragonPhaseInstance.dragon` 的只读放宽 |

不注册 `TacticalBrain`/普通 Profile、`NativeBrainAdapter`、队伍、角色、Context Provider 或 Boss 首领关系；不改控制 Flag，不新增同步字段、NBT、客户端资源、阶段 ID、实体或路径后端。

## 2. D-32 BOSS增强生命上限

- 世界游戏规则（创建世界的“游戏规则”界面或 `/gamerule`）：`mobmind:boss_enhancement=false`、`mobmind:wither_max_health=600`、`mobmind:ender_dragon_max_health=1000`；两个数值范围为 1–100000，读取时无效值回退默认，`BossEnhancement` 内部也拒绝小于等于 0 的值。规则按世界保存，不再写入 `config/mobmind-server.toml`。
- 游戏规则通过 NeoForge `RegisterEvent` 注册到 `BuiltInRegistries.GAME_RULE`，并使用独立分类 `mobmind:boss`；中英文名称与说明已加入 `assets/mobmind/lang/en_us.json` 和 `zh_cn.json`。
- 开启时调用对应 `AttributeInstance.setBaseValue`，并让**新生成**（`EntityJoinLevelEvent.loadedFromDisk=false`）的凋灵/末影龙以新上限满血开始；从磁盘加载的 Boss 保留存档中的当前生命。已存在 Boss 只有当上限变化且当前生命原本等于旧上限满值时，才同步到新满值；当前生命已受伤时不补满、不按比例缩放，也不添加属性修饰符。
- 关闭时把基点还原为 300/200，并立即把高于新上限的当前生命收缩到新上限；关闭状态下的新生成 Boss 仍按原版起始生命（凋灵在生成流程中经 `makeInvulnerable()` 以 1/3 生命开始，之后按原版回血）。
- 应用点：`EntityJoinLevelEvent` 传入 `loadedFromDisk`，加入世界时执行一次；两个 Boss 的 `aiStep` 头部每 tick 再检查。因此运行中修改游戏规则可作用于已加载 Boss，且只补满“原本满血”的 Boss，不治疗受伤 Boss。
- 原版 `LivingEntity.onAttributeUpdated` 仍负责属性刷新后的上限约束；D-32 在上限变化时也会立即把超出新上限的当前生命收缩到新上限。凋灵 `makeInvulnerable()` 仍按 `getMaxHealth()/3` 设置生成起始生命；D-32 开启时，新生成凋灵加入世界后会覆盖为规则上限满血。D-32 不读取也不修改 D-30/D-31 的 AI 开关。

## 3. D-31 凋灵编排

- **侧头分火**：包装 `ServerLevel.getNearbyEntities` 返回的原版候选列表，用 `@Local` 捕获侧头循环下标；依次优先“非另一侧头目标且非主头目标 → 非另一侧头目标 → 非主头目标 → 原列表”。随后仍由原版 `RandomSource.nextInt` 在返回子集内均匀选择；候选不足 2 个或不在原版合法集合时保持原版。
- **三头合击**：在主头自然开火时（`performRangedAttack(int, LivingEntity)` head 0）检查凋灵非无敌、主目标合法且可见、两侧头按原版 30 格锁定/视线条件均能攻击该目标，并且两侧头的 `nextHeadUpdate` 都落在 10 tick 对齐窗口内。满足时暂存并改写两个侧头目标数据；侧头由原版到点逻辑开火后立即恢复原目标。主头 40 tick、侧头 `10–20/40–60` tick 更新、空闲蓝色颅骨、危险标记与颅骨构造均未改动。
- **受击反压**：`hurtServer` 成功返回后记录一次性标记，下一次真正成立的合击消费该标记；不使用永久仇恨、不写入其他实体目标、不改变 `HurtByTargetGoal`。合击目标始终是原版主头当前合法目标。
- **破障取线**：仅当配置开启、非无敌、`destroyBlocksTick > 0`（来自真实受伤）、`mob_griefing` 开启且主目标无视线时，沿原版视线方向首处阻挡方块若满足原版 `canEntityDestroy` 且非 `WITHER_IMMUNE`，就把 `aiStep` 中从目标实体读取的 X/Y/Z 坐标替换为该方块中心。速度、加速度、碰撞、破坏范围与 20 tick 计时仍全部由原版执行。
- **回退**：关闭或目标失效/凋灵无敌/死亡/移除时恢复被改写的侧头目标并清除瞬态；不重置任何头冷却，不补发颅骨。

## 4. D-30 末影龙编排

- **合法玩家与目标优先级**：只从 `ServerLevel.players()` 中取存活、`dragon.canAttack` 且距离不超过 150 格的玩家。新主目标选择时先消费一次“受击回应”玩家集合（仅 `DamageSource.getEntity()` 为玩家且伤害成功生效），否则按距离排序并轮换。受击集合只保存在服务器内存，选择后清空；不写其他实体目标，不写 NBT。
- **配方 A（多发扫射窗口）**：只在原版 `HOLDING_PATTERN` 的扫射机会进入 `STRAFE_PLAYER` 后初始化。窗口最多 3 发、单目标最多 2 发、最长 100 tick；每发仍由原版阶段独立完成 5 tick 蓄力、64 格、10° 朝向与视线检查。开火后通过 `@WrapOperation` 拦截原版“立即切回 HOLDING”的调用：仍有合法目标时在同一 `STRAFE_PLAYER` 阶段内重设目标，否则放行回原版 HOLDING。每发型别、蓄力、弹道、火球云与伤害完全由原版 `DragonFireball` 执行。
- **配方 B（越顶吐息）**：先在原版扫射阶段发射 1 颗原版火球，随后保持 `STRAFE_PLAYER` 但由编排层接管 `doServerTick` 与 `getFlyTargetLocation`。路线使用原版 24 节点 `findPath` 到目标附近节点，再接目标上方并穿越的终点。第一朵云在龙与目标水平距离 ≤8 格时生成，第二朵在龙越过目标且距第一朵 ≥10 tick 后生成；每朵的水平落点取生成时目标的 X/Z，Y 仍从龙头高度按原版向下寻找落点。云参数保持半径 5、持续 200 tick、`INSTANT_DAMAGE` I、龙息粒子、`potionDurationScale=0.25`，最多 2 朵且固定不追踪。结束后放行回原版 HOLDING。
- **配方 C（火球接冲撞）**：1 颗原版火球后，若目标仍合法且距离不超过 150 格，清空窗口并调用原版 `CHARGING_PLAYER` 阶段，把冲撞点设为该玩家当前位置；3.0 速度、碰撞/距离退出与 10 tick 恢复完全由原版阶段执行。
- **配方 D（掠翼扫击）**：进入原版 `STRAFE_PLAYER` 后不蓄力、不发火球，由编排层把飞行目标设为通过原版环图路径到达的目标侧旁点；翼部/头颈伤害仍只由 `EnderDragon.aiStep` 的原版碰撞与 `knockBack` 产生，不扩大 hitbox、不增加推力或伤害。
- **配方触发与轮换**：A 只在原版扫射机会触发；B/C/D 在 HOLDING 的一条环图路径完成后触发，但混合注入点在原版 `findNewTarget` 的 TAIL，只有原版已决定不降落、不扫射且仍在 HOLDING 时才启动。维护每实体配方轮换游标与当前 HOLDING 周期已用集合；每次进入 HOLDING 重置已用集合。任何时刻最多一个配方；配方执行期间出现降落、坐姿、起飞、死亡、强制冲撞或阶段切换时清理瞬态并回到原版阶段，不跳过原版强制门槛。
- **回退**：配置关闭、目标失效、窗口超时、龙死亡/移除或阶段被强制切换时停止生成新弹丸/新云，不清理已存在弹丸/云，不重置原版冷却；关闭时若仍处活动窗口，由 `shouldHandleStrafeTick` 立即切回 HOLDING。
- **空中路线**：不新增路径后端，仍调用 `dragon.findPath`/24 节点环图，不改变 `CHARGING_PLAYER`、坐姿喷火、降落、起飞、水晶、死亡与 `EndDragonFight`。

## 5. 配置

`config/mobmind-server.toml`（仅 AI 开关）：

| 配置项 | 默认 | 说明 |
| --- | --- | --- |
| `enableWitherBossAI` | `true` | D-31 凋灵编排 |
| `enableEnderDragonBossAI` | `true` | D-30 末影龙编排 |

世界游戏规则（D-32）：

| 游戏规则 | 默认 | 说明 |
| --- | --- | --- |
| `mobmind:boss_enhancement` | `false` | 生命上限覆盖，独立于两套 AI |
| `mobmind:wither_max_health` | `600` | 仅在 BOSS增强开启时写入凋灵 `MAX_HEALTH` 基点 |
| `mobmind:ender_dragon_max_health` | `1000` | 仅在 BOSS增强开启时写入末影龙 `MAX_HEALTH` 基点 |

## 6. 验证与缺口

- `gradlew compileJava`：通过。
- `gradlew build`：通过。
- `gradlew runGameTestServer`：53 个 MobMind 用例 + 1 个原版默认用例全部通过；新增 `boss_enhancement_and_wither` 与 `dragon_boss_choreography`。
- 新增测试覆盖：D-32 游戏规则注册与切换前后凋灵 300→700、末影龙 200→900 及关闭还原；新生成凋灵/末影龙以规则上限满血开始；已存在且受伤的凋灵不补满、满血 Boss 随上限变化补满，关闭时超上限生命被收缩；D-31 侧头分火子集与回退、合击合法窗口/超窗不触发、侧头开火后恢复目标、受击标记消费、真实 `customServerAiStep` 扫描（非亡灵攻击目标、主目标不复用且两侧头分散）、破障取线在有/无窗口时启停；D-30 受击回应优先与一次性、窗口最多 3 发及单目标上限、真实原版 `doServerTick` 开火后保持 STRAFE、B/C/D 轮换（含从 HOLDING 机会进入）、路线飞行目标、禁用中窗口回退；越顶吐息在目标上方 10 格、水平 ≤8 格时生成第一朵云、越过目标后生成第二朵云，并校验两朵云落在目标水平位置、从龙头高度向下落到地面。
- 仍缺：真实玩家的双人/三人连射视觉与云叠加场景、越顶吐息与掠翼的长时间手工试玩、凋灵三头完整战斗与破块取线的长时间观察、性能基准与逐场景等价对照。测试为控制台/GameTest 层验证，不替代试玩手感验收。
- 用户复测（2026-12-19）：确认 D-32 开启后新生成的凋灵/末影龙初始满血修复；越顶吐息调整后未再报告打不到地面玩家。更长时间的手工试玩、性能与逐场景等价对照仍待补。

## 7. 本轮重构加固

- `BossEnhancement` 在内存中记录每个 Boss 最近一次应用的规则值；规则值不变时不再每 tick 重写 `MAX_HEALTH` 基点，因此不会覆盖 `/attribute` 或其他模组对基点的直接修改。
- 规则值变化或新生成时仍按原逻辑写入基点；受损 Boss 不补满、已满血 Boss 随上限变化同步、关闭规则时收缩超上限生命。
- `boss_enhancement_and_wither` 增加外部基点修改保持断言；当前全量 `runGameTestServer` 为 53 个 MobMind 用例 + 1 个原版默认用例，共 54 个全部通过。
