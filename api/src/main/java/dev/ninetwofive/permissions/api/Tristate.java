package dev.ninetwofive.permissions.api;

import org.jetbrains.annotations.NotNull;

/** The result of a permission lookup: granted, denied, or not set anywhere. */
public enum Tristate {
    /** Granted. */
    TRUE,
    /** Explicitly denied, for example by a negated node. */
    FALSE,
    /** Not set by any group or the player. Bukkit defaults (op, plugin.yml) then decide. */
    UNDEFINED;

    /**
     * Converts a nullable boolean.
     *
     * @param value the value, or {@code null}
     * @return the tristate
     */
    public static @NotNull Tristate of(Boolean value) {
        return value == null ? UNDEFINED : value ? TRUE : FALSE;
    }

    /**
     * Returns this value as a boolean, using {@code fallback} when undefined.
     *
     * @param fallback the value to use for {@link #UNDEFINED}
     * @return the boolean value
     */
    public boolean asBoolean(boolean fallback) {
        return this == UNDEFINED ? fallback : this == TRUE;
    }
}
