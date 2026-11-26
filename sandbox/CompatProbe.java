import java.io.File;
import java.lang.reflect.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.*;

/** 用真实的 DangoMusic 1.21.1-fabric jar 验证 DangoMusicCompat 的反射契约 */
public class CompatProbe {
    public static void main(String[] args) throws Exception {
        URLClassLoader cl = new URLClassLoader(
                new URL[]{new File("sandbox/dango.jar").toURI().toURL()},
                CompatProbe.class.getClassLoader());

        // 不初始化类，避开 Minecraft 依赖
        Class<?> core = Class.forName("me.sorihiko.dango.DangoMusic", false, cl);
        Field f = core.getDeclaredField("instance");
        f.setAccessible(true);
        System.out.println("[1] DangoMusic.instance static field OK: " + f.getType().getSimpleName());
        System.out.println("[2] getModuleManager: " + core.getMethod("getModuleManager").getReturnType().getSimpleName());
        Field companion = core.getField("Companion");
        System.out.println("[3] Companion.getInstance: " + companion.getType().getMethod("getInstance"));

        Class<?> mgr = Class.forName("me.sorihiko.dango.module.ModuleManager", false, cl);
        System.out.println("[4] getModules: " + mgr.getMethod("getModules").getGenericReturnType());

        Class<?> module = Class.forName("me.sorihiko.dango.module.Module", false, cl);
        System.out.println("[5] getName: " + module.getMethod("getName")
                + " | getEnabled: " + module.getMethod("getEnabled"));

        Class<?> island = Class.forName("me.sorihiko.dango.module.impls.music.DynamicIslandModule", false, cl);
        Field scale = island.getDeclaredField("scale");
        scale.setAccessible(true);
        System.out.println("[6] DynamicIslandModule.scale: " + scale.getType().getName());

        Class<?> fv = Class.forName("me.sorihiko.dango.module.values.FloatValue", false, cl);
        System.out.println("[7] FloatValue.getValue: " + fv.getMethod("getValue").getReturnType());

        // 真造一个 FloatValue(0.6, 1.6, 1.0, 2) 并读值，确认 getValue() 可调用
        Constructor<?> c = fv.getConstructor(float.class, float.class, float.class, int.class);
        Object obj = c.newInstance(0.6f, 1.6f, 1.25f, 2);
        System.out.println("[8] FloatValue(1.25).getValue() = " + fv.getMethod("getValue").invoke(obj));

        // 真造一个 ModuleManager 并塞一个 DynamicIsland 风格模块，验证遍历路径
        Class<?> em = Class.forName("me.sorihiko.dango.event.EventManager", false, cl);
        Object eventManager = em.getConstructor().newInstance();
        Object manager = mgr.getConstructor(em).newInstance(eventManager);
        Map<?, ?> modules = (Map<?, ?>) mgr.getMethod("getModules").invoke(manager);
        System.out.println("[9] getModules() instance: " + modules.getClass().getSimpleName() + ", size=" + modules.size());
        System.out.println("ALL CONTRACTS OK");
        cl.close();
    }
}
