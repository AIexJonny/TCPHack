// F:/TCPHack/tools/obf-patch/ProtectedJarHardener.java
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Random;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * 增强保护产物的**最后一道加固**（跑在 Jar Obfuscator V2 之后）。
 *
 * <h2>做三件事</h2>
 * <ol>
 *   <li><b>P0 拆散字符串加密的 AES 密钥常量</b>（默认开）。
 *       V2 的解密器类里**明文**躺着 {@code stringAesKey}，反编译那一个类就能解出全 jar 的字符串。
 *       这里把 {@code ldc "Tcp9Xq2LmZ4Wv7Bn"} 改写成
 *       {@code new StringBuilder().append("Tcp9").append("Xq2Lm").append("Z4Wv7Bn").toString()}，
 *       **运行时结果逐字节相同**，但 {@code strings}/javap 再也搜不到完整密钥。</li>
 *   <li><b>文件顺序打乱</b>（默认开）。我是在开源项目上改的，如果 jar 内条目顺序与原版一致，
 *       别人直接逐条对比就能定位改动点。打乱后这个"零成本指纹"消失。
 *       ⚠️ {@code META-INF/MANIFEST.MF} **必须保持第一个** —— {@code JarInputStream} 靠它认 jar。</li>
 *   <li><b>P2 丢掉 refmap</b>（默认**关**，需显式加 {@code --drop-refmap}）。
 *       只有确认注解串已经是 intermediary 才能丢，否则 Mixin 解析不到目标，注入全废。</li>
 * </ol>
 *
 * <p>用法：{@code java ProtectedJarHardener <in.jar> <out.jar> <stringAesKey> [--drop-refmap] [--no-shuffle]}
 */
public final class ProtectedJarHardener {

    private static int splitCount = 0;

