# TCP Client 授权服务器

独立于游戏客户端的 javac 工程，默认监听 **26800** 端口（可在 `data/server.properties` 里改，无需重编译）。

## 快速开始

双击 `启动服务器.bat`，会给出三个选项：

| 选项 | 用途 |
|---|---|
| **[1] 运行已打包的 JAR** | 最快，日常使用选这个 |
| [2] 从源码编译后运行 | 改过源码时用 |
| [3] 重新打包 JAR 再运行 | 改了源码并想更新 JAR |

**必须在 `server/` 目录下运行**，否则 `data/` 相对路径会对不上。

### 只打包 JAR

双击 `打包JAR.bat`，或手动：

```bash
javac -encoding UTF-8 -d build/classes TransportCrypto.java AuthServer.java
jar --create --file AuthServer.jar --main-class AuthServer -C build/classes .
java -jar AuthServer.jar
```

产物是自包含的 `AuthServer.jar`（约 25 KB，无需任何第三方依赖），
已内嵌 `Main-Class: AuthServer`，双击脚本或 `java -jar` 均可直接运行。

需要 JDK 21。首次启动会自动生成密钥文件与数据目录。

## 目录结构

```text
server/
├── AuthServer.java            主程序（GUI + 网络 + 数据管理）
├── TransportCrypto.java       AES-256-GCM 传输加密（与客户端各一份，算法必须一致）
├── AuthServer.jar             打包产物（可选，用 打包JAR.bat 生成）
├── 启动服务器.bat              菜单式启动（JAR / 源码 / 重新打包）
├── 打包JAR.bat                 只打包不启动
├── 同步令牌到客户端.ps1         把 authToken 一键写入客户端配置
├── 同步令牌到客户端.bat         上面脚本的双击入口
├── README.md                  本文件
├── test/
│   ├── ServerLogicTest.java     核心逻辑回归（21 项，无需服务器）
│   ├── CryptoInteropTest.java   跨端加解密互操作（14 项，无需服务器）
│   ├── EncryptedLinkTest.java   真实 socket 加密链路（9 项，需服务器运行）
│   ├── ActivatorTest.java       激活码全流程（7 项，需服务器运行）
│   ├── CloudBindTest.java       云参设备绑定（4 项，需服务器运行）
│   ├── UpdateProtocolTest.java  自动更新端到端（41 项，自建沙盒）
│   ├── update-test.ps1          上面那个测试的编排脚本（UTF-8 with BOM）
│   ├── 更新协议测试.bat          一键跑自动更新测试（纯 ASCII 启动器）
│   └── 运行测试.bat              一键跑核心测试
├── mods/                      待发布的客户端更新包（由界面按钮生成）
└── data/                      运行时数据
    ├── allowed_hwids.txt      已授权 HWID（每行一个）
    ├── banned_hwids.txt       已封禁 HWID
    ├── dev_hwids.txt          Dev 权限组（可写云参）
    ├── activation_codes.txt   激活码表（码:状态）
    ├── cloud_config.txt       云参数内容
    ├── secrets.properties     令牌与绕过密钥（自动生成，切勿提交）
    ├── server.properties      监听端口（部署时改这里，不用重编译）
    ├── attempts.txt           失败次数与解封时间（跨重启保留）
    ├── expirations.txt        限时激活的到期时间（不在表里=永久）
    ├── update.properties      当前对外发布的客户端版本（含 SHA-256）
    ├── updated_devices.txt    已更新名单：hwid|已下发版本|已确认版本|已下发次数
    ├── audit.log              绕过/封禁审计日志
    └── backup/                自动轮转备份（保留最近 5 份）
```

