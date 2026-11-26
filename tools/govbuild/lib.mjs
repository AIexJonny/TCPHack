// F:/TCPHack/tools/govbuild/lib.mjs
// 投影建筑生成底层库：体素模型 / Litematica(.litematic) 写出 / PNG 渲染
import zlib from "node:zlib";
import fs from "node:fs";

/* ============================ 1. 体素模型 ============================ */
export class Vox {
  constructor(sx, sy, sz) {
    this.sx = sx; this.sy = sy; this.sz = sz;
    this.data = new Uint16Array(sx * sy * sz);
    this.palette = ["minecraft:air"];
    this.map = new Map([["minecraft:air", 0]]);
  }
  static spec(s) {
    const m = /^([a-zA-Z0-9_:\.]+)(?:\[(.*)\])?$/.exec(String(s).trim());
    if (!m) throw new Error("非法方块写法: " + s);
    let name = m[1];
    if (!name.includes(":")) name = "minecraft:" + name;
    let props = "";
    if (m[2]) {
      const kv = m[2].split(",").map(x => x.trim()).filter(Boolean).sort();
      if (kv.length) props = "[" + kv.join(",") + "]";
    }
    return name + props;
  }
  id(s) {
    const k = Vox.spec(s);
    let i = this.map.get(k);
    if (i === undefined) { i = this.palette.length; this.palette.push(k); this.map.set(k, i); }
    return i;
  }
  inside(x, y, z) { return x >= 0 && y >= 0 && z >= 0 && x < this.sx && y < this.sy && z < this.sz; }
  off(x, y, z) { return (y * this.sz + z) * this.sx + x; }
  set(x, y, z, s) {
    x = Math.round(x); y = Math.round(y); z = Math.round(z);
    if (!this.inside(x, y, z)) return false;
    this.data[this.off(x, y, z)] = this.id(s);
    return true;
  }
  get(x, y, z) { return this.inside(x, y, z) ? this.data[this.off(x, y, z)] : 0; }
  nameAt(x, y, z) { return this.palette[this.get(x, y, z)]; }
  isAir(x, y, z) { return this.get(x, y, z) === 0; }
  fill(x0, y0, z0, x1, y1, z1, s) {
    const id = this.id(s);
    const [ax, bx] = [Math.min(x0, x1), Math.max(x0, x1)];
    const [ay, by] = [Math.min(y0, y1), Math.max(y0, y1)];
    const [az, bz] = [Math.min(z0, z1), Math.max(z0, z1)];
    for (let y = ay; y <= by; y++) for (let z = az; z <= bz; z++) {
      const base = this.off(0, y, z);
      for (let x = ax; x <= bx; x++) {
        const i = base + x;
        if (i >= 0 && i < this.data.length) this.data[i] = id;
      }
    }
  }
  // 空心盒（只留六面）
  shell(x0, y0, z0, x1, y1, z1, s, t = 1) {
    const [ax, bx] = [Math.min(x0, x1), Math.max(x0, x1)];
    const [ay, by] = [Math.min(y0, y1), Math.max(y0, y1)];
    const [az, bz] = [Math.min(z0, z1), Math.max(z0, z1)];
    this.fill(ax, ay, az, bx, by, bz, s);
    if (bx - ax > 2 * t && by - ay > 2 * t && bz - az > 2 * t)
      this.fill(ax + t, ay + t, az + t, bx - t, by - t, bz - t, "minecraft:air");
  }
  // 仅四面墙（不含顶底）
  walls(x0, y0, z0, x1, y1, z1, s, t = 1) {
    const [ax, bx] = [Math.min(x0, x1), Math.max(x0, x1)];
    const [ay, by] = [Math.min(y0, y1), Math.max(y0, y1)];
    const [az, bz] = [Math.min(z0, z1), Math.max(z0, z1)];
    this.fill(ax, ay, az, ax + t - 1, by, bz, s);
    this.fill(bx - t + 1, ay, az, bx, by, bz, s);
    this.fill(ax, ay, az, bx, by, az + t - 1, s);
    this.fill(ax, ay, bz - t + 1, bx, by, bz, s);
  }
  // 对称写入：x 与 -x 各一份
  sym(x, y, z, s) { this.set(x, y, z, s); if (x !== 0) this.set(-x, y, z, s); }
  symFill(x0, y0, z0, x1, y1, z1, s) { this.fill(x0, y0, z0, x1, y1, z1, s); this.fill(-x0, y0, z0, -x1, y1, z1, s); }
  count() {
    let n = 0;
    const d = this.data;
    for (let i = 0; i < d.length; i++) if (d[i] !== 0) n++;
    return n;
  }
  counts() {
    const out = new Map();
    const d = this.data;
    for (let i = 0; i < d.length; i++) { const v = d[i]; if (!v) continue; out.set(v, (out.get(v) || 0) + 1); }
    return [...out.entries()].map(([id, n]) => ({ name: this.palette[id], n })).sort((a, b) => b.n - a.n);
  }
  bounds() {
    let x0 = 1e9, y0 = 1e9, z0 = 1e9, x1 = -1e9, y1 = -1e9, z1 = -1e9;
    for (let y = 0; y < this.sy; y++) for (let z = 0; z < this.sz; z++) for (let x = 0; x < this.sx; x++) {
      if (this.data[this.off(x, y, z)]) {
        if (x < x0) x0 = x; if (x > x1) x1 = x;
        if (y < y0) y0 = y; if (y > y1) y1 = y;
        if (z < z0) z0 = z; if (z > z1) z1 = z;
      }
    }
    return { x0, y0, z0, x1, y1, z1, sx: x1 - x0 + 1, sy: y1 - y0 + 1, sz: z1 - z0 + 1 };
  }
}

