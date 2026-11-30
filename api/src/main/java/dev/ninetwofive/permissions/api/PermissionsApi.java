package dev.ninetwofive.permissions.api;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The NineTwoFivePermissions API. Get it with {@link Permissions#api()}.
 *
 * <p>Read methods for online players are in-memory lookups and safe on any thread. Methods returning a
 * {@link CompletableFuture} touch storage and complete off the main thread; never {@code join()} them on the main
 * thread.</p>
 */
public interface PermissionsApi {

    /**
     * Returns an online player's resolved data. Cheap: a map lookup.
     *
     * @param player the player
     * @return the data (empty, default-group data if the player has not finished joining)
     */
    @NotNull PlayerData data(@NotNull Player player);

    /**
     * Loads and resolves a player's data whether or not they are online. Online players are answered from
     * memory; offline players are read from storage and resolved without a world context.
     *
     * @param playerId the player's id
     * @return the data
     */
    @NotNull CompletableFuture<PlayerData> loadData(@NotNull UUID playerId);

    /** @param player the player @return the prefix, or {@code null} */
    default @Nullable String prefix(@NotNull Player player) {
        return data(player).prefix();
    }

    /** @param player the player @return the suffix, or {@code null} */
    default @Nullable String suffix(@NotNull Player player) {
        return data(player).suffix();
    }

    /** @param player the player @return the primary group */
    default @NotNull String primaryGroup(@NotNull Player player) {
        return data(player).primaryGroup();
    }

    /**
     * @param player the player
     * @param key    the meta key
     * @return the meta value, or {@code null}
     */
    default @Nullable String meta(@NotNull Player player, @NotNull String key) {
        return data(player).meta(key);
    }

    /**
     * @param player the player
     * @param group  the group
     * @return whether the player is in the group, directly or inherited
     */
    default boolean inGroup(@NotNull Player player, @NotNull String group) {
        return data(player).inGroup(group);
    }

    /**
     * See {@link PlayerData#limit(String, int)}.
     *
     * @param player   the player
     * @param key      the limit key
     * @param fallback the default limit
     * @return the limit
     */
    default int limit(@NotNull Player player, @NotNull String key, int fallback) {
        return data(player).limit(key, fallback);
    }

    /**
     * @param name a group name (case-insensitive)
     * @return the group, if it exists
     */
    @NotNull Optional<GroupInfo> group(@NotNull String name);

    /** @return every group, highest weight first */
    @NotNull List<GroupInfo> groups();

    /**
     * Adds a player to a group, saving to storage and updating them if online.
     *
     * @param playerId the player
     * @param group    the group, which must exist
     * @param duration how long, or {@code null} for permanent
     * @return completes when saved; fails with {@link IllegalArgumentException} for an unknown group
     */
    @NotNull CompletableFuture<Void> addGroup(@NotNull UUID playerId, @NotNull String group,
            @Nullable Duration duration);

    /**
     * Removes a player from a group (global context).
     *
     * @param playerId the player
     * @param group    the group
     * @return completes with whether the player was in the group directly
     */
    @NotNull CompletableFuture<Boolean> removeGroup(@NotNull UUID playerId, @NotNull String group);

    /**
     * Sets a permission on a player (global context).
     *
     * @param playerId   the player
     * @param permission the node
     * @param value      {@code true} to grant, {@code false} to deny
     * @param duration   how long, or {@code null} for permanent
     * @return completes when saved
     */
    @NotNull CompletableFuture<Void> setPermission(@NotNull UUID playerId, @NotNull String permission,
            boolean value, @Nullable Duration duration);

    /**
     * Removes a permission from a player (global context).
     *
     * @param playerId   the player
     * @param permission the node
     * @return completes with whether it was set
     */
    @NotNull CompletableFuture<Boolean> unsetPermission(@NotNull UUID playerId, @NotNull String permission);

    /**
     * Sets or clears a meta value on a player (global context).
     *
     * @param playerId the player
     * @param key      the meta key
     * @param value    the value, or {@code null} to remove it
     * @return completes when saved
     */
    @NotNull CompletableFuture<Void> setMeta(@NotNull UUID playerId, @NotNull String key, @Nullable String value);
}
