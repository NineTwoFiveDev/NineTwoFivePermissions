package dev.ninetwofive.permissions.listener;

import dev.ninetwofive.permissions.PermissionService;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Loads data during the async pre-login (so joining never waits on the database on the main thread), injects it
 * as early as possible, and refreshes it on world changes.
 */
public final class ConnectionListener implements Listener {

    private final PermissionService service;
    private final Logger logger;

    /**
     * @param service the service
     * @param logger  the plugin logger
     */
    public ConnectionListener(@NotNull PermissionService service, @NotNull Logger logger) {
        this.service = service;
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            service.loadOnline(event.getUniqueId(), event.getName());
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "Could not load permissions for " + event.getName(), e);
            // Joining without permissions could hand out the wrong rights; refuse instead.
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("Your permissions could not be loaded. Please try again shortly.",
                            NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLoginResult(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            service.forget(event.getUniqueId());
        }
    }

    // Still fired by Paper; injecting here means checks made by other plugins during login already see our data.
    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLogin(PlayerLoginEvent event) {
        service.attach(event.getPlayer());
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoginResult(PlayerLoginEvent event) {
        if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) {
            service.detach(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (service.snapshot(event.getPlayer().getUniqueId()) == null) {
            service.attach(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        service.detach(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        service.recalculate(event.getPlayer());
    }
}
