# 1.4.0 相对 1.3.0 的文件变动

以先前交付的 1.3.0 源码 ZIP 为基准比较。构建缓存和运行日志均不纳入交付。

| 功能 | 相关改动 |
| --- | --- |
| 结构 | 保留种子判定，去掉生成广播和坐标查询，延迟提交容器数据 |
| 生物 | 接入自然刷怪事件，对旧版末地城按组件范围识别潜影贝 |
| 主岛 | 恢复原点主岛开关，增加复活、柱体修复、龙蛋和按轮奖励 |
| 存档与界面 | 版本 5 保存复活和奖励状态，注册客户端配置画面，提供中英翻译 |
| 构建 | 增加产物检查与 JUnit 用例，附上本次结果 |

## 新增

- `docs/crossdimensionstructures-seed-only-common.toml`
- `src/main/java/dev/crossdimensionstructures/CdsConfigScreen.java`
- `src/main/java/dev/crossdimensionstructures/DragonRewards.java`
- `src/main/java/dev/crossdimensionstructures/StructureContainers.java`
- `src/main/java/dev/crossdimensionstructures/StructureSpawns.java`
- `src/main/java/dev/crossdimensionstructures/mixin/ShulkerMixin.java`
- `src/test/java/dev/crossdimensionstructures/SpawnAreaTest.java`

## 修改

- `README.en.md`
- `README.md`
- `SHA256SUMS.txt`
- `build.gradle`
- `docs/API_NOTES.md`
- `docs/FILES.md`
- `docs/TESTS.md`
- `docs/offline-results.txt`
- `gradle.properties`
- `src/main/java/dev/crossdimensionstructures/CdsCommands.java`
- `src/main/java/dev/crossdimensionstructures/CdsConfig.java`
- `src/main/java/dev/crossdimensionstructures/CdsSavedData.java`
- `src/main/java/dev/crossdimensionstructures/CrossDimensionStructures.java`
- `src/main/java/dev/crossdimensionstructures/GenerationScheduler.java`
- `src/main/java/dev/crossdimensionstructures/IslandFight.java`
- `src/main/java/dev/crossdimensionstructures/IslandState.java`
- `src/main/java/dev/crossdimensionstructures/OriginIsland.java`
- `src/main/java/dev/crossdimensionstructures/Placement.java`
- `src/main/java/dev/crossdimensionstructures/Safety.java`
- `src/main/java/dev/crossdimensionstructures/SeedMirror.java`
- `src/main/java/dev/crossdimensionstructures/Site.java`
- `src/main/resources/META-INF/accesstransformer.cfg`
- `src/main/resources/META-INF/neoforge.mods.toml`
- `src/main/resources/assets/crossdimensionstructures/lang/en_us.json`
- `src/main/resources/assets/crossdimensionstructures/lang/zh_cn.json`
- `src/main/resources/crossdimensionstructures.mixins.json`
- `src/test/java/dev/crossdimensionstructures/DiscoveryTest.java`
- `src/test/java/dev/crossdimensionstructures/IslandTest.java`
- `src/test/java/dev/crossdimensionstructures/SeedOnlyTest.java`
- `src/test/java/dev/crossdimensionstructures/VanillaTest.java`

## 移除

- `docs/crossdimensionstructures-seed-only-server.toml`
- `src/main/java/dev/crossdimensionstructures/GenerationChat.java`
