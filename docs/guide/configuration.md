# 配置与快照目录说明

## 1. 模组配置文件

位置：`<游戏目录>/config/plaincraft_erdtree_sanctuary.properties`（首次启动若不存在会自动生成）。

```properties
# Restart the game or server after editing.
peacefulZoneEnabled=true
```

| 键名 | 默认值 | 说明 |
|---|---|---|
| `peacefulZoneEnabled` | `true` | 是否启用圣域和平区（在主世界以圣域为中心、半径 `2600` 格范围内禁止/移除敌对生物）。修改后需**重启游戏或服务端**生效。 |

---

## 2. 快照文件目录

黄金树圣域在新世界创建时读取以下目录：

```text
<游戏目录>/config/plaincraft_erdtree_snapshot/
├── disable_voxy_snapshot_injection.flag   # 可选：存在时暂停 LOD 直写、MCA 批量导入和联机远景同步
└── active/
    ├── manifest.json                      # erdtree_snapshot_v1 清单（含 32 点边界高度与区域清单）
    ├── outlets.json                       # V2 的河口数据
    ├── region/
    │   └── r.*.*.mca                      # 模板区域文件（需已剥离结构与计划刻）
    └── voxy_lod/                          # 可选：erdtree_voxy_snapshot_v1 远景快照
        ├── manifest.json
        ├── id_mappings.bin
        └── sections.bin
```

### 快照校验规则（`ErdtreeSnapshotInstaller`）

- 仅对**未初始化的新世界**执行，若目标 `region/r.X.Z.mca` 已存在则拒绝注入（`TARGET_OCCUPIED`）。
- 要求快照格式为 `erdtree_snapshot_v1`、`minecraft = "1.21.1"`、`core_radius = 2000`、`transition_outer_radius = 2600`、模板中心与目标中心均满足 `512` 格对齐，且世界建造高度范围（`min_y` / `max_y`）与 `manifest.json` 一致。
- 快照需满足 `structures = "stripped"` 且 `scheduled_ticks = "cleared"`。

### 暂停 Voxy 远景导入

需暂停远景导入并保留 MCA 地形时，在下列位置创建空文件。

```text
config/plaincraft_erdtree_snapshot/disable_voxy_snapshot_injection.flag
```

标记存在时，`VoxyLodSnapshotInstaller` 返回 `DISABLED`，`.mca` 地形照常加载。旧世界里的 `.pending` 任务会跳过，联机端也暂停远景快照同步。重新提取并核对快照后，移除该标记即可恢复导入。

---

## 3. 运行时生成的世界存档文件

注入完成后，世界存档根目录（`<worldRoot>`）会记录以下状态文件（由代码管理，请勿随意手动删除）：

| 文件 / 目录 | 作用 |
|---|---|
| `plaincraft_erdtree_snapshot.json` | `.mca` 快照注入完成标记（记录中心坐标、区域数、区块数与时间） |
| `plaincraft_erdtree_snapshot.wal` | 注入期间的预写日志；若启动中断，下次加载会据此回滚不完整区域 |
| `plaincraft_erdtree_voxy_snapshot.json` | Voxy LOD 直接注入完成标记（含 `worldId` 与 Section 数） |
| `plaincraft_erdtree_voxy_import/` 与 `plaincraft_erdtree_voxy_import.pending` | 仅在回退到 `WorldImporter` 导入流程时临时创建，导入完成后自动清理 |
| `data/plaincraft_erdtree_sanctuary.dat` | `SanctuarySavedData`：保存中心坐标、外部水系路线及玩家粒子画质偏好 |

---

## 4. Chunky 与 VSS 联动状态

- **Chunky 启动状态桥**：模组通过 JVM 系统属性 `plaincraft.erdtree.voxyImport.state` 向外部预生成工具同步 Voxy 导入状态，取值包括 `active`、`completed`、`failed`、`none`、`pending`、`disabled`。
- **VSS（Voxy Server Side）暂停门控**：客户端导入期间通过反射调用 `dev.xantha.vss.client.cruise.LodHoldGate`（原因键 `plaincraft_erdtree_snapshot`）暂停远景流式请求与解码；未安装 VSS 时静默跳过并在日志记录一次 INFO 提示。
