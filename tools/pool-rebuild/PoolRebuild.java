// ============================================================================
//  TCP Client —— 常量池重建工具（增强保护的第三道）
//
//  【解决的问题】
//  Jar Obfuscator V2 用 ASM 的 `ClassWriter(classReader, flags)` 构造写出器，
//  这会**原样拷贝输入类的常量池**（ASM 的 copy-pool 优化）。于是它把方法体里的
//  `ldc "明文"` 换成「密文 + 解密调用」之后，**原来那条明文常量仍留在池子里**，
//  只是再也没有指令引用它。实测（逐个 class 扫字节）：
//
//    · team/tcp/a/c.class（AuthConfig）：#4 = String hblt.cyeidc.cn
//                                        #3 = String 58d4bd22…（令牌）
//    · 纯方法体字符串同样中招：`尚未滑翔`、`已清除目标坐标`、`Tencent Files`、
//      `AES/GCM/NoPadding` 在 V2 产物里都能用 strings 直接抓到。
//
//  也就是说 V2 保护的是**指令流**，不是"字符串不可读"。
//  顺带记录一个走过弯路：先用 ProGuard（-dontobfuscate -dontshrink -dontoptimize）
//  重写一遍**没用** —— 实测它输出的每个 class 字节与输入完全相同（逐类大小零差异），
//  它同样保留未引用常量，只是压缩率更好一点。
//
//  【本工具做什么】
//  用 `new ClassWriter(0)`（**不传 ClassReader**）+ `ClassReader.accept(cw, 0)`
//  把每个 class 重新序列化一遍。写出器的常量池是**按访问到的内容现场构建**的，
//  因此没有任何输入池条目会被带过去，所有"孤儿明文"自然消失。
//
//  语义安全性：这是"读取→原样访问→重写"的恒等变换，不改一条指令、不加不减成员；
//  flags 用 0（不 COMPUTE_FRAMES/MAXS），栈映射帧按原样读写，因此**不需要**类层级，
//  也就不会踩 V2 那个 `ClassNotFoundException: net.minecraft.class_1657` 的坑。
//
//  【用法】
//  java -cp <asm.jar> PoolRebuild.java <输入.jar> <输出.jar>
//  由 build.gradle 的 poolRebuildProtectedJar 任务调用，不需要手工执行。
// ============================================================================
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class PoolRebuild {

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("用法: java -cp <asm.jar> PoolRebuild.java <输入.jar> <输出.jar>");
            System.exit(2);
            return;
        }
        Path in = Paths.get(args[0]);
        Path out = Paths.get(args[1]);

        int classes = 0;
        int resources = 0;
        long classBytesBefore = 0;
        long classBytesAfter = 0;
        long dropped = 0;
        int grew = 0;

        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(in));
             ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(out))) {
            // 9 = 最高压缩级别（原 jar 用默认级别，这里顺手压紧一点）
            zos.setLevel(9);

            ZipEntry entry;
            byte[] buffer = new byte[16384];
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    continue;
                }
                byte[] raw = readAll(zis, buffer);
                byte[] written;
                if (name.endsWith(".class")) {
                    ClassReader reader = new ClassReader(raw);
                    ClassWriter writer = new ClassWriter(0);
                    reader.accept(writer, 0);
                    written = writer.toByteArray();
                    classes++;
                    classBytesBefore += raw.length;
                    classBytesAfter += written.length;
                    if (written.length < raw.length) {
                        dropped += raw.length - written.length;
                    } else if (written.length > raw.length) {
                        grew++;
                    }
                } else {
                    // 资源（fabric.mod.json / mixin json / refmap / accesswidener /
                    // 贴图 / 嵌套 jar …）一律原样透传，一个字节都不动
                    written = raw;
                    resources++;
                }
                ZipEntry copy = new ZipEntry(name);
                if (entry.getTime() >= 0) {
                    copy.setTime(entry.getTime());
                }
                zos.putNextEntry(copy);
                zos.write(written);
                zos.closeEntry();
            }
        }

        System.out.println("  class 重建: " + classes + " 个");
        System.out.println("  资源透传:   " + resources + " 个");
        System.out.println("  常量池瘦身: " + dropped + " B"
                + "（class 合计 " + classBytesBefore + " -> " + classBytesAfter + " B）");
        if (grew > 0) {
            System.out.println("  注意: 有 " + grew + " 个类重建后变大（若数字很小属正常）");
        }
    }

    private static byte[] readAll(InputStream in, byte[] buffer) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        int n;
        while ((n = in.read(buffer)) > 0) {
            bos.write(buffer, 0, n);
        }
        return bos.toByteArray();
    }

    private PoolRebuild() {
    }
}
