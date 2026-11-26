# Skija(Skia) 界面迁移交接文档

> **一句话状态**：灵动岛已全量 Skija 且实机验证通过（锯齿消失）；ClickGUI / HUD 会话已回退到 `Render2DUtil` 批处理（模组自绘主菜单已于 2026-11-06 移除，回原版 `TitleScreen`）；HUD 元素迁移方案已定、未动工。
> 本文所有结论都能在 `src/main/java/team/tcp/api/utils/skia/` 的 6 个文件与 `build.gradle` 中逐条指认（文件:行号）。
>
> **路径约定**：全文路径相对仓库根；行号按 `node fs` 逐行统计（这些文件多为 LF 结尾，PowerShell `Get-Content` 计数会偏小，改文档时别用它数行）。
> 除 `api/utils/skia/` 与 `build.gradle` 外，其余文件所在目录：HUD 元素与灵动岛 = `src/main/java/team/tcp/mod/modules/impl/client/`；
> 主菜单 = 已整体移除（`gui/mainmenu/` 与 `MainMenuSkia.java`，2026-11-06 回原版 `TitleScreen`）；ClickGUI = `src/main/java/team/tcp/mod/gui/ClickGuiScreen.java`；
> HUD 基类 = `src/main/java/team/tcp/mod/hud/HudElement.java`；Mixin = `src/main/java/team/tcp/asm/mixins/MixinInGameHud.java`；
> `Render2DUtil` = `src/main/java/team/tcp/api/utils/render/Render2DUtil.java`（938 行）。

## 一、当前状态

| 区域 | 状态 | 生效开关 | 关键位置 |
|:---|:---|:---|:---|
| 灵动岛 `DynamicIsland` | **已全量 Skija**，实机验证锯齿消失 | `DynamicIsland.skia` = true | `DynamicIsland.java:117`、`DynamicIsland.java:203-212`、`IslandSkia.java:55-74` |
| ClickGUI | **已回退**，走原 `Render2DUtil` 批处理 | `ScreenSkia.SCREENS_ENABLED = false` | `ScreenSkia.java:42`、`ClickGuiScreen.java:338-354` |
| 主菜单 `MainMenuScreen` | **已移除**（2026-11-06 回原版 `TitleScreen`，`MainMenuSkia`/`MixinTitleScreen` 一并删除） | — | 无 |
| HUD 整帧 Skia 会话 | 框架已接好，但被同一总开关一并关掉 → 实际也在回退 | 同上 | `MixinInGameHud.java:147-155` |
| HUD 元素（TextRadar / BackPackHUD / ItemsCounter / Perf / HUD 的 ArrayList） | **方案已定，未动工** | — | 见第六节 |

- 回退是**逐帧动态**的：`SkiaContext.isAvailable()` 原生库探针失败、或绘制抛异常，都立刻改走旧通路，**不崩、不黑屏**（`SkiaContext.java:58-69`、`IslandSkia.java:65-73`）。
- 回退通路可用依赖一个细节：`ScreenSkia.begin` 在总开关判断**之前**就写好了 `matrices`（`ScreenSkia.java:66-70`），所以被关闭时 `chromeLocal/outlineLocal` 仍能用原矩阵栈调 `Render2DUtil`。

## 二、为什么两条渲染通路不能混用

| 通路 | 提交模型 | 证据 |
|:---|:---|:---|
| `Render2DUtil` / MCQ | **延迟批处理**：`beginBatch()` 攒几何，帧末统一 `BufferRenderer.drawWithGlobalProgram(buffer.end())` | `Render2DUtil.java:94`、`Render2DUtil.java:107`、`Render2DUtil.java:172` |
| Skija / Skia | **立即提交**到 GL 命令流并 `flush()` | `SkiaContext.java:144-157`、`SkiaContext.java:209-220` |

