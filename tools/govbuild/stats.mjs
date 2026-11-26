// F:/TCPHack/tools/govbuild/stats.mjs  临时统计脚本：输出建筑关键标高
import { build, OX, OZ } from "./hq.mjs";
const v = build();
const b = v.bounds();
console.log("bounds", JSON.stringify(b));
const maxYin = (x0, x1, z0, z1) => {
  let m = -1;
  for (let x = x0; x <= x1; x++) for (let z = z0; z <= z1; z++) for (let y = b.y1; y >= 0; y--) {
    if (!v.isAir(x + OX, y, z + OZ)) { if (y > m) m = y; break; }
  }
  return m;
};
console.log("端楼(140..168) maxY", maxYin(140, 168, -76, 4), "| 两翼(80..168) maxY", maxYin(80, 168, -76, 4));
console.log("中央体块(-80..80) maxY", maxYin(-80, 80, -76, 4));
console.log("屋顶旗杆(0,-40) col", maxYin(0, 0, -40, -40));
console.log("国旗台旗杆(0,200) col", maxYin(0, 0, 200, 200));
console.log("旗杆南侧1格(0,201)", maxYin(0, 0, 201, 201));