// F:/TCPHack/tools/build_export.mjs
// 生成政府大楼投影：litematic + 预览图 + 材料清单 + 使用说明
import fs from "node:fs";
import path from "node:path";
import { cropBox, writeLitematic, readLitematic, writePng, renderElevation, renderPlan, renderIso, missingColors } from "./govbuild/lib.mjs";
import { build, OX, OZ } from "./govbuild/hq.mjs";

const NL = String.fromCharCode(10);
const deskDir = path.join(process.env.USERPROFILE || ".", "Desktop", "TCP-政府大楼投影");
const OUT = process.argv[2] || deskDir;
fs.mkdirSync(OUT, { recursive: true });

const v = build();
const b = v.bounds();
const nonAir = v.count();
const counts = v.counts();
console.log("外包 X " + b.sx + " × Y " + b.sy + " × Z " + b.sz + "；非空气 " + nonAir.toLocaleString() + "；调色板 " + v.palette.length);

const cropped = cropBox(v, b.x0, b.y0, b.z0, b.x1, b.y1, b.z1);
const litPath = path.join(OUT, "TCP-政府大楼.litematic");
const info = writeLitematic(cropped, litPath, {
  name: "TCP 政府大楼", author: "TCP-Tech-Department",
  description: "人民大会堂式政府大楼：台基+12柱柱廊+两翼端楼+屋顶高起+大广场+国旗台",
  mcDataVersion: 3955,
});
console.log("litematic " + (info.gzBytes / 1048576).toFixed(2) + " MB（原始 " + (info.rawBytes / 1048576).toFixed(1) + " MB），nbits " + info.nbits + "，调色板 " + info.palette);

/* ---------- 自检 1：NBT 结构 ---------- */
const back = readLitematic(litPath);
const regionName = Object.keys(back.root.Regions)[0];
const region = back.root.Regions[regionName];
const md = back.root.Metadata;
const sx = region.Size.x, sy = region.Size.y, sz = region.Size.z;
const checks = [
  ["Version=6 / SubVersion=1", back.root.Version === 6 && back.root.SubVersion === 1],
  ["MinecraftDataVersion=3955", back.root.MinecraftDataVersion === 3955],
  ["区域尺寸一致 " + sx + "x" + sy + "x" + sz, sx === b.sx && sy === b.sy && sz === b.sz],
  ["TotalBlocks 一致 " + md.TotalBlocks, md.TotalBlocks === nonAir],
  ["palette[0] = minecraft:air", region.BlockStatePalette[0].Name === "minecraft:air"],
  ["BlockStates 长度正确", region.BlockStates.length === Math.ceil((sx * sy * sz * info.nbits) / 64)],
];
for (const c of checks) console.log((c[1] ? "  OK   " : "  FAIL ") + c[0]);

/* ---------- 自检 2：按 litemapy 语义解码位数组逐格比对 ---------- */
function decodeIndex(arr, index, nbits) {
  const nb = BigInt(nbits);
  const startOffset = index * nbits;
  const si = Math.floor(startOffset / 64), ei = Math.floor(((index + 1) * nbits - 1) / 64);
  const so = startOffset & 63;
  let val = arr[si] >> BigInt(so);
  if (si !== ei) val |= arr[ei] << BigInt(64 - so);
  return Number(val & ((1n << nb) - 1n));
}
let mism = 0, worst = "";
const total = sx * sy * sz;
for (let i = 0; i < total; i++) {
  const got = decodeIndex(region.BlockStates, i, info.nbits);
  if (got !== cropped.data[i]) { mism++; if (!worst) worst = " index " + i + " 期望 " + cropped.data[i] + " 实得 " + got; }
}
console.log((mism === 0 ? "  OK   " : "  FAIL ") + "位数组逐格比对（" + total.toLocaleString() + " 格，不一致 " + mism + worst + "）");

