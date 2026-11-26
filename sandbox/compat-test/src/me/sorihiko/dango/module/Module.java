package me.sorihiko.dango.module;

public abstract class Module {
    private final String name;
    private boolean enabled;

    protected Module(String name, boolean enabled) {
        this.name = name;
        this.enabled = enabled;
    }

    public String getName() {
        return this.name;
    }

    public boolean getEnabled() {
        return this.enabled;
    }
}
