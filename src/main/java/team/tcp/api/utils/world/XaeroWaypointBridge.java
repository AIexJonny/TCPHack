// 本文件为 TCP Client 原创实现（beta9）。
// 参考项目来源：WaveXinAddon me.waltom.wavexin.modules.basefinder.XaeroWaypointBridge
package team.tcp.api.utils.world;

import net.minecraft.util.math.BlockPos;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Xaero 小地图路径点桥接 —— 往玩家的路径点集合里塞一个**临时**路径点，用完再删掉。
 *
 * <h2>为什么是纯反射</h2>
 * Xaero 是**可选**的第三方 mod（本项目不在 {@code fabric.mod.json} 里声明它，开发环境也装不了）。
 * 若在编译期引用 {@code xaero.*}，那么没装 Xaero 的玩家一进游戏就会
 * {@code NoClassDefFoundError}——这正是本项目在 Baritone 上踩过的坑
 * （见 {@code ModuleManager.init()} 里 BaritoneModule 的注释与问题清单的 #16）。
 * 所以这里一个 {@code xaero} 类型都不 import，全部走 {@code Class.forName} + 缓存反射成员。
 *
 * <h2>两代 API，都要认</h2>
 * Xaero 改过一次内部结构，本桥接**先试旧的、失败再试新的**（与参考项目一致）：
 * <table border="1">
 *   <tr><th></th><th>旧（XaeroMinimapSession）</th><th>新（BuiltInHudModules）</th></tr>
 *   <tr><td>入口</td><td>{@code xaero.common.XaeroMinimapSession.getCurrentSession()}</td>
 *       <td>{@code xaero.hud.minimap.BuiltInHudModules.MINIMAP.getCurrentSession()}</td></tr>
 *   <tr><td>取路径点集合</td><td>session → getMinimapProcessor → getSession → getWorldManager → getCurrentWorld → getCurrentWaypointSet</td>
 *       <td>session → getWorldManager → getCurrentWorld → getCurrentWaypointSet</td></tr>
 *   <tr><td>构造路径点</td><td>{@code Waypoint(int,int,int,String,String,int)}</td>
 *       <td>{@code Waypoint(int,int,int,String,String,WaypointColor,WaypointPurpose,boolean)}</td></tr>
 * </table>
 *
 * <h2>三个刻意的设计</h2>
 * <ol>
 *   <li><b>只删自己建的那一个</b>：{@link #remove} 拿到的是创建时存下来的
 *       {@code (waypoint, ownerSet, remove 方法)} 三元组，**从不按名字或坐标去搜** ——
 *       否则玩家自己起的同名路径点会被误删。</li>
 *   <li><b>先标 temporary 再 add</b>：Xaero 的存盘循环会跳过临时路径点，
 *       所以即使客户端崩溃，也不会在我们的小地图数据里留下垃圾。</li>
 *   <li><b>解析一次就缓存</b>：{@link #resolve()} 只在第一次调用时做类查找，
 *       之后的每个路径点都复用缓存好的 {@link Method}。</li>
 * </ol>
 *
 * <p><b>失败不是异常</b>：所有对外方法都返回 {@link Result} 而不是抛异常 ——
 * 没装 Xaero、玩家还没进世界、路径点集合还没建好，都是**正常情况**，
 * 调用方（{@code ElytraFlyPath}）据此给一条聊天提示即可，不该让功能炸掉。
 */
public final class XaeroWaypointBridge {

    public enum Status {
        /** 建好了 */
        CREATED,
        /** 删掉了 */
        REMOVED,
        /** 没找到 Xaero 的类（没装 / 版本不认识） */
        MISSING,
        /** Xaero 的会话还没准备好（例如还在主菜单） */
        SESSION_NOT_READY,
        /** 还没有当前路径点世界（例如刚进服还没初始化） */
        WORLD_NOT_READY,
        /** 路径点集合还没准备好 */
        SET_NOT_READY,
        /** 反射调用抛了异常 */
        FAILED
    }

    /** 操作结果。{@code handle} 只在 {@link Status#CREATED} 时非空。 */
    public record Result(Status status, String detail, WaypointHandle handle) {
        public boolean created() {
            return status == Status.CREATED;
        }

        public boolean removed() {
            return status == Status.REMOVED;
        }
    }

    /**
     * 一个路径点的身份凭据。
     *
     * <p>刻意做成不透明的：调用方只负责拿着它，删的时候原样交回来。
     * 字段全是 {@code Object} / {@code Method}，因为路径点与集合的类型只有运行时才知道。
     */
    public static final class WaypointHandle {
        private final Object waypoint;
        private final Object ownerSet;
        private final Method removeWaypoint;

        private WaypointHandle(Object waypoint, Object ownerSet, Method removeWaypoint) {
            this.waypoint = waypoint;
            this.ownerSet = ownerSet;
            this.removeWaypoint = removeWaypoint;
        }
    }

    /** 两代 API 的公共出口：只管"建"，删由 {@link WaypointHandle} 自己带着方法。 */
    private interface Access {
        Result create(BlockPos pos, String name, String initials, int colorId);
    }

    private volatile boolean resolved;
    private volatile Access access;
    private volatile String unavailableReason = "Xaero \u7c7b\u672a\u627e\u5230";

    /** Xaero 是否可用（解析失败会返回 false，不抛异常）。 */
    public boolean isAvailable() {
        this.resolve();
        return this.access != null;
    }

    /** 不可用的原因，用于聊天提示。 */
    public String unavailableReason() {
        this.resolve();
        return this.unavailableReason;
    }

    /**
     * 建一个临时路径点。
     *
     * @param colorId Xaero 的颜色下标 0~15（越界会被取模，见 {@code resolveColorResolver}）
     */
    public Result createTemporary(BlockPos pos, String name, String initials, int colorId) {
        this.resolve();
        Access local = this.access;
        if (local == null) {
            return result(Status.MISSING, this.unavailableReason);
        }
        return local.create(pos, name, initials, colorId);
    }

    /** 删掉**恰好这一个**路径点（不按名字/坐标搜）。 */
    public Result remove(WaypointHandle handle) {
        if (handle == null) {
            return result(Status.FAILED, "handle \u4e3a\u7a7a");
        }
        try {
            handle.removeWaypoint.invoke(handle.ownerSet, handle.waypoint);
            return result(Status.REMOVED, "");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return result(Status.FAILED, messageOf(e));
        }
    }

    /**
     * 先标 temporary 再 add —— 顺序不能反。
     *
     * <p>Xaero 的存盘循环判断的是"这个路径点是不是临时"，
     * 若先 add 再标，中间那一瞬（以及崩溃时）它会被当成玩家自己的路径点存进磁盘。
     */
    private static WaypointHandle addTemporary(Object waypoint, Object ownerSet, Method setTemporary,
                                               Method addWaypoint, Method removeWaypoint) throws ReflectiveOperationException {
        if (removeWaypoint == null) {
            // 找不到 remove 方法就宁可**不建**：建了却删不掉，会在玩家的小地图上留永久垃圾
            throw new NoSuchMethodException("\u8fd9\u4e2a Xaero \u7248\u672c\u4e0d\u652f\u6301\u79fb\u9664\u8def\u5f84\u70b9");
        }
        setTemporary.invoke(waypoint, true);
        addWaypoint.invoke(ownerSet, waypoint);
        return new WaypointHandle(waypoint, ownerSet, removeWaypoint);
    }

    private static Result result(Status status, String detail) {
        return new Result(status, detail, null);
    }

    /** 双检锁解析一次；两代都失败就把两次失败原因都记下来（便于玩家反馈版本不兼容）。 */
    private void resolve() {
        if (this.resolved) {
            return;
        }
        synchronized (this) {
            if (this.resolved) {
                return;
            }
            try {
                this.access = new LegacyAccess();
                this.unavailableReason = "";
            } catch (ReflectiveOperationException legacyFailure) {
                try {
                    this.access = new ModernAccess();
                    this.unavailableReason = "";
                } catch (ReflectiveOperationException modernFailure) {
                    this.access = null;
                    this.unavailableReason = "legacy=" + messageOf(legacyFailure)
                            + "; modern=" + messageOf(modernFailure);
                }
            }
            this.resolved = true;
        }
    }

    /** 旧版 Xaero：{@code XaeroMinimapSession} 静态取当前会话，路径点颜色是 int 下标。 */
    private static final class LegacyAccess implements Access {
        private final Method getCurrentSession;
        private final Constructor<?> waypointConstructor;
        private final Class<?> waypointClass;
        private final Method setTemporary;

        /** 会话类型要等真正进游戏才知道，所以这一层方法再缓存一次 */
        private volatile RuntimeMethods runtime;

        private LegacyAccess() throws ReflectiveOperationException {
            Class<?> sessionClass = Class.forName("xaero.common.XaeroMinimapSession");
            this.waypointClass = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            this.setTemporary = this.waypointClass.getMethod("setTemporary", boolean.class);
            this.getCurrentSession = sessionClass.getMethod("getCurrentSession");
            this.waypointConstructor = this.waypointClass.getConstructor(
                    int.class, int.class, int.class, String.class, String.class, int.class);
        }

        @Override
        public Result create(BlockPos pos, String name, String initials, int colorId) {
            try {
                Object currentSession = this.getCurrentSession.invoke(null);
                if (currentSession == null) {
                    return result(Status.SESSION_NOT_READY, "current session is null");
                }

                RuntimeMethods methods = this.runtime;
                if (methods == null || !methods.supports(currentSession)) {
                    methods = new RuntimeMethods(currentSession, this.waypointClass);
                    this.runtime = methods;
                }

                Object processor = methods.getMinimapProcessor.invoke(currentSession);
                Object minimapSession = methods.getSession.invoke(processor);
                if (minimapSession == null) {
                    return result(Status.SESSION_NOT_READY, "minimap session is null");
                }

                Object worldManager = methods.getWorldManager.invoke(minimapSession);
                Object currentWorld = methods.getCurrentWorld.invoke(worldManager);
                if (currentWorld == null) {
                    return result(Status.WORLD_NOT_READY, "current waypoint world is null");
                }

                Object waypointSet = methods.getCurrentWaypointSet.invoke(currentWorld);
                if (waypointSet == null) {
                    return result(Status.SET_NOT_READY, "current waypoint set is null");
                }

                Object waypoint = this.waypointConstructor.newInstance(
                        pos.getX(), pos.getY(), pos.getZ(), name, initials, colorId);
                return new Result(Status.CREATED, "", addTemporary(waypoint, waypointSet, this.setTemporary,
                        methods.addWaypoint, methods.removeWaypoint));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return result(Status.FAILED, messageOf(e));
            }
        }

        private static final class RuntimeMethods {
            private final Class<?> currentSessionClass;
            private final Method getMinimapProcessor;
            private final Method getSession;
            private final Method getWorldManager;
            private final Method getCurrentWorld;
            private final Method getCurrentWaypointSet;
            private final Method addWaypoint;
            private final Method removeWaypoint;

            private RuntimeMethods(Object currentSession, Class<?> waypointClass) throws ReflectiveOperationException {
                this.currentSessionClass = currentSession.getClass();
                this.getMinimapProcessor = this.currentSessionClass.getMethod("getMinimapProcessor");

                Class<?> processorClass = this.getMinimapProcessor.getReturnType();
                this.getSession = processorClass.getMethod("getSession");

                Class<?> minimapSessionClass = this.getSession.getReturnType();
                this.getWorldManager = minimapSessionClass.getMethod("getWorldManager");

                Class<?> worldManagerClass = this.getWorldManager.getReturnType();
                this.getCurrentWorld = worldManagerClass.getMethod("getCurrentWorld");

                Class<?> worldClass = this.getCurrentWorld.getReturnType();
                this.getCurrentWaypointSet = worldClass.getMethod("getCurrentWaypointSet");

                Class<?> setClass = this.getCurrentWaypointSet.getReturnType();
                this.addWaypoint = setClass.getMethod("add", waypointClass);
                this.removeWaypoint = findWaypointMethod(setClass, "remove", waypointClass);
            }

            private boolean supports(Object session) {
                return this.currentSessionClass.isInstance(session);
            }
        }
    }

    /** 新版 Xaero：{@code BuiltInHudModules.MINIMAP}，路径点颜色是枚举。 */
    private static final class ModernAccess implements Access {
        private final Object minimapModule;
        private final Method getCurrentSession;
        private final Class<?> waypointClass;
        private final Constructor<?> waypointConstructor;
        private final ColorResolver colorResolver;
        private final Object normalPurpose;
        private final Method setTemporary;

        private volatile ModernRuntimeMethods runtime;

        private ModernAccess() throws ReflectiveOperationException {
            Class<?> modulesClass = Class.forName("xaero.hud.minimap.BuiltInHudModules");
            Field minimapField = modulesClass.getField("MINIMAP");
            this.minimapModule = minimapField.get(null);
            this.getCurrentSession = this.minimapModule.getClass().getMethod("getCurrentSession");

            this.waypointClass = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            this.setTemporary = this.waypointClass.getMethod("setTemporary", boolean.class);
            Class<?> waypointColorClass = Class.forName("xaero.hud.minimap.waypoint.WaypointColor");
            Class<?> waypointPurposeClass = Class.forName("xaero.hud.minimap.waypoint.WaypointPurpose");
            this.colorResolver = resolveColorResolver(waypointColorClass);
            this.normalPurpose = waypointPurposeClass.getField("NORMAL").get(null);
            this.waypointConstructor = this.waypointClass.getConstructor(
                    int.class, int.class, int.class, String.class, String.class,
                    waypointColorClass, waypointPurposeClass, boolean.class);
        }

        @Override
        public Result create(BlockPos pos, String name, String initials, int colorId) {
            try {
                Object session = this.getCurrentSession.invoke(this.minimapModule);
                if (session == null) {
                    return result(Status.SESSION_NOT_READY, "current session is null");
                }

                ModernRuntimeMethods methods = this.runtime;
                if (methods == null || !methods.supports(session)) {
                    methods = new ModernRuntimeMethods(session, this.waypointClass);
                    this.runtime = methods;
                }

                Object worldManager = methods.getWorldManager.invoke(session);
                Object currentWorld = methods.getCurrentWorld.invoke(worldManager);
                if (currentWorld == null) {
                    return result(Status.WORLD_NOT_READY, "current waypoint world is null");
                }

                Object waypointSet = methods.getCurrentWaypointSet.invoke(currentWorld);
                if (waypointSet == null) {
                    return result(Status.SET_NOT_READY, "current waypoint set is null");
                }

                Object color = this.colorResolver.resolve(colorId);
                Object waypoint = this.waypointConstructor.newInstance(
                        pos.getX(), pos.getY(), pos.getZ(), name, initials, color, this.normalPurpose, false);
                return new Result(Status.CREATED, "", addTemporary(waypoint, waypointSet, this.setTemporary,
                        methods.addWaypoint, methods.removeWaypoint));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return result(Status.FAILED, messageOf(e));
            }
        }

        @FunctionalInterface
        private interface ColorResolver {
            Object resolve(int colorId) throws ReflectiveOperationException;
        }

        /**
         * 颜色枚举的取法在两个小版本间又变过：优先 {@code fromIndex(int)}，
         * 没有就退回 {@code values()[下标]}。下标一律取模，越界不抛异常。
         */
        private static ColorResolver resolveColorResolver(Class<?> colorClass) throws ReflectiveOperationException {
            try {
                Method fromIndex = colorClass.getMethod("fromIndex", int.class);
                return colorId -> fromIndex.invoke(null, Math.floorMod(colorId, 16));
            } catch (NoSuchMethodException ignored) {
                Method valuesMethod = colorClass.getMethod("values");
                Object[] values = (Object[])valuesMethod.invoke(null);
                if (values.length == 0) {
                    throw new NoSuchMethodException("WaypointColor has no values");
                }
                return colorId -> values[Math.floorMod(colorId, Math.min(16, values.length))];
            }
        }

        private static final class ModernRuntimeMethods {
            private final Class<?> sessionClass;
            private final Method getWorldManager;
            private final Method getCurrentWorld;
            private final Method getCurrentWaypointSet;
            private final Method addWaypoint;
            private final Method removeWaypoint;

            private ModernRuntimeMethods(Object session, Class<?> waypointClass) throws ReflectiveOperationException {
                this.sessionClass = session.getClass();
                this.getWorldManager = this.sessionClass.getMethod("getWorldManager");

                Class<?> worldManagerClass = this.getWorldManager.getReturnType();
                this.getCurrentWorld = worldManagerClass.getMethod("getCurrentWorld");

                Class<?> worldClass = this.getCurrentWorld.getReturnType();
                this.getCurrentWaypointSet = worldClass.getMethod("getCurrentWaypointSet");

                Class<?> setClass = this.getCurrentWaypointSet.getReturnType();
                this.addWaypoint = setClass.getMethod("add", waypointClass);
                this.removeWaypoint = findWaypointMethod(setClass, "remove", waypointClass);
            }

            private boolean supports(Object session) {
                return this.sessionClass.isInstance(session);
            }
        }
    }

    /**
     * 找 remove 方法：先按精确类型，再退一步按 {@code Object}。
     *
     * <p>两代 Xaero 的集合实现里，{@code remove} 的参数类型不总是 {@code Waypoint}
     * （有的是重载成 {@code Object} 的老实现），所以两种都试。
     * 都找不到就返回 null —— 由 {@link #addTemporary} 决定"宁可不建"。
     */
    private static Method findWaypointMethod(Class<?> type, String name, Class<?> waypointClass) {
        try {
            return type.getMethod(name, waypointClass);
        } catch (NoSuchMethodException ignored) {
            try {
                return type.getMethod(name, Object.class);
            } catch (NoSuchMethodException unsupported) {
                return null;
            }
        }
    }

    private static String messageOf(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }
}