- **实测症状**（提交 `3470e14`）：ClickGUI 的**分类栏与面板底整块消失**、主菜单「最近加入服务器」列表**外框消失** —— 批处理的延迟提交与 Skia 的立即提交互相覆盖。
- 当年试过的补丁是「插桩调顺序」：先 `Render2DUtil.endBatch()` 收口批处理窗口，画完 Skia 再 `beginBatch()` 重开（`ClickGuiScreen.java:333-354`）。**这个补丁补不干净**，因此 `ScreenSkia.java:33-41` 的结论是回退。
- **正确做法**：一屏 / 一层**只开一次 Skia 会话**，会话内**全部**用 Skija 画，不与批处理交替。`IslandSkia` 就是范例（`beginFrame → pushGlState → draw → popGlState`，全程不碰 `DrawContext`）。
- 推论：要迁 ClickGUI/主菜单，必须像 `IslandSkia` 那样**整屏一次性重画**，而不是把 `Render2DUtil.drawRoundedRect` 逐点替换成 `chrome()`。

## 三、文件清单（`src/main/java/team/tcp/api/utils/skia/`，共 6 个）

| 文件 | 行数 | 职责 | public API 要点 |
|:---|--:|:---|:---|
| `SkiaContext.java` | 292 | 画布生命周期 + 可用性探针 + GL 状态栈 | `isAvailable()` `canvas()` `beginFrame()` `endFrame()` `pushGlState()` `popGlState()` `guiHeight()` |
| `Skia.java` | 344 | 绘制原语（所有圆角/描边/阴影/文字都从这里出去） | `ready()` `rect` `roundedRect` `roundedRectGradient` `roundedRectDiagonal` `roundedRectOutline` `shadow` `circle` `save/restore` `clip` `textWidth` `baseline` `textCentered` `text` |
| `SkiaTheme.java` | 105 | 唯一配色/尺寸来源 | 字段 `pageBg/panelBg/panelBorder/textMain/textDim/accent/accent2/hover/rowIdle/shadow/glass`、`panelRadius/rowRadius/rowHeight/panelPad/itemGap/titleSize/textSize/smallSize/shadowBlur`；`syncFromTheme()` `apply(panelBg,hover,accent,radius,rowHeight)` `rowHalf()` |
| `SkiaUi.java` | 156 | 组件级画法（只在这里写 UI 画法） | `panel` `header` `row(state 0/1/2)` `toggle` `slider` `colorSwatch` `separator` `beginScroll/endScroll` `title/label/value/centerText` |
| `IslandSkia.java` | 243 | 灵动岛**全部** Skia 绘制（架构范例） | `available(DynamicIsland)` `render(DrawContext, DynamicIsland)` |
| `ScreenSkia.java` | 238 | 通用界面外壳 + 主题推送 + 局部坐标换算 | `SCREENS_ENABLED` `begin(ctx)` `begin(ctx,panelBg,hover,accent,radius,rowHeight)` `end()` `active()` `ready()` `chrome` `chromeLocal` `gradient` `outline` `outlineLocal` `shadow` `card` |
| ~~`MainMenuSkia.java`~~ | — | **已删除**（2026-11-06 随自绘主菜单移除） | — |

## 四、四个必踩的坑

### 坑 1：Loom 的 `include` 不能用于非 mod jar
- **现象**：启动直接崩，`ParseMetadataException: Failed to parse version`。
- **根因**：Fabric 会把最终 jar 里 `META-INF/jars/` 下的**每个** jar 当 mod 解析；Skija / types 没有 `fabric.mod.json`，被当成损坏的 mod（`build.gradle:87-90`（禁令注释）、`build.gradle:91-102`（mergeSkija 说明））。
- **修法**：改为在 `remapJar.doLast` 里把类与原生库**并入自己的 jar**（`build.gradle:112-207`），并清掉历史残留的 `META-INF/jars/`（`build.gradle:131-137`，提交 `6d0ca1e` 实测把产物 70.6MB 压到 26.6MB）。对应提交 `39a0e20`。

### 坑 2：并入时必须把 multi-release 类摊平
- **现象**：`NoClassDefFoundError: sun.misc.Cleaner`。
- **根因**：Skija 是 multi-release jar，`META-INF/versions/9/...` 放 JDK9+ 实现，根路径那份是给 JDK8 的旧实现（旧实现用 `sun.misc.Cleaner`，Java 9 起已删除）。并入后原 jar 的 `Multi-Release` 清单标记失效，运行时取到旧实现。
- **修法**：`META-INF/versions/N/<path>` → **摊平到根路径并覆盖**同名旧实现，跳过 `module-info.class`（`build.gradle:151-170`）。对应提交 `5d3a673`。

