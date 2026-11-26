// 主菜单三套布局的离线预览生成器（不属于模组，仅用于设计对比）
// 与游戏一致：逻辑分辨率 960x540 + 8px 字体绘制，再整体放大 2 倍到 1920x1080。
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class MenuPreview {
    static final int LW = 960, LH = 540;
    static final int SCALE = 2;
    static final int OW = LW * SCALE, OH = LH * SCALE;
    static final float FONT_H = 8f;
    static final String BG = "F:\\TCPHack\\src\\main\\resources\\assets\\tcpclient\\textures\\gui\\backgrounds\\bg_3.png";
    static final String OUT = "F:\\TCPHack\\backup\\preview\\";

    static final Color CARD_BG = new Color(12, 12, 16, 122);
    static final Color ITEM_BG = new Color(255, 255, 255, 24);
    static final Color ITEM_BG_HOVER = new Color(255, 255, 255, 58);
    static final Color SWITCH_BG = new Color(12, 12, 16, 0);
    static final Color SWITCH_BG_HOVER = new Color(12, 12, 16, 150);
    static final Color TEXT_NORMAL = new Color(232, 232, 236);
    static final Color TEXT_DIM = new Color(158, 158, 166);
    /** 预览底图固定用 bg_3，所以强调色也用 bg_3 那套（跟随背景模式）。 */
    static final Color ACCENT = new Color(0x2E9FD4);
    static final Color WHITE = new Color(255, 255, 255);

    static final String[] LABELS = {"单人游戏", "多人游戏", "设置", "退出"};
    static final String[][] SERVERS = {
        {"Hypixel", "mc.hypixel.net"}, {"2b2t", "2b2t.org"},
        {"MCBBS 生存服", "mc.mcbbs.net"}, {"PvP 竞技场", "pvp.example.com"}
    };
    static final long[] PINGS = {42, 156, 68, 310};

    public static void main(String[] a) throws Exception {
        new File(OUT).mkdirs();
        BufferedImage bg = ImageIO.read(new File(BG));
        draw("layout-1-bottom-bar.png", bg, 0, false);
        draw("layout-2-top-left.png", bg, 1, true);   // 演示「布局」按钮悬停展开的样子
        draw("layout-3-center.png", bg, 2, false);
        drawAppearance();
        System.out.println("OK");
    }

    static void draw(String name, BufferedImage bg, int mode, boolean switchExpanded) throws Exception {
        BufferedImage img = new BufferedImage(OW, OH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        cover(g, bg);
        g.scale(SCALE, SCALE);
        scrim(g);
        if (mode == 0) bottomBar(g);
        else if (mode == 1) topLeft(g);
        else center(g);
        if (mode != 2) serverPanel(g);
        layoutSwitch(g, switchExpanded);
        versionInfo(g);
        g.dispose();
        ImageIO.write(img, "png", new File(OUT + name));
        System.out.println("wrote " + name);
    }

    static void text(Graphics2D g, String s, float x, float topY, float scale, Color c) {
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, Math.max(11, Math.round(FONT_H * scale))));
        g.setColor(c);
        g.drawString(s, x, topY + g.getFontMetrics().getAscent());
    }

    static void textBold(Graphics2D g, String s, float x, float topY, float scale, Color c) {
        g.setFont(new Font("Microsoft YaHei", Font.BOLD, Math.max(11, Math.round(FONT_H * scale))));
        g.setColor(c);
        g.drawString(s, x, topY + g.getFontMetrics().getAscent());
    }

    static void textCentered(Graphics2D g, String s, float cx, float topY, float scale, Color c) {
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, Math.max(11, Math.round(FONT_H * scale))));
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, cx - fm.stringWidth(s) / 2f, topY + fm.getAscent());
    }

    static float textW(Graphics2D g, String s, float scale) {
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, Math.max(11, Math.round(FONT_H * scale))));
        return g.getFontMetrics().stringWidth(s);
    }

    static void cover(Graphics2D g, BufferedImage bg) {
        double sa = (double) LW / LH, ta = (double) bg.getWidth() / bg.getHeight();
        int rw, rh, u, v;
        if (ta > sa) { rh = bg.getHeight(); rw = (int) Math.round(bg.getHeight() * sa); u = (bg.getWidth() - rw) / 2; v = 0; }
        else { rw = bg.getWidth(); rh = (int) Math.round(bg.getWidth() / sa); u = 0; v = (bg.getHeight() - rh) / 2; }
        g.drawImage(bg, 0, 0, OW, OH, u, v, u + rw, v + rh, null);
    }

    // 窄而深的暗角：只压 1/5 高度，透明度集中在这条窄带上
    static void scrim(Graphics2D g) {
        int topH = LH / 5;
        for (int i = 0; i < topH; i++) {
            g.setColor(new Color(0, 0, 0, (int) (120.0 * (1.0 - (double) i / topH))));
            g.fillRect(0, i, LW, 1);
        }
        int botH = LH / 5;
        for (int i = 0; i < botH; i++) {
            g.setColor(new Color(0, 0, 0, (int) (210.0 * ((double) i / botH))));
            g.fillRect(0, LH - botH + i, LW, 1);
        }
    }

    static void header(Graphics2D g, float x, float y) {
        textBold(g, "Hi, Steve", x, y, 1.6f, WHITE);
        text(g, "TCP Client  ·  v1.0", x, y + FONT_H * 1.6f + 3, 1.0f, new Color(0xFF2626));   // 固定主题色，不跟背景联动
    }

    // 底部导航：无衬底方框，只有文字 + 悬停下划线
    static void bottomBar(Graphics2D g) {
        float iw = 140, ih = 34, gap = 20, margin = 30;
        int n = 4;
        float barW = n * iw + (n - 1) * gap;
        float barX = (LW - barW) / 2, barY = LH - margin - ih;
        for (int i = 0; i < n; i++) {
            float x = barX + i * (iw + gap);
            boolean hov = (i == 1);
            String label = LABELS[i];
            float tw = textW(g, label, 1.4f);
            float tx = x + (iw - tw) / 2, ty = barY + (ih - FONT_H * 1.4f) / 2;
            text(g, label, tx, ty, 1.4f, hov ? WHITE : TEXT_NORMAL);
            if (hov) {
                g.setColor(ACCENT);
                float lw = iw - 44;   // 固定长度，四项一样长
                g.fill(new RoundRectangle2D.Float(x + (iw - lw) / 2, ty + FONT_H * 1.4f + 2, lw, 2, 1, 1));
            }
        }
        header(g, 28, 22);
    }

    static void topLeft(Graphics2D g) {
        float iw = 200, ih = 38, gap = 7, x = 28, y = 118;
        header(g, x, y - 56);
        for (int i = 0; i < 4; i++) {
            float yy = y + i * (ih + gap);
            boolean hov = (i == 1);
            g.setColor(hov ? ITEM_BG_HOVER : ITEM_BG);
            g.fill(new RoundRectangle2D.Float(x, yy, iw, ih, 9, 9));
            if (hov) {
                g.setColor(ACCENT);
                g.fill(new RoundRectangle2D.Float(x + 8, yy + 7, 4, ih - 14, 2, 2));
            }
            text(g, LABELS[i], x + 26, yy + (ih - FONT_H * 1.35f) / 2, 1.35f, hov ? WHITE : TEXT_NORMAL);
        }
    }

    static void center(Graphics2D g) {
        float bw = 200, bh = 30, spacing = 38;
        float total = 4 * bh + 3 * (spacing - bh);
        float startY = LH / 2f - total / 2;
        textBold(g, "Hi, Steve", LW / 2f - 42, 24, 2.2f, WHITE);
        for (int i = 0; i < 4; i++) {
            float x = LW / 2f - bw / 2, y = startY + i * spacing;
            boolean hov = (i == 1);
            g.setColor(hov ? new Color(40, 60, 60, 200) : new Color(18, 18, 22, 150));
            g.fill(new RoundRectangle2D.Float(x, y, bw, bh, 8, 8));
            g.setColor(new Color(255, 255, 255, 26));
            g.draw(new RoundRectangle2D.Float(x, y, bw, bh, 8, 8));
            textCentered(g, LABELS[i], x + bw / 2, y + (bh - FONT_H * 1.25f) / 2, 1.25f, WHITE);
        }
    }

    // 右上小卡片：5 行，196 宽
    static void serverPanel(Graphics2D g) {
        float pw = 212, rm = 16, top = 30, hh = 22, rh = 26;
        int rows = SERVERS.length;
        float ph = hh + rows * rh + 10;
        float x = LW - pw - rm, y = top;
        g.setColor(CARD_BG);
        g.fill(new RoundRectangle2D.Float(x, y, pw, ph, 10, 10));
        text(g, "最近服务器", x + 11, y + 7, 1.0f, new Color(158, 158, 166, 210));
        for (int i = 0; i < rows; i++) {
            float ry = y + hh + i * rh;
            // 两行：名字 + 地址
            text(g, SERVERS[i][0], x + 11, ry + 1, 1.05f, new Color(232, 232, 238, 240));
            text(g, SERVERS[i][1], x + 11, ry + 13, 0.85f, new Color(158, 158, 166, 200));
            ping(g, x + pw - 30, ry + 6, PINGS[i]);
        }
    }

    static void ping(Graphics2D g, float x, float y, long ping) {
        Color c = ping < 0 ? TEXT_DIM : ping < 80 ? new Color(85, 200, 110) : ping < 200 ? new Color(230, 190, 70) : new Color(225, 85, 85);
        int filled = ping < 0 ? 0 : ping < 80 ? 5 : ping < 200 ? 3 : 1;
        for (int i = 0; i < 5; i++) {
            float bh = 3 + i * 1.9f;
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), i < filled ? 240 : 55));
            g.fillRect((int) (x + i * 3), (int) (y + 11 - bh), 2, (int) bh);
        }
    }

    // 默认只显示「布局」两字，悬停才展开
    static void layoutSwitch(Graphics2D g, boolean expanded) {
        float sw = 96, sh = 18;
        float x = LW - sw - 12, y = LH - sh - 10;
        g.setColor(expanded ? SWITCH_BG_HOVER : SWITCH_BG);
        g.fill(new RoundRectangle2D.Float(x, y, sw, sh, 6, 6));
        String label = expanded ? "布局：底部导航" : "布局";
        Color c = expanded ? new Color(238, 238, 244, 255) : new Color(200, 200, 208, 72);
        textCentered(g, label, x + sw / 2, y + (sh - FONT_H * 0.9f) / 2, 0.9f, c);
    }

    static void versionInfo(Graphics2D g) {
        text(g, "TCP Client", 6, LH - 30, 1.0f, new Color(0x6B, 0x9A, 0xFF));
        text(g, "Version 1.0", 6, LH - 18, 1.0f, new Color(168, 168, 168));
    }
    // ================= 外观界面（相册 + 布局）=================
    static void drawAppearance() throws Exception {
        BufferedImage img = new BufferedImage(OW, OH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        // 背景底：当前选中的缩略图铺满 + 重黑覆盖
        BufferedImage thumb3 = ImageIO.read(new File("F:\\TCPHack\\src\\main\\resources\\assets\\tcpclient\\textures\\gui\\backgrounds\\thumbs\\thumb_3.png"));
        double sa = (double) LW / LH, ta = (double) thumb3.getWidth() / thumb3.getHeight();
        int w, h;
        if (ta > sa) { h = LH; w = (int) Math.round(LH * ta); } else { w = LW; h = (int) Math.round(LW / ta); }
        g.drawImage(thumb3, (LW - w) / 2, (LH - h) / 2, w, h, null);

        g.scale(SCALE, SCALE);
        g.setColor(new Color(8, 8, 12, 216));
        g.fillRect(0, 0, LW, LH);

        float px = 40, py = 16, pw = 880, ph = 508;
        g.setColor(new Color(12, 12, 17, 214));
        g.fill(new RoundRectangle2D.Float(px, py, pw, ph, 18, 18));
        g.setColor(new Color(255, 255, 255, 30));
        g.draw(new RoundRectangle2D.Float(px, py, pw, ph, 18, 18));

        textBold(g, "外观设置", px + 28, py + 22, 2.0f, WHITE);
        text(g, "背景与布局", px + 28, py + 46, 0.95f, TEXT_DIM);

        float cs = 28, cx = px + pw - cs - 22, cy = py + 18;
        g.setColor(new Color(255, 255, 255, 18));
        g.fill(new RoundRectangle2D.Float(cx, cy, cs, cs, 8, 8));
        textCentered(g, "×", cx + cs / 2, cy + (cs - FONT_H * 1.5f) / 2, 1.5f, TEXT_NORMAL);

        text(g, "背景", 68, py + 72, 1.0f, TEXT_DIM);
        BufferedImage[] thumbs = new BufferedImage[5];
        for (int i = 0; i < 5; i++) {
            thumbs[i] = ImageIO.read(new File("F:\\TCPHack\\src\\main\\resources\\assets\\tcpclient\\textures\\gui\\backgrounds\\thumbs\\thumb_" + (i + 1) + ".png"));
        }
        float cw = 228, ch = 128, gx = 12, gy = 10, x0 = 68, y0 = 104;
        int selected = 1, hovered = 4;
        for (int i = 0; i < 6; i++) {
            float x = x0 + (i % 3) * (cw + gx), y = y0 + (i / 3) * (ch + gy);
            if (i < 5) {
                g.drawImage(thumbs[i], (int) x, (int) y, (int) cw, (int) ch, null);
                int veil = (i == selected) ? 0 : (i == hovered ? 22 : 58);
                if (veil > 0) { g.setColor(new Color(6, 6, 10, veil)); g.fill(new RoundRectangle2D.Float(x, y, cw, ch, 13, 13)); }
            } else {
                g.setColor(new Color(255, 255, 255, 22));
                g.fill(new RoundRectangle2D.Float(x, y, cw, ch, 13, 13));
                textCentered(g, "随机", x + cw / 2, y + ch / 2 - 16, 1.8f, WHITE);
                textCentered(g, "每次打开换一张", x + cw / 2, y + ch / 2 + 8, 0.9f, TEXT_DIM);
            }
            if (i == selected) {
                g.setColor(new Color(255, 255, 255, 235));
                g.setStroke(new BasicStroke(2f));
                g.draw(new RoundRectangle2D.Float(x - 2, y - 2, cw + 4, ch + 4, 15, 15));
                g.setColor(WHITE);
                g.fillOval((int) (x + cw - 21), (int) (y + 9), 12, 12);
                g.setColor(new Color(20, 20, 26));
                g.fillOval((int) (x + cw - 18), (int) (y + 12), 6, 6);
            } else if (i == hovered) {
                g.setColor(new Color(255, 255, 255, 120));
                g.setStroke(new BasicStroke(2f));
                g.draw(new RoundRectangle2D.Float(x - 2, y - 2, cw + 4, ch + 4, 15, 15));
            }
        }

        text(g, "布局", 68, 384, 1.0f, TEXT_DIM);
        String[] names = {"底部导航", "左上竖排", "居中经典"};
        int selLayout = 0;
        for (int i = 0; i < 3; i++) {
            float x = 68 + i * (240 + 12), y = 410;
            g.setColor(i == selLayout ? new Color(255, 255, 255, 40) : new Color(255, 255, 255, 22));
            g.fill(new RoundRectangle2D.Float(x, y, 240, 62, 10, 10));
            if (i == selLayout) {
                g.setColor(new Color(255, 255, 255, 210));
                g.setStroke(new BasicStroke(2f));
                g.draw(new RoundRectangle2D.Float(x, y, 240, 62, 10, 10));
            }
            float sx = x + 14, sy = y + 9, sw = 100, sh = 44;
            g.setColor(new Color(8, 8, 12, 170));
            g.fill(new RoundRectangle2D.Float(sx, sy, sw, sh, 5, 5));
            g.setColor(new Color(255, 255, 255, 26));
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Float(sx, sy, sw, sh, 5, 5));
            g.setColor(new Color(255, 255, 255, i == selLayout ? 215 : 120));
            for (int k = 0; k < 4; k++) {
                if (i == 0) g.fill(new RoundRectangle2D.Float(sx + 8 + k * 22, sy + sh - 12, 17, 6, 2, 2));
                else if (i == 1) g.fill(new RoundRectangle2D.Float(sx + 7, sy + 6 + k * 8.5f, 36, 5, 2, 2));
                else g.fill(new RoundRectangle2D.Float(sx + (sw - 44) / 2, sy + sh / 2 - 17 + k * 9, 44, 5, 2, 2));
            }
            text(g, names[i], x + 128, y + (62 - Math.max(11, FONT_H * 1.15f)) / 2, 1.15f, i == selLayout ? WHITE : TEXT_NORMAL);
        }

        // 强调色一行：左边「自动」胶囊 + 一排色块
        float ay = 484, sw = 26, sgap = 8, autoW = 52, ax0 = 132;
        text(g, "强调色", 68, ay + 6, 1.0f, TEXT_DIM);
        Color autoFill = new Color(0x3E8FD8);   // 相册里选中的是 bg_2，自动色就是 bg_2 那套
        g.setColor(new Color(autoFill.getRed(), autoFill.getGreen(), autoFill.getBlue(), 215));
        g.fill(new RoundRectangle2D.Float(ax0, ay, autoW, sw, 8, 8));
        g.setColor(new Color(255, 255, 255, 235));
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Float(ax0 - 2, ay - 2, autoW + 4, sw + 4, 9, 9));
        textCentered(g, "自动", ax0 + autoW / 2, ay + (sw - FONT_H) / 2, 1.0f, new Color(18, 18, 24));
        int[] presets = {0xFF3B5C, 0xFF7A45, 0xFFC44D, 0x6FD45A, 0x3E8FD8, 0x2E9FD4, 0x8C7BFF, 0xFF5C86};
        float sx2 = ax0 + autoW + sgap * 1.5f;
        for (int c : presets) {
            g.setColor(new Color((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, 210));
            g.fill(new RoundRectangle2D.Float(sx2, ay, sw, sw, 8, 8));
            sx2 += sw + sgap;
        }
        // 右上角「最近服务器」开关
        float tx = 500, tw2 = 138;
        g.setColor(new Color(255, 255, 255, 42));
        g.fill(new RoundRectangle2D.Float(tx, ay, tw2, sw, 8, 8));
        g.setColor(new Color(255, 255, 255, 235));
        g.fill(new RoundRectangle2D.Float(tx + 8, ay + (sw - 12) / 2, 12, 12, 3, 3));
        g.setColor(new Color(20, 20, 26));
        g.fill(new RoundRectangle2D.Float(tx + 11, ay + (sw - 12) / 2 + 3, 6, 6, 1.5f, 1.5f));
        text(g, "最近服务器", tx + 28, ay + (sw - FONT_H) / 2, 1.0f, WHITE);

        // 完成按钮挪到标题栏右侧
        float dw = 100, dh = 28, dx = 758, dy = 34;
        g.setColor(new Color(255, 255, 255, 30));
        g.fill(new RoundRectangle2D.Float(dx, dy, dw, dh, 9, 9));
        g.setColor(new Color(255, 255, 255, 42));
        g.draw(new RoundRectangle2D.Float(dx, dy, dw, dh, 9, 9));
        textCentered(g, "完成", dx + dw / 2, dy + (dh - FONT_H * 1.25f) / 2, 1.25f, WHITE);

        g.dispose();
        ImageIO.write(img, "png", new File(OUT + "layout-4-appearance.png"));
        System.out.println("wrote layout-4-appearance.png");
    }
}