> **关于 `data/` 里的文件：仓库自带与运行时生成是两回事**（问题清单 #11）
>
> 仓库里 `data/` **只提交 4 个空列表与 `server.properties`**
> （`allowed_hwids.txt` / `banned_hwids.txt` / `dev_hwids.txt` / `activation_codes.txt`），
> 其余文件**都是服务端运行过程中按需生成的**，新克隆的仓库里看不到属于**正常现象**：
>
> | 文件 | 生成时机 |
> |---|---|
> | `secrets.properties` | 首次启动（随机生成令牌与绕过密钥；**不入库**） |
> | `attempts.txt` | 出现第一次验证失败之后 |
> | `expirations.txt` | 生成/使用第一个限时激活码之后 |
| `updated_devices.txt` | 第一次下发更新之后 |
> | `cloud_config.txt` | 第一次在界面上设置云参之后 |
> | `update.properties` | 第一次点「发布客户端更新」之后 |
> | `audit.log` / `backup/` | 出现第一条审计事件 / 第一次写盘之后 |
>
> 因此**不要用「文件在不在」判断某项能力是否实现** —— 请以本 README 的协议表与
> `AuthServer.java` 为准。（此前该清单未区分二者，容易让人误以为功能缺失。）

## 相比原版（mk396-v5.20）的 14 项修复

### 第一轮：数据可靠性

| # | 问题 | 原版行为 | 现在 |
|---|---|---|---|
| 1 | **数据丢失根因** | `saveData()` 用 `FileWriter` 直接截断覆盖，进程中途结束就留下残文件。原 `activation_codes.txt` 第一行 `MK396-TITK9U7A:UNUSED-` 就是残证 | 先写 `.tmp` 再 `ATOMIC_MOVE` 替换，任何时刻中断都不会损坏原文件 |
| 2 | 乱码 | `FileReader/FileWriter` 用平台默认编码（中文 Windows 是 GBK） | 统一 UTF-8 |
| 3 | 僵尸激活码 | `UNUSED-`、`UNUSED `、`unused` 都被当作「已使用」，永远无法激活 | 状态规范化，脏行跳过并在日志里报数 |
| 4 | 并发竞态 | 多个客户端线程同时读写 `HashMap`，会丢数据甚至死循环 | `ConcurrentHashMap` + 写盘串行锁 |
| 5 | 误删无法回滚 | 无备份 | 每次写盘轮转备份，保留 5 份 |
| 6 | 凭据泄漏 | 日志打印完整激活码和 HWID | 只留前 6 位，格式 `TCP-XXXXXX****` |
| 7 | IRC | 常驻 6667 端口 | 已按需求移除 |

### 第二轮：安全加固

| # | 问题 | 原版行为 | 现在 |
|---|---|---|---|
| 8 | **云参令牌可被任何人使用** | 硬编码 `mk396-auth-token-2024`，拿到源码就能拉云参 | `SecureRandom` 生成 **128 位**随机值，存入 `data/secrets.properties` |
| 9 | 缺少受控的绕过通道 | 只能手动往白名单加 HWID | **128 位绕过密钥**，校验通过才放行 |
| 10 | 时序侧信道 | 字符串 `equals` 逐位比较，首个不同字符即返回 | 恒定时间比较 `constantTimeEquals` |
| 11 | **封禁重启即失效** | 尝试次数只存内存 | 持久化到 `attempts.txt`，含自动解封时间戳 |
| 12 | 资源耗尽 | `newCachedThreadPool` 无上限，慢速连接可打爆线程与内存 | 64 并发闸门 + 有界线程池 + 8 秒读写超时 + 8KB 请求上限 |
| 13 | 无审计能力 | 只有内存日志 | `audit.log` 记录绕过与封禁事件 |
| 14 | 密钥明文可读 | — | 权限收紧（POSIX 600 / Windows 隐藏），日志只输出打码预览 |

### 第三轮：传输加密

| # | 问题 | 现在 |
|---|---|---|
| 15 | 明文 TCP，激活码与令牌可被抓包读取 | **AES-256-GCM 认证加密**，密钥由 `authToken` 经 SHA-256 派生；报文带 `E1:` 前缀，5 分钟新鲜度窗口防重放 |

**为什么不用 MD5**：MD5 是摘要不是加密，既不隐藏数据（明文照样在线路上）也无密钥保护（攻击者改完自己算一个新摘要即可通过），且碰撞已被实际攻破。它只能防传输损坏，防不住故意改包。GCM 同时提供机密性、完整性与认证性。

## 密钥管理

首次启动自动生成 `data/secrets.properties`：

```properties
authToken=<32 位十六进制>
bypassKey=<32 位十六进制>
```

