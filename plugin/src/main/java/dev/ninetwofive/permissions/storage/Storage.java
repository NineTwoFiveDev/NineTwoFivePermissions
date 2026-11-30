package dev.ninetwofive.permissions.storage;

import dev.ninetwofive.permissions.model.Node;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where groups, players and tracks are kept. Every method blocks and may throw {@link StorageException}, so call
 * them off the main thread. Implementations must be safe to call from several threads.
 */
public interface Storage extends AutoCloseable {

    /** @return every group's nodes, by group name */
    @NotNull Map<String, List<Node>> loadGroups();

    /**
     * Creates or replaces a group.
     *
     * @param name  the group
     * @param nodes all of its nodes
     */
    void saveGroup(@NotNull String name, @NotNull List<Node> nodes);

    /** @param name the group to delete, with its nodes */
    void deleteGroup(@NotNull String name);

    /**
     * @param playerId the player
     * @return the player's nodes (empty if unknown)
     */
    @NotNull List<Node> loadUser(@NotNull UUID playerId);

    /**
     * Replaces a player's nodes. An empty list deletes them.
     *
     * @param playerId the player
     * @param nodes    all of the player's nodes
     */
    void saveUser(@NotNull UUID playerId, @NotNull List<Node> nodes);

    /** @return every player with at least one node, and their nodes */
    @NotNull Map<UUID, List<Node>> loadAllUsers();

    /**
     * @param group a group name
     * @return players who have the group directly, in any context
     */
    @NotNull List<UUID> usersInGroup(@NotNull String group);

    /**
     * Records a player's current name, for offline lookups.
     *
     * @param playerId the player
     * @param name     the name
     */
    void saveName(@NotNull UUID playerId, @NotNull String name);

    /**
     * @param name a player name (case-insensitive)
     * @return the id last seen with that name
     */
    @NotNull Optional<UUID> lookupId(@NotNull String name);

    /**
     * @param playerId a player
     * @return the last name seen, or {@code null}
     */
    @Nullable String lookupName(@NotNull UUID playerId);

    /** @return every track, by name */
    @NotNull Map<String, List<String>> loadTracks();

    /**
     * @param name   the track
     * @param groups its groups, lowest first
     */
    void saveTrack(@NotNull String name, @NotNull List<String> groups);

    /** @param name the track to delete */
    void deleteTrack(@NotNull String name);

    @Override
    void close();
}
