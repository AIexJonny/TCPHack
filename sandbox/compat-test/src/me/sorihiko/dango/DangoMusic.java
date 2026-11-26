package me.sorihiko.dango;

import me.sorihiko.dango.module.ModuleManager;

/** 与真 jar 同签名的替身：static instance + getModuleManager() */
public final class DangoMusic {
    private static DangoMusic instance;
    private final ModuleManager moduleManager = new ModuleManager();

    private DangoMusic() {
    }

    public ModuleManager getModuleManager() {
        return this.moduleManager;
    }

    public static void fakeStart(boolean islandEnabled, float scale) {
        DangoMusic d = new DangoMusic();
        d.moduleManager.getModules().put("MUSIC",
                java.util.Collections.singletonList(
                        new me.sorihiko.dango.module.impls.music.DynamicIslandModule(islandEnabled, scale)));
        instance = d;
    }

    public static void fakeStop() {
        instance = null;
    }
}