- 点界面上的 **「查看密钥」** 按钮可查看完整值。
- `authToken` → 客户端的副本是**编译期常量** `team.tcp.auth.AuthConfig.SERVER_TOKEN`，
  它同时用于拉取云参与派生传输加密密钥。

  ⚠️ **客户端早已不再读取 `tcp/auth.properties`**（`AuthConfig` 已移除本地配置文件机制，
  `load()` 是空实现），所以**往那个文件里写 token 不会生效**。要换令牌必须：
  1. 编辑 `src/main/java/team/tcp/auth/AuthConfig.java` 的 `SERVER_TOKEN`；
  2. 同步服务端 `data/secrets.properties` 的 `authToken` 与 `AuthServer.DEFAULT_AUTH_TOKEN`，
     **三处必须一致**；
  3. 重新构建客户端并重新分发。

  > `server/同步令牌到客户端.ps1` / `.bat` 写的正是那个**已经失效**的 `auth.properties`，
  > 属历史遗留，**用它同步令牌不会有任何效果**（问题清单 #9）。
  > 同理，`tcp/auth.properties` 也已不再用于配置服务器地址与加密开关——
  > 这两项被刻意编译进 jar，以堵死「把 host 指向自建假服务端」和「关闭加密」两条绕过路径。
- `bypassKey` → 填到客户端 `tcp/device.profile`，写作 `byps=<密钥>`，即可跳过 HWID 校验。
  （这一条**仍然有效**：`device.profile` 是客户端会读的文件。）
- **两者泄露任意一个都等于交出访问权限**，已加入 `.gitignore`。

## 绕过通道的安全设计

- 密钥判定**完全在服务端**完成，客户端只是转交。改客户端代码无法通过，除非同时反编译改掉服务端。
- 通过后**只对本次会话放行，不写入永久白名单**——避免绕过被固化。
- 密钥错误同样计入失败次数，**5 次后自动封禁 30 分钟**，防在线暴力枚举。
- 每次成功的绕过都写 `audit.log`。

## 网络协议

纯文本行协议，UTF-8。加密时报文形如 `E1:<base64(nonce||ciphertext+tag)>`，
内层是 `ts=<毫秒>|req=<原始请求>`；未加密报文按明文直接解析（向后兼容）。

| 请求 | 响应 |
|---|---|
| `VERIFY:<hwid>` | `ALLOWED` / `DENIED` / `BANNED` |
| `ACTIVATE:<hwid>:<code>` | `ACTIVATION_SUCCESS` / `ACTIVATION_INVALID` / `ACTIVATION_ALREADY_USED` / `ACTIVATION_FAILED_TOO_MANY_ATTEMPTS` / `HWID_BANNED` |
| `NICK:<hwid>` | `NICK_OK:<昵称>` / `NICK_NONE` / `NICK_DENIED` / `HWID_BANNED` |
| `SETNICK:<hwid>:<昵称>` | `NICK_SET` / `NICK_INVALID` / `NICK_TAKEN` / `NICK_DENIED` / `HWID_BANNED` |
| `BYPASS:<hwid>:<128位密钥>` | `BYPASS_OK` / `BYPASS_DENIED` / `BYPASS_TOO_MANY_ATTEMPTS` / `HWID_BANNED` |
| `AUTH_TOKEN:<token>:<hwid>` | `AUTH_SUCCESS` + 紧随一行云参内容 / `AUTH_FAILED` / `AUTH_HWID_NOT_ALLOWED` / `AUTH_TOKEN_REQUIRES_HWID` / `HWID_BANNED` |
| `SAVE_CLOUD_CONFIG:<hwid>:<config>` | `SAVE_CLOUD_CONFIG_SUCCESS` / `SAVE_CLOUD_CONFIG_PERMISSION_DENIED` / `SAVE_CLOUD_CONFIG_ERROR` |
| `UPDATE:<hwid>:<当前版本>` | `UPDATE_NONE` / `UPDATE_AVAILABLE\|<版本>\|<字节数>\|<SHA-256>` |
| `UPDATE_FETCH:<hwid>:<版本>` | `UPDATE_BEGIN\|<字节数>` + 若干行 base64 + `UPDATE_DONE` |

### 昵称