/* ---------- 预览图（世界坐标 -> 本地索引：x+OX / z+OZ） ---------- */
const LX = (x) => x + OX, LZ = (z) => z + OZ;
const shots = [
  ["预览1-正立面.png", () => cropBox(v, LX(-212), 0, LZ(-92), LX(212), 113, LZ(34)), (c) => renderElevation(c, { dir: "south", scale: 2 })],
  ["预览2-整体鸟瞰.png", () => cropBox(v, b.x0, 0, b.z0, b.x1, 113, b.z1), (c) => renderIso(c, { scale: 1 })],
  ["预览3-俯视总图.png", () => cropBox(v, b.x0, 0, b.z0, b.x1, 113, b.z1), (c) => renderPlan(c, { scale: 1 })],
  ["预览4-中央柱廊特写.png", () => cropBox(v, LX(-104), 34, LZ(-26), LX(104), 78, LZ(22)), (c) => renderElevation(c, { dir: "south", scale: 4 })],
  ["预览5-国旗台特写.png", () => cropBox(v, LX(-34), 40, LZ(178), LX(34), 82, LZ(218)), (c) => renderElevation(c, { dir: "south", scale: 5 })],
  ["预览6-广场轴测.png", () => cropBox(v, LX(-212), 0, LZ(14), LX(212), 44, LZ(350)), (c) => renderIso(c, { scale: 1 })],
  ["预览7-主体轴测.png", () => cropBox(v, LX(-212), 0, LZ(-92), LX(212), 113, LZ(40)), (c) => renderIso(c, { scale: 2 })],
  ["预览8-西翼正立面.png", () => cropBox(v, LX(-176), 0, LZ(-92), LX(-56), 72, LZ(30)), (c) => renderElevation(c, { dir: "south", scale: 3 })],
  ["预览9-屋面标识.png", () => cropBox(v, LX(-92), 60, LZ(-84), LX(92), 74, LZ(12)), (c) => renderPlan(c, { scale: 3 })],
];
for (const shot of shots) {
  const t0 = Date.now();
  const img = shot[2](shot[1]());
  const bytes = writePng(path.join(OUT, shot[0]), img.w, img.h, img.rgb);
  console.log("  " + shot[0] + "  " + img.w + "×" + img.h + "  " + (bytes / 1024).toFixed(0) + " KB  " + (Date.now() - t0) + "ms");
}

/* ---------- 材料清单 ---------- */
const CN = {
  "minecraft:quartz_block": "石英块", "minecraft:smooth_quartz": "平滑石英块",
  "minecraft:quartz_bricks": "石英砖", "minecraft:chiseled_quartz_block": "雕纹石英块", "minecraft:quartz_pillar": "石英柱",
  "minecraft:quartz_stairs[facing=north,half=bottom]": "石英楼梯", "minecraft:quartz_slab[type=bottom]": "石英台阶",
  "minecraft:smooth_quartz_slab[type=bottom]": "平滑石英台阶",
  "minecraft:polished_diorite": "磨制闪长岩", "minecraft:polished_andesite": "磨制安山岩",
  "minecraft:polished_deepslate": "磨制深板岩", "minecraft:deepslate_tiles": "深板岩瓦",
  "minecraft:smooth_stone": "平滑石头", "minecraft:stone_bricks": "石砖",
  "minecraft:gray_stained_glass": "灰色染色玻璃", "minecraft:cut_copper": "切制铜块",
  "minecraft:red_concrete": "红色混凝土", "minecraft:red_carpet": "红色地毯", "minecraft:yellow_concrete": "黄色混凝土",
  "minecraft:gold_block": "金块", "minecraft:sea_lantern": "海晶灯", "minecraft:end_rod": "末地烛",
  "minecraft:white_concrete": "白色混凝土", "minecraft:grass_block": "草方块", "minecraft:oak_log": "橡木原木",
  "minecraft:azalea_leaves": "杜鹃叶", "minecraft:flowering_azalea_leaves": "盛开的杜鹃叶", "minecraft:water": "水",
};
const totalShown = counts.reduce((a, c) => a + c.n, 0);
const ml = [];
ml.push("# TCP 政府大楼 · 材料清单", "");
ml.push("统计范围：本投影全部方块（含台基、广场、水体填充），共 " + counts.length + " 种、" + totalShown.toLocaleString() + " 块。");
ml.push("建议按 1.5 倍备料（打印过程返工 / 预留边界）。", "");
ml.push("| # | 方块 | 中文 | 数量 | 组（64/盒） |", "| --- | --- | --- | --- | --- |");
counts.forEach((c, i) => {
  ml.push("| " + (i + 1) + " | " + c.name.replace("minecraft:", "") + " | " + (CN[c.name] || "-") + " | " + c.n.toLocaleString() + " | 约 " + Math.ceil(c.n / 64).toLocaleString() + " |");
});
fs.writeFileSync(path.join(OUT, "材料清单.md"), ml.join(NL), "utf8");

