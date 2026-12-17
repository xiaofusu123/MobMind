# MobMind

MobMind 是面向 **Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21** 的怪物 AI 增强模组。
设计文档在 [docs/README.md](docs/README.md)，当前代码按文档中“末地与下界优先”的范围实现。

## 当前实现

- 通用 GoalSelector 基座：完整 AI tick 边界激活/释放、每 tick Flag 守护、目标快照恢复、攻击冷却保守重置、无 Flag 宿主 Goal、异常回退。
- 末影人：战斗接近与近战驱动，保留原版注视冻结、传送、搬放方块、白天清目标、愤怒与水敏感。
- 烈焰人：战斗移动/视线与 `BlazeAttackDriver`，保留 60/6/100/20 tick 攻击节奏、火球参数、近战、缓降与高度补偿。
- 恶魂：飞行走位与 `GhastLookDriver`，保留 `GhastShootFireballGoal`、64 格/视线门槛、火球反射与爆炸参数。
- 猪灵、猪灵蛮兵、疣猪兽、僵尸疣猪兽：独立 `NativeBrainAdapter` 只读上下文；有界移动叠加已实现但**默认关闭**，需逐档案与原版对照后再开启。
- 潜影贝、末影螨：按方案保持原版，不注册 GoalSelector 档案。

首轮实现的源码审计、接入边界与未完成验收见 [末地与下界实现记录](docs/implementation/end-and-nether.md)。

## 构建

```powershell
.\gradlew compileJava
.\gradlew build
```

## 服务端配置

配置位于 `config/mobmind-server.toml`。默认开启末影人、烈焰人、恶魂档案与原生 Brain 只读上下文；
`enableNativeMovementOverlay` 默认为 `false`。关闭 `enableTacticalBrains` 后，所有 GoalSelector 接管会在下一个完整 AI tick 释放回原版。

## 边界

- 只在服务端运行，不添加网络包、客户端依赖、NBT 或跨存档状态。
- 不新增目标选择/传播，不修改伤害、属性、掉落、装备和生成；不创建或晋升首领。
- 恶魂首次索敌保留原版 `|目标.y - 自身.y| <= 4.0` 过滤（锁定后不再重检 y 差，丢失目标后重新索敌仍受此限制）；本轮不改动。
- 首轮未启用队伍、角色、Boids、Retreat；战斗移动继续使用原版 `PathNavigation` 或原版 `MoveControl`。