| 项 | 规则 |
|---|---|
| 长度 | 2~16 个 Unicode 码点（中文一个字算 1） |
| 字符 | 中文/字母/数字/下划线/横杠；禁止空白、控制字符，以及 `:` `|` `=` `#` `/` `\\`（会破坏行协议与数据文件） |
| 唯一性 | 不区分大小写，同一个昵称只能绑一台设备 |
| 存储 | `data/nicknames.txt`，每行 `hwid|昵称` |
| 客户端行为 | 设备已授权但还没昵称时，客户端停在 `NEEDS_NICKNAME`（功能门禁生效），激活框与登录弹窗都会要求填写 |

> 查询昵称失败（旧服务端、网络异常）时客户端**不阻断**已授权用户，只记一行日志。

### 限时激活码

生成激活码时可以选择**有效期**：

| 档位 | 说明 |
|---|---|
| 永久 | 默认，与旧行为一致 |
| 1 / 3 / 7 / 30 天 | 常用档位 |
| 自定义… | 按小时填，上限 10 年 |

**工作机制**：

- 生成时把时长写进激活码状态：`UNUSED|7200000`（毫秒）
- 激活时算出到期时间，记入 `data/expirations.txt`：`hwid:epochMillis`
- `VERIFY` 与云参请求都会检查是否到期；**到期即自动回收**（移出允许名单）
- 服务端启动时也会清理已到期的记录
- **不在 `expirations.txt` 里的设备视为永久授权**，旧数据完全兼容

> 实现注意：时长分隔符刻意用 `|` 而不是 `:`。
> 激活码文件本身是 `code:status` 格式且用 `split(":", 2)` 解析，
> 状态里再出现冒号会被截断丢弃——这个坑实际踩过一次。
> 同理判定"未使用"要用 `startsWith` 而不是 `equals`。

### 激活码格式

`TCP-` + 16 位大写字母数字，例如 `TCP-A1B2C3D4E5F6G7H8`。
共 20 位、36^16 ≈ 8×10^24 种组合，配合服务端的尝试次数限制（5 次即封禁），
在线暴力枚举不可行。

### `AUTH_MISMATCH` 与令牌不匹配

客户端用加密方式发来的报文，服务端解不开时返回 `AUTH_MISMATCH`。
原因几乎总是**客户端编译进的 `AuthConfig.SERVER_TOKEN` 与服务端 `data/secrets.properties`
里的 `authToken` 不一致**。

⚠️ **不要再按旧文档去跑 `同步令牌到客户端.bat`** —— 它写的是客户端已不再读取的
`tcp/auth.properties`，不会有任何效果（问题清单 #9）。正确做法是：
把服务端的 `authToken` 同步进 `src/main/java/team/tcp/auth/AuthConfig.java` 的 `SERVER_TOKEN`
（同时对齐 `AuthServer.DEFAULT_AUTH_TOKEN`），然后**重新构建客户端**。

**令牌不匹配时的表现**（了解它能省很多排查时间）：

| 现象 | 说明 |
|---|---|
| 服务端日志每个请求前都有 `加密报文解密失败` | 最直接的信号 |
| 激活仍然成功 | 客户端收到 `AUTH_MISMATCH` 后会自动改用明文重发 |
| **云参拉不到** | `AUTH_TOKEN` 请求同样解密失败，只能走明文，而服务端明文比对令牌必然失败 |
| 聊天栏提示"授权令牌不匹配" | 客户端会主动提示一次 |

> 早期实现把 `AUTH_MISMATCH` 这种情况退回明文解析，导致 `E1:...` 被当成未知命令，
> 返回 `INVALID_REQUEST`，客户端再显示成"激活码无效"——排查方向被彻底带偏。
> 现在两端都会明确报出令牌问题。

## 客户端静默自动更新

客户端**完全静默**地自我更新：不弹窗、不聊天栏提示、不打断游戏。玩家只会发现"某天启动后功能变了"。

### 发布一个更新（服务端操作）

1. 改 `gradle.properties` 的 `mod_version`（例如 `1.0` → `1.1`），重新构建客户端
2. 打开服务端界面，点 **「发布客户端更新」**，选中 `build/libs/tcp-1.1.jar`
3. 版本号会**自动从 jar 内的 `fabric.mod.json` 读出**（也允许手改），确认即可

服务端会把它复制到 `mods/tcp-<版本>.jar`，算出 SHA-256，写进 `data/update.properties`。
**不需要重启服务端**——发布按钮当场就刷新了运行时的版本信息。

