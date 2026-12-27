<div align="center">

# 🌳 云游四海 · 黄金树圣域

### PlainCraft Golden Erdtree Sanctuary

为「云游四海」整合包打造的黄金树圣域核心模组：支持 `.mca` 地形快照与 Voxy LOD 快速重定位注入、四档群系、可配置和平区与懒加载巨树退路。

[![Version](https://img.shields.io/badge/Version-0.7.18-gold?style=flat-square)](gradle.properties)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62b47a?style=flat-square)](https://www.minecraft.net/)
[![Fabric Loader](https://img.shields.io/badge/Fabric%20Loader-%3E%3D0.16.0-dbd0b4?style=flat-square)](https://fabricmc.net/)
[![Java](https://img.shields.io/badge/Java-21-orange?style=flat-square)](https://adoptium.net/)
[![License](https://img.shields.io/badge/License-%E6%9C%AA%E5%A3%B0%E6%98%8E-lightgrey?style=flat-square)](docs/maintenance/known-issues.md)
[![GitHub Stars](https://img.shields.io/github/stars/My-World-Traveling-the-World/PlainCraft-Golden-Erdtree-Sanctuary?style=flat-square)](https://github.com/My-World-Traveling-the-World/PlainCraft-Golden-Erdtree-Sanctuary/stargazers)
[![GitHub Issues](https://img.shields.io/github/issues/My-World-Traveling-the-World/PlainCraft-Golden-Erdtree-Sanctuary?style=flat-square)](https://github.com/My-World-Traveling-the-World/PlainCraft-Golden-Erdtree-Sanctuary/issues)

[文档中心](docs/README.md) · [玩法机制](docs/guide/gameplay.md) · [配置说明](docs/guide/configuration.md) · [已知问题](docs/maintenance/known-issues.md) · [云游四海主页](https://github.com/My-World-Traveling-the-World)

</div>

---

## ✨ 核心特性

- **新世界快照快速重定位（`ErdtreeSnapshotInstaller` / `McaRegionRelocator`）**
  - 从 `config/plaincraft_erdtree_snapshot/active/` 读取 `erdtree_snapshot_v1` 快照，支持 1–6 线程并发二进制 `.mca` 区块坐标重定位、WAL 事务保护与标记文件记录。
  - 仅在尚未注入且目标 Region 未生成的新世界执行，拒绝覆盖已存在的 `.mca` 区域文件。
  - 选点在距离世界原点 `10,000–23,000` 格、按 `512` 格（Region）对齐的 64 个候选中心中，依据 `manifest.json` 的 32 点边界高度指纹匹配地形高度差最小的中心（无边界指纹时回退低起伏地形选点 / 气候评分）。
- **Voxy LOD 远景直接注入与回退（`VoxyLodSnapshotInstaller` / `SnapshotVoxyImporter`）**
  - 将 `erdtree_voxy_snapshot_v1`（LOD 0–4 级 `id_mappings.bin` 与 `sections.bin`）按目标中心重算 Section Key 后，直接通过临时暂存库原子写入 Voxy RocksDB，跳过耗时较长的 `WorldImporter`。
  - 与圣名城合装时，黄金树在主世界加载的默认阶段先写库并关闭句柄，完成标记包含映射文件的 SHA-256。圣名城在后续阶段核对世界、映射与分区边界，再追加自身远景。两份快照宜用同一来源库一起提取。
  - 单机 MCA 回退与联机快照导入共用一个后台队列。队列中的任务拿到时段后重新确认世界，联机导入在读取或写入本地标记失败时也归还世界引用。
  - 联机导入先核验映射和远景分区两个文件的 SHA-256，再用原文件句柄从头读取。校验期间可取消。摘要损坏时在注册映射和写入远景之前退出。
  - 支持联机客户端通过 `SanctuarySnapshotPayload` 网络包触发本地 Voxy 导入，并经反射桥接 `dev.xantha.vss.client.cruise.LodHoldGate` 暂停 VSS 流式加载避免并发冲突。
  - `config/plaincraft_erdtree_snapshot/disable_voxy_snapshot_injection.flag` 存在时状态为 `disabled`，暂停预制 LOD 直写、从 MCA 批量导入和联机远景同步。地形照常加载。移除标记后，预制快照缺失时允许回退到 `WorldImporter`。
  - 单机回退导入与圣名城共用一个导入时段，排队后再次核对世界。导入未启动时仅清理已创建的服务，启动后由导入器配对释放世界引用。
- **程序化圣域布局、外部水系与懒加载树苗退路**
  - `SanctuaryLayout` 定义核心空地半径 `480`、主体半径 `2000`、过渡环外沿半径 `2600`（`MAX_RADIUS = 2600`），涵盖主河、支流、小溪、湖泊、麦田、花田、山丘、悬崖、峡谷、台地、穿山河道隧道与外部水系连接（`SanctuaryExternalHydrology`，搜索半径 `4200`）。
  - 4 个专属群系（`erdtree_sanctuary`、`erdtree_sanctuary_core`、`erdtree_sanctuary_outer`、`erdtree_sanctuary_transition`）配合主世界 `BiomeSource` 白名单隔离，防止污染下界与末地。
  - 当未安装 `.mca` 快照时，自动回退调用 `plaincraft_erdtree_sapling` 的 `ErdtreeGenerationManager.activateLazy(...)` 按区块加载进度流式生成黄金树。
- **集成和平区（`SanctuaryPeacefulZone`）**
  - 默认开启，在主世界 `2600` 格圣域半径（含过渡带）内清除敌对生物群系生成表，并在实体加入世界、区块生成与 Tick 边界巡检时拦截或移除敌对生物（在 `fabric.mod.json` 中声明 `breaks: plaincraft_erdtree_peaceful_zone`）。
- **圣域粒子与环境音效**
  - 内置 4 种专属粒子（`gold_leaf`、`white_gold_mote`、`gold_spark`、`gold_wisp`）及环境音效，支持按玩家独立调整 5 档画质。

---

## 🧭 新世界初始化流程

```mermaid
flowchart TD
    A["主世界 ServerWorldEvents.LOAD"] --> B["标记主世界 BiomeSource 白名单"]
    B --> C{"是否为未初始化新世界?"}
    C -->|"否"| D["读取 SanctuarySavedData 恢复布局与外部水系"]
    C -->|"是"| E["64 候选点边界指纹 / 低起伏选点 (512 对齐)"]
    E --> F{"active/manifest.json 是否存在?"}
    F -->|"存在"| G["McaRegionRelocator 多线程重定位 .mca"]
    G --> M{"已暂停 Voxy 快照导入?"}
    M -->|"是"| L
    M -->|"否"| H{"可直接写入 Voxy LOD 快照?"}
    H -->|"是"| I["VoxyLodSnapshotInstaller 直接写入 RocksDB"]
    H -->|"已安装 Voxy，直写不可用"| J["通过硬链接交给 WorldImporter"]
    H -->|"缺少 Voxy"| L
    F -->|"不存在"| K["启动 plaincraft_erdtree_sapling 懒加载生成"]
    D --> L["注册 SanctuaryPeacefulZone 与服务端 Tick"]
    I --> L
    J --> L
    K --> L
```

---

## 🔗 依赖与兼容

| 模组 | 关系 | 版本要求 |
|---|---|---|
| Minecraft | 必需 | `1.21.1` |
| Fabric Loader | 必需 | `>=0.16.0`（构建使用 `0.19.3`） |
| Fabric API | 必需 | `*`（构建使用 `0.116.12+1.21.1`） |
| Java | 必需 | `>=21` |
| TerraBlender (`terrablender`) | 必需 | `>=4.1.0.0` |
| Biomes O' Plenty (`biomesoplenty`) | 必需 | `>=21.1.0.0` |
| Giant Natural Additions (`giant_natural_additions`) | 必需 | `>=1.0.0` |
| PlainCraft Golden Erdtree Sapling (`plaincraft_erdtree_sapling`) | 必需 | `>=1.5.0` |
| Tan's Huge Trees (`tanshugetrees`) | 推荐 | `*` |
| 旧版独立和平区 (`plaincraft_erdtree_peaceful_zone`) | 冲突 | `*`（已集成至本模组） |

---

## 📚 文档导航

- [文档中心](docs/README.md)
- [配置与快照目录说明](docs/guide/configuration.md)
- [玩法、命令与快捷键](docs/guide/gameplay.md)
- [已知问题与构建注意事项](docs/maintenance/known-issues.md)
- [历史快照安装说明（0.7.12.2）](快照安装说明.md) · [历史更新说明（0.7.12.2）](更新说明-0.7.12.2.md)
- [贡献指南](CONTRIBUTING.md)
---

## 🧩 云游四海生态

本项目属于 **[云游四海（PlainCraft）](https://github.com/My-World-Traveling-the-World)** Minecraft 1.21.1 Fabric 开源模组生态：

- 🌏 **[云游四海组织主页](https://github.com/My-World-Traveling-the-World)** — 全生态 44 个公开模组/组件索引与世界生成架构总览
- 🔌 **[PlainCraft-Worldgen-API](https://github.com/My-World-Traveling-the-World/PlainCraft-Worldgen-API)** — 公共世界生成与负载协同前置契约（`roadweaver_api`）
- 🌊 **[Streams-Reflowing](https://github.com/My-World-Traveling-the-World/Streams-Reflowing)** → 🏯 **[PlainCraft-Great-Wall](https://github.com/My-World-Traveling-the-World/PlainCraft-Great-Wall)** → 🛤️ **[Roadweaver-Remastered](https://github.com/My-World-Traveling-the-World/Roadweaver-Remastered)** — 主世界严格串行生成核心三部曲
