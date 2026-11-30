package dev.ninetwofive.permissions.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Everything resolved for one player: groups, permissions, prefix, suffix and meta. A snapshot is immutable and
 * thread safe. It is rebuilt whenever the player's data, one of their groups, or their world changes, so do not
 * keep it for long; ask {@link PermissionsApi#data} again instead (that call is a map lookup).
 */
public interface PlayerData {

    /** Returned by {@link #limit} when the player has {@code <key>.unlimited}. */
    int UNLIMITED = Integer.MAX_VALUE;

    /** @return the player's id */
    @NotNull UUID playerId();

    /** @return the highest-weight group the player is directly in ({@code default} if none) */
    @NotNull String primaryGroup();

    /** @return every group the player has, including inherited ones, highest weight first */
    @NotNull List<String> groups();

    /**
     * @param group a group name (case-insensitive)
     * @return whether the player has the group directly or through inheritance
     */
    boolean inGroup(@NotNull String group);

    /**
     * Looks up a permission, honouring wildcards ({@code a.b.*}, {@code *}) and negated nodes.
     *
     * @param permission the permission node
     * @return the value, or {@link Tristate#UNDEFINED} if nothing sets it
     */
    @NotNull Tristate check(@NotNull String permission);

    /**
     * @param permission the permission node
     * @return {@code true} only if the node is granted by this plugin's data (ignores op and plugin.yml defaults;
     *         use {@code Player#hasPermission} for the full answer)
     */
    default boolean has(@NotNull String permission) {
        return check(permission) == Tristate.TRUE;
    }

    /** @return the highest-priority prefix, or {@code null}. The text is returned exactly as it was set. */
    @Nullable String prefix();

    /** @return the highest-priority suffix, or {@code null}. The text is returned exactly as it was set. */
    @Nullable String suffix();

    /**
     * @param key a meta key (case-insensitive)
     * @return the value, or {@code null}. The player's own value beats their groups' values.
     */
    @Nullable String meta(@NotNull String key);

    /** @return every meta value that applies, keyed by lower-case key */
    @NotNull Map<String, String> allMeta();

    /**
     * Reads a meta value as a whole number.
     *
     * @param key      a meta key
     * @param fallback returned when the key is missing or not a number
     * @return the value
     */
    int metaInt(@NotNull String key, int fallback);

    /**
     * The shared rule every NineTwoFive plugin uses for limits such as homes or claims. In order:
     * <ol>
     *     <li>meta {@code <key>} if it is a number, for example meta {@code basics.homes = 5};</li>
     *     <li>{@link #UNLIMITED} if {@code <key>.unlimited} is granted;</li>
     *     <li>the highest {@code n} among granted nodes {@code <key>.<n>}, for example {@code basics.homes.3};</li>
     *     <li>otherwise {@code fallback}.</li>
     * </ol>
     * Wildcards do not grant numbered limits, so an admin with {@code *} still gets {@code fallback}
     * unless they also have {@code <key>.unlimited} or a number.
     *
     * @param key      the limit key, such as {@code basics.homes}
     * @param fallback the limit when nothing sets one
     * @return the limit
     */
    int limit(@NotNull String key, int fallback);
}