/* ============================ 2. NBT 写出 ============================ */
const T = { Byte: 1, Short: 2, Int: 3, Long: 4, Float: 5, Double: 6, ByteArray: 7, String: 8, List: 9, Compound: 10, IntArray: 11, LongArray: 12 };
class Nb {
  constructor() { this.parts = []; }
  raw(b) { this.parts.push(Buffer.isBuffer(b) ? b : Buffer.from(b)); return this; }
  u8(v) { const b = Buffer.alloc(1); b.writeUInt8(v & 0xff); return this.raw(b); }
  i16(v) { const b = Buffer.alloc(2); b.writeInt16BE(v | 0); return this.raw(b); }
  u16(v) { const b = Buffer.alloc(2); b.writeUInt16BE(v & 0xffff); return this.raw(b); }
  i32(v) { const b = Buffer.alloc(4); b.writeInt32BE(v | 0); return this.raw(b); }
  i64(v) { const b = Buffer.alloc(8); b.writeBigInt64BE(BigInt.asIntN(64, BigInt(v))); return this.raw(b); }
  f32(v) { const b = Buffer.alloc(4); b.writeFloatBE(v); return this.raw(b); }
  str(s) { const b = Buffer.from(String(s), "utf8"); return this.i16(b.length).raw(b); }
  bytes(arr) { const b = Buffer.from(arr); return this.i32(b.length).raw(b); }
  out() { return Buffer.concat(this.parts); }
}
const named = (nb, type, name, write) => { nb.u8(type).str(name); write(nb); };
export const tagInt = (nb, n, v) => named(nb, T.Int, n, b => b.i32(v));
export const tagLong = (nb, n, v) => named(nb, T.Long, n, b => b.i64(v));
export const tagString = (nb, n, v) => named(nb, T.String, n, b => b.str(v));
export const tagByte = (nb, n, v) => named(nb, T.Byte, n, b => b.u8(v));
export const tagCompound = (nb, n, write) => { nb.u8(T.Compound).str(n); write(nb); return nb; };
export const tagList = (nb, n, type, count, writeItems) => {
  nb.u8(T.List).str(n).u8(type).i32(count); if (count > 0) writeItems(nb); return nb;
};
export const end = (nb) => nb.u8(0);

