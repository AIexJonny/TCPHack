package me.sorihiko.dango.module;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ModuleManager {
    private final Map<String, List<Module>> modules = new LinkedHashMap<>();

    public Map<String, List<Module>> getModules() {
        return this.modules;
    }
}
