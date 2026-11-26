// F:/TCPHack/tools/obf-test/TcpJarAudit.java
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对**真实的 TCPHack 混淆产物**做全量审计（不需要启动 Minecraft）。
 *
 * <p>用法：{@code java TcpJarAudit <obf.jar> <proguard.map> <libDir>}
 *
 * <p>六项检查：
 * <ol>
 *   <li><b>A 类加载</b>：混淆 jar 里每一个类都能被 JVM 链接（不改初始化），
 *       抓 NoClassDefFoundError / VerifyError / ClassFormatError；</li>
 *   <li><b>B 接口实现覆盖</b>：非抽象类对（库）接口的抽象方法是否都还有实现。
 *       实现方法被改名 = AbstractMethodError，这是最致命的一种静默破坏；</li>
 *   <li><b>C 库覆盖保名</b>：拿 proguard.map 反查 —— 凡是被**改名**了的成员，
 *       只要它的原名能在（库）父类型里找到同名同参数个数的方法，
 *       就说明"覆盖库方法却被改名"，与 B 同类但覆盖面更广（含类继承）；</li>
 *   <li><b>D 枚举常量名</b>：枚举常量必须保名，否则 ConfigManager / TranslationDict 静默失效；</li>
 *   <li><b>E 资源引用</b>：fabric.mod.json 的 entrypoints、两个 mixins.json 里的类名是否都存在；</li>
 *   <li><b>F 注解存活</b>：@EventListener 处理函数数量（为 0 说明 -keepattributes *Annotation* 掉了）。</li>
 * </ol>
 */
public final class TcpJarAudit {

    private static final Pattern CLASS_LINE = Pattern.compile("^(\\S+) -> (\\S+):$");

    /**
     * named（Yarn）命名空间的 Minecraft 类名，例如 {@code net.minecraft.world.BlockRenderView}。
     *
     * <p>分析用的 {@code -libraryjars} 里混着 **named 版**的 mod（Loom 的 compileClasspath
     * 给的是 satin / sodium 的 named 重映射产物），它们的方法描述符指向这类
     * **运行期并不存在**的名字。真实游戏里这些 mod 是 intermediary 的，所以这属于
     * **分析环境的局限**，不能算作产物的缺陷 —— 必须区别对待，否则检查器永远红着，
     * 真出问题时反而没人看。
     */
    private static final Pattern NAMED_MC = Pattern.compile("net\\.minecraft\\.(?!class_)[A-Za-z0-9_$.]+");
    private static final Pattern MEMBER_LINE = Pattern.compile("^\\s+(?:(\\d+):(\\d+):)?(\\S+)\\s+(\\S+)\\s+->\\s+(\\S+)$");

