# 贡献指南（Contributing Guide）

欢迎参与 **PlainCraft Golden Erdtree Sanctuary (`plaincraft_erdtree_sanctuary`)** 的开发与文档维护。

## 开发环境要求

- **JDK**：Java 21
- **Minecraft / Fabric**：`1.21.1` · Fabric Loader `>=0.16.0`（开发编译 `0.19.3`）· Fabric API `0.116.12+1.21.1`
- **构建前提**：由于当前 `build.gradle` 引用本地整合包 `mods` 目录中的依赖 JAR，详见 [已知问题与维护说明](docs/maintenance/known-issues.md)。

## 代码与变更规范

- **维度隔离**：所有群系与地形 Mixin 必须保持主世界白名单隔离（`SanctuaryRuntime#isOverworldSource`），严禁将主世界圣域群系泄露到下界或末地。
- **新世界安全原则**：快照注入仅允许作用于未生成的目标 Region；任何异常路径必须依赖 WAL 清理，禁止覆盖既有世界区域。
- **版本与元数据**：保持 `fabric.mod.json`、`gradle.properties` 及相关文档一致；不要把本机绝对路径或临时 `.bak-*` 文件提交进仓库。
- **和平区兼容**：修改敌对生物拦截逻辑时，确保 `config/plaincraft_erdtree_sanctuary.properties` 中的 `peacefulZoneEnabled=false` 开关仍能完整放行刷怪。

## 提交与评审清单

1. 说明改动背景、涉及模块（MCA 重定位 / Voxy LOD / 程序化水文 / 和平区 / 客户端设置界面）。
2. 若涉及快照格式或半径变更，同步核对 `ErdtreeSnapshotInstaller` 与 `VoxyLodSnapshotInstaller` 的校验逻辑。
3. 更新 `docs/` 下对应的使用或维护文档。