> 版本号只有一个来源：jar 里的 `fabric.mod.json`（由 `mod_version` 注入）。
> 客户端用 `FabricLoader` 读同一个文件来上报自己的版本，两边天生一致。
> 如果手填了一个与 jar 不符的版本号，客户端会永远认为自己是旧版本 → 每次启动都重下更新包。

### 客户端侧流程

```mermaid
sequenceDiagram
    participant C as 客户端
    participant S as 服务端
    C->>C: 授权通过后才启动更新线程（最低优先级）
    C->>S: UPDATE:<hwid>:<当前版本>
    alt 没有更新 / 已达下发上限 / 未授权
        S-->>C: UPDATE_NONE（与"无更新"无法区分，不泄露信息）
    else 有新版本
        S-->>C: UPDATE_AVAILABLE|1.1|10390187|<SHA-256>
        C->>S: UPDATE_FETCH:<hwid>:1.1
        S-->>C: base64 分块 → 写入 tcp/update/tcp-1.1.jar.part
        C->>C: 校验 SHA-256 → 原子改名为 .jar
        C->>C: 登记 JVM 关停钩子（不占用任何游戏资源）
    end
    Note over C: ……玩家正常游戏，更新包静静躺在硬盘上……
    C->>C: 游戏退出 → 钩子拉起解绑的 PowerShell 助手
    C->>C: 助手等进程消失 → 删旧包 → 移新包 → 清暂存目录
```

### 为什么必须"退出时替换"

Windows 上 Fabric 的类加载器会一直持有 `mods/*.jar` 的文件句柄，
运行期间删除/改名一律失败。所以流程只能是：**启动时下到别处 → 退出时再换**。

助手脚本用 `powershell.exe -EncodedCommand`（Base64/UTF-16LE）传递，
彻底绕开 cmd/PowerShell 在中文路径 + GBK 代码页下的乱码问题。

> ⚠️ 助手脚本必须用 `-WindowStyle Minimized`，**不能用 `Hidden`**。
> Java 的 `ProcessBuilder` 走 `STARTF_USESTDHANDLES` + `SW_HIDE` 时
> `powershell.exe` 会直接以 `-1` 退出（实测：Hidden 必失败，Minimized 正常）。
> 改回 Hidden 会让自动更新彻底静默失效——而且失败点被 try/catch 吞掉，极难发现。

### 怎么做到"不反复更新"

三道闸门，任何一道都够用：

| 闸门 | 位置 | 作用 |
|---|---|---|
| 已确认版本 | 服务端 | 客户端上报的版本 == 最新版本 → 记入"已确认"，之后同一个版本永不再下发 |
| 下发次数上限 | 服务端 | 同一版本对同一设备最多下发 2 次（`UPDATE_MAX_SERVE`），推不动就放弃 |
| 暂存复用 | 客户端 | `tcp/update/` 里已有同名且 SHA-256 一致的包时，直接跳过下载 |

关停钩子没跑成（任务管理器强杀）也不会重复下载：包还在 `tcp/update/` 里，下次启动直接复用。

### 安全设计

- **门禁与云参完全一致**：未激活 / 已封禁 / 限时到期 一律拿不到更新包，
  且返回值和"没有更新"一模一样，不泄露"这台设备被拒绝了"
- **完整性靠加密信道 + SHA-256**：SHA-256 是在 AES-GCM 加密信道上返回的，
  客户端下完自己算一遍比对；分块 base64 因此不必再加密（省掉 10MB 级全量加解密）
- **路径校验双重把关**：版本号白名单 `[A-Za-z0-9._-]{1,24}`（不含路径分隔符，天然杜绝穿越）；
  替换助手只接受"暂存目录内 → mods 目录内 \`tcp-*.jar\`"这一种组合
- **发布包自校验**：载入 `update.properties` 时会重算 `mods/` 里那个包的 SHA-256，
  与元数据不符就拒绝发布（宁可不更新，也不把损坏/被篡改的包推给客户端）

### 排障

