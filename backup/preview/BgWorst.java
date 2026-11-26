import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import javax.imageio.ImageIO;

/** 定位量化误差最大的区域，并把「压缩前 / 压缩后 / 差异x6」摆在一起 */
public class BgWorst {
    static final int TILE = 64, ZOOM = 3, TOPN = 5;

    public static void main(String[] a) throws Exception {
        for (String n : new String[]{"bg_3", "bg_1"}) {
            BufferedImage oldI = ImageIO.read(new File("F:\\TCPHack\\backup\\bg-new\\" + n + ".png"));
            BufferedImage newI = ImageIO.read(new File("F:\\TCPHack\\src\\main\\resources\\assets\\tcpclient\\textures\\gui\\backgrounds\\" + n + ".png"));
            int W = oldI.getWidth(), H = oldI.getHeight();
            int cols = W / TILE, rows = H / TILE;
            double[][] err = new double[rows][cols];
            for (int ty = 0; ty < rows; ty++) {
                for (int tx = 0; tx < cols; tx++) {
                    double s = 0; int c = 0;
                    for (int y = 0; y < TILE; y++) {
                        for (int x = 0; x < TILE; x++) {
                            int o = oldI.getRGB(tx * TILE + x, ty * TILE + y);
                            int q = newI.getRGB(tx * TILE + x, ty * TILE + y);
                            s += Math.abs(((o >> 16) & 255) - ((q >> 16) & 255));
                            s += Math.abs(((o >> 8) & 255) - ((q >> 8) & 255));
                            s += Math.abs((o & 255) - (q & 255));
                            c += 3;
                        }
                    }
                    err[ty][tx] = s / c;
                }
            }
            // 取误差最大的若干块（并避免互相重叠太近）
            ArrayList<int[]> picked = new ArrayList<>();
            ArrayList<Double> vals = new ArrayList<>();
            double[][] copy = err.clone();
            for (int k = 0; k < TOPN; k++) {
                double best = -1; int bx = 0, by = 0;
                for (int ty = 0; ty < rows; ty++) for (int tx = 0; tx < cols; tx++) if (copy[ty][tx] > best) { best = copy[ty][tx]; bx = tx; by = ty; }
                if (best < 0) break;
                picked.add(new int[]{bx, by}); vals.add(best);
                for (int ty = Math.max(0, by - 2); ty <= Math.min(rows - 1, by + 2); ty++)
                    for (int tx = Math.max(0, bx - 2); tx <= Math.min(cols - 1, bx + 2); tx++) copy[ty][tx] = -1;
            }
            int cw = TILE * ZOOM, GAP = 10;
            int outW = cw * 3 + GAP * 2 + 20, outH = picked.size() * (cw + 34) + 16;
            BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setColor(new Color(24, 24, 28)); g.fillRect(0, 0, outW, outH);
            g.setFont(new Font("Microsoft YaHei", Font.BOLD, 13));
            g.setColor(Color.WHITE);
            g.drawString("压缩前", 10, 14);
            g.drawString("压缩后(256色)", 10 + cw + GAP, 14);
            g.drawString("差异 x6", 10 + (cw + GAP) * 2, 14);
            for (int k = 0; k < picked.size(); k++) {
                int bx = picked.get(k)[0], by = picked.get(k)[1];
                int oy = 20 + k * (cw + 34);
                g.setColor(new Color(255, 200, 80));
                g.drawString(String.format("第%d差  位置(%d,%d)  平均绝对误差=%.1f/255  (%.1f%%)", k + 1, bx * TILE, by * TILE, vals.get(k), vals.get(k) / 255 * 100), 10, oy + 12);
                for (int y = 0; y < TILE; y++) {
                    for (int x = 0; x < TILE; x++) {
                        int o = oldI.getRGB(bx * TILE + x, by * TILE + y);
                        int q = newI.getRGB(bx * TILE + x, by * TILE + y);
                        int or = (o >> 16) & 255, og = (o >> 8) & 255, ob = o & 255;
                        int qr = (q >> 16) & 255, qg = (q >> 8) & 255, qb = q & 255;
                        int dr = Math.max(0, Math.min(255, 128 + (qr - or) * 6));
                        int dg = Math.max(0, Math.min(255, 128 + (qg - og) * 6));
                        int db = Math.max(0, Math.min(255, 128 + (qb - ob) * 6));
                        int col = (dr << 16) | (dg << 8) | db;
                        for (int zy = 0; zy < ZOOM; zy++) for (int zx = 0; zx < ZOOM; zx++) {
                            int py = oy + 18 + y * ZOOM + zy;
                            out.setRGB(10 + x * ZOOM + zx, py, o & 0xFFFFFF);
                            out.setRGB(10 + cw + GAP + x * ZOOM + zx, py, q & 0xFFFFFF);
                            out.setRGB(10 + (cw + GAP) * 2 + x * ZOOM + zx, py, col);
                        }
                    }
                }
            }
            g.dispose();
            File f = new File("F:\\TCPHack\\backup\\preview\\worst-" + n + ".png");
            ImageIO.write(out, "png", f);
            System.out.println("wrote " + f.getName() + " " + out.getWidth() + "x" + out.getHeight());
            for (int k = 0; k < picked.size(); k++) {
                System.out.printf("  %s 第%d差  (%d,%d)  MAE=%.2f%n", n, k + 1, picked.get(k)[0] * TILE, picked.get(k)[1] * TILE, vals.get(k));
            }
        }
    }
}
