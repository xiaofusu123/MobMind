# MobMind

MobMind 是面向 **Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21** 的怪物 AI 增强模组。
设计文档在 [docs/README.md](docs/README.md)，当前代码覆盖末地与下界首轮、主世界僵尸类与骷髅类，以及主世界刌民（掠夺者、卫道士、唤魔者、幻术师、劫掠兽、女巫）。

## 当前实现

- 通用 GoalSelector 基座：完整 AI tick 边界激活/释放、每 tick Flag 守护、目标快照恢复、攻击冷却保守重置、无 Flag 宿主 Goal、异常回退；按最近玩家距离区分完整（默认 16 格）与降级（默认 32 格）细节层。
- 移动叠加基座：`OverlayMoveControl` 在原版 `MoveControl` 输出后叠加有界水平分量，释放时恢复原实例；自定义 `MoveControl` 子类不安装包装。
- 末影人：战斗接近与近战驱动，保留原版注视冻结、传送、搬放方块、白天清目标、愤怒与水敏感。
- 烈焰人：战斗移动/视线与 `BlazeAttackDriver`，保留 60/6/100/20 tick 攻击节奏、火球参数、近战、缓降与高度补偿。
- 恶魂：飞行走位与 `GhastLookDriver`，保留 `GhastShootFireballGoal`、64 格/视线门槛、火球反射与爆炸参数。
- 猪灵、猪灵蛮兵、疣猪兽、僵尸疣猪兽：独立 `NativeBrainAdapter` 只读上下文；有界移动叠加已实现但**默认关闭**，需逐档案与原版对照后再开启。
- 僵尸类（`zombie`、`husk`、`drowned`、`zombie_villager`、`zombified_piglin`）：`ZombieProfile`；近战、长矛、溺尸三叉戟与白天去水的原版等价驱动；成人僵尸/尸壳/僵尸村民在完整细节层启用 Boids 与既有僵尸首领随行；保留警报、破门、增援、首领属性、转换、愤怒与溺尸水陆导航。
- 骷髅类（`skeleton`、`stray`、`bogged`、`parched`、`wither_skeleton`）：`SkeletonProfile`；持弓等价驱动（攻击间隔从实体读取）、避狼优先级、凋灵骷髅近战；遮挡超过 20 tick 时经 Native `PathService` 验证的有界视线站位；保留日照限制、箭矢效果、粉雪转换与武器切换释放。
- 刌民：掠夺者弩攻击、卫道士近战/Johnny 与巡逻排除（袭击木门/铜门上下文释放回原版，保留原版开门/破门竞争）、唤魔者/幻术师法术姿态与施法锁定、幻术师弓、劫掠兽重近战、女巫治疗筛选/确定性自饮/投掷；六类均保留浮水、避 Creaking（唤魔者另避玩家）、目标选择与受击警报。
- 袭击：只读 `RaidRoleService` 按 `袭击 + 波次 + 共同目标` 分配 `HOLD_RANGE`/`PRESSURE`/`FLANK`（组上限 6）；无存活队长或原版袭击移动 Goal 运行时释放，保留原版不祥旗帜主动拾取与队长继承；并通过 NeoForge 枚举扩展追加 `MOBMIND_ILLUSIONER` 入袭击波次。
- 潜影贝、末影螨：按方案保持原版，不注册 GoalSelector 档案。

源码审计、接入边界与未完成验收见[末地与下界实现记录](docs/implementation/end-and-nether.md)、[主世界僵尸与骷髅实现记录](docs/implementation/overworld-zombie-skeleton.md)和[主世界刌民实现记录](docs/implementation/overworld-illagers.md)。

## 构建

```powershell
.\gradlew compileJava
.\gradlew build
```

## 服务端配置

配置位于 `config/mobmind-server.toml`。默认开启末影人、烈焰人、恶魂、僵尸类、骷髅类、刌民各档案（`enablePillager`、`enableVindicator`、`enableEvoker`、`enableIllusioner`、`enableRavager`、`enableWitch`）、袭击角色组（`enableRaidRoles`）、完整/降级细节层、僵尸 Boids（`enableZombieBoids`）与首领随行（`enableZombieLeaderFollow`）以及原生 Brain 只读上下文；
`enableNativeMovementOverlay` 默认为 `false`。关闭 `enableTacticalBrains` 后，所有 GoalSelector 接管会在下一个完整 AI tick 释放回原版。

## 边界

- 只在服务端运行，不添加网络包、客户端依赖、NBT 或跨存档状态。
- 不新增目标选择/传播，不修改伤害、属性、掉落、装备和生成；例外仅为女巫治疗候选收紧、幻术师追加进袭击波次（两者见专项方案）；不创建或晋升首领。
- 恶魂首次索敌保留原版 `|目标.y - 自身.y| <= 4.0` 过滤（锁定后不再重检 y 差，丢失目标后重新索敌仍受此限制）；本轮不改动。
- 当前启用完整/降级细节层、MoveControl 移动叠加、僵尸 Boids 与既有首领随行、Native `PathService`、骷髅有界视线站位，以及袭击共同目标下的轻量组织角色组；Retreat 与自定义 Layered/异步寻路后端尚未启用。村庄移动与海龟蛋 Goal 在有攻击目标时被更高优先级攻击/长矛 Goal 阻塞，无目标时由原版运行。详见实现记录。
