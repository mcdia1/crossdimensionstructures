# 实现说明

## 来源与坐标

- 服务端在 ServerStartedEvent 为当前主世界创建调度器。ChunkEvent.Load 和 ChunkWatchEvent.Watch 只加入坐标。放置票据申请的主世界区块不会连锁扩大扫描，玩家看到这些区块时可正常核查。ServerTickEvent.Post 负责扫描及写入。停服或主世界卸载后释放票据和实例。
- SeedMirror 使用每个来源维度的 ChunkGeneratorStructureState、possibleStructureSets 和 placement.isStructureChunk 初筛。ChunkGenerator.createStructures 在独立 ProtoChunk 上运行原版结构集权重、群系筛选与地形约束，不会向源维度申请真实区块。只有命名空间、维度、类别、StructureStart.isValid 及起始区块均相符时才提交 MirrorTask。
- 每个任务只记录 ID、起始区块、类型和源种子。写入前再次核查当前来源维度的种子与原版起点。所有结构均保留源组件 X/Z、相对高度、方向及分支。主世界以起始区块中心 WORLD_SURFACE_WG 高度为基准。要塞基底上移一格，废弃传送门基底下移一格，堡垒遗迹使用 groundLevelDelta。Layout.translate 对每件调用 move(0,dy,0)，同步调整拼图 junction 的 sourceGroundY。
- 下界要塞和堡垒遗迹共用原版 nether_complexes 集合。需要原版判定后的实际类别。化石来自 nether_fossils，废弃传送门只接收 ruined_portal_nether，末地城来自 end_cities。保留原版末地城高度和外岛限制。忽略所有主世界候选和引用，不改写原版注册资源。
- 每 tick 最多扫描 24 个坐标，累计 2 次生成器调用或约 3 毫秒后，在坐标边界让出。一个坐标的两个维度均完成后再判断预算。单次调用无法中断。待扫描坐标按顺序持久化去重，运行时另缓存最近 131072 个已核查区块。已同步站点长期记录。

## 放置及恢复

- 采用 FULL 票据和服务端主线程按区块裁剪。单个任务的水平范围包含处理器余量和两格缓冲，最多 576 个区块。等待实体加载并核对区块对象。预算限制处理速度，不改变起点。超过 6000 tick 则退出。允许原版结构和玩家建筑重叠，直接写入时跳过基岩、已有方块实体、原版保护标签及玩家占用位置。
- 要塞、堡垒、末地城运行组件 postProcess 并处理标记。化石和废弃传送门的原版覆盖会扩大裁剪区，因此采用裁剪后的模板放置。废弃传送门的原版蔓延和滴柱在缓冲区计算后逐区块写回。保留 afterPlace、流体调度和形状更新。模板、处理器及战利品的内部随机性仍由游戏处理，不用于新增起点。
- 存档格式升级到 5。按旧版本读取队列、持久化起点与按玩家记录的原版进度。首次写入前通过 NeoForge IOUtilities 的同一写入队列保存 PLACING 检查点。重载时 PLACING 转为 PARTIAL，防止重复生成掉落、生物和战利品。已保存但尚未写入的任务可再次确认。区块、实体和 SavedData 的文件写入没有共同事务。
- BridgeMixin 与 FortressMixin 仅在 LayoutScope 内隔离末地船和要塞权重的可变状态。访问转换器公开要塞内部类型、传送门装饰方法和 SinglePoolElement.getTemplate。成品不分发游戏类、模板或原版资源。

## 容器

StructureContainers 按区块从 TemplateStructurePiece 或 SinglePoolElement 获取模板。先应用组件镜像、旋转和位移，再按区块裁剪，保留原始 NBT。要塞的程序化宝箱在首次 setBlock 时加入。Placement 将对应位置的写入和 getBlockEntity 路由到暂存实体，避免原版模板清除物品、临时屏障及后续组件覆盖容器。已有世界库存对清空操作不可见。

afterPlace 完成后写入真正的方块和方块实体，校验类型，恢复数据并标脏。先使用组件写入的战利品表，再读取模板的 LootTable，最后对缺少标记的箱子使用对应结构的原版表。末影箱不绑定战利品表。末地船酿造台从模板保留 Items 与物品组件。复制不会重现其他维度已被玩家打开、搬空或改造后的内容。

## 刷怪与进度

只在主世界服务端主线程处理 LevelEvent.PotentialSpawns、SpawnPlacementCheck 与 FinalizeSpawnEvent。结构组件索引限定范围，要塞还允许整体边界内下方为地狱砖块的位置。末地城组件重叠时退出额外补刷。要塞读取注册表的 MONSTER 覆盖，骷髅类按下界方块光照阈值和地面条件处理。下界化石与废弃传送门没有专属刷怪表，使用同 X、Z 及换算后的 Y 查询来源群系。旧记录若缺少来源高度，使用 64 作为基准。

堡垒遗迹的原版 spawn_overrides 为空。为实现击杀后的自然补充，在堡垒组件内提供稳定的 SpawnerData 实例。猪灵、疣猪兽、猪灵蛮兵和岩浆怪的相对权重依次为 9、2、1、2，组大小分别为 1–3、1–2、1、1–2。这些值只用于生物候选选择，不参与结构选址。候选仍由 NaturalSpawner 选择和复核。猪灵和疣猪兽通过免疫僵尸化标志保留身份。

末地城的 Sentry 标记仍创建初始潜影贝。ShulkerMixin 包装 hitByShulkerBullet 中的传送调用，先判断是否为主世界复制的个体，再执行原版传送，随后跳过复制分支。旧个体按保存的已完成末地城组件识别。Discovery 继续用 PlayerAdvancements.award 调用原版位置进度，已达成进度或授予成功后才在存档中记录。

## 主岛与龙战

COMMON 配置在标题界面可用，客户端通过 IConfigScreenFactory 注册 NeoForge 的 ConfigurationScreen。游戏逻辑只读服务端配置。generate_origin_island 控制 OFF 阶段能否开始。以原点为中心对 7×7 个地表采样点取最高值，加 32 格，至少为 60，并按维度高度留出上下空间。原点生成范围半径 96，建造时用临时票据等候 13×13 个区块及实体就绪。

主岛按列读取真实末地生成器的中心地形，复制末地石。SpikeFeature 提供十根柱子的分布、顶部、笼子和水晶。柱身从世界最低层上方逐 16 格写入，保留基岩和保护方块。原版 EndPodiumFeature 处理祭坛。IslandFight 只绑定专属末影龙，CrystalMixin 仅为标记水晶提供战斗对象。真正末地的战斗管理器保持原样。GatewayMixin 仅接管带模组标记的主世界折跃门，借助 GatewayAccess 调用实际末地的外岛落点搜索。

击杀回调要求匹配战斗阶段和龙的 UUID。祭坛开放、奖励和折跃门在 KILLED 阶段处理。击杀数、奖励轮次和龙蛋标志独立记录，箱子额外标注轮次。已开放的旧版祭坛不会追发旧奖励，下一次胜利仍可获得首枚龙蛋。若位置暂被占用会延迟并重试。

OPEN 阶段隔 10 刻检查已加载祭坛，不强载闲置场地。仪式保存四个水晶 UUID，依次经过 CHARGING、RESTORING、SUMMONING，并保留柱索引、分段游标和时间。中断时解除光束及无敌状态并重开祭坛。完成时消耗四颗仪式水晶，调用原版 SUMMONED_ENTITY 判据。复活龙使用已经通关的经验奖励规则。柱顶水晶有稳定标识，重复修复时复用现存水晶。