/* ---------- 使用说明 ---------- */
const doc = [];
doc.push("# TCP 政府大楼 · 投影使用说明", "");
doc.push("## 一、文件清单");
doc.push("- " + "TCP-政府大楼.litematic" + "：Litematica 投影（Minecraft 1.21.1，dataVersion 3955），单区域，放入 .minecraft/schematics/ 或 litematica 的 schematics 目录即可。");
doc.push("- 预览1~9*.png：正立面 / 整体鸟瞰 / 俯视总图 / 中央柱廊特写 / 国旗台特写 / 广场轴测 / 主体轴测 / 西翼正立面 / 屋面标识。");
doc.push("- 材料清单.md：全部方块用量。", "");
doc.push("## 二、建筑规格");
doc.push("- 占地外包：" + b.sx + "（X）× " + b.sz + "（Z）格，高 " + b.sy + " 格，地面投影 " + (b.sx * b.sz).toLocaleString() + " 格。");
doc.push("- 总方块数：" + nonAir.toLocaleString() + " 块（广场铺装与台基占比最大）。");
doc.push("- 建筑本体：中央主楼 X -80..80 / Z -76..4，12 根石英柱柱廊（柱高 44 格），楣额徽章直径 11 格；两翼 X ±80..±168，端楼顶 59 格；屋顶中央高起体块至 89 格，四角亭 + 顶部组织旗（旗杆顶 113 格）。");
doc.push("- 广场：X -212..212 / Z 16..350，8×8 拼花 + 深板岩瓦网格线，中轴大道 20 格宽带红毯，两排灯柱（每 40 格一根），8 组花坛，2 座喷泉水池，1 对华表，16 面阵列旗。");
doc.push("- 屋顶：主屋面 Y=66 处有深板岩组织的「TCP」巨型标识，俯视与鸟瞰可见。");
  doc.push("- 国旗台：中轴 Z=200 处，三层台基 18/15/12 格，汉白玉栏杆柱距 4 格，旗杆 68 格高，旗面 24×16 格（五角星朝左上）。", "");
doc.push("## 三、放置与打印");
doc.push("1. 找一块足够大的平地（至少 " + (b.sx + 20) + " × " + (b.sz + 20) + " 格），玩家站在建筑西南角外侧。");
doc.push("2. 粘贴原点 Y=0 即广场地面；投影会向 +X / +Z 方向展开。文件内部坐标原点对应生成时的世界坐标 (-212, 0, -92)，主楼正面临 +Z（广场与国旗台都在 +Z 一侧），别把楼盖反。");
doc.push("3. 中轴线 = 投影第 " + Math.floor(b.sx / 2 + 1) + " 列（X 方向）。先定这条中轴，再让主楼正对你想要的方向。");
doc.push("4. Litematica：M 菜单 → Load Schematic → 选文件 → 用 Move 对齐位置（Y 必须对齐，否则整栋楼埋地/悬空）。");
doc.push("5. 打印：配合 litematica-printer，建议半径 4~6、开启「只放置缺失方块」、**关闭**「破坏错误方块」，避免误拆广场铺装。");
doc.push("6. 效率：先铺广场与台基（大面积重复），再打主楼与屋顶，最后做徽章、旗帜、水池等细节。", "");
doc.push("## 四、注意事项");
doc.push("- 内部有楼板与环廊空腔：不要开启「仅打印外壳」，否则二层/三层环廊会缺失。");
doc.push("- 水池是水方块：打印器需要水桶，或打印后人工灌水。");
doc.push("- 大旗与徽章是单格厚的贴面图案，属正常做法；若要加厚可自行在背面补石英。");
doc.push("- 建筑很高（顶旗 113 格），打印时注意区块加载范围与掉落风险。", "");
doc.push("## 五、改设计");
doc.push("- 生成器在 F:/TCPHack/tools/govbuild/（lib.mjs 底层 + hq.mjs 设计）、导出脚本 F:/TCPHack/tools/build_export.mjs。");
doc.push("- 想加长主楼：改 hq.mjs 里 colonnade() 的柱数循环；想加高：改 ENT_BOT/ENT_TOP/PAR_* 等标高常量；想改广场：改 plaza() 的范围与铺装。");
doc.push("- 重新生成命令：node F:/TCPHack/tools/build_export.mjs");
fs.writeFileSync(path.join(OUT, "使用说明.md"), doc.join(NL), "utf8");

console.log("未登记颜色：" + (missingColors().join(", ") || "（无）"));
console.log("完成 -> " + OUT);
