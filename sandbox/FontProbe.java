import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

public class FontProbe {
    public static void main(String[] args) throws Exception {
        probe("msyh.ttc", new File("C:/Windows/Fonts/msyh.ttc"));
        probe("builtin font.ttf", new File("src/main/resources/assets/minecraft/font/font.ttf"));
    }

    static void probe(String label, File f) {
        try {
            Font base = Font.createFont(Font.TRUETYPE_FONT, f);
            Font font = base.deriveFont(Font.PLAIN, 8f);
            BufferedImage img = new BufferedImage(160, 20, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(255, 255, 255, 0));
            g.fillRect(0, 0, 160, 20);
            g.setColor(Color.WHITE);
            g.setFont(font);
            g.drawString("Aimbot", 1, 12);
            g.dispose();

            int opaque = 0, partial = 0, zero = 0;
            for (int y = 0; y < 20; y++) {
                for (int x = 0; x < 160; x++) {
                    int a = (img.getRGB(x, y) >>> 24) & 0xFF;
                    if (a == 0) zero++;
                    else if (a == 255) opaque++;
                    else partial++;
                }
            }
            System.out.printf("[%s] family=%s  opaque=%d  partial=%d  zero=%d  => %s%n",
                    label, font.getFamily(), opaque, partial, zero,
                    (opaque > partial * 3 && opaque > 200) ? "!! 实心块（坏）" : "正常抗锯齿字形");
            System.out.printf("        宽度(\"Aimbot\") = %.1f%n",
                    font.createGlyphVector(((Graphics2D) img.getGraphics()).getFontRenderContext(), "Aimbot").getVisualBounds().getWidth());
        } catch (Throwable t) {
            System.out.println("[" + label + "] 加载失败: " + t);
        }
    }
}
