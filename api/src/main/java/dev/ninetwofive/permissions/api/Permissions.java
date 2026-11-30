package dev.ninetwofive.permissions.api;

import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Entry point for other plugins. Add {@code NineTwoFivePermissions} to {@code depend} (or {@code softdepend}) in
 * your plugin.yml, then call {@link #api()} from {@code onEnable} or later.
 *
 * <p>The API is also registered with Bukkit's services manager under {@link PermissionsApi}.</p>
 */
public final class Permissions {

    private Permissions() {
    }

    /**
     * @return the API
     * @throws IllegalStateException if NineTwoFivePermissions is not installed or not enabled
     */
    public static @NotNull PermissionsApi api() {
        PermissionsApi api = apiOrNull();
        if (api == null) {
            throw new IllegalStateException("NineTwoFivePermissions is not installed or not enabled");
        }
        return api;
    }

    /** @return the API, or {@code null} if NineTwoFivePermissions is not installed or not enabled */
    public static @Nullable PermissionsApi apiOrNull() {
        RegisteredServiceProvider<PermissionsApi> provider =
                Bukkit.getServicesManager().getRegistration(PermissionsApi.class);
        return provider == null ? null : provider.getProvider();
    }

    /** @return {@code true} if {@link #api()} will succeed */
    public static boolean isAvailable() {
        return apiOrNull() != null;
    }
}
