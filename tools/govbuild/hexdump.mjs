import fs from "node:fs";
import zlib from "node:zlib";
const buf = zlib.gunzipSync(fs.readFileSync(process.argv[2]));
const from = Number(process.argv[3] || 480), to = Number(process.argv[4] || 620);
for (let i = from; i < to; i += 16) {
  const slice = buf.subarray(i, Math.min(i + 16, to));
  const hex = [...slice].map(b => b.toString(16).padStart(2, "0")).join(" ");
  const asc = [...slice].map(b => (b >= 32 && b < 127) ? String.fromCharCode(b) : ".").join("");
  console.log(String(i).padStart(8) + "  " + hex.padEnd(48) + "  " + asc);
}
