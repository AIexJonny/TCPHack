import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** 背景图「压缩前 vs 压缩后」视觉对比：并排 + 放大差异图 */
public class BgCompare {
    public static void main(String[] a) throws Exception {
        String[] names = {"bg_1", "bg_3"};
        int[][] crops = {{380, 120, 700, 400}, {520, 120, 900, 500}};
        for (int k = 0; k < names.length; k++) {
            String n = names[k];
            BufferedImage oldI = ImageIO.read(new File("F:\\TCPHack\\backup\\bg-new\\" + n + ".png"));
            BufferedImage newI = ImageIO.read(new File("F:\\TCPHack\\src\\main\\resources\\assets\\tcpclient\\textures\\gui\\backgrounds\\" + n + ".png"));
            if (oldI == null || newI == null) { System.out.println(n + " 读取失败"); continue; }
            int cw = crops[k][2], ch = crops[k][3], cx = crops[k][0], cy = crops[k][1];
            cx = Math.min(cx, oldI.getWidth() - cw); cy = Math.min(cy, oldI.getHeight() - ch);
            int GAP = 12;
            BufferedImage out = new BufferedImage(cw * 3 + GAP * 2, ch, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            for (int x = 0; x < cw; x++) {
                for (int y = 0; y < ch; y++) {
                    int o = oldI.getRGB(cx + x, cy + y);
                    int q = newI.getRGB(cx + x, cy + y);
                    int or = (o >> 16) & 255, og = (o >> 8) & 255, ob = o & 255;
                    int qr = (q >> 16) & 255, qg = (q >> 8) & 255, qb = q & 255;
                    // 放大 8 倍并居中到 128 灰，便于肉眼看清量化差异
                    int dr = Math.max(0, Math.min(255, 128 + (qr - or) * 8));
                    int dg = Math.max(0, Math.min(255, 128 + (qg - og) * 8));
                    int db = Math.max(0, Math.min(255, 128 + (qb - ob) * 8));
                    out.setRGB(x, y, o & 0xFFFFFF);
                    out.setRGB(cw + GAP + x, y, q & 0xFFFFFF);
                    out.setRGB((cw + GAP) * 2 + x, y, (dr << 16) | (dg << 8) | db);
                }
            }
            g.setFont(new Font("Microsoft YaHei", Font.BOLD, 18));
            g.setColor(Color.WHITE);
            g.drawString("压缩前(真彩)", 10, 24);
            g.drawString("压缩后(256色)", cw + GAP + 10, 24);
            g.drawString("差异 x8 (灰=无差异)", (cw + GAP) * 2 + 10, 24);
            g.dispose();
            File f = new File("F:\\TCPHack\\backup\\preview\\compare-" + n + ".png");
            ImageIO.write(out, "png", f);
            System.out.println("wrote " + f.getName() + "  " + out.getWidth() + "x" + out.getHeight());
        }
    }
}