/* ---- Litematica 位数组：nbits 位一组，低位在前，可跨 long ---- */
export function packBitArray(values, count, nbits) {
  const len = Math.ceil((count * nbits) / 64);
  const arr = new BigUint64Array(len);
  const M64 = (1n << 64n) - 1n;
  const mask = (1n << BigInt(nbits)) - 1n;
  const nb = BigInt(nbits);
  for (let i = 0; i < count; i++) {
    const raw = values[i];
    if (raw === 0) continue;                       // 空气占绝大多数，直接跳过（位区间互不重叠，安全）
    const v = BigInt(raw);
    const startOffset = i * nbits;
    const si = startOffset >>> 6;
    const ei = ((i + 1) * nbits - 1) >>> 6;
    const so = startOffset & 0x3f;
    const shift = BigInt(so);
    const zeroed = arr[si] & ~(mask << shift);
    arr[si] = (zeroed | ((v & mask) << shift)) & M64;
    if (si !== ei) {
      const endOffset = 64 - so;
      const j1 = nb - BigInt(endOffset);
      arr[ei] = ((arr[ei] >> j1 << j1) | ((v & mask) >> BigInt(endOffset))) & M64;
    }
  }
  return arr;
}

/* ---- 写出 .litematic（Litematica 版本 6 / 子版本 1） ---- */
export function writeLitematic(vox, outPath, opt = {}) {
  const {
    name = "schematic", author = "TCP", description = "",
    mcDataVersion = 3955, regionName = "Region", origin = { x: 0, y: 0, z: 0 },
  } = opt;
  const SX = vox.sx, SY = vox.sy, SZ = vox.sz;
  const total = SX * SY * SZ;
  let nonAir = 0;
  for (let i = 0; i < total; i++) if (vox.data[i] !== 0) nonAir++;
  const nbits = Math.max(Math.ceil(Math.log2(Math.max(vox.palette.length, 2))), 2);
  const packed = packBitArray(vox.data, total, nbits);
  const now = BigInt(Date.now());

  const nb = new Nb();
  // 根复合标签（无名）
  nb.u8(T.Compound).str("");
  tagInt(nb, "Version", 6);
  tagInt(nb, "SubVersion", 1);
  tagInt(nb, "MinecraftDataVersion", mcDataVersion);
  tagCompound(nb, "Metadata", b => {
    tagString(b, "Name", name);
    tagString(b, "Author", author);
    tagString(b, "Description", description);
    tagInt(b, "RegionCount", 1);
    tagInt(b, "TotalVolume", total);
    tagInt(b, "TotalBlocks", nonAir);
    tagCompound(b, "EnclosingSize", c => { tagInt(c, "x", SX); tagInt(c, "y", SY); tagInt(c, "z", SZ); end(c); });
    tagLong(b, "TimeCreated", now);
    tagLong(b, "TimeModified", now);
    tagString(b, "Software", "TCP-GovBuild");
    end(b);
  });
  tagCompound(nb, "Regions", b => {
    tagCompound(b, regionName, c => {
      tagCompound(c, "Position", d => { tagInt(d, "x", origin.x); tagInt(d, "y", origin.y); tagInt(d, "z", origin.z); end(d); });
      tagCompound(c, "Size", d => { tagInt(d, "x", SX); tagInt(d, "y", SY); tagInt(d, "z", SZ); end(d); });
      // 方块调色板
      tagList(c, "BlockStatePalette", T.Compound, vox.palette.length, e => {
        for (const spec of vox.palette) {
          const m = /^([^\[]+)(?:\[(.*)\])?$/.exec(spec);
          const nm = m[1];
          const props = m[2] ? m[2].split(",").filter(Boolean) : [];
          tagString(e, "Name", nm);
          if (props.length) {
            tagCompound(e, "Properties", f => {
              for (const p of props) { const [k, v] = p.split("="); tagString(f, k, v); }
              end(f);
            });
          }
          end(e);
        }
      });
      // 方块位数组
      named(c, T.LongArray, "BlockStates", e => {
        e.i32(packed.length);
        const buf = Buffer.allocUnsafe(packed.length * 8);
        for (let i = 0; i < packed.length; i++) buf.writeBigInt64BE(BigInt.asIntN(64, packed[i]), i * 8);
        e.raw(buf);
      });
      tagList(c, "Entities", T.Compound, 0, () => {});
      tagList(c, "TileEntities", T.Compound, 0, () => {});
      tagList(c, "PendingBlockTicks", T.Compound, 0, () => {});
      tagList(c, "PendingFluidTicks", T.Compound, 0, () => {});
      end(c);
    });
    end(b);
  });
  end(nb);

  const raw = nb.out();
  const gz = zlib.gzipSync(raw, { level: 9 });
  fs.writeFileSync(outPath, gz);
  return { path: outPath, rawBytes: raw.length, gzBytes: gz.length, nbits, nonAir, total, palette: vox.palette.length };
}

/* ---- 读回 .litematic（自检用，独立实现） ---- */
export function readLitematic(file) {
  const buf = zlib.gunzipSync(fs.readFileSync(file));
  let p = 0;
  const u8 = () => buf[p++];
  const i16 = () => { const v = buf.readInt16BE(p); p += 2; return v; };
  const i32 = () => { const v = buf.readInt32BE(p); p += 4; return v; };
  const i64 = () => { const v = buf.readBigInt64BE(p); p += 8; return v; };
  const str = () => { const n = i16(); const s = buf.toString("utf8", p, p + n); p += n; return s; };
  const readPayload = (type) => {
    switch (type) {
      case T.Byte: return u8();
      case T.Short: return i16();
      case T.Int: return i32();
      case T.Long: return i64();
      case T.Float: { const v = buf.readFloatBE(p); p += 4; return v; }
      case T.Double: { const v = buf.readDoubleBE(p); p += 8; return v; }
      case T.String: return str();
      case T.ByteArray: { const n = i32(); const a = buf.subarray(p, p + n); p += n; return a; }
      case T.IntArray: { const n = i32(); const a = []; for (let i = 0; i < n; i++) a.push(i32()); return a; }
      case T.LongArray: { const n = i32(); const a = new BigUint64Array(n); for (let i = 0; i < n; i++) a[i] = BigInt.asUintN(64, i64()); return a; }
      case T.List: {
        const et = u8(); const n = i32(); const a = [];
        for (let i = 0; i < n; i++) a.push(readPayload(et));
        return a;
      }
      case T.Compound: {
        const o = {};
        for (;;) { const t = u8(); if (t === 0) break; const nm = str(); o[nm] = readPayload(t); }
        return o;
      }
      default: throw new Error("未知标签类型 " + type + " @" + p);
    }
  };
  const rootType = u8(); const rootName = str();
  const root = readPayload(rootType);
  return { rootType, rootName, root };
}

/* ============================ 3. PNG 写出 ============================ */
let CRC_TABLE = null;
function crc32(buf) {
  if (!CRC_TABLE) {
    CRC_TABLE = new Int32Array(256);
    for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; CRC_TABLE[n] = c; }
  }
  let c = -1;
  for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ -1) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, "ascii"), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
