# tcp Client (Fabric 1.21.1)

A Fabric client mod for Minecraft 1.21.1.

## Core Requirements
*   **JDK 21** (Mandatory)
*   **Fabric Loom** (Build System)

## Quick Start

**Build:**
```bash
./gradlew build
```
Artifacts are located in `build/libs/`（当前发布产物 **`tcp-1.2.jar` = 28,001,931 B**；
⚠️ 混淆产物 `-obfuscated/-protected` 自 Skija 并入后**未重跑**）。

> **跨平台注意**：本仓库的 Gradle 配置**不含任何平台专有参数**，Linux / macOS 可直接构建。
> 曾经有过 `-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT`（Windows 专有的信任库类型，
> 由 JDK 的微软 crypto provider 提供），会让非 Windows 机器在拉依赖时 SSL 初始化失败，**已移除**
> （已实测：移除后强制 `--refresh-dependencies` 构建仍成功）。
> 若某台机器确实需要它（例如公司代理装了自签根证书），请写进**用户级**
> `~/.gradle/gradle.properties`，**不要提交进仓库**。
>
> **已知的可复现性风险**：`build.gradle` 使用 `fabric-loom:1.9-SNAPSHOT`。
> 实测**无法钉到具体版本** —— `1.9.2` 是 Loom 的内部版本号（构建日志里的 `Fabric Loom: 1.9.2`），
> 并未作为插件坐标发布，钉成 `1.9.2` 会直接构建失败（`No included builds contain this plugin`）。
> 因此若上游覆盖/下架该 SNAPSHOT，别人克隆后可能构建失败。**已知并接受**，暂无解。

**Run Client:**
```bash
./gradlew runClient
```

## ⚠️ Dependencies（本地 `lib/` 依赖）

本项目通过 `flatDir` 引用 `lib/` 下的 jar。**凡被 `build.gradle` 引用的 jar 都不可删除或改名**，
否则构建直接失败。`lib/` 下的 jar 已全部入库，克隆即可构建。

| jar | 是否需要 | 说明 |
|---|---|---|
| `satin-2.0.0.jar` | **必需** | 毛玻璃 + 14 个后处理链；已 `include`（打进产物） |
| `baritone-api-fabric-1.21.1-1.11.2.jar` | **必需（编译期）** | 代码引用 121 处；未 `include`，玩家需自行安装 Baritone |
| `sodium-fabric-0.6.13+mc1.21.1.jar` | **必需（编译期）** | 3 个兼容 Mixin（`required:false`）；未 `include`，属可选依赖 |
| `skija-shared-0.143.17.jar` | **必需** | Skia 的 Java 层；**不是** `include`，靠 `remapJar.doLast` 并入产物（见 `docs/Skija界面迁移.md`） |
| `skija-windows-x64-0.143.17.jar` | **必需（Windows 运行期）** | Skia 原生库（`skija.dll`），并入产物。Linux/macOS 的 3 个平台 jar 仍在 `lib/`，需按 `build.gradle` 注释手动开启 |
| `types-0.2.0.jar` | **必需** | HumbleUI 几何类型（`RRect`/`Point`/`Rect`），Skija 绘制 API 依赖；并入产物 |
| `nether-pathfinder-1.4.1.jar` | **已不再使用** | 已从 `build.gradle` 移除（全库零引用，寻路走自研 `AStarCustomPathFinder`）。文件保留仅为兼容，**可安全删除** |

完整的依赖清单、产物打包项与体积构成见 [`docs/依赖与打包清单.md`](docs/依赖与打包清单.md)。

## Configuration
Configuration files are generated in `tcp/cfg/` under the game run directory.

## 📚 文档（接手前先读）

| 文档 | 内容 |
|---|---|
| [`docs/开发进度.md`](docs/开发进度.md) | **接手入口**：项目当前状态、多人协作规范、踩坑约定、文件索引 |
| [`docs/问题清单.md`](docs/问题清单.md) | **所有未解决问题**（唯一真相源，按主题分组） |
| [`docs/版本记录.md`](docs/版本记录.md) | 每个版本的具体改动与发布流程 |
| [`docs/UI优化方案.md`](docs/UI优化方案.md) | ClickGUI 待优化项与已完成基线 |
| [`docs/Skija界面迁移.md`](docs/Skija界面迁移.md) | **Skija/Skia 界面迁移**：文件清单、四个必踩的坑、开关与回退、HUD 迁移方案 |
| [`docs/水晶开发文档.md`](docs/水晶开发文档.md) | 水晶（`AutoCrystalPlus`）移植分析与实现细节 |
| [`docs/水晶性能优化-安全清单.md`](docs/水晶性能优化-安全清单.md) | 水晶性能优化的等价性论证与禁做清单 |
| [`docs/依赖与打包清单.md`](docs/依赖与打包清单.md) | 全部依赖项与产物打包项（基于真实构建产物解析，含体积构成） |
| [`docs/Bullww缺口报告.md`](docs/Bullww缺口报告.md) | 与竞品的功能缺口对照（历史快照） |
| [`src/main/java/team/tcp/auth/README.md`](src/main/java/team/tcp/auth/README.md) | 客户端授权系统内部设计 |
| [`server/README.md`](server/README.md) | 授权服务端协议、部署与运维 |

> 协作约定：**发现未解决问题必须写进 `docs/问题清单.md`；每次改代码必须更新 `docs/版本记录.md`。**
> 详见 `docs/开发进度.md` 的「多人协作规范」。

## License
MIT
