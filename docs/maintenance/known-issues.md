# 已知问题与维护说明

本文档记录当前仓库状态下已确认的工程与构建限制，便于后续维护与排查。

## 1. `build.gradle` 硬编码本地依赖路径

`build.gradle` 第 15 行的 `instanceMods` 直接指向原作者本机本地整合包 `mods` 绝对路径（非相对或通用路径）：

```groovy
def instanceMods = file('<local-instance>/mods')
```

并从该目录检索以下依赖 JAR：
- `*TerraBlender*.jar`
- `*BiomesOPlenty*.jar`
- `*plaincraft-golden-erdtree-sapling*.jar`
- `*tanshugetrees-fabric-rebuild*.jar`
- `*GlitchCore*.jar`
- `*cloth-config*.jar`
- `giant_natural_additions*.jar`

**影响**：在其他机器或 CI 环境中直接执行 `./gradlew build` 会因为找不到上述路径而失败。本地构建前需准备对应版本依赖（或在后续重构构建脚本时改为标准 Maven / 属性注入）。

## 2. `fabric.mod.json` 缺少 `license` 字段

`src/main/resources/fabric.mod.json` 中尚未声明 `"license"` 字段。虽然不影响 Fabric Loader 加载，但在自动化清单审计或部分发布平台校验时可能被标记为缺少许可证元数据。

## 3. 清单与历史文档版本对齐情况

- `gradle.properties` 中的当前版本号为 `0.7.22`。
- [快照安装说明](../../快照安装说明.md) 中的正式包使用 Gradle 9.4.1 和 Zulu JDK 25.0.5.0.3（`--release 21`）构建。核对 JAR 摘要时请使用相同的编译器版本。
- 根目录下的 `plaincraft-golden-erdtree-sanctuary-manifest.json` 仍保留历史快照生成记录中的 `"version": "0.7.12.8"`。
- 根目录下的 `快照安装说明.md` 顶部列出本轮地形标识。文末旧版实测与 `更新说明-0.7.12.2.md` 对应 `0.7.12.2` 归档包。

## 4. 可选运行期依赖与反射桥接

- **Voxy (`voxy`)**：`VoxyLodSnapshotInstaller` 与 `SnapshotVoxyImporter` 通过反射访问 `me.cortex.voxy.*` 与 `org.rocksdb.*` 内部类；升级 Voxy 大版本时若 `STORAGE_VERSION` 或内部类签名变化，直接注入会主动失败并回退至 `WorldImporter` 或报错提示。
- **VSS (`voxy-server-side-fabric`)**：`VoxySnapshotImportGate` 通过反射调用 `dev.xantha.vss.client.cruise.LodHoldGate`；若包名变更，会在日志输出一条 `[erdtree] VSS LOD hold API not found...` 的 INFO 信息并继续无门控运行。
