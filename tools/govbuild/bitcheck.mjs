// F:/TCPHack/tools/govbuild/bitcheck.mjs
import { readLitematic } from "./lib.mjs";
import fs from "node:fs";
const file = process.argv[2];
const back = readLitematic(file);
const region = back.root.Regions[Object.keys(back.root.Regions)[0]];
const pal = region.BlockStatePalette;
const nbits = Math.max(Math.ceil(Math.log2(Math.max(pal.length, 2))), 2);
console.log("palette " + pal.length + " nbits " + nbits + " longs " + region.BlockStates.length);
function dec(arr, index, nbits) {
  const nb = BigInt(nbits);
  const startOffset = index * nbits;
  const si = Math.floor(startOffset / 64), ei = Math.floor(((index + 1) * nbits - 1) / 64);
  const so = startOffset & 63;
  let val = arr[si] >> BigInt(so);
  if (si !== ei) val |= arr[ei] << BigInt(64 - so);
  return Number(val & ((1n << nb) - 1n));
}
// 小规模往返自测：随机数据 pack -> dec
const t = [];
const SZ = 200000;
const M = 29;
for (let i = 0; i < SZ; i++) t.push(Math.random() < 0.9 ? 0 : 1 + Math.floor(Math.random() * (M - 1)));
const nb = 5;
const len = Math.ceil((SZ * nb) / 64);
const arr = new BigUint64Array(len);
const M64 = (1n << 64n) - 1n;
const mask = (1n << BigInt(nb)) - 1n;
for (let i = 0; i < SZ; i++) {
  const raw = t[i]; if (raw === 0) continue;
  const v = BigInt(raw);
  const startOffset = i * nb, si = startOffset >>> 6, ei = ((i + 1) * nb - 1) >>> 6, so = startOffset & 63;
  const zeroed = arr[si] & ~(mask << BigInt(so));
  arr[si] = (zeroed | ((v & mask) << BigInt(so))) & M64;
  if (si !== ei) {
    const endOffset = 64 - so, j1 = BigInt(nb - endOffset);
    arr[ei] = ((arr[ei] >> j1 << j1) | ((v & mask) >> BigInt(endOffset))) & M64;
  }
}
let bad = 0, first = "";
for (let i = 0; i < SZ; i++) { const g = dec(arr, i, nb); if (g !== t[i]) { bad++; if (!first) first = "i=" + i + " 期望 " + t[i] + " 实得 " + g + " (si=" + ((i * nb) >>> 6) + ", ei=" + (((i + 1) * nb - 1) >>> 6) + ")"; } }
console.log("往返自测：不一致 " + bad + " / " + SZ + "  " + first);
