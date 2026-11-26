// F:/TCPHack/tools/govbuild/hq.mjs
// TCP 组织「政府大楼」投影生成器：人民大会堂式主体 + 大广场 + 国旗台
import fs from "node:fs";
import path from "node:path";
import { Vox, writeLitematic, readLitematic, writePng, renderElevation, renderPlan, renderIso, cropBox, colorOf, missingColors } from "./lib.mjs";

/* ---------------- 体素网格与坐标换算 ---------------- */
const SX = 461, SY = 118, SZ = 461;
export const OX = 230, OZ = 110;
const v = new Vox(SX, SY, SZ);
const W = (x, y, z, s) => v.set(x + OX, y, z + OZ, s);
const FW = (x0, y0, z0, x1, y1, z1, s) => v.fill(x0 + OX, y0, z0 + OZ, x1 + OX, y1, z1 + OZ, s);
const GW = (x, y, z) => v.nameAt(x + OX, y, z + OZ);

const MAT = {
  quartz: "minecraft:quartz_block", squartz: "minecraft:smooth_quartz", qbrick: "minecraft:quartz_bricks",
  qchisel: "minecraft:chiseled_quartz_block", qpillar: "minecraft:quartz_pillar",
  qstair: "minecraft:quartz_stairs[facing=north,half=bottom]", qslab: "minecraft:quartz_slab[type=bottom]",
  sqslab: "minecraft:smooth_quartz_slab[type=bottom]",
  calcite: "minecraft:calcite", wcon: "minecraft:white_concrete", lgcon: "minecraft:light_gray_concrete",
  gold: "minecraft:gold_block", red: "minecraft:red_concrete", rwool: "minecraft:red_wool",
  rcar: "minecraft:red_carpet", yellow: "minecraft:yellow_concrete",
  glass: "minecraft:gray_stained_glass", lglass: "minecraft:light_gray_stained_glass",
  copper: "minecraft:cut_copper", oxid: "minecraft:oxidized_copper",
  diorite: "minecraft:polished_diorite", andes: "minecraft:polished_andesite",
  sstone: "minecraft:smooth_stone", sbrick: "minecraft:stone_bricks",
  deep: "minecraft:deepslate_tiles", pdeep: "minecraft:polished_deepslate",
  sea: "minecraft:sea_lantern", glow: "minecraft:glowstone", endrod: "minecraft:end_rod",
  ironbar: "minecraft:iron_bars", grass: "minecraft:grass_block",
  leaves: "minecraft:azalea_leaves", fleaves: "minecraft:flowering_azalea_leaves",
  olog: "minecraft:oak_log", water: "minecraft:water", dark: "minecraft:dark_oak_planks",
};
const ID = {}; for (const k in MAT) ID[k] = v.id(MAT[k]);
const SID = (x, y, z, id) => { const X = x + OX, Z = z + OZ; if (X < 0 || X >= SX || Z < 0 || Z >= SZ || y < 0 || y >= SY) return; v.data[(y * SZ + Z) * SX + X] = id; };
const FID = (x0, y0, z0, x1, y1, z1, id) => {
  const ax = Math.min(x0, x1) + OX, bx = Math.max(x0, x1) + OX, az = Math.min(z0, z1) + OZ, bz = Math.max(z0, z1) + OZ;
  for (let y = y0; y <= y1; y++) for (let z = az; z <= bz; z++) { const base = (y * SZ + z) * SX; for (let x = ax; x <= bx; x++) v.data[base + x] = id; }
};

/* ---------------- 关键标高 ---------------- */
const PODIUM_TOP = 4;
const FLOOR = 5;
const COL_BOT = 5, COL_TOP = 48;
const ENT_BOT = 49, ENT_TOP = 60;
const COR_BOT = 61, COR_TOP = 63;
const PAR_BOT = 65, PAR_TOP = 67;
const ROOF_DECK = 65;
const WING_TOP = 40, WING_COR_BOT = 41, WING_COR_TOP = 43, WING_COR_PAR = 45;