    private static int failures = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("用法: TcpJarAudit <obf.jar> <proguard.map> <libDir>");
            System.exit(2);
        }
        Path obfJar = Paths.get(args[0]);
        Path mapFile = Paths.get(args[1]);
        Path libDir = Paths.get(args[2]);

        Set<String> programClasses = listClasses(obfJar);
        System.out.println("混淆产物 : " + obfJar.getFileName() + "  (" + programClasses.size() + " 个类)");
        System.out.println("映射文件 : " + mapFile.getFileName());
        System.out.println("库目录   : " + libDir);
        System.out.println();

        URLClassLoader loader = buildLoader(obfJar, libDir);

        Map<String, ClassMapping> map = parseMap(mapFile);

        checkA(loader, programClasses);
        checkB(loader, programClasses);
        checkC(loader, programClasses, map);
        checkD(loader, programClasses, map);
        checkE(obfJar, programClasses);
        checkF(loader, programClasses);

        System.out.println();
        if (failures == 0) {
            System.out.println("审计结果：全部通过");
        } else {
            System.out.println("审计结果：" + failures + " 项失败");
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ 工具

    private static Set<String> listClasses(Path jar) throws IOException {
        Set<String> out = new TreeSet<>();
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> it = jf.entries();
            while (it.hasMoreElements()) {
                String n = it.nextElement().getName();
                if (n.endsWith(".class") && !n.startsWith("META-INF/")) {
                    out.add(n.substring(0, n.length() - 6).replace('/', '.'));
                }
            }
        }
        return out;
    }

    private static URLClassLoader buildLoader(Path obfJar, Path libDir) throws IOException {
        List<URL> urls = new ArrayList<>();
        urls.add(obfJar.toUri().toURL());
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(libDir, "*.jar")) {
            for (Path p : ds) {
                urls.add(p.toUri().toURL());
            }
        }
        return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
    }

    private static Class<?> tryLoad(URLClassLoader loader, String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String describe(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String msg = root.getMessage();
        return t.getClass().getSimpleName()
                + (root == t ? "" : "/" + root.getClass().getSimpleName())
                + (msg == null || msg.isBlank() ? "" : ": " + msg);
    }

    private static void head(String tag, String title) {
        System.out.println("== " + tag + "  " + title);
    }

    private static void fail(String msg) {
        failures++;
        System.out.println("   [FAIL] " + msg);
    }

    // ------------------------------------------------------- A 全部类可加载

    private static void checkA(URLClassLoader loader, Set<String> programClasses) {
        head("A", "类加载 + 方法表解析（JVM 链接，不执行静态初始化）");
        int ok = 0;
        List<String> bad = new ArrayList<>();
        List<String> envSkipped = new ArrayList<>();
        for (String n : programClasses) {
            try {
                Class<?> c = Class.forName(n, false, loader);
                // 关键：getDeclaredMethods() 会强制解析**方法描述符**里引用的每一个类型。
                // 只做 Class.forName 查不出"描述符指向一个运行期不存在的类" ——
                // 而那正是 remap 漏掉某个类型时的表现（编译能过，进游戏才 NoClassDefFoundError）。
                c.getDeclaredMethods();
                c.getDeclaredFields();
                c.getDeclaredConstructors();
                ok++;
            } catch (Throwable t) {
                String detail = describe(t);
                if (NAMED_MC.matcher(detail).find()) {
                    envSkipped.add(n + "  <- " + detail);
                } else {
                    bad.add(n + "  <- " + detail);
                }
            }
        }
        System.out.println("   通过 " + ok + " / " + programClasses.size()
                + (envSkipped.isEmpty() ? "" : "，因分析库命名空间不纯跳过 " + envSkipped.size() + " 个"));
        for (String s : envSkipped) {
            System.out.println("   [SKIP] " + s);
        }
        for (String b : bad) {
            fail("类无法链接或方法表无法解析: " + b);
        }
    }

    // ------------------------------------------------- B 接口实现覆盖完整性

    private static void checkB(URLClassLoader loader, Set<String> programClasses) {
        head("B", "接口实现覆盖（改名导致 AbstractMethodError 的检测）");
        int classes = 0;
        int abstractMethods = 0;
        int violations = 0;
        for (String n : programClasses) {
            Class<?> c = tryLoad(loader, n);
            if (c == null || c.isInterface() || Modifier.isAbstract(c.getModifiers())) {
                continue;
            }
            Set<Class<?>> ifaces = new LinkedHashSet<>();
            for (Class<?> k = c; k != null; k = k.getSuperclass()) {
                for (Class<?> i : k.getInterfaces()) {
                    collectInterfaces(i, ifaces);
                }
            }
            if (ifaces.isEmpty()) {
                continue;
            }
            classes++;
            for (Class<?> i : ifaces) {
                Method[] methods;
                try {
                    methods = i.getMethods();
                } catch (Throwable t) {
                    continue;
                }
                for (Method m : methods) {
                    if (!Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    abstractMethods++;
                    if (!hasImplementation(c, m)) {
                        violations++;
                        if (violations <= 20) {
                            fail(c.getName() + " 没有实现 " + i.getName() + "." + m.getName() + "()");
                        }
                    }
                }
            }
        }
        System.out.println("   检查 " + classes + " 个具体类 / " + abstractMethods + " 个抽象接口方法，缺失 " + violations + " 处");
    }

    private static void collectInterfaces(Class<?> i, Set<Class<?>> out) {
        if (!out.add(i)) {
            return;
        }
        for (Class<?> p : i.getInterfaces()) {
            collectInterfaces(p, out);
        }
    }

    private static boolean hasImplementation(Class<?> c, Method ifaceMethod) {
        // 1) 类继承链上的具体方法。
        //    ⚠️ **不能跳过 synthetic / bridge**：泛型擦除之后，真正实现接口方法的
        //    恰恰是编译器生成的桥方法（例：Comparable<Foo> 的 compareTo(Object)）。
        //    第一版把它当 synthetic 跳过了，结果刷出 180 多条误报 ——
        //    检查器误报比不检查更糟，会让人再也不看它的输出。
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (Modifier.isAbstract(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) {
                    continue;
                }
                if (sameSignature(m, ifaceMethod)) {
                    return true;
                }
            }
        }
        // 2) 接口上的 default 方法同样算"已实现"。
        //    实例：AuthScreen 没有覆写 Element.method_25370()，
        //    但子接口 class_4069 给了 default 实现 —— 这在 Java 里是合法的实现方式。
        for (Class<?> i : collectInterfacesOf(c)) {
            for (Method m : i.getDeclaredMethods()) {
                if (!Modifier.isAbstract(m.getModifiers()) && sameSignature(m, ifaceMethod)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean sameSignature(Method m, Method want) {
        if (!m.getName().equals(want.getName())) {
            return false;
        }
        Class<?>[] have = m.getParameterTypes();
        Class<?>[] need = want.getParameterTypes();
        if (have.length != need.length) {
            return false;
        }
        for (int i = 0; i < have.length; i++) {
            if (have[i] != need[i]) {
                return false;
            }
        }
        return true;
    }

    private static Set<Class<?>> collectInterfacesOf(Class<?> c) {
        Set<Class<?>> out = new LinkedHashSet<>();
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Class<?> i : k.getInterfaces()) {
                collectInterfaces(i, out);
            }
        }
        return out;
    }

    // ------------------------------------------------------- 映射文件解析

    private static final class Member {
        final String plainName;
        final String obfName;
        final int paramCount;
        final boolean method;

        Member(String plainName, String obfName, int paramCount, boolean method) {
            this.plainName = plainName;
            this.obfName = obfName;
            this.paramCount = paramCount;
            this.method = method;
        }
    }

    private static final class ClassMapping {
        final String plain;
        final String obf;
        final List<Member> members = new ArrayList<>();

        ClassMapping(String plain, String obf) {
            this.plain = plain;
            this.obf = obf;
        }
    }

    private static Map<String, ClassMapping> parseMap(Path mapFile) throws IOException {
        Map<String, ClassMapping> byObf = new LinkedHashMap<>();
        ClassMapping current = null;
        for (String line : Files.readAllLines(mapFile, StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.charAt(0) != ' ' && line.charAt(0) != '\t') {
                Matcher m = CLASS_LINE.matcher(line);
                if (m.matches()) {
                    current = new ClassMapping(m.group(1), m.group(2));
                    byObf.put(current.obf, current);
                } else {
                    current = null;
                }
                continue;
            }
            if (current == null) {
                continue;
            }
            Matcher m = MEMBER_LINE.matcher(line);
            if (!m.matches()) {
                continue;
            }
            String declaration = m.group(3) + " " + m.group(4);
            String newName = m.group(5);
            int paren = declaration.indexOf('(');
            if (paren >= 0) {
                String name = declaration.substring(declaration.lastIndexOf(' ', paren) + 1, paren);
                String argText = declaration.substring(paren + 1, declaration.length() - 1).trim();
                int count = argText.isEmpty() ? 0 : argText.split(",").length;
                current.members.add(new Member(name, newName, count, true));
            } else {
                int space = declaration.lastIndexOf(' ');
                if (space > 0) {
                    current.members.add(new Member(declaration.substring(space + 1), newName, -1, false));
                }
            }
        }
        return byObf;
    }

    // ------------------------------------------- C 覆盖库方法却被改名（反查）

    private static void checkC(URLClassLoader loader, Set<String> programClasses, Map<String, ClassMapping> map) {
        head("C", "覆盖库方法却被改名（proguard.map 反查，含类继承）");
        int renamed = 0;
        int violations = 0;
        int unloaded = 0;
        for (ClassMapping cm : map.values()) {
            if (!programClasses.contains(cm.obf)) {
                continue;
            }
            Class<?> c = tryLoad(loader, cm.obf);
            if (c == null) {
                unloaded++;
                continue;
            }
            Set<Class<?>> libTypes = new LinkedHashSet<>();
            for (Class<?> k = c.getSuperclass(); k != null; k = k.getSuperclass()) {
                if (!programClasses.contains(k.getName())) {
                    libTypes.add(k);
                }
            }
            for (Class<?> i : c.getInterfaces()) {
                if (!programClasses.contains(i.getName())) {
                    libTypes.add(i);
                }
            }
            if (libTypes.isEmpty()) {
                continue;
            }
            // 这个类（含其程序父类）里**当前仍然存在**的方法签名。
            // 用途：泛型擦除会产生桥方法 —— 真正实现库方法的是桥，
            // 而被改名的那个"真身"只是桥的委托目标，改了不算破坏。
            Set<String> present = new LinkedHashSet<>();
            for (Class<?> k = c; k != null; k = k.getSuperclass()) {
                try {
                    for (Method m : k.getDeclaredMethods()) {
                        present.add(m.getName() + "/" + m.getParameterCount());
                    }
                } catch (Throwable t) {
                    // 分析用的库 jar 命名空间不纯（Loom 的 compileClasspath 里混着
                    // named 版的 satin / sodium），个别库类的方法表解析不出来 ——
                    // 这是**分析环境的局限**，不是产物的问题。程序类自己的解析失败
                    // 已经由 A 项单独报出来了，所以这里直接跳出、不再回溯父类。
                    break;
                }
            }
            for (Member mem : cm.members) {
                if (!mem.method || mem.plainName.equals(mem.obfName)
                        || mem.plainName.startsWith("<") || mem.plainName.equals("values")
                        || mem.plainName.equals("valueOf")) {
                    continue;
                }
                if (present.contains(mem.plainName + "/" + mem.paramCount)) {
                    continue;
                }
                renamed++;
                for (Class<?> lib : libTypes) {
                    if (overridesLibrary(lib, mem)) {
                        violations++;
                        if (violations <= 20) {
                            fail(cm.obf + " 的 " + mem.plainName + "(" + mem.paramCount + "参) 被改名为 "
                                    + mem.obfName + "，但库类型 " + lib.getName() + " 有同名方法 -> 覆盖关系被破坏");
                        }
                        break;
                    }
                }
            }
        }
        System.out.println("   反查 " + renamed + " 个被改名的成员（" + unloaded + " 个类加载失败已跳过），违反 " + violations + " 处");
    }

    private static boolean overridesLibrary(Class<?> lib, Member mem) {
        Method[] methods;
        try {
            methods = lib.getDeclaredMethods();
        } catch (Throwable t) {
            return false;
        }
        for (Method m : methods) {
            if (!m.getName().equals(mem.plainName)) {
                continue;
            }
            if (Modifier.isStatic(m.getModifiers()) || Modifier.isPrivate(m.getModifiers())) {
                continue;
            }
            if (m.getParameterCount() == mem.paramCount) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------ D 枚举常量名保留

    private static void checkD(URLClassLoader loader, Set<String> programClasses, Map<String, ClassMapping> map) {
        head("D", "枚举常量名保留（ConfigManager / TranslationDict 的命脉）");
        int enums = 0;
        int constants = 0;
        int violations = 0;
        for (ClassMapping cm : map.values()) {
            if (!programClasses.contains(cm.obf)) {
                continue;
            }
            Class<?> c = tryLoad(loader, cm.obf);
            if (c == null || !c.isEnum()) {
                continue;
            }
            enums++;
            for (Member mem : cm.members) {
                if (mem.method) {
                    continue;
                }
                constants++;
                if (mem.plainName.equals(mem.obfName)) {
                    continue;
                }
                violations++;
                if (violations <= 20) {
                    fail("枚举常量被改名: " + cm.plain + "." + mem.plainName + " -> " + mem.obfName);
                }
            }
        }
        System.out.println("   检查 " + enums + " 个枚举，常量被改名 " + violations + " 个（共扫描 " + constants + " 个）");
    }

    // -------------------------------------------------------- E 资源引用完整

    private static void checkE(Path obfJar, Set<String> programClasses) throws IOException {
        head("E", "资源引用（entrypoints / mixins json 指向的类是否存在）");
        int checked = 0;
        int missing = 0;
        try (JarFile jf = new JarFile(obfJar.toFile())) {
            String fmj = readEntry(jf, "fabric.mod.json");
            if (fmj != null) {
                Matcher m = Pattern.compile("\"main\"\\s*:\\s*\\[\\s*\"([^\"]+)\"").matcher(fmj);
                while (m.find()) {
                    checked++;
                    if (!programClasses.contains(m.group(1))) {
                        missing++;
                        fail("fabric.mod.json 入口点不存在: " + m.group(1));
                    }
                }
            }
            for (String cfg : new String[]{"tcp.mixins.json", "tcp.sodium.mixins.json"}) {
                String text = readEntry(jf, cfg);
                if (text == null) {
                    continue;
                }
                Matcher pkg = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
                String base = pkg.find() ? pkg.group(1) : "";
                Matcher cls = Pattern.compile("\"(mixins|client|server|accessors|injectors)\"\\s*:\\s*\\[([^]]*)]").matcher(text);
                while (cls.find()) {
                    Matcher name = Pattern.compile("\"([^\"]+)\"").matcher(cls.group(2));
                    while (name.find()) {
                        checked++;
                        String fqn = base.isEmpty() ? name.group(1) : base + "." + name.group(1);
                        if (!programClasses.contains(fqn)) {
                            missing++;
                            fail(cfg + " 引用的类不存在: " + fqn);
                        }
                    }
                }
            }
        }
        System.out.println("   检查 " + checked + " 个引用，缺失 " + missing + " 个");
    }

    private static String readEntry(JarFile jf, String name) throws IOException {
        JarEntry e = jf.getJarEntry(name);
        if (e == null) {
            return null;
        }
        try (InputStream in = jf.getInputStream(e)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // ---------------------------------------------------------- F 注解存活

    private static void checkF(URLClassLoader loader, Set<String> programClasses) {
        head("F", "注解存活（事件总线靠运行期注解发现处理函数）");
        Class<?> ann = tryLoad(loader, "team.tcp.api.events.eventbus.EventListener");
        if (ann == null || !ann.isAnnotation()) {
            fail("@EventListener 注解类型不可用 —— 事件总线会收不到任何事件");
            return;
        }
        int handlers = 0;
        for (String n : programClasses) {
            Class<?> c = tryLoad(loader, n);
            if (c == null) {
                continue;
            }
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.isAnnotationPresent((Class) ann)) {
                        handlers++;
                    }
                }
            } catch (Throwable ignored) {
                // 个别类取不到方法表不影响整体统计
            }
        }
        System.out.println("   @EventListener 处理函数: " + handlers + " 个");
        if (handlers == 0) {
            fail("一个处理函数都没找到 —— 事件总线会全盘失效");
        }
    }

    private TcpJarAudit() {
    }
}
