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
| `/erdtree sanctuary locate` | OP 等级 `2` | 查询当前世界黄金树圣域的中心坐标 `X` / `Z` |
| `/erdtree sanctuary particles` | 所有玩家 | 查看当前玩家的圣域粒子画质设置 |
| `/erdtree sanctuary particles <off\|low\|medium\|high\|cinematic>` | 所有玩家 | 设置当前玩家的圣域粒子画质（支持通过 `G` 键界面按钮调用） |

---

## 4. 无快照时的懒加载退路

如果游戏目录中未放置 `config/plaincraft_erdtree_snapshot/active/manifest.json`，模组会在不崩溃的情况下自动调用 `plaincraft_erdtree_sapling` 的 `ErdtreeGenerationManager.activateLazy(...)`，按玩家加载的区块逐步生成黄金树，同时保留程序化地形与外部水系连接。