/* ---------------- 1. 台基 ---------------- */
function podium() {
  FW(-176, 0, -92, 176, 2, 20, MAT.deep);
  FW(-172, 0, -88, 172, 3, 16, MAT.andes);
  FW(-168, 0, -84, 168, 3, 12, MAT.andes);
  FW(-169, 4, -85, 169, 4, 14, MAT.diorite);
  FW(-170, 3, -86, 170, 3, 14, MAT.pdeep);
  FW(-168, 2, -84, 168, 2, 12, MAT.pdeep);
  FW(-168, 4, -84, 168, 4, 12, MAT.diorite);
  FW(-166, 4, -82, 166, 4, 10, MAT.squartz);
}
function grandStairs() {
  for (let i = 0; i < 5; i++) {
    const y = PODIUM_TOP - i, z0 = 15 + 2 * i, z1 = z0 + 1;
    FW(-78, y, z0, 78, y, z1, i === 4 ? MAT.diorite : MAT.andes);
    FW(-78, 0, z0, 78, y - 1, z1, MAT.deep);
    FW(-64, y, z0, 64, y, z1, MAT.diorite);
  }
  for (let i = 0; i < 5; i++) {
    const h = PODIUM_TOP - i, z0 = 15 + 2 * i, z1 = z0 + 1;
    FW(-84, 0, z0, -80, h + 2, z1, MAT.diorite);
    FW(80, 0, z0, 84, h + 2, z1, MAT.diorite);
    FW(-84, h + 3, z0, -80, h + 3, z1, MAT.qslab);
    FW(80, h + 3, z0, 84, h + 3, z1, MAT.qslab);
  }
  FW(-84, 0, 15, -80, 3, 26, MAT.diorite);
  FW(80, 0, 15, 84, 3, 26, MAT.diorite);
  for (let i = 0; i < 3; i++) {
    const y = PODIUM_TOP - i;
    FW(-176 - i, y, 30, -172 - i, y, 46, MAT.andes);
    FW(172 + i, y, 30, 172 + i, y, 46, MAT.andes);
  }
}

/* ---------------- 2. 中央体块 ---------------- */
function centralMass() {
  const x0 = -80, x1 = 80, z0 = -76, z1 = 4;
  FW(x0, FLOOR, z0, x1, ENT_BOT - 1, z1, MAT.quartz);
  FW(x0 + 2, FLOOR, z0 + 2, x1 - 2, ENT_BOT - 1, z1 - 2, "minecraft:air");
  const bandY = [[10, 20], [24, 34], [38, 46]];
  for (const [by0, by1] of bandY) {
    for (let x = -74; x <= 74; x += 12) {
      if (Math.abs(x) <= 16) continue;
      // 南立面：外层挖空 -> 玻璃内凹一格（否则被外壳挡住看不见）
      FW(x - 3, by0 + 2, z1 - 1, x + 3, by1 - 1, z1 - 1, MAT.glass);
      FW(x - 3, by0 + 1, z1, x + 3, by1, z1, "minecraft:air");
      FW(x - 4, by0, z1, x + 4, by0, z1, MAT.qbrick);
      FW(x - 4, by1 + 1, z1, x + 4, by1 + 1, z1, MAT.qbrick);
      FW(x - 4, by0, z1 - 2, x + 4, by0, z1 - 2, MAT.qbrick);
      FW(x - 4, by1, z1 - 2, x + 4, by1, z1 - 2, MAT.qbrick);
      FW(x - 4, by0, z1 - 2, x - 4, by1, z1 - 2, MAT.qbrick);
      FW(x + 4, by0, z1 - 2, x + 4, by1, z1 - 2, MAT.qbrick);
    }
    for (let x = -74; x <= 74; x += 12) {
      if (Math.abs(x) <= 14) continue;
      FW(x - 3, by0 + 2, z0 + 1, x + 3, by1 - 1, z0 + 1, MAT.glass);
      FW(x - 3, by0 + 1, z0, x + 3, by1, z0, "minecraft:air");
    }
    for (let z = -70; z <= 0; z += 12) {
      FW(x0 + 1, by0 + 2, z - 2, x0 + 1, by1 - 1, z + 2, MAT.glass);
      FW(x0, by0 + 1, z - 2, x0, by1, z + 2, "minecraft:air");
      FW(x1 - 1, by0 + 2, z - 2, x1 - 1, by1 - 1, z + 2, MAT.glass);
      FW(x1, by0 + 1, z - 2, x1, by1, z + 2, "minecraft:air");
    }
  }
  // 基座（深板岩勒脚）避开门洞，给白墙压住底部、增加体量感
  for (const [rx0, rx1] of [[x0, -48], [-28, -18], [18, 28], [48, x1]]) {
    FW(rx0, FLOOR, z1, rx1, FLOOR + 3, z1, MAT.pdeep);
    FW(rx0, FLOOR, z0, rx1, FLOOR + 3, z0, MAT.pdeep);
  }
  FW(x0, FLOOR, z0, x0, FLOOR + 3, z1, MAT.pdeep);
  FW(x1, FLOOR, z0, x1, FLOOR + 3, z1, MAT.pdeep);
  // 腰线：把 48 格高的墙面在视线高度切一道（强化横向比例）
  for (const [rx0, rx1] of [[x0, -48], [-28, -18], [18, 28], [48, x1]]) FW(rx0, 36, z1, rx1, 36, z1, MAT.squartz);
  for (let x = -78; x <= 78; x += 12) {
    if (Math.abs(x) <= 18) continue;
    FW(x, FLOOR, z1, x, ENT_BOT - 1, z1, MAT.squartz);
    FW(x - 1, FLOOR, z1 + 1, x + 1, FLOOR + 1, z1 + 1, MAT.qchisel);
  }
  FW(-16, FLOOR, z1 - 2, 16, 32, z1 + 1, "minecraft:air");
  FW(-46, FLOOR, z1 - 2, -30, 26, z1 + 1, "minecraft:air");
  FW(30, FLOOR, z1 - 2, 46, 26, z1 + 1, "minecraft:air");
  for (const box of [[-17, 17, 33], [-47, -29, 27], [29, 47, 27]]) {
    FW(box[0], FLOOR - 1, z1, box[0], box[2] + 1, z1, MAT.copper);
    FW(box[1], FLOOR - 1, z1, box[1], box[2] + 1, z1, MAT.copper);
    FW(box[0], box[2] + 1, z1, box[1], box[2] + 1, z1, MAT.copper);
  }
  FW(-12, FLOOR, z0 + 1, 12, 22, z0 + 2, "minecraft:air");
}