| 现象 | 原因 |
|---|---|
| 客户端日志有"检测到新版本"但版本没变 | 助手没跑成：确认关停钩子执行了（强杀进程不会有） |
| 每次启动都重下 | 发布的版本号与 jar 内 `fabric.mod.json` 不一致 |
| 服务端日志"已下发 N 次仍未生效，停止重推" | 替换失败已达上限，改完问题后点「清空已更新名单」 |
| 界面「已更新设备」里都是"（未确认）" | 只下发过、客户端还没上报过新版本 |

---

## 运行测试

双击 `test/运行测试.bat`，或手动：

```bash
cd test
javac -encoding UTF-8 -d out ../TransportCrypto.java ../../src/main/java/team/tcp/auth/TransportCrypto.java CryptoInteropTest.java EncryptedLinkTest.java ServerLogicTest.java ActivatorTest.java
java -cp out ServerLogicTest                                    # 21 项，无需服务器
java -cp "out;../build/classes" CryptoInteropTest               # 14 项，无需服务器
java -cp "out;../build/classes" EncryptedLinkTest <authToken>   #  9 项，需服务器运行
java -cp "out;../build/classes" ActivatorTest <authToken>       #  7 项，需服务器运行
                                                                #      含"令牌不匹配"场景
```

### 自动更新端到端测试

双击 `test/更新协议测试.bat`。它**完全在临时沙盒里跑，不碰 `server/data`**：

```text
%TEMP%\tcp-update-e2e\
  data\    测试令牌 / 测试 HWID / 更新元数据
  mods\    伪造的 tcp-1.1.jar
  client\  模拟游戏目录（客户端在这里下载、暂存、替换）
```

共 **41 项**，其中最后 3 项由第二个 JVM 校验——
因为"退出时替换"本来就发生在进程退出之后，只能事后检查磁盘：

| 分组 | 内容 |
|---|---|
| UpdateInfo 解析（13 项） | 路径穿越、畸形 SHA-256、越界体积、超长版本号…… |
| UpdateInstaller 路径校验（3 项） | 越界来源必须被静默拒绝；开发环境（classes 目录）必须跳过 |
| 真实联网（8 项） | 未授权设备问不到 / 已授权拿到并下载 / SHA-256 一致 / 不反复下发 |
| 退出后校验（3 项） | 新包真的进了 `mods\`、暂存目录被清理、越界路径未被误删 |

注意 `CryptoInteropTest` 与 `EncryptedLinkTest` 的类路径里**必须包含服务端类**——
服务端与客户端各有一份 `TransportCrypto`，测试要同时加载两份才能验证互通。

## 维护备注

- `同步令牌到客户端.ps1` **必须保存为 UTF-8 with BOM**。
  Windows PowerShell 5.1 在中文系统上默认按 GBK 读取 `.ps1`，
  没有 BOM 时中文注释会变乱码并触发 `Missing closing '}'` 之类的解析错误。
  用编辑器改这个文件时请保留 BOM。
- 服务端 JAR 正被运行时**无法重新打包**（Windows 会锁住文件）。
  遇到 `The process cannot access the file` 就先停服务端。
- 客户端生成的 `auth.properties` 注释早期是乱码：`Properties.store()` 会把非 ASCII
  再转义一次。现已改为直接手写 UTF-8 文本，注释可读。

## 仍然存在的限制（务必知悉）

- **协议明文部分仍可被中间人看到**：加密只在客户端配置了正确 `token` 时生效。
  若客户端 `encrypt=false` 或 token 不匹配，会自动回退明文，此时激活码在网络上是可见的。
  公网部署**必须**再套一层 TLS 或 SSH 隧道。
- **登录尝试上限是内存 + 文件的混合态**：`attempts.txt` 会在启动时清理已过期的记录，
  若手动删除该文件，封禁状态会丢失。
- **服务器监听所有网卡**。只在本机使用时，可把 `new ServerSocket(PORT)` 改成绑定 `127.0.0.1`。
- 客户端模组的授权最终都可被绕过，**真正的防线是云参**：把尽可能多的关键参数放进云参，
  绕过验证的人拿到的是一个没有参数的空客户端。

## 创意工坊（主菜单背景图）

`WorkshopServer.java`，与授权服务器**同进程**启动（`AuthServer.main()` 里调 `WorkshopServer.startAsync()`），
默认监听 **26801**。它自己也能 `java -cp` 单独跑（有 `main`），但单独跑时没有授权数据，会拒绝所有上传。

### 配置（`data/server.properties`）

| 键 | 默认 | 说明 |
|---|---|---|
| `workshop.port` | 26801 | HTTP 监听端口 |
| `workshop.maxTotalMb` | 5120 | 图片总容量上限（5 GB），超过即停收新图 |
| `workshop.maxFileMb` | 20 | 单张图片上限（**硬上限 20，只能调低不能调高**） |
| `workshop.adminToken` | 随机生成 | 审核页口令；缺失或少于 12 位时自动生成 24 位十六进制并写回文件 |

启动日志会打印一行管理页地址，形如
`http://<host>:26801/workshop/admin?token=<token>`。