export function writePng(outPath, w, h, rgb) {
  const raw = Buffer.alloc((w * 3 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (w * 3 + 1)] = 0;
    rgb.copy ? rgb.copy(raw, y * (w * 3 + 1) + 1, y * w * 3, (y + 1) * w * 3)
             : Buffer.from(rgb.subarray(y * w * 3, (y + 1) * w * 3)).copy(raw, y * (w * 3 + 1) + 1);
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; ihdr[9] = 2; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
  const png = Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", ihdr),
    chunk("IDAT", zlib.deflateSync(raw, { level: 9 })),
    chunk("IEND", Buffer.alloc(0)),
  ]);
  fs.writeFileSync(outPath, png);
  return png.length;
}

/* ============================ 4. 渲染器 ============================ */
const COLORS = {
  "minecraft:air": [24, 26, 32],
  "minecraft:quartz_block": [235, 231, 221],
  "minecraft:smooth_quartz": [237, 234, 226],
  "minecraft:quartz_bricks": [231, 227, 218],
  "minecraft:chiseled_quartz_block": [232, 228, 219],
  "minecraft:quartz_pillar": [233, 229, 220],
  "minecraft:quartz_stairs": [229, 225, 216],
  "minecraft:smooth_quartz_stairs": [233, 230, 222],
  "minecraft:quartz_slab": [234, 230, 221],
  "minecraft:smooth_quartz_slab": [236, 233, 225],
  "minecraft:white_concrete": [207, 213, 214],
  "minecraft:light_gray_concrete": [125, 125, 115],
  "minecraft:gray_concrete": [54, 57, 61],
  "minecraft:red_concrete": [142, 32, 32],
  "minecraft:red_wool": [161, 39, 34],
  "minecraft:red_carpet": [160, 39, 34],
  "minecraft:yellow_concrete": [241, 175, 21],
  "minecraft:gold_block": [246, 208, 61],
  "minecraft:sea_lantern": [172, 199, 190],
  "minecraft:glowstone": [171, 131, 84],
  "minecraft:end_rod": [226, 220, 200],
  "minecraft:calcite": [224, 222, 214],
  "minecraft:diorite": [207, 207, 209],
  "minecraft:polished_diorite": [192, 193, 195],
  "minecraft:andesite": [136, 136, 137],
  "minecraft:polished_andesite": [132, 134, 133],
  "minecraft:stone_bricks": [122, 121, 122],
  "minecraft:stone": [125, 125, 125],
  "minecraft:smooth_stone": [158, 158, 158],
  "minecraft:chiseled_stone_bricks": [120, 119, 120],
  "minecraft:cracked_stone_bricks": [118, 117, 116],
  "minecraft:deepslate_tiles": [54, 54, 56],
  "minecraft:polished_deepslate": [72, 72, 74],
  "minecraft:deepslate_bricks": [70, 70, 71],
  "minecraft:copper_block": [192, 107, 79],
  "minecraft:oxidized_copper": [82, 162, 131],
  "minecraft:weathered_copper": [108, 153, 110],
  "minecraft:cut_copper": [191, 106, 80],
  "minecraft:waxed_copper_block": [192, 107, 79],
  "minecraft:copper_grate": [180, 105, 82],
  "minecraft:gray_stained_glass": [80, 88, 92],
  "minecraft:light_gray_stained_glass": [150, 154, 155],
  "minecraft:white_stained_glass": [220, 226, 227],
  "minecraft:glass": [175, 200, 205],
  "minecraft:iron_bars": [110, 110, 112],
  "minecraft:iron_block": [220, 220, 220],
  "minecraft:grass_block": [95, 159, 53],
  "minecraft:oak_leaves": [60, 130, 45],
  "minecraft:azalea_leaves": [86, 130, 51],
  "minecraft:flowering_azalea_leaves": [104, 138, 68],
  "minecraft:oak_log": [104, 84, 50],
  "minecraft:water": [63, 118, 228],
  "minecraft:lantern": [190, 140, 70],
  "minecraft:torch": [200, 170, 90],
  "minecraft:dark_oak_planks": [66, 43, 20],
  "minecraft:spruce_planks": [114, 84, 48],
  "minecraft:redstone_lamp": [120, 90, 60],
  "minecraft:redstone_block": [175, 30, 20],
};
export function colorOf(spec) {
  const base = COLORS[spec.split("[")[0]];
  if (base) return base;
  // 未登记的方块给中性灰并打印一次提醒
  if (!colorOf._miss) colorOf._miss = new Set();
  colorOf._miss.add(spec);
  return [140, 140, 145];
}
export function missingColors() { return [...(colorOf._miss || [])]; }

