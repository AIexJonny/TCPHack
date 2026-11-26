import me.sorihiko.dango.DangoMusic;
import team.tcp.mod.modules.impl.client.island.DangoMusicCompat;

/** 无 Minecraft 环境下验证 DangoMusicCompat 的完整反射链与优先级语义 */
public class CompatHarness {
    private static void check(String label, boolean actual, boolean expected) {
        System.out.println((actual == expected ? "PASS" : "FAIL") + "  " + label
                + "  got=" + actual + " expected=" + expected);
        if (actual != expected) {
            throw new AssertionError(label);
        }
    }

    private static void checkScale(String label, float actual, float expected) {
        boolean ok = Math.abs(actual - expected) < 0.001f;
        System.out.println((ok ? "PASS" : "FAIL") + "  " + label
                + "  got=" + actual + " expected=" + expected);
        if (!ok) {
            throw new AssertionError(label);
        }
    }

    public static void main(String[] args) {
        // ① 未安装 / 未初始化：我方岛应正常显示，Scale = 1.0
        DangoMusicCompat.invalidate();
        check("未安装时不抑制", DangoMusicCompat.isIslandActive(), false);
        checkScale("未安装时 Scale=1", DangoMusicCompat.scale(), 1.0f);

        // ② 装了且它的岛开着：抑制我方岛，Scale 取它的值
        DangoMusic.fakeStart(true, 1.35f);
        DangoMusicCompat.invalidate();
        check("MusicMod 岛开启时抑制我方", DangoMusicCompat.isIslandActive(), true);
        checkScale("MusicMod Scale 生效", DangoMusicCompat.scale(), 1.35f);

        // ③ 它的岛被关掉：我方岛恢复显示，但尺寸仍以它的 Scale 为主
        DangoMusic.fakeStop();
        DangoMusic.fakeStart(false, 0.75f);
        DangoMusicCompat.invalidate();
        check("MusicMod 岛关闭时我方显示", DangoMusicCompat.isIslandActive(), false);
        checkScale("关闭时 Scale 仍以 MusicMod 为主", DangoMusicCompat.scale(), 0.75f);

        // ④ 越界值兜底
        DangoMusic.fakeStop();
        DangoMusic.fakeStart(true, 99f);
        DangoMusicCompat.invalidate();
        checkScale("越界 Scale 兜底为 1", DangoMusicCompat.scale(), 1.0f);

        System.out.println("ALL COMPAT BEHAVIOURS OK");
    }
}
