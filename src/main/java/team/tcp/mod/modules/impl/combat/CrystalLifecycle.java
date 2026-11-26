// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/combat/CrystalLifecycle.java
package team.tcp.mod.modules.impl.combat;

import java.util.LinkedHashMap;
import java.util.Map;

/** 有界服务端生命周期；本地隐藏不是消失确认，时钟由调用者注入以便独立测试。 */
public final class CrystalLifecycle {
    private static final int LIMIT = 256;
    private static final long TIMEOUT_MS = 1500;
    private final Map<Long, Long> placements = new LinkedHashMap<>();
    private final Map<Integer, Entry> entities = new LinkedHashMap<>();
    private record Entry(long position, long seen, long attacked, boolean own, boolean gone, boolean replaced) { }

    public synchronized void clear() { placements.clear(); entities.clear(); }
    public synchronized void expire(long now) {
        placements.values().removeIf(time -> now - time >= TIMEOUT_MS);
        entities.values().removeIf(entry -> now - Math.max(entry.seen, entry.attacked) >= TIMEOUT_MS);
    }
    public synchronized void placed(long position, long now) {
        expire(now);
        for (var pair : entities.entrySet()) {
            Entry entry = pair.getValue();
            if (entry.position == position && entry.attacked >= 0 && !entry.gone)
                pair.setValue(new Entry(entry.position, entry.seen, entry.attacked, entry.own, false, true));
        }
        placements.put(position, now);
        trim(placements);
    }
    public synchronized void spawned(int id, long position, long now) {
        expire(now);
        Entry old = entities.get(id);
        if (old != null && old.position == position) {
            if (!old.gone) entities.put(id, new Entry(position, now, old.attacked, old.own, false, old.replaced));
            return;
        }
        // 同位置的新实体是上一代消失的额外证据，避免旧 tombstone 挡住连续快放。
        for (var pair : entities.entrySet()) {
            Entry entry = pair.getValue();
            if (pair.getKey() != id && entry.position == position && entry.attacked >= 0)
                pair.setValue(new Entry(entry.position, now, entry.attacked, entry.own, true, entry.replaced));
        }
        entities.put(id, new Entry(position, now, -1, placements.remove(position) != null, false, false));
        trim(entities);
    }
    public synchronized boolean own(int id) {
        Entry entry = entities.get(id);
        return entry != null && entry.own && !entry.gone;
    }
    public synchronized boolean attacked(int id, long now) {
        Entry entry = entities.get(id);
        return entry != null && (entry.gone || (entry.attacked >= 0 && now - entry.attacked < 250));
    }
    public synchronized void attackSent(int id, long now) {
        Entry entry = entities.get(id);
        if (entry != null) entities.put(id, new Entry(entry.position, entry.seen, now, entry.own, false, entry.replaced));
    }
    public synchronized void disappeared(int id, long now) {
        Entry entry = entities.get(id);
        if (entry != null) entities.put(id, new Entry(entry.position, now, entry.attacked, entry.own, true, entry.replaced));
    }
    public synchronized boolean occupied(long position, long now) {
        expire(now);
        if (placements.containsKey(position)) return true;
        for (Entry entry : entities.values()) if (entry.position == position && !entry.gone && (entry.attacked < 0 || entry.replaced)) return true;
        return false;
    }
    public synchronized int size() { return placements.size() + entities.size(); }
    private static <K, V> void trim(Map<K, V> map) {
        if (map.size() > LIMIT) map.remove(map.keySet().iterator().next());
    }
}