const shade = (c, k) => [Math.min(255, Math.round(c[0] * k)), Math.min(255, Math.round(c[1] * k)), Math.min(255, Math.round(c[2] * k))];

/** 正视/侧视投影：沿 -Z 取最近可见方块（depthCue 越大远处越暗） */
export function renderElevation(vox, { dir = "south", scale = 1, bg = [18, 20, 26] } = {}) {
  const { sx, sy, sz } = vox;
  const w = Math.round(sx * scale), h = Math.round(sy * scale);
  const rgb = Buffer.alloc(w * h * 3);
  for (let i = 0; i < w * h; i++) { rgb[i * 3] = bg[0]; rgb[i * 3 + 1] = bg[1]; rgb[i * 3 + 2] = bg[2]; }
  for (let py = 0; py < h; py++) {
    const y = Math.min(sy - 1, Math.floor((h - 1 - py) / scale));
    for (let px = 0; px < w; px++) {
      let x = Math.min(sx - 1, Math.floor(px / scale));
      if (dir === "north") x = sx - 1 - x;
      let z = -1;
      if (dir === "south") { for (let zz = sz - 1; zz >= 0; zz--) if (!vox.isAir(x, y, zz)) { z = zz; break; } }
      else { for (let zz = 0; zz < sz; zz++) if (!vox.isAir(x, y, zz)) { z = zz; break; } }
      if (z < 0) continue;
      const hit = vox.nameAt(x, y, z);
      // 环境光遮蔽：看朝向观察者那一层的前向四邻，凹进窗洞/柱廊会自然变暗
      const fz = dir === "south" ? z + 1 : z - 1;
      let occ = 0;
      if (!vox.isAir(x + 1, y, fz)) occ++;
      if (!vox.isAir(x - 1, y, fz)) occ++;
      if (!vox.isAir(x, y + 1, fz)) occ++;
      if (!vox.isAir(x, y - 1, fz)) occ++;
      const depth = dir === "south" ? (sz - 1 - z) / sz : z / sz;
      const c = shade(colorOf(hit), (1.0 - 0.22 * depth) * (1 - 0.07 * occ));
      const o = (py * w + px) * 3;
      rgb[o] = c[0]; rgb[o + 1] = c[1]; rgb[o + 2] = c[2];
    }
  }
  return { w, h, rgb };
}

