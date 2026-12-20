# MaceRoyale

原版客户端可加入的服务端 Fabric 重锤大逃杀。每名选手两条命，从乐魂空投入场，在分阶段缩小的矩形安全区里争夺装备。服务器需要 Minecraft **26.4.1**、Java **25**、Fabric Loader **0.20.1** 或更新的兼容版，以及对应版本的 Fabric API；客户端无需装本 Mod。

## 开一局

把构建产物和 Fabric API 放进专服的 `mods/`。请先在备份或专用地图上试玩，并确认允许玩家互相攻击。首版同一服务器一次开一局，至少两名在线选手；竞技场内最好只放比赛设施，不要连着生存容器、传送门或红石机械。

下面是示例命令，请替换成你地图上的坐标。地图设置指令必须在竞技场所在维度执行。矩形每边支持 16–4096 格；两个角的 Y 不参与边界计算，边界包含两端对应的方块。地图上方需要有开放空域供乐魂飞行，中心的 Y 用于参考空投高度。箱子必须是普通单箱，至少有一个登记在核心档。

```mcfunction
/maceroyale map center 0 72 0
/maceroyale map bounds -96 72 -64 96 72 64
/maceroyale map chest add 2 72 2
/maceroyale map chest add 48 72 4
/maceroyale map chest add -80 72 -30
/maceroyale map check
```

玩家用 `/maceroyale join` 加入、用 `/maceroyale leave` 退赛。管理员用 `/maceroyale start` 开赛、用 `/maceroyale stop` 中止。`/maceroyale` 可查看当前状态。断线视为退赛，不会刷新命数或重发装备；赛前的物品栏在退出、结算或重新登录时恢复。

## 玩法

- 登上成年乐魂后，同乘者互不可见，没在同一只乐魂上的选手正常显示。按 **Shift** 离开，随后在空中按 **跳跃键** 展开临时鞘翅。落地收回鞘翅，归还原胸甲。第一次死亡掉落身上的比赛装备，复活后获得一套新初装和一个普通金苹果，再从乐魂空投；第二次死亡后旁观。
- 安全区一直朝指定中心收缩，Action Bar 会提示阶段、剩余时间、当前安全区 X/Z 范围和命数。战利品以开局的矩形地图分档，不随缩圈重刷。外围、中层、核心的保护书等级递增，整局只在核心箱发放 1–2 个附魔金苹果。
- 拿起一个或一叠下界合金锭，普通点击自己物品栏或装备位的钻石盔甲，成功后消耗一锭。保护书在赛事提供、由玩家放置的铁砧上使用，不扣经验。在赛箱里普通点击重锤附魔书即可附魔：优先选主手重锤，主手没拿时要求身上只有一把重锤。
- 开赛后场地禁止破坏和普通放置，短草、高草可以挖，赛事铁砧可以放在有支撑的位置。赛后归还注册箱原内容，清理赛用铁砧和掉落物，恢复草。

地图设置保存在世界目录的 `maceroyale-arena.json`。可在停服时编辑 `settings` 中的缩圈时间、各阶段比例、圈外伤害、战利品档位阈值和空投高度。`maceroyale-recovery/` 是中止或异常关服时使用的恢复数据，不要手动清理其中仍存在的对局或玩家档案。

在世界目录创建 `maceroyale-loot.json` 可按 `outer`、`middle`、`core` 覆盖对应档的掉落。每次开局读取，没写的字段保留默认值，例如：

```json
{"outer":{"minWindCharges":4,"maxWindCharges":8},"core":{"netheriteChance":18}}
```

`minSupplies` / `maxSupplies` 控制旋风棒和普通金苹果数量，`minProtection` / `maxProtection` 控制保护等级。可用概率字段（整数，0–100）：`breezeRodChance`、`goldenAppleChance`、`anvilChance`、`diamondArmorChance`、`maceBookChance`、`netheriteChance`。附魔金苹果的整局配额不受这些设置影响。

## 构建和测试

```powershell
.\gradlew.bat build
.\gradlew.bat runGameTest
```

Linux/macOS 用 `./gradlew`。规则单测随 `build` 执行。`runGameTest` 会通过 Fabric 启动隔离的无界面测试世界，不需要真人客户端。乘客视角、客户端展开鞘翅以及物品栏的视觉同步仍应使用至少三个同版本原版客户端试玩。
