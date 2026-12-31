package io.github.ik4w4.lotus.core.data;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Player cache: by UUID, plus case-insensitive name lookup for offline pay. */
public final class PlayerStore {

    private final Map<UUID, PlayerData> byUuid = new ConcurrentHashMap<UUID, PlayerData>();
    private final Map<String, UUID> byName = new ConcurrentHashMap<String, UUID>();

    public void put(PlayerData data) {
        byUuid.put(data.getUuid(), data);
        // Drop stale name mappings on rename, or /pay <old name> would
        // keep resolving to this player forever. The same instance is
        // often mutated then re-put, so scan instead of diffing objects.
        String current = data.getName() == null
                ? null : data.getName().toLowerCase();
        java.util.Iterator<java.util.Map.Entry<String, UUID>> it =
                byName.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<String, UUID> entry = it.next();
            if (entry.getValue().equals(data.getUuid())
                    && !entry.getKey().equals(current)) {
                it.remove();
            }
        }
        if (current != null) {
            byName.put(current, data.getUuid());
        }
    }

    public PlayerData get(UUID uuid) {
        return uuid == null ? null : byUuid.get(uuid);
    }

    /** Known player by name (online or offline), or null when never seen. */
    public PlayerData getByName(String name) {
        if (name == null) {
            return null;
        }
        UUID uuid = byName.get(name.toLowerCase());
        return uuid == null ? null : byUuid.get(uuid);
    }

    public int size() {
        return byUuid.size();
    }

    public Iterable<PlayerData> all() {
        return byUuid.values();
    }
}