/** 俯视：取每列最高非空气方块，按高度打光 */
export function renderPlan(vox, { scale = 1, bg = [18, 20, 26] } = {}) {
  const { sx, sy, sz } = vox;
  const w = Math.round(sx * scale), h = Math.round(sz * scale);
  const rgb = Buffer.alloc(w * h * 3);
  for (let i = 0; i < w * h; i++) { rgb[i * 3] = bg[0]; rgb[i * 3 + 1] = bg[1]; rgb[i * 3 + 2] = bg[2]; }
  for (let pz = 0; pz < h; pz++) {
    const z = Math.min(sz - 1, Math.floor(pz / scale));
    for (let px = 0; px < w; px++) {
      const x = Math.min(sx - 1, Math.floor(px / scale));
      let hit = null, y = 0;
      for (let yy = sy - 1; yy >= 0; yy--) if (!vox.isAir(x, yy, z)) { hit = vox.nameAt(x, yy, z); y = yy; break; }
      if (!hit) continue;
      const c = shade(colorOf(hit), 0.72 + 0.55 * (y / Math.max(1, sy - 1)));
      const o = (pz * w + px) * 3;
      rgb[o] = c[0]; rgb[o + 1] = c[1]; rgb[o + 2] = c[2];
    }
  }
  return { w, h, rgb };
}

