package dev.ninetwofive.permissions.model;

import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** A player's own nodes. Players with no nodes are in the default group and are not stored. */
public final class User extends PermissionHolder {

    private final UUID id;
    private volatile String name;

    /**
     * @param id   the player id
     * @param name the last known name, or {@code null}
     */
    public User(@NotNull UUID id, @Nullable String name) {
        this.id = id;
        this.name = name;
    }

    /** @return the player id */
    public @NotNull UUID id() {
        return id;
    }

    /** @return the last known name, or {@code null} */
    public @Nullable String name() {
        return name;
    }

    /** @param name the latest name */
    public void name(@Nullable String name) {
        this.name = name;
    }

    @Override
    public @NotNull String displayName() {
        return name == null ? id.toString() : name;
    }
}
