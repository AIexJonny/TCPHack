import fs from "node:fs";
import zlib from "node:zlib";
const buf = zlib.gunzipSync(fs.readFileSync(process.argv[2]));
let p = 0;
const u8 = () => buf[p++];
const i16 = () => { const v = buf.readInt16BE(p); p += 2; return v; };
const i32 = () => { const v = buf.readInt32BE(p); p += 4; return v; };
const str = () => { const n = i16(); const s = buf.toString("utf8", p, p + n); p += n; return s; };
const NAMES = { 1: "Byte", 2: "Short", 3: "Int", 4: "Long", 5: "Float", 6: "Double", 7: "ByteArray", 8: "String", 9: "List", 10: "Compound", 11: "IntArray", 12: "LongArray" };
function walk(type, path, depth) {
  const start = p;
  if (depth <= 3) console.log("  ".repeat(depth) + path + " [" + NAMES[type] + "] payload@" + start);
  switch (type) {
    case 1: { p += 1; return; }
    case 2: { const v = i16(); if (depth <= 3) console.log("  ".repeat(depth) + "  = " + v); return; }
    case 3: { const v = i32(); if (depth <= 3) console.log("  ".repeat(depth) + "  = " + v); return; }
    case 4: { p += 8; return; }
    case 5: { p += 4; return; }
    case 6: { p += 8; return; }
    case 8: { const s = str(); if (depth <= 3) console.log("  ".repeat(depth) + "  = " + JSON.stringify(s)); return; }
    case 7: { const n = i32(); p += n; return; }
    case 11: { const n = i32(); p += 4 * n; return; }
    case 12: { const n = i32(); console.log("  ".repeat(depth) + "  LongArray n=" + n + "，数据 " + p + ".." + (p + 8 * n - 1)); p += 8 * n; return; }
    case 9: { const et = u8(); const n = i32(); if (depth <= 3) console.log("  ".repeat(depth) + "  elem=" + NAMES[et] + " count=" + n + "，首项@" + p); for (let i = 0; i < n; i++) walk(et, path + "[" + i + "]", depth + 2); return; }
    case 10: {
      for (;;) {
        const t = u8();
        if (t === 0) { if (depth <= 3) console.log("  ".repeat(depth) + "  (end)@" + (p - 1)); return; }
        if (!NAMES[t]) { console.log("非法标签 " + t + " @" + (p - 1) + " 路径 " + path); return; }
        const nm = str();
        walk(t, path + "." + nm, depth + 1);
      }
    }
  }
}
const rootType = u8(); const rootName = str();
walk(rootType, "$", 0);
console.log("结束偏移 " + p + " / 文件 " + buf.length);