### 接口

| 方法与路径 | 说明 |
|---|---|
| `GET /workshop/ping` | 存活探测 |
| `GET /workshop/list` | 目录 JSON：`ok / usedBytes / maxBytes / maxUploadBytes / accepting / items[]` |
| `GET /workshop/img/<id>` | 原图，带 `ETag`、`304`、`immutable` 缓存头 |
| `GET /workshop/thumb/<id>` | 384×216 封面图 |
| `POST /workshop/upload` | 上传；请求头 `X-HWID` / `X-Name` / `X-Nick`（中文需 URL 编码），体为图片原始字节 |
| `GET /workshop/admin?token=` | 审核页（待审缩略图 + 通过/驳回） |
| `GET /workshop/admin/decide?token=&id=&action=approve\|reject` | 审核动作 |

错误体统一为 `{"ok":false,"error":"CODE","message":"中文提示"}`。

### 上传校验顺序

1. 每 IP 每分钟 6 次 → HWID 字符合法 → `workshopAccessAllowed(hwid)`（封禁 / 未授权 / 已过期一律拒）
2. 每 HWID 每天 12 次 → 待审 ≤200、已发布 ≤3000
3. `Content-Length` 预检 + 流式计数硬挡（**上传字节数超 20 MB 直接断**，不缓存到磁盘）
4. 魔数（PNG/JPEG/GIF/BMP）→ **读文件头拿尺寸**做解压炸弹防护（像素 >6400 万即拒，不解码）
5. `ImageIO` 真解码 → 边长 ≥64 → 像素再判一次（兜底）
6. 统一重编码为 PNG（透明通道透传；最长边 >4096 才等比缩小，只缩不放）→ 重编码结果 >24 MB 拒 → SHA-256 去重
7. 总容量检查：`usedBytes + 新图字节 > maxTotalMb` → `507 CAPACITY`
8. 落盘 `workshop/pending/<id>.png` + `<id>.thumb.png` + `<id>.meta`

审核通过才移动进 `workshop/approved`，客户端 `list` 只看到已通过的。

### 目录

```text
workshop/
├── approved/   已发布（<id>.png + .thumb.png + .meta）
├── pending/    待审核
└── tmp/        启动时清空
data/workshop-audit.log   审核与上传审计
```

`<id>` 固定 16 位小写十六进制；读盘前一律先做字符集校验，防路径穿越。

### 抗 DDoS / CC

- 固定 6 线程池 + 256 队列 + `AbortPolicy`；请求总信号量 24，图片并发 8，**单 IP 并发连接 6**
- 定窗限流（分钟级 + 天级两种粒度）：ping 120 / list 90 / img+thumb 240 / upload 6 / admin 30
- 超限累计 20 次 → 该 IP 封 15 分钟（内存表，后台 60 秒清理一次）
- `sun.net.httpserver.maxReqTime=20`、`maxRspTime=60`、`idleInterval=40`
  **必须在 `HttpServer.create` 之前设置**，配置项才生效
- 公网部署仍建议在前面放 Nginx / Cloudflare 做连接级限速与 TLS

### 客户端

- 主菜单 → 外观 → 标题栏「创意工坊」
- 图片缓存在 `tcp/workshop/{img,thumb}`，索引 `index.dat`
- 服务器地址读 `tcp/cfg/workshop.cfg`（默认 `AuthConfig.getHost()` + 端口 `AuthConfig.getPort()+1`）
- 选中即写入 `mainmenu.cfg` 的 `backgroundMode=WORKSHOP` 与 `workshop=<id>`
