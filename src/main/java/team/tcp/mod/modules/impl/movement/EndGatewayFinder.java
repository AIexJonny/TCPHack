// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\EndGatewayFinder.java
package team.tcp.mod.modules.impl.movement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.registry.BuiltinRegistries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.util.math.random.LocalRandom;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;

/**
 * 末地「返回折跃门」位置推算（算法取自参考项目 WaveXin 的 {@code EndGatewayFinder}）。
 *
 * <h2>在算什么</h2>
 * 末地外岛天然生成的**返回折跃门**（那种能把你送回主岛的 bedrock 传送门）。
 * 原版是按「每区块 1/700 概率、且只在 {@code end_highlands} 生物群系里」投放的，
 * 位置**完全由世界种子决定**，所以只要知道种子就能在本地把它们的坐标一一算出来，
 * 不必满世界找。
 *
 * <p><b>注意数量级</b>：这不是"20 个折跃门"，而是按 1/700 铺满整个外岛 ——
 * 半径 128 区块（6.5 万区块）约能算出近百个，半径 1000 区块则是上千个。
 * 搜索半径直接决定要飞多久，别一上来就拉满。
 *
 * <p><b>也没有任何极角/半径数学</b>：那种"环绕主岛的环状分布"是
 * {@code setPopulationSeed} 的涌现结果，不是用角度循环排出来的。
 *
 * <h2>为什么能纯本地算</h2>
 * 它不读任何服务端数据，而是用 {@link BuiltinRegistries} 里的原版数据 +
 * 种子**重建一个末地生成器**（{@link NoiseConfig} + {@link NoiseChunkGenerator}
 * + {@link TheEndBiomeSource}），再拿它去查候选点的高度与生物群系。
 * 因此联机也能用 —— 前提是玩家提供正确的种子。
 *
 * <h2>两套规则（服务端版本选错 = 算出来的位置全是空的）</h2>
 * <table border="1">
 *   <tr><th></th><th>1.12.2 规则</th><th>1.21.11 规则</th></tr>
 *   <tr><td>随机源</td><td>48 位 Java LCG（{@code java.util.Random}）</td><td>Xoroshiro128++（{@code ChunkRandom}）</td></tr>
 *   <tr><td>每区块种子</td><td>{@code ((chunkX*xSeed + chunkZ*zSeed) ^ seed)}</td><td>{@code setPopulationSeed(seed, blockX, blockZ)}</td></tr>
 *   <tr><td>命中判定</td><td>{@code nextInt(700) == 0}</td><td>{@code nextFloat() < 1/700}</td></tr>
 *   <tr><td>X/Z</td><td>{@code chunk<<4 + nextInt(16)}</td><td>{@code blockX + nextInt(16)}</td></tr>
 *   <tr><td>Y 偏移</td><td>{@code nextInt(7)+3}</td><td>{@code nextBetween(3,9)}（数值相同）</td></tr>
 * </table>
 * 两者**只有"哪个区块被选中"不同**，X/Z/Y 的分布是一样的。
 * 不确定服务端版本时选 {@code BOTH}：两套都算、分色渲染，看哪一套的颜色对得上真实折跃门。
 *
 * <h2>性能</h2>
 * 关键点：{@link #candidate} 里那个 1/700 的判定是**极廉价**的随机数运算，
 * 699/700 的区块在这一步就被淘汰了，**不会**去做昂贵的噪声高度查询。
 * 所以扫 6.5 万区块里真正贵的调用只有约 190 次。
 *
 * <h2>已知局限（预测 ≠ 实物，必须清楚）</h2>
 * <ul>
 *   <li><b>只是预测</b>：服务端若自定义了末地生成、用了非原版 datapack 或插件放置折跃门，
 *       算出来的位置就对不上，飞过去可能什么都没有。本模块只负责推算坐标，
 *       实际有没有门要靠到了当地用眼睛确认。</li>
 *   <li><b>高度是近似的</b>：{@code getHeight(...)} 走的是噪声/密度函数采样，
 *       不是真实区块的 MOTION_BLOCKING 高度图，地形被改造过的地方可能偏，
 *       进而影响"有没有地面"与生物群系判定（多算或漏算）。</li>
 *   <li><b>Y 只用于飞行与过滤</b>：折跃门真正的 Y 由游戏生成时决定，
 *       这里存的 Y 是推算值，用来当飞行目标和渲染位置。</li>
 * </ul>
 *
 * <h2>与 WaveXin 的差异</h2>
 * 原版把计算摊到后台线程 + 32×32 区块瓦片 + 滚动中心（玩家移动就重算半径内的一片）。
 * 本实现简化为「以玩家所在区块为中心、一次算完固定半径」，在后台线程跑一次即可；
 * 瓦片缓存/滚动重算属于交互体验优化，等这套跑通再按需补。
 */
