# tcp Client UI 优化方案

> 记录时间点：三主题切换、圆角化、投影/高光、搜索列、立绘光晕均已落地。
> 本文只列**还没做**的部分，按性价比排序，每项都标注实现位置、代价和风险，便于逐条挑选。

---

## 一、已完成（作为基线，避免重复提）

| 项 | 落地位置 |
|---|---|
| 三主题可切换 CandyJelly / BlueMoon / Glass | `PinkTheme.Mode` + `ClickGui.theme` |
| 主题各自独立圆角（不只换色） | `PinkTheme.RADIUS_ROW / RADIUS_PANEL` |
| 圆角化 + 粉彩描边 + 消锯齿 | `Component` / `ModuleButton` / `Button`，seg 6→16/20/24 |
| 柔和投影（原为空实现） | `Render2DUtil.drawDropShadow` |
| 行顶高光 / 分类头糖果高光 | `PinkTheme.GLOSS` + `glossOn` |
| 开关回弹动画 | `ModuleButton` toggleAnimation → `Easing.BackOut` |
| 立绘描边光晕（沿轮廓） | `CharacterIllustration.drawHalo` |
| 搜索列（中英双搜 + 右键展开设置） | `SearchComponent` |
| 搜索框鼠标交互（光标/清除/命中数） | `SearchComponent.drawSearchBox` |
| 灵动岛整体改走 Skija（Skia 覆盖率 AA，锯齿消失） | `api/utils/skia/IslandSkia.java` + 开关 `DynamicIsland_Skia` |
| 文字竖直居中改用字体真实度量（`_ascent/_descent`） | `api/utils/skia/Skia.java` 的 `baseline` / `textCentered` |
| HUD 编辑界面（只列 HUD 元素、可拖动吸附） | `mod/gui/hud/HudEditorScreen.java` + 模块 `EnterHud` + 基类 `mod/hud/HudElement.java` |

### 渲染底座现状（2026-10-16，改动前先读这段）

- **灵动岛**：已全量 Skija，实机验证通过（锯齿消失）。
- **ClickGUI / 主菜单 / HUD 会话**：已接 Skija 后**实测回归**（分类栏与面板底整块消失、服务器列表外框消失），
  现由 `src/main/java/team/tcp/api/utils/skia/ScreenSkia.java:42` 的 `SCREENS_ENABLED = false` 整体回退到 `Render2DUtil`，
  **等于迁移前通路**（颜色与尺寸参数未改）。灵气岛不受影响。
- **下一步（未做）**：按「整屏一次 Skia 画完」重做屏幕层 —— 主菜单先验收，再 ClickGUI（含 `AppearanceScreen` 约 23 处圆角/描边）。
  细节与四个必踩的坑见 [`docs/Skija界面迁移.md`](Skija界面迁移.md)；问题跟踪见 [`docs/问题清单.md`](问题清单.md) #15。
- **注意**：Skija 是立即提交、`Render2DUtil` 是延迟批处理，**二者在同一帧内混用会丢图层**，不要靠调顺序修补。

---

## 二、P0：主题专属「记忆点」（现在三套只差形状+颜色，缺辨识特征）

### P0-1　CandyJelly：分类头改「粉→薄荷」渐变药丸
- **效果**：标题栏从单色变成左右渐变，糖果包装感立刻出来，这是三套里最"可爱"的一档
- **实现**：`Component.drawScreen` 里标题栏现在是 `drawRoundedRect(... topColor ...)` 单色。
  可改用 `Render2DUtil.drawSegmentedRect` 竖切片插值（已有此方法），或叠两层不同色的圆角矩形再做 alpha 过渡
- **文件**：`Component.java`（标题栏绘制）、`PinkTheme.java`（新增 `HEADER_GRADIENT` 第二色 = 薄荷 `#B5EAD7`）
- **代价**：小（约 15 行）；**风险**：低

### P0-2　BlueMoon：金色四角星光点缀
- **效果**：标题栏/开启行角上散落几颗金色 ✨，直接对齐立绘 illustration.png 的气质
- **实现**：项目已有图标字体 `FontManager.icon`（分类头图标 `category.getIcon()` 就是用它画的），
  同一字体里取星形字符即可；按固定 seed 在行内取 2–3 个点绘制，避免每帧抖动
