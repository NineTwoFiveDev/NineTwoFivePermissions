package dev.ninetwofive.permissions.api.event;

import dev.ninetwofive.permissions.api.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Called after an online player's data was rebuilt: they joined, changed world, or their permissions, groups,
 * prefix, suffix or meta changed. Listen to refresh chat names, tab lists or cached limits. May be called
 * asynchronously; check {@link #isAsynchronous()}.
 */
public final class PlayerDataRecalculateEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final PlayerData data;

    /**
     * @param player the player
     * @param data   the new data
     * @param async  whether the event is called off the main thread
     */
    public PlayerDataRecalculateEvent(@NotNull Player player, @NotNull PlayerData data, boolean async) {
        super(player, async);
        this.data = data;
    }

    /** @return the new data */
    public @NotNull PlayerData data() {
        return data;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    /** @return the handler list */
    public static @NotNull HandlerList getHandlerList() {
        return HANDLERS;
    }
}
