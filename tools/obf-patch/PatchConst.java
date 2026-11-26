// F:/TCPHack/tools/obf-patch/PatchConst.java  (临时工具：替换 input.jar 里指定类中的字符串常量)
import org.objectweb.asm.*;
import java.io.*;
import java.util.zip.*;

public class PatchConst {
    public static void main(String[] a) throws Exception {
        File in = new File(a[0]);
        File out = new File(a[1]);
        String targetClass = a[2].replace('.', '/') + ".class";
        String from = a[3];
        String to = a[4];
        int[] hits = {0};
        try (ZipInputStream zi = new ZipInputStream(new FileInputStream(in));
             ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(out))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zi.getNextEntry()) != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                int r;
                while ((r = zi.read(buf)) > 0) bo.write(buf, 0, r);
                byte[] data = bo.toByteArray();
                if (e.getName().equals(targetClass)) {
                    ClassReader cr = new ClassReader(data);
                    ClassWriter cw = new ClassWriter(0);
                    cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
                        @Override public MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                            MethodVisitor mv = super.visitMethod(acc, n, d, s, ex);
                            return new MethodVisitor(Opcodes.ASM9, mv) {
                                @Override public void visitLdcInsn(Object value) {
                                    if (value instanceof String && value.equals(from)) { hits[0]++; value = to; }
                                    super.visitLdcInsn(value);
                                }
                            };
                        }
                    }, 0);
                    data = cw.toByteArray();
                    System.out.println("patched " + targetClass + " hits=" + hits[0]);
                }
                ZipEntry ne = new ZipEntry(e.getName());
                ne.setTime(e.getTime());
                zo.putNextEntry(ne);
                zo.write(data);
                zo.closeEntry();
            }
        }
        System.out.println(hits[0] == 0 ? "WARN: no hit" : "OK");
    }
}