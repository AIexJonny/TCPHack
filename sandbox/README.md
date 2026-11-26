# 本地恶意样本沙箱（Windows Sandbox）

> 结论：本机 Hyper-V 平台已经在运行，**只差把 Windows Sandbox 功能打开**（需要一次管理员操作 + 重启）。
> 沙箱配置已按「不联网 / 无剪贴板 / 无摄像头麦克风 / 只读挂载」加固完毕，可直接用。

---

## 一、本机现状诊断

| 检查项 | 结果 | 说明 |
|:--|:--|:--|
| 系统版本 | Windows 11 Pro (26200) | 支持 Windows Sandbox |
| Hyper-V 服务 | `vmms` / `vmcompute` / `HvHost` 均 Running | 虚拟化底座已就绪 |
| CPU 虚拟化 | 固件已启用（已检测到 hypervisor） | 无需进 BIOS |
| `WindowsSandbox.exe` | **不存在** | 功能未启用 —— 这就是唯一的缺口 |
| 当前 DSH 会话权限 | 非管理员 | 所以这一步必须你自己点一下 |

**结论：不需要装 VMware/VirtualBox，系统自带的能力就够，且隔离性更好。**

---

## 二、目录结构

```
F:\TCPHack\sandbox\
├── 1-启用沙箱.ps1     一次性：启用功能（管理员）
├── 2-启动沙箱.wsb     每次：双击启动加固沙箱
├── README.md          本文件
├── samples\           放待分析样本  -> 只读挂载为 C:\samples
└── tools\             放分析工具    -> 只读挂载为 C:\tools
```

---

## 三、使用步骤

1. **启用功能**：右键 `1-启用沙箱.ps1` -> 以管理员身份运行 -> 按提示重启。
2. **放样本**：把要分析的 jar / 项目丢进 `samples\`。
3. **放工具**：把便携版 JRE、jadx 等丢进 `tools\`（见第五节，这步很关键）。
4. **启动**：双击 `2-启动沙箱.wsb`，会自动打开 `C:\samples`。
5. **关闭即销毁**：关掉沙箱窗口，里面的一切（包括落地文件、注册表改动）全部蒸发。

---

## 四、加固项逐条说明

| 配置 | 作用 |
|:--|:--|
| `Networking: Disable` | **最重要**。样本无法回连 C2、无法把盗到的 token 发到 Discord webhook |
| `ClipboardRedirection: Disable` | 剪贴板双向关闭，杜绝「往沙箱粘贴真实密码」「样本自动复制走数据」 |
| `VideoInput / AudioInput: Disable` | 关摄像头麦克风，直接废掉「检查电脑硬件」里采集类的那部分 |
| `ProtectedClient: Enable` | 用受保护令牌运行会话，压缩逃逸面 |
| `vGPU: Disable` | 不把显卡透传给沙箱 |
| `MemoryInMB: 4096` | 限制内存，防 fork/内存炸弹拖死宿主 |
| `MappedFolder ... ReadOnly: true` | 样本能读、**不能写回宿主**，切断最直接的逃逸路径 |

---

## 五、必须注意：沙箱里没有 Java，也没有网络

Windows Sandbox 每次都是一台全新的干净系统，**不含 Java**；而我们又把网络关了，所以里面下载不了。

**解决办法**：在宿主上提前准备好便携版 JRE，放进 `tools\`：

1. 下载免安装的 JRE/JDK 压缩包（推荐 Eclipse Temurin，选 **.zip** 而不是 .msi）。
2. 解压后把整个文件夹放进 `F:\TCPHack\sandbox\tools\`，例如 `tools\jre-17\bin\java.exe`。
3. 沙箱里执行：`C:\tools\jre-17\bin\java.exe -jar C:\samples\xxx.jar`

---

## 六、安全红线（请务必遵守）

- **绝不**把真实的 `.minecraft`、浏览器 User Data、`%APPDATA%\discord` 等目录映射进沙箱 —— 这些正是盗号木马的目标。
- **绝不**为了「看它联网干什么」就打开网络。要看网络行为，请单独搭一台只连宿主机虚拟网卡 + INetSim 假 DNS 的 Hyper-V 虚拟机。
- **样本在宿主上要加密存放**（放进带密码的 zip/7z），只在沙箱内解压。你机器上装了火绒，明文的样本 jar 很可能被实时防护直接删掉。
- 如果火绒反复拦截导致样本放不进去：在火绒里对 `F:\TCPHack\sandbox\samples` 加**临时**排除项，分析完立刻取消。
- 关沙箱前把结论记在宿主上（截图 / 手写），因为沙箱内的一切不会保留。

---

## 七、进阶：Hyper-V 虚拟机（更持久）

沙箱是「一次性」的，每次都要重装工具，适合快速验证。如果你要反复、深度分析，建议用 Hyper-V 建一台分析机：

- 装一次 Java/jadx/Procmon/Wireshark，**创建检查点（快照）**，每次分析完直接回滚。
- 网络设为「未连接」或自建的**内部**虚拟交换机（不接外网）。
- 优点：可持久化、可回滚、可抓包；缺点：要自己装系统（约 30 分钟）。

需要的话我可以给你一份建这台虚拟机 + 配置隔离网络的完整步骤。

---

## 八、强烈建议：先做静态分析

你这批项目（`gua`、`AlienV4-Modify-0.9.8-readable`、`Bullww1.1.6beta16.jar.src`、`PhantomShield-Local` 等）**大部分已经是反编译源码**。

- 有源码就先读源码 —— 零风险，且信息量比动态跑一遍更大。
- 只有「混淆过、读不出来」的 jar 才需要真的跑起来。
- 沙箱是**最后一步**，不是第一步。