/* ---------------- 3. 柱廊 + 楣额 + 徽章 ---------------- */
function colonnade() {
  // 巨柱：柱身 5×5，前移到楼体前墙（z=4）之外、正对大台阶顶端。原先把柱列放在 z -8..1（负值=楼体内部），整排被前墙挡住，正面完全看不见
  for (let k = 0; k < 12; k++) {
    const x = -66 + 12 * k;
    FW(x - 4, FLOOR, 7, x + 4, FLOOR, 14, MAT.diorite);
    FW(x - 3, FLOOR + 1, 8, x + 3, FLOOR + 1, 13, MAT.quartz);
    FW(x - 2, FLOOR + 2, 9, x + 2, COL_TOP - 6, 12, MAT.qpillar);
    FW(x - 2, 24, 9, x + 2, 25, 12, MAT.qchisel);
    FW(x - 3, COL_TOP - 5, 8, x + 3, COL_TOP - 3, 13, MAT.qbrick);
    FW(x - 4, COL_TOP - 2, 7, x + 4, COL_TOP, 14, MAT.quartz);
    FW(x - 4, COL_TOP, 7, x + 4, COL_TOP, 14, MAT.sqslab);
  }
  for (let x = -76; x <= 76; x++) for (let z = 5; z <= 14; z++) {
    const inPanel = (((x + 400) % 4) < 2) && (((z + 400) % 4) < 2);
    W(x, ENT_BOT - 1, z, inPanel ? MAT.qbrick : MAT.squartz);
  }
  FW(-78, ENT_BOT, 4, 78, ENT_TOP, 14, MAT.quartz);
  FW(-78, ENT_TOP - 2, 4, 78, ENT_TOP - 2, 14, MAT.qbrick);
  FW(-78, ENT_BOT + 6, 4, 78, ENT_BOT + 6, 14, MAT.squartz);
  emblem(0, ENT_BOT + 6, 14, 5.6);
  FW(-84, COR_BOT, -10, 84, COR_BOT, 16, MAT.squartz);
  FW(-86, COR_BOT + 1, -11, 86, COR_BOT + 1, 17, MAT.quartz);
  for (let x = -88; x <= 88; x++) { W(x, COR_TOP, -12, MAT.qslab); W(x, COR_TOP, 18, MAT.qslab); }
  FW(-88, COR_TOP, -12, 88, COR_TOP, 18, MAT.squartz);
  FW(-86, PAR_BOT, -80, 86, PAR_TOP, -79, MAT.quartz);
  FW(-86, PAR_BOT, 17, 86, PAR_TOP, 18, MAT.quartz);
  FW(-86, PAR_BOT, -80, -85, PAR_TOP, 18, MAT.quartz);
  FW(85, PAR_BOT, -80, 86, PAR_TOP, 18, MAT.quartz);
  // 女儿墙压顶：只做一圈（原来是整块盖板，把屋面全封死了，天窗与屋面标识都看不见）
  FW(-88, PAR_TOP + 1, -82, 88, PAR_TOP + 1, -78, MAT.sqslab);
  FW(-88, PAR_TOP + 1, 16, 88, PAR_TOP + 1, 20, MAT.sqslab);
  FW(-88, PAR_TOP + 1, -82, -84, PAR_TOP + 1, 20, MAT.sqslab);
  FW(84, PAR_TOP + 1, -82, 88, PAR_TOP + 1, 20, MAT.sqslab);
  FW(-84, ROOF_DECK, -79, 84, ROOF_DECK, 17, MAT.squartz);
}
function emblem(cx, cy, cz, r) {
  for (let x = Math.floor(cx - r - 1); x <= Math.ceil(cx + r + 1); x++) {
    for (let y = Math.floor(cy - r - 1); y <= Math.ceil(cy + r + 1); y++) {
      const d = Math.hypot(x - cx, y - cy);
      if (d > r) continue;
      W(x, y, cz, d > r - 1.6 ? MAT.gold : MAT.red);
    }
  }
  star(cx, cy, r - 2.4, cz, MAT.gold);
}
function star(cx, cy, R, cz, mat) {
  const ri = R * 0.42, pts = [];
  for (let i = 0; i < 10; i++) {
    const ang = -Math.PI / 2 + (i * Math.PI) / 5, rr = i % 2 === 0 ? R : ri;
    pts.push([cx + rr * Math.cos(ang), cy + rr * Math.sin(ang)]);
  }
  const inPoly = (px, py) => {
    let ins = false;
    for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
      const xi = pts[i][0], yi = pts[i][1], xj = pts[j][0], yj = pts[j][1];
      if ((yi > py) !== (yj > py) && px < ((xj - xi) * (py - yi)) / (yj - yi) + xi) ins = !ins;
    }
    return ins;
  };
  for (let x = Math.floor(cx - R - 1); x <= Math.ceil(cx + R + 1); x++)
    for (let y = Math.floor(cy - R - 1); y <= Math.ceil(cy + R + 1); y++)
      if (inPoly(x + 0.5, y + 0.5)) W(x, y, cz, mat);
}