### 坑 3：坐标系（画布左下原点 vs 布局左上原点）
- **现象**：图形上下颠倒、错位；若直接翻转画布则**文字被镜像**。
- **根因**：Skija 画布是**物理像素 + 左下原点**（`SurfaceOrigin.BOTTOM_LEFT`，`SkiaContext.java:120`；`DirectContext.makeGL()` 在 `:109`），而布局是 **GUI 逻辑像素 + 左上原点**。
- **修法**：`beginFrame` 里记录 `guiHeight`（缩放后高度）与 `guiScale`（缩放系数）（`SkiaContext.java:100-101`），每帧 `restoreToCount(1)` + `save()` + `scale(guiScale)`（`SkiaContext.java:260-269`）；各画法内部自己做 y 翻转：矩形 `sy = guiHeight - y - h`（`Skia.java:57,69,82,97,112,130,171`）、圆 `guiHeight - cy`（`Skia.java:145`）、文字 `guiHeight - baseline`（`Skia.java:325`）。**刻意不翻画布**，理由写在 `Skia.java:32`：翻画布会让文字镜像。对应提交 `fed29e1`。

### 坑 4：GL 状态泄漏
- **现象**：左上角出现不知名图形 / 整体色差（那其实是原版自己画到了错误状态上）。
- **根因**：Skia 的 GL 后端会自行改 blend / depth / cull / VAO / program / framebuffer 等一大堆状态，画完不还原，后续原版绘制全用错状态（`SkiaContext.java:159-163`）。
- **修法**：`pushGlState()` 保存 program、VAO、array buffer、element buffer、framebuffer、activeTexture、texture2D、viewport、**blend 四分量**、blend enabled、depth test、depth mask、cull、scissor（`SkiaContext.java:180-206`，`:202` 是画前 `resetGLAll()`），并 `resetGLAll()` 让 Skia 从干净状态开始；画完 `popGlState()` 做 `canvas.restore()` + `flush()` + `resetGLAll()`（`SkiaContext.java:209-220`，`:217` 是第二个 `resetGLAll()`）再逐项还原（`SkiaContext.java:221-257`）。对应提交 `3700555`。

## 五、开关与回退表

| 开关 | 定义位置 | 当前值 | 语义 |
|:---|:---|:---|:---|
| `DynamicIsland.skia`（"Skia"） | `DynamicIsland.java:117` | **true** | false = 整岛走自研通路 `IslandManager.render` |
| `DynamicIsland.blur` | `DynamicIsland.java:118` | **false** | 唯一走后处理链（切 framebuffer + 两趟 pass）的效果，**黑屏根因**，故默认关 |
| `DynamicIsland.blurRadius` / `blurType` | `DynamicIsland.java:119-120` | 8.0 / `Box` | 仅 `blur` 打开时可见 |
| `ScreenSkia.SCREENS_ENABLED` | `ScreenSkia.java:42` | **false** | 屏幕层总开关；ClickGUI、主菜单、HUD 整帧会话**全部**受它管 |
| `IslandSkia.failedLogged` | `IslandSkia.java:40,66-70` | 首次失败后只记一次 | 避免刷屏，不阻断后续回退 |

**恢复多平台 Skija（Windows-only 裁剪 → 四平台）**：
1. `build.gradle:79-81` 打开三行 `modImplementation`（`skija-linux-x64` / `skija-macos-x64` / `skija-macos-arm64`）。
2. `build.gradle:107-109` 打开 `skijaLibs` 里**对应**的三行（两处必须同步，只改一处不生效）。
3. 重新构建；产物由 ~26.6MB 涨到 **104.5MB**（`build.gradle:77` 注释实测值）。
4. 当前 `lib/` 下 Skija 相关 jar **全在**：`skija-shared-0.143.17.jar`、`skija-windows-x64-0.143.17.jar`、`skija-linux-x64-0.143.17.jar`、`skija-macos-x64-0.143.17.jar`、`skija-macos-arm64-0.143.17.jar` 共 5 个，加 `types-0.2.0.jar`；但 `build.gradle:74-76` 只启用 `types` + `skija-shared` + `skija-windows-x64`。
5. 版本 0.143.17；`skija-shared` 是纯 Java 类，每个平台 jar 里只有 1 个加载类 + 1 个原生库（如 `io/github/humbleui/skija/windows/x64/skija.dll`），故四平台可共存，运行时 Skija 自行按操作系统挑（`build.gradle:69-73`）。