    private ProtectedJarHardener() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("用法: ProtectedJarHardener <in.jar> <out.jar> <stringAesKey> [--drop-refmap] [--no-shuffle]");
            System.exit(2);
        }
        Path in = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        String key = args[2];
        boolean dropRefmap = false;
        boolean shuffle = true;
        for (int i = 3; i < args.length; i++) {
            if ("--drop-refmap".equals(args[i])) {
                dropRefmap = true;
            } else if ("--no-shuffle".equals(args[i])) {
                shuffle = false;
            }
        }
        if (key.isEmpty()) {
            System.err.println("密钥为空，拒绝执行");
            System.exit(2);
        }

        List<String[]> entries = new ArrayList<>();   // [name, kind]  kind: manifest / entry
        List<byte[]> blobs = new ArrayList<>();
        int dropped = 0;

        try (JarFile jf = new JarFile(in.toFile())) {
            Enumeration<JarEntry> it = jf.entries();
            while (it.hasMoreElements()) {
                JarEntry e = it.nextElement();
                byte[] data;
                try (InputStream is = jf.getInputStream(e)) {
                    data = is.readAllBytes();
                }
                if (dropRefmap && e.getName().endsWith("-refmap.json")) {
                    dropped++;
                    System.out.println("   丢弃 refmap: " + e.getName());
                    continue;
                }
                if (e.getName().endsWith(".class")) {
                    byte[] patched = splitKey(data, key);
                    if (patched != null) {
                        data = patched;
                    }
                }
                entries.add(new String[]{e.getName(), e.getName().equals("META-INF/MANIFEST.MF") ? "manifest" : "entry"});
                blobs.add(data);
            }
        }

        // 打乱：MANIFEST 固定第一，其余按固定种子的随机顺序重排。
        // 用固定种子是为了**构建可复现** —— 同样的输入得到同样的输出，方便比对产物。
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            order.add(i);
        }
        int manifestIdx = -1;
        for (int i = 0; i < entries.size(); i++) {
            if ("manifest".equals(entries.get(i)[1])) {
                manifestIdx = i;
                break;
            }
        }
        if (shuffle) {
            List<Integer> rest = new ArrayList<>(order);
            if (manifestIdx >= 0) {
                rest.remove(Integer.valueOf(manifestIdx));
            }
            Collections.shuffle(rest, new Random(0x7C9E1F2AL));
            List<Integer> finalOrder = new ArrayList<>();
            if (manifestIdx >= 0) {
                finalOrder.add(manifestIdx);
            }
            finalOrder.addAll(rest);
            order = finalOrder;
        }

        Files.deleteIfExists(out);
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(out))) {
            for (int idx : order) {
                JarEntry ne = new JarEntry(entries.get(idx)[0]);
                jos.putNextEntry(ne);
                jos.write(blobs.get(idx));
                jos.closeEntry();
            }
        }
        System.out.println("   拆散的密钥常量出现次数: " + splitCount);
        System.out.println("   条目 " + entries.size() + " 个，顺序" + (shuffle ? "已打乱" : "保持原样")
                + (dropped > 0 ? "，丢弃 refmap " + dropped + " 个" : ""));

        // ---- 防呆 1（R-04）：一个 ldc 都没改到，说明「加固静默失效」。
        //      典型成因：yaml 里的 stringAesKey 被加了引号（正则抓到引号 → 永远匹配不上）、
        //      配置与 V2 实际使用的 key 不一致、或 V2 根本没开字符串加密。
        //      这种情况必须让 Gradle 构建失败 —— 否则带明文密钥的包会一路发出去而日志全绿。
        if (splitCount == 0) {
            Files.deleteIfExists(out);
            System.err.println("[harden] 致命：在 " + in.getFileName() + " 里找不到任何 ldc == stringAesKey 的常量。");
            System.err.println("[harden] 请检查 jar-obfuscator-config.yaml 的 stringAesKey（是否被引号包住 / 是否与本次 V2 一致），");
            System.err.println("[harden] 以及 V2 是否真的开启了字符串加密。产物已删除，拒绝输出未加固的包。");
            System.exit(3);
        }

        // ---- 防呆 2（R-03 的永久保险）：重新读回产物，确认明文密钥真的没了。
        //      「看起来加固成功」和「产物里确实没有密钥」是两件事，这里只认后者。
        int leaked = countPlaintextKey(out, key);
        if (leaked > 0) {
            Files.deleteIfExists(out);
            System.err.println("[harden] 致命：产物里仍能找到 " + leaked + " 处明文 AES 密钥（见上方 [leak] 行），已删除输出。");
            System.exit(4);
        }
        System.out.println("   自检：产物中明文 AES 密钥出现 0 次");
    }

    /**
     * 重新打开产物，逐个 {@code .class} 条目搜索密钥的 UTF-8 字节，返回命中的条目数。
     *
     * <p>前提：密钥是 ASCII（本项目的 {@code stringAesKey} 就是）。非 ASCII 密钥在常量池里
     * 走的是 modified UTF-8，这个朴素字节搜索会漏 —— 那时应当补一次真正的常量池解析。
     */
    private static int countPlaintextKey(Path jar, String key) throws IOException {
        byte[] needle = key.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int hits = 0;
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> it = jf.entries();
            while (it.hasMoreElements()) {
                JarEntry e = it.nextElement();
                if (!e.getName().endsWith(".class")) {
                    continue;
                }
                byte[] data;
                try (InputStream is = jf.getInputStream(e)) {
                    data = is.readAllBytes();
                }
                if (indexOf(data, needle) >= 0) {
                    System.err.println("   [leak] " + e.getName());
                    hits++;
                }
            }
        }
        return hits;
    }

    /** 朴素子串搜索（找不到返回 -1）。 */
    private static int indexOf(byte[] haystack, byte[] needle) {
        if (needle.length == 0 || haystack.length < needle.length) {
            return -1;
        }
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    /**
     * 把 {@code ldc "<key>"} 改写成三段 append 拼接。
     *
     * <p>只动**恰好等于密钥**的字符串常量；其余一字不碰。
     * 语义完全等价（拼出来还是同一个字符串），所以解密行为不变。
     */
    private static byte[] splitKey(byte[] classBytes, String key) {
        if (key.length() < 6) {
            return null;
        }
        ClassReader cr = new ClassReader(classBytes);
        // ⚠️ 必须是 COMPUTE_MAXS，不能是 0：
        //    我们把一条 ldc 换成了「new StringBuilder + 3×(ldc, append) + toString」，
        //    操作数栈需求量从 1 涨到 2，而 ClassWriter(0) **不会重算 maxStack** ——
        //    结果就是解密器 <clinit> 一加载就 VerifyError: Operand stack overflow，
        //    全 mod 所有字符串解不开、客户端直接废掉。（实测被审计器拦下过一次。）
        //    这里没有新增分支，所以不需要 COMPUTE_FRAMES（那个还要解析整个类路径，又慢又脆）。
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        final boolean[] touched = {false};
        ClassVisitor cv = new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                                             String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitLdcInsn(Object value) {
                        if (key.equals(value)) {
                            // new StringBuilder().append(a).append(b).append(c).toString()
                            super.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder",
                                    "<init>", "()V", false);
                            for (String part : splitIntoThree(key)) {
                                super.visitLdcInsn(part);
                                super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder",
                                        "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                            }
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder",
                                    "toString", "()Ljava/lang/String;", false);
                            touched[0] = true;
                            splitCount++;
                            return;
                        }
                        super.visitLdcInsn(value);
                    }
                };
            }
        };
        cr.accept(cv, 0);
        return touched[0] ? cw.toByteArray() : null;
    }

    /** 切成三段，长度尽量不均（避免固定 1/3 切分形成可猜测的模式）。 */
    static String[] splitIntoThree(String key) {
        int n = key.length();
        int a = Math.max(1, n / 3);
        int b = Math.max(1, (n - a) / 2);
        return new String[]{key.substring(0, a), key.substring(a, a + b), key.substring(a + b)};
    }
}