/* ---------------- 4. 两翼 + 端楼 ---------------- */
function wings() {
  for (const sgn of [1, -1]) {
    const lo = sgn > 0 ? 80 : -168, hi = sgn > 0 ? 168 : -80;
    FW(lo, FLOOR, -76, hi, WING_TOP, 4, MAT.quartz);
    FW(lo + 2, FLOOR, -74, hi - 2, WING_TOP, 2, "minecraft:air");
    for (const band of [[10, 20], [24, 34]]) {
      for (let x = lo + 6; x <= hi - 6; x += 12) {
        // 玻璃退到内层，外层挖空 -> 形成内凹窗洞（原来被 z=4 外壳整片挡住）
        FW(x - 3, band[0] + 2, 3, x + 3, band[1] - 1, 3, MAT.glass);
        FW(x - 3, band[0] + 1, 4, x + 3, band[1], 4, "minecraft:air");
        FW(x - 4, band[0], 5, x + 4, band[0], 5, MAT.qslab);
        FW(x - 4, band[1] + 1, 5, x + 4, band[1] + 1, 5, MAT.qbrick);
        FW(x - 3, band[0] + 2, -75, x + 3, band[1] - 1, -75, MAT.glass);
        FW(x - 3, band[0] + 1, -76, x + 3, band[1], -76, "minecraft:air");
      }
      // 壁柱：把长墙按 12 格节奏分段
      for (let x = lo + 12; x <= hi - 12; x += 12) FW(x, FLOOR, 4, x, WING_TOP, 4, MAT.squartz);
    }
    // 两翼勒脚
    FW(lo, FLOOR, 4, hi, FLOOR + 3, 4, MAT.pdeep);
    FW(lo, FLOOR, -76, hi, FLOOR + 3, -76, MAT.pdeep);
    FW(lo - 2, WING_COR_BOT, -80, hi + 2, WING_COR_BOT, 8, MAT.squartz);
    FW(lo - 4, WING_COR_BOT + 1, -82, hi + 4, WING_COR_TOP, 10, MAT.quartz);
    FW(lo - 2, WING_COR_TOP + 1, -82, hi + 2, WING_COR_TOP + 1, 10, MAT.sqslab);
    FW(lo, WING_COR_TOP + 1, -78, hi, WING_COR_TOP + 1, 6, MAT.squartz);
    const elo = sgn > 0 ? 140 : -168, ehi = sgn > 0 ? 168 : -140;
    FW(elo, FLOOR, -76, ehi, 52, 4, MAT.quartz);
    FW(elo + 2, FLOOR, -74, ehi - 2, 52, 2, "minecraft:air");
    const pxo = sgn > 0 ? ehi : elo, pxi = sgn > 0 ? ehi - 1 : elo + 1;   // 端楼外侧 / 内侧皮
    for (const band of [[10, 20], [24, 34], [38, 46]]) {
      for (let z = -70; z <= 0; z += 12) {
        FW(pxi, band[0] + 2, z - 2, pxi, band[1] - 1, z + 2, MAT.glass);
        FW(pxo, band[0] + 1, z - 3, pxo, band[1], z + 3, "minecraft:air");
      }
      FW(elo + 6, band[0] + 2, 3, ehi - 6, band[1] - 1, 3, MAT.glass);
      FW(elo + 4, band[0] + 1, 4, ehi - 4, band[1], 4, "minecraft:air");
      FW(elo + 6, band[0] + 2, -75, ehi - 6, band[1] - 1, -75, MAT.glass);
      FW(elo + 4, band[0] + 1, -76, ehi - 4, band[1], -76, "minecraft:air");
    }
    FW(elo, FLOOR, 4, ehi, FLOOR + 3, 4, MAT.pdeep);
    FW(elo - 2, 53, -80, ehi + 2, 55, 8, MAT.squartz);
    FW(elo - 4, 56, -82, ehi + 4, 58, 10, MAT.quartz);
    FW(elo - 4, 59, -82, ehi + 4, 59, 10, MAT.sqslab);
    FW(elo, 56, -78, ehi, 56, 6, MAT.squartz);
    for (const fy of [17, 29]) {
      FW(lo, fy, -74, hi, fy + 1, 2, MAT.squartz);
      FW(lo, fy, -8, hi, fy, -6, "minecraft:air");
    }
    for (let x = lo + 12; x <= hi - 12; x += 24) {
      FW(x, FLOOR, -72, x + 1, 52, -4, MAT.quartz);
      FW(x, FLOOR + 2, -30, x + 1, FLOOR + 8, -26, "minecraft:air");
    }
  }
}

