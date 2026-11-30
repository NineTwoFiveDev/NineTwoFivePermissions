package dev.ninetwofive.permissions.hook;

import dev.ninetwofive.permissions.api.PlayerData;
import dev.ninetwofive.permissions.api.PermissionsApi;
import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * PlaceholderAPI placeholders, all read from the in-memory snapshot:
 * {@code %ntfp_prefix%}, {@code %ntfp_suffix%}, {@code %ntfp_group%}, {@code %ntfp_groups%},
 * {@code %ntfp_meta_<key>%}, {@code %ntfp_limit_<key>%}, {@code %ntfp_has_<node>%}, {@code %ntfp_ingroup_<group>%}.
 */
public final class PermsExpansion extends PlaceholderExpansion {

    private final PermissionsApi api;
    private final String version;

    /**
     * @param api     the API
     * @param version the plugin version
     */
    public PermsExpansion(@NotNull PermissionsApi api, @NotNull String version) {
        this.api = api;
        this.version = version;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "ntfp";
    }

    @Override
    public @NotNull String getAuthor() {
        return "NineTwoFiveDev";
    }

    @Override
    public @NotNull String getVersion() {
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer offline, @NotNull String params) {
        if (offline == null || !(offline.getPlayer() instanceof Player player)) {
            return "";
        }
        PlayerData data = api.data(player);
        String lower = params.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "prefix" -> orEmpty(data.prefix());
            case "suffix" -> orEmpty(data.suffix());
            case "group", "primary_group" -> data.primaryGroup();
            case "groups" -> String.join(", ", data.groups());
            default -> {
                if (lower.startsWith("meta_")) {
                    yield orEmpty(data.meta(lower.substring(5)));
                }
                if (lower.startsWith("limit_")) {
                    int limit = data.limit(lower.substring(6), 0);
                    yield limit == PlayerData.UNLIMITED ? "unlimited" : String.valueOf(limit);
                }
                if (lower.startsWith("has_")) {
                    yield String.valueOf(player.hasPermission(lower.substring(4)));
                }
                if (lower.startsWith("ingroup_")) {
                    yield String.valueOf(data.inGroup(lower.substring(8)));
                }
                yield null;
            }
        };
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