## 六、HUD 迁移方案（待做）

- **会话归属**：一帧 HUD **只开一次** Skia 会话，已落在 `MixinInGameHud.java:147-155`（`ScreenSkia.begin(context)` → `tcp.MODULE.onRender2D` → `finally ScreenSkia.end()`）。灵动岛不在这个会话里（它自带 `IslandSkia`），所以两者不嵌套。
- **分工**：元素内部**只画 Skija 的背板 / 描边 / 阴影**；**文字仍留在批处理**，并在 Skia 之后绘制（文字走 MC 字体管线，混入 Skia 会引入新的顺序问题）。
- **局部坐标**：HUD 面板都在 `matrices.translate(...)` 之后用局部坐标（例如 `panelX = -pad`），必须用 `ScreenSkia.chromeLocal` / `outlineLocal`（`ScreenSkia.java:127-147`、`:177-197`），它从 `matrices.peek().getPositionMatrix()` 取 `m30/m31`（平移）与 `m00/m11`（缩放）自己换算。范例：`BackPackHUD.java:112-127`。
- **迁移顺序**：TextRadar 试点（`TextRadar.java:22-23`，当前**唯一**继承 `HudElement` 的元素）→ BackPackHUD（已接好，`BackPackHUD.java:121-125`）/ ItemsCounter（`ItemsCounter.java:15`）→ Perf（`Perf.java:18`）/ ArrayList 背板（ArrayList 不是独立文件，是 `HUD.java:63` 的 `arrayList` 设置）。
- **逐个回退**：给每个元素加 `public boolean hudSkia() { return true; }`（放 `HudElement` 作默认实现，元素按需覆盖），为 false 时该元素直接走旧通路。开迁之前第一步是把 `ScreenSkia.SCREENS_ENABLED` 的语义拆开——否则打开屏幕层会把 ClickGUI/主菜单一起放出来。
- **基类**：`src/main/java/team/tcp/mod/hud/HudElement.java`（77 行，抽象 `hudX()/hudY()/moveHud(x,y)`；坐标约定为 GUI 逻辑像素 + 左上原点，`HudElement.java:22-23`）。

## 七、新增一屏 / 一个新元素走 Skija 的模板

1. **建外壳类**：仿 `ScreenSkia`，静态字段 `matrices / active / failed`，方法 `begin(DrawContext)` / `end()` / `active()`。
2. **帧首**：`matrices = context.getMatrices(); active = false; if (failed || matrices == null || !SkiaContext.isAvailable()) return false;` 然后 **`context.draw()` 把批处理刷出去** → `SkiaTheme.syncFromTheme()` → `SkiaContext.beginFrame()` → `SkiaContext.pushGlState()` → `active = true`（照抄 `ScreenSkia.java:65-88`）。
3. **绘制**：坐标一律 **GUI 逻辑像素 + 左上原点**；形状走 `Skia.*` / `SkiaUi.*`；每个绘制方法开头判 `canvas == null || w <= 0 || h <= 0` 提前返回。
4. **帧末**：`end()` 里 `active = false` 后 `SkiaContext.popGlState()`，**必须与 begin 配对**，并且放在 `finally` 或所有 `return` 之前（`ScreenSkia.java` 的 `end()`）。
5. **失败降级**：`catch (Throwable t) { failed = true; active = false; }`，把异常吞在壳里、只 `System.err` 记一次，**绝不让它冒到 MC 的渲染栈**（`MixinInGameHud.java:156-168` 是顶层兜底先例）。
6. **主题**：需要一屏一主题就调 `SkiaTheme.apply(panelBg, hover, accent, radius, rowHeight)`，传 0 / ≤0 表示"不改"（`SkiaTheme.java:82-99`）。
7. **硬性禁止**：会话内**不得**再调 `Render2DUtil.beginBatch/endBatch` 或 `context.draw()`；**不得**嵌套第二个 `beginFrame`；一屏只允许一次 `begin/end`。

```java
// 帧首
boolean skia = XxxSkia.begin(context);
try {
    // 会话内：只用 Skia.* / SkiaUi.*（GUI 逻辑像素 + 左上原点）
    SkiaUi.panel(x, y, w, h);
    SkiaUi.row(x, ry, w, rh, state, label, size, 0, value);
} finally {
    XxxSkia.end();   // 必须配对
}
```
