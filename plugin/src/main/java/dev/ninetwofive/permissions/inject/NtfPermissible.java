package dev.ninetwofive.permissions.inject;

import dev.ninetwofive.permissions.api.Tristate;
import dev.ninetwofive.permissions.calc.Snapshot;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces a player's Bukkit {@link PermissibleBase}. Every check reads the player's {@link Snapshot} first (one
 * hash lookup, wildcards and negation included). Only nodes this plugin does not set fall through to Bukkit, which
 * still handles op, plugin.yml defaults and attachments added by other plugins.
 */
public final class NtfPermissible extends PermissibleBase {

    private volatile Snapshot snapshot;

    /**
     * @param player   the player
     * @param snapshot the player's current data
     */
    public NtfPermissible(@NotNull Player player, @NotNull Snapshot snapshot) {
        super(player);
        this.snapshot = snapshot;
    }

    /** @param snapshot the player's new data; takes effect for the next check */
    public void snapshot(@NotNull Snapshot snapshot) {
        this.snapshot = snapshot;
    }

    @Override
    public boolean hasPermission(@NotNull String name) {
        Tristate value = snapshot.check(name);
        return value == Tristate.UNDEFINED ? super.hasPermission(name) : value == Tristate.TRUE;
    }

    @Override
    public boolean hasPermission(@NotNull Permission permission) {
        Tristate value = snapshot.check(permission.getName());
        return value == Tristate.UNDEFINED ? super.hasPermission(permission) : value == Tristate.TRUE;
    }

    @Override
    public boolean isPermissionSet(@NotNull String name) {
        return snapshot.check(name) != Tristate.UNDEFINED || super.isPermissionSet(name);
    }

    @Override
    public boolean isPermissionSet(@NotNull Permission permission) {
        return isPermissionSet(permission.getName());
    }

    @Override
    public @NotNull Set<PermissionAttachmentInfo> getEffectivePermissions() {
        Map<String, PermissionAttachmentInfo> merged = new HashMap<>();
        for (PermissionAttachmentInfo info : super.getEffectivePermissions()) {
            merged.put(info.getPermission(), info);
        }
        for (Map.Entry<String, Boolean> entry : snapshot.permissions().entrySet()) {
            merged.put(entry.getKey(), new PermissionAttachmentInfo(this, entry.getKey(), null, entry.getValue()));
        }
        return new HashSet<>(merged.values());
    }
}
