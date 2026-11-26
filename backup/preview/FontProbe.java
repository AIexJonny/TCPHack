import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class FontProbe {
    public static void main(String[] a) throws Exception {
        int W = 1100, H = 560;
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(18, 18, 22));
        g.fillRect(0, 0, W, H);

        String[] labels = {"底部导航", "左上竖排", "居中经典", "最近服务器", "每次打开换一张"};
        int[] sizes = {7, 8, 9, 10, 11, 12, 14, 16};

        int y = 34;
        for (int size : sizes) {
            g.setFont(new Font("Microsoft YaHei", Font.PLAIN, size));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(new Color(255, 255, 255));
            g.drawString(size + "px", 12, y + fm.getAscent());
            int x = 70;
            for (String s : labels) {
                g.setColor(new Color(232, 232, 236));
                g.drawString(s, x, y + fm.getAscent());
                x += fm.stringWidth(s) + 26;
            }
            y += fm.getHeight() + 14;
        }
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, 12));
        g.setColor(new Color(150, 150, 158));
        g.drawString("同一字体不同字号的栅格化对比（看 9px 一行的「部」「竖」是否糊成一团）", 12, H - 14);
        g.dispose();
        File out = new File("F:\\TCPHack\\backup\\preview\\font-probe.png");
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out);
    }
}