- **文件**：`Component.java` + `ModuleButton.java`，`PinkTheme` 加 `SPARKLE` 色（金 `#F5C86B`）与 `sparkleOn` 开关
- **代价**：中（约 30 行）；**风险**：低（纯装饰，不影响布局）

### P0-3　Glass：真磨砂 + 面板内阴影
- **效果**：玻璃主题现在只有「半透明 + 白描边」，缺磨砂质感
- **实现**：① 切到 Glass 时自动打开 `ClickGui.blur` + `blurType = Radial`（需新增"主题联动开关"，避免覆盖用户设置）；
  ② 面板顶部内侧叠一条从深到透明的窄渐变，做玻璃厚度（`drawSegmentedRect`）
- **文件**：`ClickGui.updateStyle`（联动）、`Component.java`（内阴影）
- **代价**：中；**风险**：中 —— 模糊会明显吃帧，建议做成可选

---

## 三、P1：动效（花费小、感知强）

### P1-1　hover 轻微放大
- **效果**：鼠标划过功能行时整行放大到 1.02，鼠标跟随感变"活"
- **实现**：`ModuleButton.drawScreen` 内用 `matrices.push/translate/scale/translate/pop` 包住「填充+文字+图标」
- **风险**：**中** —— 展开的设置项、齿轮图标共用同一坐标系，缩放中心若取错会错位；
  且 `Component` 的 `enableScissor` 是屏幕坐标，放大 1px 可能被裁掉一条边。建议圆角半径小、宽度有余量时再开

### P1-2　分类头 hover 上浮 + 阴影加深
- **效果**：指针悬停分类标题时它抬起 1px，投影变深，做出"可按"的暗示
- **实现**：`Component` 已有 `hoverAnimation`，直接拿来做 `-1px` 位移与阴影透明度插值
- **风险**：低

### P1-3　分类展开/折叠也用回弹
- **效果**：现在展开用的是 `CubicInOut`，与开关的回弹不一致
- **实现**：`Component` 的 `openAnimation.get(..., Easing.CubicInOut)` → `Easing.BackOut`
- **风险**：低（`fadeColor` / `drawLutRect` 都会夹紧越界值）

---

## 四、P2：细节打磨

### P2-1　面板外发光
- ✅ **已核实：该项已完成**。`ClickGuiScreen.render` 中已不存在被注释掉的外层面板绘制代码
  （全文仅剩 1 处 `//` 注释，且与面板绘制无关），原先提到的未定义变量 `r` 也已不存在

### P2-2　行间 1px 内描边
- 现在相邻行之间完全没有边界，靠填充色差区分。加一条比填充略深 1 级的 1px 圆角描边可提升"块感"
- **风险**：低，但可能和你之前说的"框太明显"冲突 —— 建议做成可调透明度

### P2-3　滚动条
- 模块多、列表长时没有任何位置指示。在列右侧画一条细圆角指示条即可
- **文件**：`Component.drawScreen`；**代价**：中

### P2-4　立绘投影（非矩形）
- 当前只有光晕。若要真正的"影子"，需要沿 alpha 通道生成剪影，成本高、收益一般，**建议不做**

---

## 五、推荐组合

| 组合 | 内容 | 说明 |
|---|---|---|
| **性价比首选** | P0-1 + P1-2 + P1-3 + P2-1 | 全是低风险项，出来的是"渐变标题 + 会抬头的分类头 + 统一回弹 + 悬浮卡片"，整体感提升最大 |
| **对齐立绘** | 上面 + P0-2 | 再加金色星光，彻底贴齐 illustration.png 的气质 |
| **尝鲜** | P0-3 | 玻璃磨砂好看但吃帧，建议单独开关 |
| **暂缓** | P1-1 / P2-4 | 风险或成本偏高，收益不成正比 |

---

## 六、注意事项

- 主题切换会**覆盖**「颜色」页里手调过的值（沿用原 `updateStyle` 行为）
- `drawDropShadow` 是**矩形**投影：只能用于面板这类矩形卡片，**不能**直接套在带透明通道的立绘上（会画出一个方块）
- 提高圆角分段数（seg）会增加顶点数，目前 16/20/24 在满屏模块量下没有明显掉帧；若后续加更多列需复核