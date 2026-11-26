// F:\TCPHack\src\main\java\team\tcp\mod\gui\mainmenu\MainMenuScreen.java
package team.tcp.mod.gui.mainmenu;

import team.tcp.tcp;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.core.impl.FontManager;
import java.awt.Color;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public class MainMenuScreen extends Screen {
    private static final float BUTTON_WIDTH = 150.0f;
    private static final float BUTTON_HEIGHT = 20.0f;
    private static final float BUTTON_SPACING = 5.0f;
    private static final float BUTTON_RADIUS = 3.0f;
    private static final float BUTTON_HOVER_SCALE_MAX = 1.05f;
    private static final float BUTTON_HOVER_SCALE_MIN = 1.0f;
    private static final float BUTTON_HOVER_ANIMATION_SPEED = 0.04f;
    private static final String NAMESPACE = "tcpclient";

    /**
     * 主菜单背景池。
     *
     * 资源路径必须全小写（Identifier 校验 [a-z0-9_.-/]），
     * 所以放进项目时都重命名成了 bg_N.扩展名。
     */
    private static final Identifier[] BACKGROUNDS = {
        Identifier.of(NAMESPACE, "textures/gui/backgrounds/bg_1.png"),
        Identifier.of(NAMESPACE, "textures/gui/backgrounds/bg_2.png"),
        Identifier.of(NAMESPACE, "textures/gui/backgrounds/bg_3.png"),
        Identifier.of(NAMESPACE, "textures/gui/backgrounds/bg_4.png"),
        Identifier.of(NAMESPACE, "textures/gui/backgrounds/bg_5.png"),
        Identifier.of(NAMESPACE, "textures/gui/backgrounds/bg_6.png")
    };
    /** 背景图尺寸缓存，键是 Identifier，值是 {宽, 高} */
    private static final Map<Identifier, int[]> BACKGROUND_SIZES = new ConcurrentHashMap<>();
    private static final Random BACKGROUND_RANDOM = new Random();

    /** 本次打开主菜单随机选中的那张。字段初始化在构造前执行，每次 new 都会重摇一次 */
    private final Identifier backgroundTexture = BACKGROUNDS[BACKGROUND_RANDOM.nextInt(BACKGROUNDS.length)];
    private final List<MenuButton> buttons = new ArrayList<MenuButton>();
    private final Color buttonNormalColor = new Color(40, 40, 40, 120);
    private final Color buttonHoveredColor = new Color(40, 60, 60, 180);
    private final Color titleColor = new Color(255, 255, 255, 255);

    public MainMenuScreen() {
        super((Text)Text.translatable((String)"menu.singleplayer"));
        this.initializeButtons();
    }

    private void initializeButtons() {
        this.buttons.add(new MenuButton("Singleplayer", () -> this.client.setScreen((Screen)new SelectWorldScreen((Screen)this))));
        this.buttons.add(new MenuButton("Multiplayer", () -> this.client.setScreen((Screen)new MultiplayerScreen((Screen)this))));
        this.buttons.add(new MenuButton("Options", () -> this.client.setScreen((Screen)new OptionsScreen((Screen)this, this.client.options))));
        this.buttons.add(new MenuButton("Quit Game", () -> this.client.stop()));
    }

    @Override
    protected void init() {
        super.init();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackgroundWithParallax(context, mouseX, mouseY);
        float centerX = (float)this.width / 2.0f;
        float centerY = (float)this.height / 2.0f;
        float totalHeight = (float)this.buttons.size() * 20.0f + (float)(this.buttons.size() - 1) * 5.0f;
        float startY = centerY - totalHeight / 2.0f;
        this.renderPersonalizedTitle(context, centerX, startY);
        for (int i = 0; i < this.buttons.size(); ++i) {
            float buttonX = centerX - 75.0f;
            float buttonY = startY + (float)i * 25.0f;
            this.buttons.get(i).render(context, buttonX, buttonY, mouseX, mouseY);
        }
        this.renderVersionInfo(context);
    }

    private void renderVersionInfo(DrawContext context) {
        int leftMargin = 5;
        int bottomMargin = 5;
        String addonName = tcp.NAME;
        String versionText = "Version " + tcp.VERSION;
        int lineHeight = 12;
        int totalHeight = lineHeight * 2;
        int yPos = this.height - bottomMargin - totalHeight;
        this.drawGradientText(context, addonName, leftMargin, yPos, new int[]{-9728257, -7114533, -4565549});
        FontManager.ui.drawString(context.getMatrices(), versionText, (float)leftMargin, (float)(yPos + lineHeight), 0.66f, 0.66f, 0.66f, 1.0f, false);
    }

    private void drawGradientText(DrawContext context, String text, int x, int y, int[] colors) {
        float currentX = x;
        for (int i = 0; i < text.length(); ++i) {
            float progress = text.length() > 1 ? (float)i / (float)(text.length() - 1) : 0.0f;
            int colorIndex = (int)(progress * (float)(colors.length - 1));
            float blend = progress * (float)(colors.length - 1) - (float)colorIndex;
            int color1 = colors[Math.min(colorIndex, colors.length - 1)];
            int color2 = colors[Math.min(colorIndex + 1, colors.length - 1)];
            int color = this.blendColors(color1, color2, blend);
            String charStr = String.valueOf(text.charAt(i));
            FontManager.ui.drawString(context.getMatrices(), charStr, currentX, (float)y, (float)(color >> 16 & 0xFF) / 255.0f, (float)(color >> 8 & 0xFF) / 255.0f, (float)(color & 0xFF) / 255.0f, 1.0f, false);
            currentX += FontManager.ui.getWidth(charStr);
        }
    }

    private int blendColors(int color1, int color2, float ratio) {
        int r1 = color1 >> 16 & 0xFF;
        int g1 = color1 >> 8 & 0xFF;
        int b1 = color1 & 0xFF;
        int r2 = color2 >> 16 & 0xFF;
        int g2 = color2 >> 8 & 0xFF;
        int b2 = color2 & 0xFF;
        int r = (int)((float)r1 + (float)(r2 - r1) * ratio);
        int g = (int)((float)g1 + (float)(g2 - g1) * ratio);
        int b = (int)((float)b1 + (float)(b2 - b1) * ratio);
        return r << 16 | g << 8 | b;
    }

    private void renderPersonalizedTitle(DrawContext context, float centerX, float buttonsStartY) {
        String titleText;
        if (this.client != null && this.client.getSession() != null) {
            String playerName = this.client.getSession().getUsername();
            titleText = playerName != null && !playerName.isEmpty() ? "Hi, " + playerName : "Welcome Back";
        } else {
            titleText = "Welcome Back";
        }
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(centerX, 20.0f, 0.0f);
        matrices.scale(1.8f, 1.8f, 1.0f);
        Text title = Text.literal((String)titleText).styled(style -> style.withBold(true));
        float scaledTextWidth = (float)this.client.textRenderer.getWidth(title) * 1.8f;
        context.drawTextWithShadow(this.client.textRenderer, title, (int)(-scaledTextWidth / 3.6f), 0, this.titleColor.getRGB());
        matrices.pop();
    }

    private void renderBackgroundWithParallax(DrawContext context, int mouseX, int mouseY) {
        // 背景只是装饰，出问题就退到渐变底，绝不能让主菜单打不开
        try {
            drawCover(context, this.backgroundTexture, this.width, this.height);
        }
        catch (Throwable t) {
            this.renderFallbackBackground(context);
        }
    }

    /**
     * 把图片等比铺满屏幕（cover 模式）：不变形，多出来的部分居中裁掉。
     *
     * 以前是直接把整张图拉伸到 this.width x this.height，窗口一改比例人脸就被拉扁。
     * 这里先按「屏幕宽高比」在原图上取一块最大的居中区域，再把这块画满屏幕，
     * 于是任何窗口尺寸下比例都不变，这就是自适应。
     */
    private static void drawCover(DrawContext context, Identifier id, int screenW, int screenH) {
        if (screenW <= 0 || screenH <= 0) {
            return;
        }
        int[] size = sizeOf(id);
        if (size == null || size[0] <= 0 || size[1] <= 0) {
            // 拿不到真实尺寸就只能拉伸——总比什么都不显示强
            context.drawTexture(id, 0, 0, screenW, screenH, 0.0f, 0.0f, screenW, screenH, screenW, screenH);
            return;
        }
        int texW = size[0];
        int texH = size[1];
        float screenAspect = (float)screenW / (float)screenH;
        float texAspect = (float)texW / (float)texH;
        int regionW;
        int regionH;
        int u;
        int v;
        if (texAspect > screenAspect) {
            // 图比屏幕更宽：高度全用，左右各裁一部分
            regionH = texH;
            regionW = Math.max(1, Math.round((float)texH * screenAspect));
            u = (texW - regionW) / 2;
            v = 0;
        }
        else {
            // 图比屏幕更高：宽度全用，上下各裁一部分
            regionW = texW;
            regionH = Math.max(1, Math.round((float)texW / screenAspect));
            u = 0;
            v = (texH - regionH) / 2;
        }
        context.drawTexture(id, 0, 0, screenW, screenH, (float)u, (float)v, regionW, regionH, texW, texH);
    }

    /**
     * 取图片宽高，结果缓存。
     *
     * 只读文件头：ImageReader 的 getWidth/getHeight 不会解码像素。
     * bg_4.jpg 有 19MB，整张解码要几十 MB 内存，而这里只要两个数字。
     * 读不到（格式不识别 / 运行环境没有 ImageIO）返回 null，由调用方退化处理。
     */
    private static int[] sizeOf(Identifier id) {
        int[] cached = BACKGROUND_SIZES.get(id);
        if (cached != null) {
            return cached;
        }
        int[] size = readImageSize(id);
        if (size != null) {
            BACKGROUND_SIZES.put(id, size);
        }
        return size;
    }

    private static int[] readImageSize(Identifier id) {
        String path = "/assets/" + id.getNamespace() + "/" + id.getPath();
        try (InputStream in = MainMenuScreen.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            try (ImageInputStream iis = ImageIO.createImageInputStream(in)) {
                if (iis == null) {
                    return null;
                }
                Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
                if (!readers.hasNext()) {
                    return null;
                }
                ImageReader reader = readers.next();
                try {
                    reader.setInput(iis);
                    return new int[]{reader.getWidth(0), reader.getHeight(0)};
                }
                finally {
                    reader.dispose();
                }
            }
        }
        catch (Throwable t) {
            return null;
        }
    }

    private void renderFallbackBackground(DrawContext context) {
        for (int y = 0; y < this.height; ++y) {
            float progress = (float)y / (float)this.height;
            int color = this.interpolateColor(new Color(10, 10, 40), new Color(40, 10, 10), progress);
            context.fill(0, y, this.width, y + 1, color);
        }
    }

    private int interpolateColor(Color start, Color end, float progress) {
        int r = (int)((float)start.getRed() + (float)(end.getRed() - start.getRed()) * progress);
        int g = (int)((float)start.getGreen() + (float)(end.getGreen() - start.getGreen()) * progress);
        int b = (int)((float)start.getBlue() + (float)(end.getBlue() - start.getBlue()) * progress);
        return new Color(r, g, b).getRGB();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            float centerX = (float)this.width / 2.0f;
            float centerY = (float)this.height / 2.0f;
            float totalHeight = (float)this.buttons.size() * 20.0f + (float)(this.buttons.size() - 1) * 5.0f;
            float startY = centerY - totalHeight / 2.0f;
            for (int i = 0; i < this.buttons.size(); ++i) {
                float buttonX = centerX - 75.0f;
                float buttonY = startY + (float)i * 25.0f;
                if (!this.isMouseOver(buttonX, buttonY, 150.0, 20.0, mouseX, mouseY)) continue;
                this.buttons.get(i).onClick();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean isMouseOver(double x, double y, double width, double height, double mouseX, double mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private class MenuButton {
        private final String text;
        private final Runnable action;
        private float hoverAnimation = 1.0f;

        public MenuButton(String text, Runnable action) {
            this.text = text;
            this.action = action;
        }

        public void render(DrawContext context, float x, float y, int mouseX, int mouseY) {
            boolean hovered = MainMenuScreen.this.isMouseOver(x, y, 150.0, 20.0, mouseX, mouseY);
            this.hoverAnimation = hovered ? Math.min(1.05f, this.hoverAnimation + 0.04f) : Math.max(1.0f, this.hoverAnimation - 0.04f);
            MatrixStack matrices = context.getMatrices();
            matrices.push();
            float centerX = x + 75.0f;
            float centerY = y + 10.0f;
            matrices.translate(centerX, centerY, 0.0f);
            matrices.scale(this.hoverAnimation, this.hoverAnimation, 1.0f);
            matrices.translate(-centerX, -centerY, 0.0f);
            Color buttonColor = hovered ? MainMenuScreen.this.buttonHoveredColor : MainMenuScreen.this.buttonNormalColor;
            Render2DUtil.drawRoundedRect(matrices, x, y, 150.0f, 20.0f, 3.0f, buttonColor);
            FontManager.ui.drawCenteredString(matrices, this.text, x + 75.0f, y + 6.0f, Color.WHITE.getRGB());
            matrices.pop();
        }

        public void onClick() {
            this.action.run();
        }
    }
}