/* ---------------- 5. 屋顶装置 ---------------- */
function rooftop() {
  FW(-42, PAR_TOP + 1, -62, 42, 86, -14, MAT.quartz);
  FW(-40, PAR_TOP + 1, -60, 40, 86, -16, "minecraft:air");
  for (let x = -36; x <= 36; x += 12) FW(x - 3, 74, -15, x + 3, 82, -15, MAT.glass);
  FW(-44, 69, -64, 44, 71, -12, MAT.squartz);
  FW(-44, 87, -64, 44, 89, -12, MAT.squartz);
  FW(-46, 90, -66, 46, 90, -10, MAT.qslab);
  FW(-30, 91, -52, 30, 96, -24, MAT.quartz);
  FW(-34, 97, -56, 34, 97, -20, MAT.sqslab);
  for (const sx of [-1, 1]) for (const sz of [-68, -8]) {
    const x = 62 * sx;
    FW(x - 6, PAR_TOP + 1, sz - 6, x + 6, PAR_TOP + 13, sz + 6, MAT.quartz);
    FW(x - 4, PAR_TOP + 1, sz - 4, x + 4, PAR_TOP + 13, sz + 4, "minecraft:air");
    FW(x - 7, PAR_TOP + 14, sz - 7, x + 7, PAR_TOP + 14, sz + 7, MAT.sqslab);
    FW(x - 5, PAR_TOP + 15, sz - 5, x + 5, PAR_TOP + 15, sz + 5, MAT.quartz);
    FW(x - 3, PAR_TOP + 16, sz - 3, x + 3, PAR_TOP + 16, sz + 3, MAT.qslab);
    W(x, PAR_TOP + 17, sz, MAT.gold);
  }
  for (let y = 92; y <= 112; y++) W(0, y, -38, MAT.endrod);
  W(0, 113, -38, MAT.gold);
  flag(1, 96, -38, 20, 13, 1);
}
function flag(x0, y0, z, w, h, dir) {
  for (let i = 0; i < w; i++) for (let j = 0; j < h; j++) W(x0 + dir * i, y0 + j, z, MAT.red);
  star(x0 + dir * Math.round(w * 0.18), y0 + h - Math.round(h * 0.22), Math.max(1.6, w * 0.11), z, MAT.yellow);
  for (const p of [[0.36, 0.74], [0.46, 0.58], [0.46, 0.86], [0.36, 0.42]])
    star(x0 + dir * Math.round(w * p[0]), y0 + h - Math.round(h * p[1]), Math.max(0.9, w * 0.05), z, MAT.yellow);
}