final class EndGatewayFinder {

    private EndGatewayFinder() {
    }

    /** 一个推算出来的折跃门。坐标为方块坐标。 */
    static final class Gateway {
        final int x;
        final int y;
        final int z;
        final SpiralScan.EndVersion version;

        Gateway(int x, int y, int z, SpiralScan.EndVersion version) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.version = version;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Gateway)) {
                return false;
            }
            Gateway g = (Gateway) other;
            return this.x == g.x && this.z == g.z && this.version == g.version;
        }

        @Override
        public int hashCode() {
            return (this.x * 31 + this.z) * 31 + this.version.ordinal();
        }

        @Override
        public String toString() {
            return this.version + "(" + this.x + ", " + this.y + ", " + this.z + ")";
        }
    }

    /**
     * 计算用的世界生成上下文。整个计算期间复用，避免每个区块重建一次生成器。
     *
     * <p>内部的两个随机源是**有状态**的，必须单线程使用；本类每次 {@link #compute}
     * 都新建一份，因此不会跨线程共享。
     */
    private static final class ScanContext {
        final NoiseConfig noiseConfig;
        final NoiseChunkGenerator generator;
        final BiomeAccess biomeAccess;
        final HeightLimitView heightLimit = HeightLimitView.create(0, 256);
        final ChunkRandom modernRandom = new ChunkRandom(new Xoroshiro128PlusPlusRandom(0L));
        final LocalRandom legacyRandom;
        /** 1.12.2 算法用的两个奇数种子，与区块坐标一起参与每区块的种子派生 */
        final long legacyX;
        final long legacyZ;

        ScanContext(long seed) {
            // 1.21.1 的 WrapperLookup 用的是 getWrapperOrThrow（不是新版那套 getOrThrow），
            // 且它**不**继承 RegistryEntryLookup.RegistryLookup，所以 NoiseConfig 要走
            // 另一个重载：create(ChunkGeneratorSettings, RegistryEntryLookup<NoiseParameters>, long)。
            RegistryWrapper.WrapperLookup registries = BuiltinRegistries.createWrapperLookup();
            TheEndBiomeSource biomeSource = TheEndBiomeSource.createVanilla(
                    registries.getWrapperOrThrow(RegistryKeys.BIOME));
            RegistryEntry<ChunkGeneratorSettings> settings = registries
                    .getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                    .getOrThrow(ChunkGeneratorSettings.END);
            this.noiseConfig = NoiseConfig.create(
                    settings.value(),
                    registries.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS),
                    seed);
            this.generator = new NoiseChunkGenerator(biomeSource, settings);
            var sampler = this.noiseConfig.getMultiNoiseSampler();
            // Storage 的抽象方法是 getBiomeForNoiseGen(int,int,int)，正好对上
            // TheEndBiomeSource.getBiome(int,int,int,MultiNoiseSampler)
            this.biomeAccess = new BiomeAccess(
                    (x, y, z) -> biomeSource.getBiome(x, y, z, sampler), BiomeAccess.hashSeed(seed));
            this.legacyRandom = new LocalRandom(seed);
            this.legacyX = this.legacyRandom.nextLong() / 2L * 2L + 1L;
            this.legacyZ = this.legacyRandom.nextLong() / 2L * 2L + 1L;
        }
    }

    /**
     * 以 (centerChunkX, centerChunkZ) 为中心、半径 radiusChunks 区块的方形范围内，
     * 算出全部折跃门，并按到中心的距离**由近到远**排序（方便就近依次访问）。
     *
     * <p>这是纯计算、无副作用，可以安全地放在后台线程。
     */
    static List<Gateway> compute(long seed, SpiralScan.EndVersion version,
                                 int centerChunkX, int centerChunkZ, int radiusChunks) {
        ScanContext context = new ScanContext(seed);
        List<SpiralScan.EndVersion> versions;
        if (version == SpiralScan.EndVersion.BOTH) {
            versions = List.of(SpiralScan.EndVersion.V1_12_2, SpiralScan.EndVersion.V1_21_11);
        } else {
            versions = List.of(version);
        }
        List<Gateway> result = new ArrayList<Gateway>();
        int minX = centerChunkX - radiusChunks;
        int maxX = centerChunkX + radiusChunks;
        int minZ = centerChunkZ - radiusChunks;
        int maxZ = centerChunkZ + radiusChunks;
        for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
            for (int chunkX = minX; chunkX <= maxX; chunkX++) {
                for (SpiralScan.EndVersion v : versions) {
                    Gateway candidate = candidate(seed, chunkX, chunkZ, v, context);
                    if (candidate == null) {
                        continue;
                    }
                    Gateway placed = place(candidate, v, context);
                    if (placed != null) {
                        result.add(placed);
                    }
                }
            }
        }
        final int cx = centerChunkX;
        final int cz = centerChunkZ;
        result.sort(Comparator.comparingLong(g -> {
            long dx = (long) (g.x >> 4) - cx;
            long dz = (long) (g.z >> 4) - cz;
            return dx * dx + dz * dz;
        }));
        return result;
    }

    /**
     * 单区块的候选判定 —— 两个版本的原版投放规则。
     *
     * <p>1.12.2：用一个奇数种子对 (区块坐标) 做线性组合再与种子异或，塞进 LocalRandom，
     * 命中 {@code nextInt(700) == 0} 才算候选。
     * 1.21.11：走区块装饰器种子（population seed → decorator seed），
     * 命中 {@code nextFloat() < 1/700} 才算候选。
     */
    private static Gateway candidate(long seed, int chunkX, int chunkZ,
                                     SpiralScan.EndVersion version, ScanContext context) {
        if (version == SpiralScan.EndVersion.V1_12_2) {
            context.legacyRandom.setSeed((long) chunkX * context.legacyX
                    + (long) chunkZ * context.legacyZ ^ seed);
            if (context.legacyRandom.nextInt(700) != 0) {
                return null;
            }
            return new Gateway(
                    (chunkX << 4) + context.legacyRandom.nextInt(16),
                    0,
                    (chunkZ << 4) + context.legacyRandom.nextInt(16),
                    version);
        }
        int blockX = chunkX << 4;
        int blockZ = chunkZ << 4;
        long populationSeed = context.modernRandom.setPopulationSeed(seed, blockX, blockZ);
        context.modernRandom.setDecoratorSeed(populationSeed, 0, 4);
        if (context.modernRandom.nextFloat() >= 1F / 700F) {
            return null;
        }
        return new Gateway(
                blockX + context.modernRandom.nextInt(16),
                0,
                blockZ + context.modernRandom.nextInt(16),
                version);
    }

    /**
     * 原版还会要求候选点**有地面**且在 {@code end_highlands} 生物群系里，否则不生成。
     * 少了这一步会算出一堆悬在虚空里的假折跃门。
     *
     * @return 通过过滤时返回**带正确 Y** 的折跃门，否则返回 {@code null}
     */
    private static Gateway place(Gateway candidate, SpiralScan.EndVersion version, ScanContext context) {
        int topY = context.generator.getHeight(candidate.x, candidate.z,
                Heightmap.Type.MOTION_BLOCKING, context.heightLimit, context.noiseConfig);
        if (topY <= context.heightLimit.getBottomY()) {
            return null;
        }
        int y = topY + (version == SpiralScan.EndVersion.V1_12_2
                ? context.legacyRandom.nextInt(7) + 3
                : context.modernRandom.nextBetween(3, 9));
        if (!context.biomeAccess.getBiome(new BlockPos(candidate.x, y, candidate.z))
                .matchesKey(BiomeKeys.END_HIGHLANDS)) {
            return null;
        }
        return new Gateway(candidate.x, y, candidate.z, version);
    }
}
