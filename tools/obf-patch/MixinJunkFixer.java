// F:/TCPHack/tools/obf-patch/MixinJunkFixer.java
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * 修掉 Jar Obfuscator V2 花指令与 Mixin 的冲突。
 *
 * <p><b>问题</b>：`enableJunk` 会在类里**新增**垃圾方法，而新增出来的是
 * {@code public static}。Mixin 有硬性规定 —— mixin 类里不允许出现非 private 的
 * static 方法（{@code MixinApplicatorStandard.checkMethodVisibility}），
 * 于是启动时直接炸：
 * <pre>
 * InvalidMixinException: Mixin tcp.mixins.json:mixins.MixinMain contains
 *     non-private static method JYIgZ10K()V
 * </pre>
 *
 * <p><b>为什么不能靠配置解决</b>：本项目的 {@code classBlackRegexList} 里**已经有**
 * {@code team/tcp/asm/.*}，但实测花指令照样插了进去 —— 黑名单只被"生成改名映射"
 * 那一步读取，字符串/异或/花指令三个 Transformer 都不看它。
 *
 * <p><b>本工具的修法</b>：把 V2 产物里、**原本不存在**的 static 非 private 方法
 * 改成 {@code private static}。Mixin 的判定条件是 {@code isStatic && !isPrivate}，
 * 改成 private 就放行；而花指令方法是 V2 在**同一个类内部**插入并调用的，
 * private 不影响类内调用。
 *
 * <p>用法：
 * {@code java MixinJunkFixer <V2处理前的jar> <V2处理后的jar> <输出jar> [包前缀，默认 team/tcp/asm/]}
 */
public final class MixinJunkFixer {

    private static final String DEFAULT_PREFIX = "team/tcp/asm/";

    private static int patchedClasses = 0;
    private static int patchedMethods = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("用法: MixinJunkFixer <before.jar> <after.jar> <out.jar> [包前缀]");
            System.exit(2);
        }
        Path before = Paths.get(args[0]);
        Path after = Paths.get(args[1]);
        Path out = Paths.get(args[2]);
        String prefix = args.length > 3 ? args[3] : DEFAULT_PREFIX;

        // ── 守卫：V2 的产物类数量必须与输入一致 ──────────────────────────────
        // 背景（实测踩到）：Jar Obfuscator V2 在花指令撑破 64KB 方法上限时会抛
        // MethodTooLargeException 中途死掉，但**已经写出去的 jar 不会回滚** ——
        // 结果是成品里只有 238 / 744 个类，而且构建照样"成功"。
        // 这种残缺包一路流到玩家手里就是大面积功能消失，所以这里直接硬失败。
        Set<String> beforeClasses = classNames(before);
        Set<String> afterClasses = classNames(after);
        System.out.println("V2 输入类数: " + beforeClasses.size()
                + "，V2 输出类数: " + afterClasses.size());
        // ⚠️ 输出**多于**输入是**正常**的：V2 会注入自己的字符串解密运行时类。
        // 只有**少了**才是截断 —— 花指令撑爆 64KB 时它中途抛异常，
        // 而已经写出去的那部分 jar 不会回滚，构建却照样"成功"。
        List<String> missing = new ArrayList<>();
        for (String name : beforeClasses) {
            if (!afterClasses.contains(name)) {
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Jar Obfuscator V2 的产物不完整：输入 " + beforeClasses.size() + " 个类，输出 "
                            + afterClasses.size() + " 个，**丢了 " + missing.size() + " 个**，例如 "
                            + missing.subList(0, Math.min(10, missing.size()))
                            + "。多半是花指令把某个方法撑过了 64KB 上限"
                            + "（查 V2 日志里的 'method too large' / 'please check max junk config'），"
                            + "请下调 jar-obfuscator-config.yaml 的 maxJunkOneClass 后重试。");
        }

        Map<String, Set<String>> original = collectMethods(before, prefix);
        System.out.println("原 jar 里 " + prefix + " 下的类: " + original.size());

        int total = 0;
        try (JarFile in = new JarFile(after.toFile());
             JarOutputStream jos = new JarOutputStream(Files.newOutputStream(out))) {
            Enumeration<JarEntry> entries = in.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                byte[] bytes;
                try (InputStream is = in.getInputStream(entry)) {
                    bytes = is.readAllBytes();
                }
                if (entry.getName().endsWith(".class") && entry.getName().startsWith(prefix)) {
                    String className = entry.getName().substring(0, entry.getName().length() - 6);
                    Set<String> known = original.get(className);
                    if (known != null) {
                        byte[] patched = patch(bytes, known, className);
                        if (patched != null) {
                            bytes = patched;
                            patchedClasses++;
                        }
                    }
                }
                // 目录条目不要重复写（JarOutputStream 会自己建），但保留 MANIFEST 等
                if (entry.isDirectory() && entry.getName().equals("META-INF/")) {
                    continue;
                }
                JarEntry copy = new JarEntry(entry.getName());
                copy.setTime(entry.getTime());
                jos.putNextEntry(copy);
                jos.write(bytes);
                jos.closeEntry();
                total++;
            }
        }
        System.out.println("输出条目: " + total);
        System.out.println("修补类: " + patchedClasses + "，改成 private static 的方法: " + patchedMethods);
        System.out.println("输出: " + out.toAbsolutePath());
    }

    /** 列出 jar 里所有 .class 条目的路径（用作"有没有丢类"的比对基准）。 */
    private static Set<String> classNames(Path jar) throws IOException {
        Set<String> out = new HashSet<>();
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.endsWith(".class")) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    /** 收集「V2 处理前」每个类已有的方法签名（name + descriptor）。 */
    private static Map<String, Set<String>> collectMethods(Path jar, String prefix) throws IOException {
        Map<String, Set<String>> out = new HashMap<>();
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().endsWith(".class") || !entry.getName().startsWith(prefix)) {
                    continue;
                }
                String className = entry.getName().substring(0, entry.getName().length() - 6);
                Set<String> methods = new HashSet<>();
                try (InputStream is = jf.getInputStream(entry)) {
                    ClassReader cr = new ClassReader(is.readAllBytes());
                    cr.accept(new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public MethodVisitor visitMethod(int access, String name, String desc,
                                                         String signature, String[] exceptions) {
                            methods.add(name + desc);
                            return null;
                        }
                    }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
                out.put(className, methods);
            }
        }
        return out;
    }

    /** 把「原本不存在」的 static 非 private 方法改成 private static。没改动就返回 null。 */
    private static byte[] patch(byte[] bytes, Set<String> known, String className) {
        ClassReader cr = new ClassReader(bytes);
        ClassWriter cw = new ClassWriter(0);
        final int[] changed = {0};
        ClassVisitor cv = new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                                             String signature, String[] exceptions) {
                boolean isNew = !known.contains(name + desc);
                boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                boolean isPrivate = (access & Opcodes.ACC_PRIVATE) != 0;
                boolean isInit = name.startsWith("<");
                if (isNew && isStatic && !isPrivate && !isInit) {
                    access = (access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE;
                    changed[0]++;
                    System.out.println("    " + className + " : " + name + desc + " -> private static");
                }
                return super.visitMethod(access, name, desc, signature, exceptions);
            }
        };
        cr.accept(cv, 0);
        if (changed[0] == 0) {
            return null;
        }
        patchedMethods += changed[0];
        return cw.toByteArray();
    }

    private MixinJunkFixer() {
    }
}