/* ---------------- 6. 室内 ---------------- */
function interior() {
  FW(-74, FLOOR, -72, 74, FLOOR, -20, MAT.rcar);
  FW(-14, FLOOR, -20, 14, FLOOR, 30, MAT.rcar);
  for (const x of [-56, -24, 24, 56]) for (const z of [-66, -48, -30]) {
    FW(x - 1, FLOOR, z - 1, x + 1, COL_TOP, z + 1, MAT.qpillar);
    FW(x - 2, FLOOR, z - 2, x + 2, FLOOR, z + 2, MAT.diorite);
    FW(x - 2, COL_TOP, z - 2, x + 2, COL_TOP, z + 2, MAT.quartz);
  }
  for (const ring of [[22, 52, 42], [34, 52, 42]]) {
    const fy = ring[0], ox = ring[1], oz = ring[2];
    FW(-78, fy, -74, 78, fy + 1, 2, MAT.squartz);
    FW(-ox, fy, -66 - oz / 2, ox, fy + 1, -20 + oz / 2, "minecraft:air");
    FW(-78, fy + 2, -74, 78, fy + 2, 2, "minecraft:air");
    for (let x = -ox; x <= ox; x++) { W(x, fy + 2, -66 - oz / 2, MAT.qslab); W(x, fy + 2, -20 + oz / 2, MAT.qslab); }
    for (let z = -66 - oz / 2; z <= -20 + oz / 2; z++) { W(-ox, fy + 2, z, MAT.qslab); W(ox, fy + 2, z, MAT.qslab); }
  }
  for (let x = -70; x <= 70; x += 14) for (let z = -70; z <= -24; z += 14) W(x, COL_TOP, z, MAT.sea);
  for (const sgn of [1, -1]) {
    const sx0 = sgn > 0 ? 68 : -74;
    for (let i = 0; i < 17; i++) FW(sx0, FLOOR + i, -22 - i, sx0 + 5, FLOOR + i, -22 - i, MAT.qstair);
    for (let i = 0; i < 12; i++) FW(sx0, 23 + i, -38 - i, sx0 + 5, 23 + i, -38 - i, MAT.qstair);
    FW(sx0 - 1, FLOOR, -40, sx0 - 1, 46, -20, MAT.quartz);
    const lo = sgn > 0 ? 84 : -164, hi = sgn > 0 ? 164 : -84;
    for (let x = lo; x <= hi; x += 16) { W(x, 16, -40, MAT.sea); W(x, 28, -40, MAT.sea); W(x, 16, -70, MAT.sea); }
  }
}

