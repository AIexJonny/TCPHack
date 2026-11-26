// F:/TCPHack/src/main/java/team/tcp/api/utils/render/ChamsModel.java（路径含 utils，写成反斜杠会被 javac 当成 Unicode 转义，故用正斜杠）
package team.tcp.api.utils.render;

import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.Color;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;

/**
 * 模型上色的几何采集器。
 *
 * <p>用法：把 {@link #provider()} 传给 {@code EntityRenderDispatcher.render}，
 * 原版实体渲染器就会把模型三角面喂进这里；同一帧内多个实体可以连续采集，
 * 全部采完再用 {@link #end} 一把提交 —— 一帧只有 2~3 次 draw call。
 *
 * <p>设计要点：
 * <ul>
 *   <li>同一实体第一次取 buffer 的才是本体模型，后续的（盔甲、手持、火焰）一律丢弃，
 *       所以不需要额外拦截 FeatureRenderer。</li>
 *   <li>顶点坐标就是原版渲染器算好的相机相对坐标，这里不做任何矩阵运算。</li>
 * </ul>
 */
public final class ChamsModel
implements VertexConsumer {
    /** 单帧四边形上限，防御异常模型把内存吃空（正常一帧几百个，8192 足够） */
    private static final int MAX_QUADS = 8192;
    private static final int MAX_VERTS = MAX_QUADS * 4;
    /** 每个顶点在填充/描边缓冲里的 float 数：x y z r g b a */
    private static final int STRIDE = 7;
    private static final ChamsModel INSTANCE = new ChamsModel();
    private static final VertexConsumer DISCARD = new Discard();
    /** 只给第一个取 buffer 的图层返回采集器，其余全部丢弃 */
    private static final VertexConsumerProvider PROVIDER = new VertexConsumerProvider(){
        @Override
        public VertexConsumer getBuffer(RenderLayer layer) {
            return INSTANCE.layerCalls++ == 0 ? INSTANCE : DISCARD;
        }
    };

    /** 当前面片的四个顶点，收满四个就 flush 一次 */
    private final float[] quadPos = new float[12];
    private int quadSize;
    private int quadCount;
    /** 本实体第几次取 buffer */
    private int layerCalls;

    private final float[] fillData = new float[MAX_VERTS * STRIDE];
    private int fillSize;
    private final float[] lineData = new float[MAX_VERTS * 2 * STRIDE];
    private int lineSize;
    /** 流光：x y z strength */
    private final float[] shineData = new float[MAX_VERTS * 4];
    private int shineSize;

    private boolean fillOn;
    private boolean lineOn;
    private float fillR;
    private float fillG;
    private float fillB;
    private float fillA;
    private float lineR;
    private float lineG;
    private float lineB;
    private float lineA;

    private boolean shineOn;
    private float shineSpeed;
    private float shineTime;
    private float cameraY;

    private ChamsModel() {
    }

    public static ChamsModel instance() {
        return INSTANCE;
    }

    public static VertexConsumerProvider provider() {
        return PROVIDER;
    }

    /** 已采集的四边形总数（调用方用它判断「某个实体到底采到没有」） */
    public static int quadCount() {
        return INSTANCE.quadCount;
    }

    /** 开帧：清空上一帧的数据。cameraY 为相机世界高度（流光按世界高度取相位用）。 */
    public static void beginFrame(float cameraY, boolean shineOn, float shineSpeed) {
        ChamsModel m = INSTANCE;
        m.quadSize = 0;
        m.quadCount = 0;
        m.fillSize = 0;
        m.lineSize = 0;
        m.shineSize = 0;
        m.layerCalls = 0;
        m.shineOn = shineOn;
        m.shineSpeed = Math.max(0.0f, shineSpeed);
        m.cameraY = cameraY;
        // 用毫秒做相位，避免长时间运行后 float 精度被吃掉
        m.shineTime = (float)(System.currentTimeMillis() % 3600000L) / 1000.0f;
    }

    /** 关帧：立刻绘制并清空；shineColor 为 null 时不画流光 */
    public static void end(float lineWidth, Color shineColor, boolean throughWall) {
        ChamsModel m = INSTANCE;
        try {
            m.draw(lineWidth, shineColor, throughWall);
        }
        finally {
            m.fillSize = 0;
            m.lineSize = 0;
            m.shineSize = 0;
            m.quadSize = 0;
            m.quadCount = 0;
            m.layerCalls = 0;
        }
    }

    /** 单个实体的配色与透明度；同时重置本实体的图层计数 */
    public static void style(boolean fill, boolean line, Color fillColor, Color lineColor, float alpha) {
        ChamsModel m = INSTANCE;
        float a = Math.max(0.0f, Math.min(1.0f, alpha));
        m.layerCalls = 0;
        m.quadSize = 0;
        m.fillOn = fill;
        m.lineOn = line;
        m.fillR = (float)fillColor.getRed() / 255.0f;
        m.fillG = (float)fillColor.getGreen() / 255.0f;
        m.fillB = (float)fillColor.getBlue() / 255.0f;
        m.fillA = (float)fillColor.getAlpha() / 255.0f * a;
        m.lineR = (float)lineColor.getRed() / 255.0f;
        m.lineG = (float)lineColor.getGreen() / 255.0f;
        m.lineB = (float)lineColor.getBlue() / 255.0f;
        m.lineA = (float)lineColor.getAlpha() / 255.0f * a;
    }

    // ---------------------------------------------------------------- 绘制

    private void draw(float lineWidth, Color shineColor, boolean throughWall) {
        if (this.fillSize == 0 && this.lineSize == 0) {
            return;
        }
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        if (throughWall) {
            RenderSystem.disableDepthTest();
        }
        try {
            this.drawFill();
            this.drawLine(lineWidth);
            this.drawShine(shineColor);
        }
        finally {
            if (throughWall) {
                RenderSystem.enableDepthTest();
            }
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.lineWidth(1.0f);
        }
    }

    private void drawFill() {
        if (this.fillSize == 0) {
            return;
        }
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        this.emit(buffer, this.fillData, this.fillSize);
        BufferRenderer.drawWithGlobalProgram(buffer.end());
    }

    private void drawLine(float lineWidth) {
        if (this.lineSize == 0) {
            return;
        }
        RenderSystem.lineWidth(Math.max(0.5f, lineWidth));
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
        this.emit(buffer, this.lineData, this.lineSize);
        BufferRenderer.drawWithGlobalProgram(buffer.end());
    }

    private void drawShine(Color color) {
        if (!this.shineOn || color == null || this.shineSize == 0) {
            return;
        }
        float r = (float)color.getRed() / 255.0f;
        float g = (float)color.getGreen() / 255.0f;
        float b = (float)color.getBlue() / 255.0f;
        float baseAlpha = (float)color.getAlpha() / 255.0f;
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int i = 0; i + 3 < this.shineSize; i += 4) {
            buffer.vertex(this.shineData[i], this.shineData[i + 1], this.shineData[i + 2]).color(r, g, b, this.shineData[i + 3] * baseAlpha);
        }
        BufferRenderer.drawWithGlobalProgram(buffer.end());
    }

    private void emit(BufferBuilder buffer, float[] data, int size) {
        for (int i = 0; i + STRIDE - 1 < size; i += STRIDE) {
            buffer.vertex(data[i], data[i + 1], data[i + 2]).color(data[i + 3], data[i + 4], data[i + 5], data[i + 6]);
        }
    }

    // ---------------------------------------------------------------- 采集

    @Override
    public VertexConsumer vertex(float x, float y, float z) {
        int i = this.quadSize * 3;
        this.quadPos[i] = x;
        this.quadPos[i + 1] = y;
        this.quadPos[i + 2] = z;
        if (++this.quadSize >= 4) {
            this.quadSize = 0;
            if (this.quadCount < MAX_QUADS) {
                ++this.quadCount;
                this.flushFill();
                this.flushLine();
                this.flushShine();
            }
        }
        return this;
    }

    private void flushFill() {
        if (!this.fillOn) {
            return;
        }
        for (int v = 0; v < 4; ++v) {
            int o = this.fillSize;
            if (o + STRIDE > this.fillData.length) {
                return;
            }
            int i = v * 3;
            this.fillData[o] = this.quadPos[i];
            this.fillData[o + 1] = this.quadPos[i + 1];
            this.fillData[o + 2] = this.quadPos[i + 2];
            this.fillData[o + 3] = this.fillR;
            this.fillData[o + 4] = this.fillG;
            this.fillData[o + 5] = this.fillB;
            this.fillData[o + 6] = this.fillA;
            this.fillSize = o + STRIDE;
        }
    }

    /** 四条边各拆成一条线段（DEBUG_LINES 每两个顶点一段） */
    private void flushLine() {
        if (!this.lineOn) {
            return;
        }
        for (int e = 0; e < 4; ++e) {
            int a = e * 3;
            int b = ((e + 1) & 3) * 3;
            if (!this.appendLineVertex(this.quadPos[a], this.quadPos[a + 1], this.quadPos[a + 2])) {
                return;
            }
            if (!this.appendLineVertex(this.quadPos[b], this.quadPos[b + 1], this.quadPos[b + 2])) {
                return;
            }
        }
    }

    private boolean appendLineVertex(float x, float y, float z) {
        int o = this.lineSize;
        if (o + STRIDE > this.lineData.length) {
            return false;
        }
        this.lineData[o] = x;
        this.lineData[o + 1] = y;
        this.lineData[o + 2] = z;
        this.lineData[o + 3] = this.lineR;
        this.lineData[o + 4] = this.lineG;
        this.lineData[o + 5] = this.lineB;
        this.lineData[o + 6] = this.lineA;
        this.lineSize = o + STRIDE;
        return true;
    }

    /** 流光：按顶点世界高度做一条上下扫动的亮带，不依赖外部贴图 */
    private void flushShine() {
        if (!this.shineOn) {
            return;
        }
        for (int v = 0; v < 4; ++v) {
            int o = this.shineSize;
            if (o + 4 > this.shineData.length) {
                return;
            }
            int i = v * 3;
            this.shineData[o] = this.quadPos[i];
            this.shineData[o + 1] = this.quadPos[i + 1];
            this.shineData[o + 2] = this.quadPos[i + 2];
            float worldY = this.quadPos[i + 1] + this.cameraY;
            float t = worldY * 4.0f - this.shineTime * this.shineSpeed * 3.0f;
            float band = 0.5f + 0.5f * (float)Math.sin(t);
            this.shineData[o + 3] = band * band * 0.85f;
            this.shineSize = o + 4;
        }
    }

    // ------------------------------------------------- 用不到的顶点属性

    @Override
    public VertexConsumer color(int red, int green, int blue, int alpha) {
        return this;
    }

    @Override
    public VertexConsumer color(int argb) {
        return this;
    }

    @Override
    public VertexConsumer texture(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer overlay(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer overlay(int uv) {
        return this;
    }

    @Override
    public VertexConsumer light(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer light(int uv) {
        return this;
    }

    @Override
    public VertexConsumer normal(float x, float y, float z) {
        return this;
    }

    /** 本体模型之后的所有图层（盔甲、手持、火焰）直接丢弃 */
    static final class Discard
    implements VertexConsumer {
        Discard() {
        }

        @Override
        public VertexConsumer vertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer color(int argb) {
            return this;
        }

        @Override
        public VertexConsumer texture(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlay(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer overlay(int uv) {
            return this;
        }

        @Override
        public VertexConsumer light(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer light(int uv) {
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }
    }
}
