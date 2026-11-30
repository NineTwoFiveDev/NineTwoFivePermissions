package dev.ninetwofive.permissions.calc;

import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Group;
import dev.ninetwofive.permissions.model.Node;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Flattens a player's nodes and everything they inherit into a {@link Snapshot}.
 *
 * <p>Rules, in order of precedence:</p>
 * <ol>
 *     <li>The player's own nodes beat any group's.</li>
 *     <li>Groups are walked depth-first: a parent with a higher weight (and everything it inherits) is visited
 *     before a lower-weight sibling. The first value found for a node wins.</li>
 *     <li>On one holder, a node with a world or server context beats the same node without one.</li>
 *     <li>Prefix and suffix: the highest priority anywhere wins; on a tie, the one found first.</li>
 *     <li>Explicit nodes beat child permissions expanded from plugin.yml.</li>
 * </ol>
 * A player with no group nodes that apply is in the default group.
 */
public final class Resolver {

    /** Expands a granted permission into its plugin.yml children ({@code child -> value}). */
    @FunctionalInterface
    public interface ChildProvider {
        /**
         * @param permission a permission
         * @return its children, or an empty map
         */
        @NotNull Map<String, Boolean> children(@NotNull String permission);
    }

    private static final Comparator<Node> MOST_SPECIFIC_FIRST =
            Comparator.comparingInt((Node node) -> node.context().specificity()).reversed();

    private final Function<String, Group> groups;
    private final String defaultGroup;
    private final ChildProvider children;

    /**
     * @param groups       looks a group up by name; returns {@code null} for unknown groups
     * @param defaultGroup the group players are in when they have no other
     * @param children     child expansion, or {@code null} to skip it
     */
    public Resolver(@NotNull Function<String, Group> groups, @NotNull String defaultGroup,
            @Nullable ChildProvider children) {
        this.groups = groups;
        this.defaultGroup = defaultGroup;
        this.children = children;
    }

    /**
     * @param playerId  the player
     * @param userNodes the player's own nodes
     * @param where     the player's context
     * @param now       epoch millis, to skip expired nodes
     * @return the snapshot
     */
    public @NotNull Snapshot resolve(@NotNull UUID playerId, @NotNull List<Node> userNodes, @NotNull Context where,
            long now) {
        Walk walk = new Walk(where, now);
        List<String> direct = walk.visit(userNodes);
        if (direct.isEmpty()) {
            direct = List.of(defaultGroup);
        }
        List<Group> directGroups = sortedGroups(direct);
        String primary = directGroups.isEmpty() ? defaultGroup : directGroups.getFirst().name();
        for (Group group : directGroups) {
            walk.descend(group);
        }
        if (children != null) {
            walk.expandChildren();
        }
        List<Group> all = new ArrayList<>(walk.visited.size());
        for (String name : walk.visited) {
            Group group = groups.apply(name);
            if (group != null) {
                all.add(group);
            }
        }
        all.sort(Comparator.comparingInt(Group::weight).reversed());
        List<String> names = new ArrayList<>(all.size());
        for (Group group : all) {
            names.add(group.name());
        }
        return new Snapshot(playerId, primary, names, walk.permissions,
                walk.prefix == null ? null : walk.prefix.text(), walk.suffix == null ? null : walk.suffix.text(),
                walk.meta, walk.validUntil);
    }

    private List<Group> sortedGroups(List<String> names) {
        List<Group> found = new ArrayList<>(names.size());
        for (String name : names) {
            Group group = groups.apply(name);
            if (group != null) {
                found.add(group);
            }
        }
        // Stable sort: equal weights keep the order they were added in.
        found.sort(Comparator.comparingInt(Group::weight).reversed());
        return found;
    }

    private final class Walk {
        private final Context where;
        private final long now;
        private final Map<String, Boolean> permissions = new HashMap<>();
        private final Map<String, String> meta = new LinkedHashMap<>();
        private final Set<String> visited = new java.util.LinkedHashSet<>();
        private Node prefix;
        private Node suffix;
        private long validUntil = Long.MAX_VALUE;

        Walk(Context where, long now) {
            this.where = where;
            this.now = now;
        }

        /** Applies one holder's nodes and returns the groups it inherits from. */
        List<String> visit(List<Node> nodes) {
            List<Node> applicable = new ArrayList<>(nodes.size());
            for (Node node : nodes) {
                if (node.isExpired(now) || !node.context().appliesIn(where)) {
                    continue;
                }
                if (node.isTemporary()) {
                    validUntil = Math.min(validUntil, node.expiry());
                }
                applicable.add(node);
            }
            applicable.sort(MOST_SPECIFIC_FIRST);
            List<String> parents = new ArrayList<>();
            for (Node node : applicable) {
                switch (node.type()) {
                    case PERMISSION -> permissions.putIfAbsent(node.key(), node.value());
                    case GROUP -> {
                        if (node.value() && !parents.contains(node.name())) {
                            parents.add(node.name());
                        }
                    }
                    case PREFIX -> {
                        if (node.value() && (prefix == null || node.number() > prefix.number())) {
                            prefix = node;
                        }
                    }
                    case SUFFIX -> {
                        if (node.value() && (suffix == null || node.number() > suffix.number())) {
                            suffix = node;
                        }
                    }
                    case META -> {
                        if (node.value()) {
                            meta.putIfAbsent(node.name(), node.text());
                        }
                    }
                    case WEIGHT -> {
                        // Only orders groups.
                    }
                }
            }
            return parents;
        }

        void descend(Group group) {
            if (!visited.add(group.name())) {
                return; // Already applied, or an inheritance loop.
            }
            for (Group parent : sortedGroups(visit(group.nodes()))) {
                descend(parent);
            }
        }

        void expandChildren() {
            Map<String, Boolean> explicit = new HashMap<>(permissions);
            Set<String> seen = new HashSet<>();
            for (Map.Entry<String, Boolean> entry : explicit.entrySet()) {
                expand(entry.getKey(), entry.getValue(), seen, 0);
            }
        }

        private void expand(String permission, boolean value, Set<String> seen, int depth) {
            if (depth > 32 || !seen.add(permission + ":" + value)) {
                return;
            }
            for (Map.Entry<String, Boolean> child : children.children(permission).entrySet()) {
                // Bukkit's rule: a negated parent flips its children.
                boolean childValue = child.getValue() == value;
                String key = child.getKey().toLowerCase(java.util.Locale.ROOT);
                permissions.putIfAbsent(key, childValue);
                expand(key, childValue, seen, depth + 1);
            }
        }
    }

    /** @return the default group name */
    public @NotNull String defaultGroup() {
        return defaultGroup;
    }

}
