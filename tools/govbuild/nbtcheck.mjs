// F:/TCPHack/tools/govbuild/nbtcheck.mjs
// 容错 NBT 解析器：打印结构路径，定位第一处漂移
import fs from "node:fs";
import zlib from "node:zlib";

const file = process.argv[2];
const buf = zlib.gunzipSync(fs.readFileSync(file));
console.log("raw bytes " + buf.length);
let p = 0;
const at = () => p;
const u8 = () => buf[p++];
const i16 = () => { const v = buf.readInt16BE(p); p += 2; return v; };
const i32 = () => { const v = buf.readInt32BE(p); p += 4; return v; };
const i64 = () => { const v = buf.readBigInt64BE(p); p += 8; return v; };
const str = () => { const n = i16(); const s = buf.toString("utf8", p, p + n); p += n; return s; };
const NAMES = { 1: "Byte", 2: "Short", 3: "Int", 4: "Long", 5: "Float", 6: "Double", 7: "ByteArray", 8: "String", 9: "List", 10: "Compound", 11: "IntArray", 12: "LongArray" };
const log = [];
function readPayload(type, path, depth) {
  const start = p;
  const push = (extra) => { if (log.length < 400) log.push("  ".repeat(depth) + path + " [" + NAMES[type] + "] @" + start + (extra ? " " + extra : "")); };
  switch (type) {
    case 1: { const v = u8(); push("= " + v); return v; }
    case 2: { const v = i16(); push("= " + v); return v; }
    case 3: { const v = i32(); push("= " + v); return v; }
    case 4: { const v = i64(); push("= " + v); return v; }
    case 5: { const v = buf.readFloatBE(p); p += 4; push(); return v; }
    case 6: { const v = buf.readDoubleBE(p); p += 8; push(); return v; }
    case 8: { const s = str(); push("= " + JSON.stringify(s)); return s; }
    case 7: { const n = i32(); p += n; push("len " + n); return null; }
    case 11: { const n = i32(); p += 4 * n; push("len " + n); return null; }
    case 12: { const n = i32(); p += 8 * n; push("len " + n + " (LongArray 跳过)"); return null; }
    case 9: {
      const et = u8(); const n = i32();
      push("elem " + NAMES[et] + " count " + n);
      for (let i = 0; i < n; i++) readPayload(et, path + "[" + i + "]", depth + 1);
      return null;
    }
    case 10: {
      push();
      for (;;) {
        const t = u8();
        if (t === 0) return null;
        if (!NAMES[t]) { console.log("!! 非法标签类型 " + t + " (0x" + t.toString(16) + ") 位于偏移 " + (p - 1) + "，路径 " + path); throw new Error("bad tag " + t + " @" + (p - 1)); }
        const nm = str();
        readPayload(t, path + "." + nm, depth + 1);
      }
    }
    default: throw new Error("未知类型 " + type);
  }
}
const rootType = u8(); const rootName = str();
console.log("root type " + NAMES[rootType] + " name '" + rootName + "'");
try {
  readPayload(rootType, "$", 0);
  console.log("解析成功，结尾偏移 " + p + " / " + buf.length);
} catch (e) {
  console.log("解析失败: " + e.message);
}
console.log(log.join("\n").slice(0, 6000));