/* ---------------- 7. 广场 ---------------- */
function plaza() {
  const x0 = -212, x1 = 212, z0 = 16, z1 = 350;
  for (let x = x0; x <= x1; x++) {
    for (let z = z0; z <= z1; z++) {
      const gx = ((x % 8) + 8) % 8, gz = ((z % 8) + 8) % 8;
      let id = ((Math.floor((x + 400) / 8) + Math.floor((z + 400) / 8)) % 2 === 0) ? ID.andes : ID.diorite;
      if (gx === 0 || gz === 0) id = ID.deep;
      SID(x, 0, z, id); SID(x, -1, z, ID.deep); SID(x, -2, z, ID.deep);
    }
  }
  FID(-20, 0, z0, 20, 0, z1, ID.sstone);
  FID(-6, 1, z0, 6, 1, z1, ID.rcar);
  FID(-22, 0, z0, -21, 0, z1, ID.deep);
  FID(21, 0, z0, 22, 0, z1, ID.deep);
  for (let x = x0 + 8; x <= x1 - 8; x += 16) for (let z = z0 + 8; z <= z1 - 8; z += 16) {
    if (Math.abs(x) <= 24) continue;
    SID(x, 0, z, ID.sea);
  }
  for (const sgn of [1, -1]) {
    for (let z = 40; z <= 340; z += 40) lamp(sgn * 48, z);
    for (const z of [60, 140, 220, 300]) planter(sgn * 130, z, 13);
    pool(sgn * 176, 200, 15);
    huabiao(sgn * 92, 26);
    for (let z = 50; z <= 330; z += 40) {
      for (let y = 1; y <= 13; y++) W(sgn * 92, y, z, MAT.endrod);
      W(sgn * 92, 14, z, MAT.gold);
      flag(sgn * 91, 8, z, 6, 4, -sgn);
    }
  }
}
function lamp(x, z) {
  FW(x - 2, 0, z - 2, x + 2, 0, z + 2, MAT.sbrick);
  FW(x - 1, 1, z - 1, x + 1, 1, z + 1, MAT.pdeep);
  for (let y = 2; y <= 8; y++) W(x, y, z, MAT.wcon);
  FW(x - 1, 9, z - 1, x + 1, 9, z + 1, MAT.sea);
  FW(x - 2, 10, z - 2, x + 2, 10, z + 2, MAT.qslab);
  W(x, 11, z, MAT.gold);
}
function planter(x, z, r) {
  FW(x - r, 0, z - r, x + r, 1, z + r, MAT.sbrick);
  FW(x - r + 1, 1, z - r + 1, x + r - 1, 1, z + r - 1, MAT.grass);
  for (const p of [[-6, -6], [6, -6], [-6, 6], [6, 6]]) {
    for (let y = 2; y <= 7; y++) W(x + p[0], y, z + p[1], MAT.olog);
    for (let ax = -3; ax <= 3; ax++) for (let az = -3; az <= 3; az++) for (let ay = 6; ay <= 9; ay++) {
      if (Math.hypot(ax, az) > 3.2) continue;
      if (ax === 0 && az === 0 && ay <= 7) continue;
      W(x + p[0] + ax, ay, z + p[1] + az, Math.random() < 0.25 ? MAT.fleaves : MAT.leaves);
    }
  }
}
function pool(x, z, r) {
  for (let dx = -r; dx <= r; dx++) for (let dz = -r; dz <= r; dz++) {
    const d = Math.hypot(dx, dz);
    if (d > r) continue;
    if (d > r - 2) { SID(x + dx, 0, z + dz, ID.diorite); SID(x + dx, 1, z + dz, ID.diorite); }
    else SID(x + dx, 0, z + dz, ID.water);
  }
  for (let y = 1; y <= 6; y++) W(x, y, z, MAT.endrod);
  FW(x - 1, 7, z - 1, x + 1, 7, z + 1, MAT.sea);
}
function huabiao(x, z) {
  FW(x - 2, 0, z - 2, x + 2, 2, z + 2, MAT.diorite);
  for (let y = 3; y <= 26; y++) { W(x, y, z, MAT.qpillar); if (y % 6 === 0) FW(x - 1, y, z - 1, x + 1, y, z + 1, MAT.quartz); }
  FW(x - 5, 20, z, x + 5, 20, z, MAT.quartz);
  FW(x, 20, z - 3, x, 20, z + 3, MAT.quartz);
  FW(x - 2, 27, z - 2, x + 2, 27, z + 2, MAT.qslab);
  W(x, 28, z, MAT.gold);
}

/* ---------------- 8. 国旗台 ---------------- */
function flagPlatform(zc) {
  FW(-18, 0, zc - 18, 18, 0, zc + 18, MAT.diorite);
  FW(-15, 1, zc - 15, 15, 1, zc + 15, MAT.diorite);
  FW(-12, 2, zc - 12, 12, 3, zc + 12, MAT.diorite);
  let i = 0;
  const rail = (x, z) => {
    if (i % 4 === 0) { W(x, 4, z, MAT.quartz); W(x, 5, z, MAT.quartz); W(x, 6, z, MAT.qslab); }
    else W(x, 4, z, MAT.qslab);
    i++;
  };
  for (let x = -12; x <= 12; x++) { rail(x, zc - 12); rail(x, zc + 12); }
  for (let z = zc - 11; z <= zc + 11; z++) { rail(-12, z); rail(12, z); }
  for (const sx of [-1, 1]) for (const sz of [-1, 1]) {
    const x = sx * 14, z = zc + sz * 14;
    FW(x - 1, 3, z - 1, x + 1, 3, z + 1, MAT.sbrick);
    for (let y = 4; y <= 7; y++) W(x, y, z, MAT.wcon);
    W(x, 8, z, MAT.sea); W(x, 9, z, MAT.qslab);
  }
  FW(-3, 3, zc - 3, 3, 3, zc + 3, MAT.diorite);
  FW(-2, 4, zc - 2, 2, 4, zc + 2, MAT.quartz);
  for (let y = 5; y <= 72; y++) W(0, y, zc, MAT.endrod);
  W(0, 73, zc, MAT.gold);
  flag(1, 53, zc, 24, 16, 1);
}