/** 轴测（等距半侧视）：先取可见表面，再按远→近绘制 */
export function renderIso(vox, { scale = 1, bg = [18, 20, 26], cell = 2 } = {}) {
  const { sx, sy, sz } = vox;
  // 可见表面提取：顶面（上方空气）+ 南面（+z 空气）+ 东面（+x 空气），用类型化数组省内存
  let cap = 1 << 16, n = 0;
  let fx = new Int32Array(cap), fy = new Int32Array(cap), fz = new Int32Array(cap);
  let fk = new Uint8Array(cap), fid = new Uint16Array(cap);
  const push = (x, y, z, k, id) => {
    if (n === cap) {
      cap <<= 1;
      const gx = new Int32Array(cap); gx.set(fx); fx = gx;
      const gy = new Int32Array(cap); gy.set(fy); fy = gy;
      const gz = new Int32Array(cap); gz.set(fz); fz = gz;
      const gk = new Uint8Array(cap); gk.set(fk); fk = gk;
      const gd = new Uint16Array(cap); gd.set(fid); fid = gd;
    }
    fx[n] = x; fy[n] = y; fz[n] = z; fk[n] = k; fid[n] = id; n++;
  };
  for (let y = 0; y < sy; y++) for (let z = 0; z < sz; z++) for (let x = 0; x < sx; x++) {
    const id = vox.get(x, y, z); if (!id) continue;
    if (vox.isAir(x, y + 1, z)) push(x, y + 1, z, 0, id);
    if (vox.isAir(x, y, z + 1)) push(x, y, z + 1, 1, id);
    if (vox.isAir(x + 1, y, z)) push(x + 1, y, z, 2, id);
  }
  // 等距投影（画家算法：按 x+y+z 从远到近）
  const order = new Int32Array(n);
  for (let i = 0; i < n; i++) order[i] = i;
  const key = (i) => fx[i] + fy[i] + fz[i];
  const arr = Array.from(order).sort((a, b) => key(a) - key(b));
  const px = new Int32Array(n), py = new Int32Array(n);
  let minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9;
  for (let i = 0; i < n; i++) {
    const X = Math.round((fx[i] - fz[i]) * 0.866);
    const Y = Math.round((fx[i] + fz[i]) * 0.5 - fy[i]);
    px[i] = X; py[i] = Y;
    if (X < minX) minX = X; if (X > maxX) maxX = X;
    if (Y < minY) minY = Y; if (Y > maxY) maxY = Y;
  }
  const pad = 8, unit = Math.max(1, Math.round(scale));
  const w = (maxX - minX) * unit + unit + pad * 2, h = (maxY - minY) * unit + unit + pad * 2;
  const rgb = Buffer.alloc(w * h * 3);
  for (let i = 0; i < w * h; i++) { rgb[i * 3] = bg[0]; rgb[i * 3 + 1] = bg[1]; rgb[i * 3 + 2] = bg[2]; }
  const light = [1.16, 0.94, 0.72];
  for (let k = 0; k < n; k++) {
    const i = arr[k];
    const c = shade(colorOf(vox.palette[fid[i]]), light[fk[i]]);
    const cx = (px[i] - minX) * unit + pad, cy = (py[i] - minY) * unit + pad;
    for (let dy = 0; dy < unit; dy++) for (let dx = 0; dx < unit; dx++) {
      const X = cx + dx, Y = cy + dy;
      if (X < 0 || Y < 0 || X >= w || Y >= h) continue;
      const o = (Y * w + X) * 3;
      rgb[o] = c[0]; rgb[o + 1] = c[1]; rgb[o + 2] = c[2];
    }
  }
  return { w, h, rgb };
}

/** 裁剪视窗（按方块坐标范围） */
export function cropBox(vox, x0, y0, z0, x1, y1, z1) {
  const SX = x1 - x0 + 1, SY = y1 - y0 + 1, SZ = z1 - z0 + 1;
  const out = new Vox(SX, SY, SZ);
  for (let y = y0; y <= y1; y++) for (let z = z0; z <= z1; z++) for (let x = x0; x <= x1; x++) {
    const n = vox.nameAt(x, y, z);
    if (n !== "minecraft:air") out.set(x - x0, y - y0, z - z0, n);
  }
  return out;
}
