package dev.ninetwofive.permissions.calc;

import dev.ninetwofive.permissions.api.PlayerData;
import dev.ninetwofive.permissions.api.Tristate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A player's flattened data. Built once by {@link Resolver}; every lookup afterwards is a hash map read. Results
 * of wildcard lookups are memoised, so each distinct node is worked out at most once per snapshot.
 */
public final class Snapshot implements PlayerData {

    private final UUID playerId;
    private final String primaryGroup;
    private final List<String> groups;
    private final Set<String> groupSet;
    private final Map<String, Boolean> permissions;
    private final boolean hasWildcards;
    private final String prefix;
    private final String suffix;
    private final Map<String, String> meta;
    private final long validUntil;

    private final Map<String, Tristate> checkCache = new ConcurrentHashMap<>();
    private final Map<String, Integer> limitCache = new ConcurrentHashMap<>();

    Snapshot(UUID playerId, String primaryGroup, List<String> groups, Map<String, Boolean> permissions,
            String prefix, String suffix, Map<String, String> meta, long validUntil) {
        this.playerId = playerId;
        this.primaryGroup = primaryGroup;
        this.groups = List.copyOf(groups);
        this.groupSet = Set.copyOf(groups);
        this.permissions = Map.copyOf(permissions);
        boolean wildcards = false;
        for (String key : permissions.keySet()) {
            if (key.endsWith("*")) {
                wildcards = true;
                break;
            }
        }
        this.hasWildcards = wildcards;
        this.prefix = prefix;
        this.suffix = suffix;
        this.meta = Map.copyOf(meta);
        this.validUntil = validUntil;
    }

    /**
     * @param playerId the player
     * @param defaultGroup the default group's name
     * @return data with no permissions, used before a player's data has loaded
     */
    public static @NotNull Snapshot empty(@NotNull UUID playerId, @NotNull String defaultGroup) {
        return new Snapshot(playerId, defaultGroup, List.of(defaultGroup), Map.of(), null, null, Map.of(),
                Long.MAX_VALUE);
    }

    @Override
    public @NotNull UUID playerId() {
        return playerId;
    }

    @Override
    public @NotNull String primaryGroup() {
        return primaryGroup;
    }

    @Override
    public @NotNull List<String> groups() {
        return groups;
    }

    @Override
    public boolean inGroup(@NotNull String group) {
        return groupSet.contains(group.toLowerCase(Locale.ROOT));
    }

    /** @return the groups as a set, for deciding which players a group edit affects */
    public @NotNull Set<String> groupSet() {
        return groupSet;
    }

    /** @return every exact node (including wildcard keys and expanded children) and its value */
    public @NotNull Map<String, Boolean> permissions() {
        return permissions;
    }

    /** @return epoch millis when a temporary node in this snapshot expires, or {@link Long#MAX_VALUE} */
    public long validUntil() {
        return validUntil;
    }

    @Override
    public @NotNull Tristate check(@NotNull String permission) {
        Tristate cached = checkCache.get(permission);
        if (cached != null) {
            return cached;
        }
        Tristate result = compute(permission.toLowerCase(Locale.ROOT));
        checkCache.put(permission, result);
        return result;
    }

    private Tristate compute(String node) {
        Boolean exact = permissions.get(node);
        if (exact != null || !hasWildcards) {
            return Tristate.of(exact);
        }
        // a.b.c -> a.b.* -> a.* -> *
        String current = node;
        int dot;
        while ((dot = current.lastIndexOf('.')) > 0) {
            current = current.substring(0, dot);
            Boolean wildcard = permissions.get(current + ".*");
            if (wildcard != null) {
                return Tristate.of(wildcard);
            }
        }
        return Tristate.of(permissions.get("*"));
    }

    @Override
    public @Nullable String prefix() {
        return prefix;
    }

    @Override
    public @Nullable String suffix() {
        return suffix;
    }

    @Override
    public @Nullable String meta(@NotNull String key) {
        return meta.get(key.toLowerCase(Locale.ROOT));
    }

    @Override
    public @NotNull Map<String, String> allMeta() {
        return meta;
    }

    @Override
    public int metaInt(@NotNull String key, int fallback) {
        String value = meta(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public int limit(@NotNull String key, int fallback) {
        String lower = key.toLowerCase(Locale.ROOT);
        Integer cached = limitCache.get(lower);
        if (cached == null) {
            cached = computeLimit(lower);
            limitCache.put(lower, cached);
        }
        return cached == Integer.MIN_VALUE ? fallback : cached;
    }

    private int computeLimit(String key) {
        String metaValue = meta.get(key);
        if (metaValue != null) {
            try {
                return Integer.parseInt(metaValue.trim());
            } catch (NumberFormatException ignored) {
                // Fall through to nodes.
            }
        }
        String base = key + ".";
        if (Boolean.TRUE.equals(permissions.get(base + "unlimited"))) {
            return UNLIMITED;
        }
        int best = Integer.MIN_VALUE;
        for (Map.Entry<String, Boolean> entry : permissions.entrySet()) {
            String node = entry.getKey();
            if (entry.getValue() && node.length() > base.length() && node.startsWith(base)) {
                try {
                    best = Math.max(best, Integer.parseInt(node.substring(base.length())));
                } catch (NumberFormatException ignored) {
                    // Not a numbered node.
                }
            }
        }
        return best;
    }
}
