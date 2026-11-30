package dev.ninetwofive.permissions.model;

import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where a node applies, or where a player is. {@code null} fields mean "any". Names are lower case.
 *
 * @param world  the world, or {@code null}
 * @param server the server name from config.yml, or {@code null}
 */
public record Context(@Nullable String world, @Nullable String server) {

    /** Applies everywhere. */
    public static final Context GLOBAL = new Context(null, null);

    /**
     * Normalises names: lower case, and blank or {@code global} becomes {@code null}.
     */
    public Context {
        world = normalise(world);
        server = normalise(server);
    }

    private static String normalise(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() || trimmed.equals("global") ? null : trimmed;
    }

    /** @return {@code true} if both fields are "any" */
    public boolean isGlobal() {
        return world == null && server == null;
    }

    /** @return how many fields are set; more specific nodes beat less specific ones on the same holder */
    public int specificity() {
        return (world == null ? 0 : 1) + (server == null ? 0 : 1);
    }

    /**
     * Whether a node with this context applies to a player in {@code where}.
     *
     * @param where the player's context; a {@code null} field there (offline lookups) only matches "any"
     * @return whether it applies
     */
    public boolean appliesIn(@NotNull Context where) {
        return (world == null || world.equals(where.world)) && (server == null || server.equals(where.server));
    }

    @Override
    public @NotNull String toString() {
        if (isGlobal()) {
            return "global";
        }
        StringBuilder out = new StringBuilder();
        if (server != null) {
            out.append("server=").append(server);
        }
        if (world != null) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append("world=").append(world);
        }
        return out.toString();
    }
}
