package dev.ninetwofive.permissions.model;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * An ordered ladder of groups for /perm promote and demote, such as {@code default -> member -> vip}.
 *
 * @param name   the track name
 * @param groups the groups, lowest first
 */
public record Track(@NotNull String name, @NotNull List<String> groups) {

    /** Validates and copies. */
    public Track {
        Node.requireName(name);
        groups = List.copyOf(groups);
        if (groups.isEmpty()) {
            throw new IllegalArgumentException("A track needs at least one group");
        }
        if (groups.stream().distinct().count() != groups.size()) {
            throw new IllegalArgumentException("A track cannot list a group twice");
        }
    }
}
