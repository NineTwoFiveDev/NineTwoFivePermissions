package dev.ninetwofive.permissions.inject;

import dev.ninetwofive.permissions.calc.Snapshot;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Applies snapshots to players. Normally swaps in an {@link NtfPermissible} (the same field LuckPerms uses). If
 * the server's internals ever change so that is impossible, it falls back to a Bukkit permission attachment:
 * slower to update and without wildcards, but everything else keeps working.
 */
public final class Injector {

    private final Plugin plugin;
    private final Logger logger;
    private final Field permField;
    private final Field attachmentsField;
    private final Map<UUID, PermissionAttachment> fallbackAttachments = new ConcurrentHashMap<>();

    /**
     * @param plugin the plugin
     */
    public Injector(@NotNull Plugin plugin) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
        Field perm = null;
        Field attachments = null;
        try {
            String craft = Bukkit.getServer().getClass().getPackageName() + ".entity.CraftHumanEntity";
            perm = Class.forName(craft).getDeclaredField("perm");
            perm.setAccessible(true);
            attachments = PermissibleBase.class.getDeclaredField("attachments");
            attachments.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.log(Level.WARNING, "Could not hook into player permissions; using slower attachments. "
                    + "Wildcard permissions will not work.", e);
            perm = null;
        }
        this.permField = perm;
        this.attachmentsField = attachments;
    }

    /** @return whether the fast path is active */
    public boolean isInjecting() {
        return permField != null;
    }

    /**
     * Applies a snapshot, injecting on first use. Safe to call repeatedly.
     *
     * @param player   the player
     * @param snapshot their data
     */
    public void apply(@NotNull Player player, @NotNull Snapshot snapshot) {
        if (permField != null) {
            try {
                Object current = permField.get(player);
                if (current instanceof NtfPermissible ours) {
                    ours.snapshot(snapshot);
                    return;
                }
                NtfPermissible replacement = new NtfPermissible(player, snapshot);
                copyAttachments((PermissibleBase) current, replacement);
                permField.set(player, replacement);
                replacement.recalculatePermissions();
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                logger.log(Level.WARNING, "Could not inject permissions for " + player.getName()
                        + "; using an attachment", e);
            }
        }
        applyAttachment(player, snapshot);
    }

    /**
     * Restores Bukkit's own permissible (on quit or shutdown).
     *
     * @param player the player
     */
    public void remove(@NotNull Player player) {
        PermissionAttachment attachment = fallbackAttachments.remove(player.getUniqueId());
        if (attachment != null) {
            try {
                player.removeAttachment(attachment);
            } catch (IllegalArgumentException ignored) {
                // Already gone.
            }
        }
        if (permField == null) {
            return;
        }
        try {
            if (permField.get(player) instanceof NtfPermissible ours) {
                PermissibleBase vanilla = new PermissibleBase(player);
                copyAttachments(ours, vanilla);
                permField.set(player, vanilla);
                vanilla.recalculatePermissions();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.log(Level.WARNING, "Could not restore permissions for " + player.getName(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private void copyAttachments(PermissibleBase from, PermissibleBase to) throws IllegalAccessException {
        if (from == null || attachmentsField == null) {
            return;
        }
        List<PermissionAttachment> source = (List<PermissionAttachment>) attachmentsField.get(from);
        List<PermissionAttachment> target = (List<PermissionAttachment>) attachmentsField.get(to);
        target.addAll(source);
    }

    private void applyAttachment(Player player, Snapshot snapshot) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            // Bukkit attachments are not thread safe; update them on the player's own thread.
            player.getScheduler().run(plugin, task -> applyAttachment(player, snapshot), null);
            return;
        }
        PermissionAttachment old = fallbackAttachments.remove(player.getUniqueId());
        if (old != null) {
            try {
                player.removeAttachment(old);
            } catch (IllegalArgumentException ignored) {
                // Already gone.
            }
        }
        PermissionAttachment attachment = player.addAttachment(plugin);
        for (Map.Entry<String, Boolean> entry : snapshot.permissions().entrySet()) {
            if (!entry.getKey().endsWith("*")) {
                attachment.setPermission(entry.getKey(), entry.getValue());
            }
        }
        fallbackAttachments.put(player.getUniqueId(), attachment);
    }
}