/* ---------------- 6. 屋顶设备（天窗 / 屋面条带），避免大片空白 ---------------- */
function roofGear() {
  for (let x = -72; x <= 72; x += 24) for (let z = -66; z <= -6; z += 24) {
    if (Math.abs(x) <= 46 && z >= -66 && z <= -10) continue;   // 中央高起体块范围内跳过
    FW(x - 4, ROOF_DECK + 1, z - 4, x + 4, ROOF_DECK + 1, z + 4, MAT.squartz);
    FW(x - 3, ROOF_DECK + 1, z - 3, x + 3, ROOF_DECK + 1, z + 3, MAT.glass);
  }
  for (const sgn of [1, -1]) {
    const lo = sgn > 0 ? 80 : -168, hi = sgn > 0 ? 168 : -80;
    for (let x = lo + 12; x <= hi - 12; x += 24) {
      FW(x - 3, WING_COR_PAR, -70, x + 3, WING_COR_PAR, -8, MAT.squartz);
      FW(x - 1, WING_COR_PAR + 1, -62, x + 1, WING_COR_PAR + 1, -16, MAT.lglass);
    }
  }
}

/* ---------------- 7. 屋顶组织标识「TCP」（俯视/鸟瞰可见） ---------------- */
function roofText() {
  // 字高 16 格（z0..z0+15）：避开北侧中央体块外挑檐口(z=-12)与南侧女儿墙(z=17)
  const y = ROOF_DECK + 1, z0 = -3, m = MAT.pdeep;
  const put = (x0, x1, za, zb) => FW(x0, y, za, x1, y, zb, m);
  // T
  put(-28, -15, z0, z0 + 3); put(-24, -19, z0 + 4, z0 + 15);
  // C（右侧开口）
  put(-7, 6, z0, z0 + 2); put(-7, 6, z0 + 13, z0 + 15); put(-7, -4, z0, z0 + 15);
  put(4, 6, z0, z0 + 4); put(4, 6, z0 + 11, z0 + 15);
  // P
  put(14, 27, z0, z0 + 2); put(14, 17, z0, z0 + 15); put(25, 27, z0, z0 + 8); put(14, 27, z0 + 7, z0 + 8);
}

/* ---------------- 主流程 ---------------- */
export function build() {
  podium();
  grandStairs();
  centralMass();
  colonnade();
  wings();
  interior();
  rooftop();
  roofGear();
  roofText();
  plaza();
  flagPlatform(200);
  return v;
}
export function main(outDir) {
  const t0 = Date.now();
  build();
  const ms = Date.now() - t0;
  const b = v.bounds();
  const nonAir = v.count();
  const counts = v.counts();
  console.log("构建耗时 " + ms + "ms；外包尺寸 X " + b.sx + " × Y " + b.sy + " × Z " + b.sz + "；非空气方块 " + nonAir.toLocaleString() + "；调色板 " + v.palette.length + " 种");
  const cropped = cropBox(v, b.x0, b.y0, b.z0, b.x1, b.y1, b.z1);
  const out = path.join(outDir, "TCP-政府大楼.litematic");
  const info = writeLitematic(cropped, out, {
    name: "TCP 政府大楼", author: "TCP-Tech-Department",
    description: "人民大会堂式政府大楼：台基+12柱柱廊+两翼端楼+屋顶高起+大广场+国旗台（Litematica 投影）",
    mcDataVersion: 3955,
  });
  console.log("已写出 " + out + "：压缩 " + (info.gzBytes / 1048576).toFixed(2) + " MB（原始 " + (info.rawBytes / 1048576).toFixed(1) + " MB），位宽 " + info.nbits + "，调色板 " + info.palette);
  return { v, cropped, b, counts, info, out };
}
const isMain = process.argv[1] && /hq\.mjs$/.test(process.argv[1]);
if (isMain) {
  const outDir = process.argv[2] || path.join(process.env.USERPROFILE || ".", "Desktop", "TCP-政府大楼投影");
  fs.mkdirSync(outDir, { recursive: true });
  main(outDir);
  console.log("未登记颜色的方块：" + (missingColors().join(", ") || "（无）"));
}
