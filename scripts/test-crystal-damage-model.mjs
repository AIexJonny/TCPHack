// F:/TCPHack/scripts/test-crystal-damage-model.mjs
// 独立数值模型测试：不加载 Minecraft，不代表实机射线或服务器验证。
import assert from "node:assert/strict";

const f = Math.fround;
const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
function reduce(raw, armor, toughness, resistanceLevel, epf, difficulty) {
    let damage = f(raw);
    if (difficulty === "easy") damage = f(Math.min(f(damage / 2 + 1), damage));
    if (difficulty === "hard") damage = f(damage * 1.5);
    // 基础护甲模型；不模拟数据包自定义附魔、伤害类型标签或额外属性效果。
    const effectiveArmor = clamp(f(armor - f(damage / f(2 + toughness / 4))), f(armor * 0.2), 20);
    damage = f(damage * f(1 - f(effectiveArmor / 25)));
    damage = f(damage * f(1 - f(resistanceLevel * 0.2)));
    damage = Math.max(damage, 0);
    return Math.max(f(damage * f(1 - f(clamp(epf, 0, 20) / 25))), 0);
}
function rawDamage(distance, exposure, radius = 12) {
    if (distance > radius) return 0;
    const impact = (1 - distance / radius) * exposure;
    return Math.trunc((impact * impact + impact) / 2 * 7 * 12 + 1);
}
const distances = [0, 0.001, 1, 3, 5.99, 6, 6.01, 8, 11.99, 12, 12.01];
let cases = 0;
for (const distance of distances)
for (const armor of [0, 10, 20, 30])
for (const toughness of [0, 8, 12])
for (const resistance of [0, 1, 3, 4, 5])
for (const epf of [0, 4, 20, 32])
for (const difficulty of ["easy", "normal", "hard"])
for (let step = 0; step <= 100; step++) {
    const exposure = step / 100;
    const upper = reduce(rawDamage(distance, 1), armor, toughness, resistance, epf, difficulty);
    const exact = reduce(rawDamage(distance, exposure), armor, toughness, resistance, epf, difficulty);
    assert.ok(Number.isFinite(exact) && exact >= 0);
    assert.ok(upper >= exact, JSON.stringify({distance, armor, toughness, resistance, epf, difficulty, exposure, upper, exact}));
    cases++;
}
// 旧调用半径 6 的反例，证明该回归用例能捕获单位错误。
assert.ok(rawDamage(8, 1, 6) < rawDamage(8, 1, 12));
assert.equal(rawDamage(12.01, 1), 0);
assert.equal(reduce(85, 20, 12, 5, 20, "normal"), 0);
console.log(JSON.stringify({kind: "standalone-numeric-model-not-minecraft-runtime", cases, failures: 0, oldRadiusMismatchDetected: true}));
