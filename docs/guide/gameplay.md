# 玩法、命令与快捷键指南

## 1. 圣域空间布局与群系分区

黄金树圣域在主世界中生成一个**512 格对齐**的圆形区域（距出生点 `10,000–23,000` 格）：

- **中心空地**：半径 `480` 格（`CORE_CLEARING_RADIUS`）
- **主体圣域**：半径 `2000` 格（`BASE_RADIUS`）
- **自然过渡带**：半径 `2000–2600` 格（`MAX_RADIUS = 2600`）

圣域内定义了 4 种群系：

| 群系 ID | 中文名 | 主要分布 |
|---|---|---|
| `plaincraft_erdtree_sanctuary:erdtree_sanctuary_core` | 黄金树圣域·圣树之庭 | 内圈空地（`r < 560`）、麦田、河道与花田区域 |
| `plaincraft_erdtree_sanctuary:erdtree_sanctuary` | 黄金树圣域 | 中等林木密度地带 |
| `plaincraft_erdtree_sanctuary:erdtree_sanctuary_outer` | 黄金树圣域·外围林地 | 外围（`r > 1450`）或高森林噪声区域 |
| `plaincraft_erdtree_sanctuary:erdtree_sanctuary_transition` | 黄金树圣域·自然过渡带 | 过渡环（`2000 <= r <= 2600`） |

> 所有群系仅通过 `SanctuaryRuntime` 的主世界 `BiomeSource` 白名单注入，不会影响下界、末地或其他自定义维度。

---

## 2. 和平区机制

当 `peacefulZoneEnabled=true` 时，主世界圣域范围（`r <= 2600`）内的敌对生物会被四道防线拦截：

1. **群系刷怪表清理**：移除上述 4 个圣域群系上的 `MobCategory.MONSTER` 生成项；
2. **实体入世界拦截（`ServerLevelMixin#addEntity`）**：阻止敌对实体直接加入圣域区块；
3. **区块加载流过滤（`ServerLevelMixin#addLegacyChunkEntities` / `addWorldGenChunkEntities`）** 与 `ServerEntityEvents.ENTITY_LOAD`；
4. **边界巡检（`MobMixin#tick`）**：每 16 tick 检查一次从外部走入圣域的敌对生物并移除。

该保护仅限于**主世界圣域内**，圣域之外及其他维度刷怪照常运行。

---

## 3. 快捷键与命令

### 快捷键

| 默认键位 | 名称 | 功能 |
|---|---|---|
| `G` | 打开黄金树圣域设置 (`key.plaincraft_erdtree_sanctuary.settings`) | 打开「黄金树圣域粒子画质」界面，按玩家独立设置粒子档位 |

### 粒子画质档位（`ParticleQuality`）

| 档位 | 每次预算 | 刷新间隔（tick） | 说明 |
|---|---|---|---|
| `OFF` | `0` | `20` | 关闭圣域环境粒子 |
| `LOW` | `4` | `10` | 低密度粒子 |
| `MEDIUM` | `7` | `7` | 中等密度粒子 |
| `HIGH` | `11` | `5` | 默认档位 |
| `CINEMATIC` | `18` | `3` | 电影级高密度粒子 |

### 命令列表

| 命令 | 权限要求 | 说明 |
|---|---|---|
| `/erdtree sanctuary locate` | OP 等级 `2` | 查询主世界圣域中心，确认存档已有树心城后附上抱枝门入口坐标 |
| `/erdtree sanctuary guide` | 树心城附近的玩家 | 查询当前层灯亭、上下行水梯方位及冠顶路线 |
| `/erdtree sanctuary particles` | 所有玩家 | 查看当前玩家的圣域粒子画质设置 |
| `/erdtree sanctuary particles <off\|low\|medium\|high\|cinematic>` | 所有玩家 | 设置当前玩家的圣域粒子画质（支持通过 `G` 键界面按钮调用） |

---

## 树心城与八封信

使用 0.7.21 与第二十轮地形新建世界。用 `/erdtree sanctuary locate`（权限等级 2）查询圣域中心 X、Z 和抱枝门入口。由中心向东 20 格、向南 170 格到达门前，站立时脚部高度为 Y74。沿亮起的石径向北走进根下灯市。

已有 0.7.19 或 0.7.20 树心城的世界可以直接升级。模组优先查看摊主入驻记录。首次到访前，模组会在主世界加载时异步读取存档中西南灯亭的方块实体，按同层相邻的木桶和讲台识别树心城。V1 和第十五轮地形的 `locate` 只显示圣域中心。

每层西南角的白金灯亭都有一封信。以圣域中心为基准，摊主脚下地砖位于 X−8、Z−10。白天和夜晚都可用绿宝石交易，讲台可以读信，柜台正面的木桶里有补给。沿浅蓝色水梯上行，到站后换到井的另一侧，也可走环梯。最后一封信会引向日轮殿的回礼。

| 地面 Y | 街区 | 摊主 | 货物 |
|---|---|---|---|
| 83 | 根下灯市 | 阿穗 | 面包、蜂蜜瓶 |
| 203 | 琥珀街 | 珀生 | 黄色玻璃、望远镜 |
| 363 | 织叶里 | 织秋 | 淡蓝色羊毛、青色旗帜 |
| 523 | 药香廊 | 青芷 | 矢车菊、盛开的杜鹃花丛 |
| 723 | 风铃集 | 阿铎 | 锁链、音符盒 |
| 883 | 白羽巷 | 白翎 | 箭、白色旗帜 |
| 1003 | 星图坊 | 怀曜 | 灯笼、指南针 |
| 1123 | 云间书院 | 叶书 | 纸、书与笔 |

主世界圣域中心 X、Z 各 360 格内可以用 `/erdtree sanctuary guide` 查找柜台和换乘方向。八处下行水梯在岩浆块上方形成下行气泡柱时保护玩家落脚。到达 Y1253 冠顶平台，向东穿过五格宽的灯门可直达日轮殿。南北灯门通向枝街。

非旁观玩家接近 32 格内，摊位所在区块进入实体模拟且实体读回完成后，每 40 游戏刻检查一次。摊位需要保留原有的铜地板、讲台和木桶。首次入驻会记录楼层，已登记的摊位连续两轮缺员且站位空闲时补回摊主。木桶补给和殿内回礼由同一世界的玩家共享。

## 4. 无快照时的懒加载退路

如果游戏目录中未放置 `config/plaincraft_erdtree_snapshot/active/manifest.json`，模组会在不崩溃的情况下自动调用 `plaincraft_erdtree_sapling` 的 `ErdtreeGenerationManager.activateLazy(...)`，按玩家加载的区块逐步生成黄金树，同时保留程序化地形与外部水系连接。
