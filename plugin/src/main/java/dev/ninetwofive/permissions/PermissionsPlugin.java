package dev.ninetwofive.permissions;

import dev.ninetwofive.permissions.api.PermissionsApi;
import dev.ninetwofive.permissions.command.PermCommand;
import dev.ninetwofive.permissions.config.Messages;
import dev.ninetwofive.permissions.config.PermsConfig;
import dev.ninetwofive.permissions.hook.PermsExpansion;
import dev.ninetwofive.permissions.inject.Injector;
import dev.ninetwofive.permissions.listener.ConnectionListener;
import dev.ninetwofive.permissions.storage.SqlStorage;
import dev.ninetwofive.permissions.storage.Storage;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.io.File;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/** NineTwoFivePermissions: groups, permissions, prefixes and meta, replacing LuckPerms. */
public final class PermissionsPlugin extends JavaPlugin {

    private volatile Messages messages;
    private Storage storage;
    private Injector injector;
    private PermissionService service;
    private ScheduledTask expiryTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        PermsConfig config;
        try {
            config = PermsConfig.read(getConfig());
            storage = openStorage(config);
            injector = new Injector(this);
            service = new PermissionService(this, storage, injector, config);
            service.loadAll();
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Could not start; disabling. Players will have only default "
                    + "permissions until this is fixed.", e);
            if (storage != null) {
                storage.close();
                storage = null;
            }
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        messages = Messages.load(this);

        // After a /reload or a late enable: pick up players who are already online.
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                service.loadOnline(player.getUniqueId(), player.getName());
            } catch (RuntimeException e) {
                getLogger().log(Level.SEVERE, "Could not load permissions for " + player.getName(), e);
            }
            service.attach(player);
        }

        getServer().getServicesManager().register(PermissionsApi.class, service, this, ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(new ConnectionListener(service, getLogger()), this);
        PermCommand command = new PermCommand(this);
        PluginCommand perm = Objects.requireNonNull(getCommand("perm"), "perm");
        perm.setExecutor(command);
        perm.setTabCompleter(command);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PermsExpansion(service, getPluginMeta().getVersion()).register();
        }
        expiryTask = Bukkit.getAsyncScheduler().runAtFixedRate(this, task -> service.sweepExpired(), 1, 1,
                TimeUnit.SECONDS);
        getLogger().info("Loaded " + service.sortedGroups().size() + " groups from " + config.storageType()
                + " storage" + (injector.isInjecting() ? "" : " (fallback mode: no wildcards)"));
    }

    @Override
    public void onDisable() {
        if (expiryTask != null) {
            expiryTask.cancel();
        }
        getServer().getServicesManager().unregisterAll(this);
        if (service != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                service.detach(player);
            }
            service.close();
        }
        if (storage != null) {
            storage.close();
        }
    }

    /** Re-reads config.yml and messages.yml. Storage settings take effect on the next restart. */
    public void reload() {
        reloadConfig();
        service.configure(PermsConfig.read(getConfig()));
        messages = Messages.load(this);
    }

    /** @return the service, which is also the API */
    public @NotNull PermissionService service() {
        return service;
    }

    /** @return the injector */
    public @NotNull Injector injector() {
        return injector;
    }

    /** @return the current messages */
    public @NotNull Messages messages() {
        return messages;
    }

    private Storage openStorage(PermsConfig settings) {
        return switch (settings.storageType()) {
            case "sqlite" -> {
                if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
                    throw new IllegalStateException("Could not create " + getDataFolder());
                }
                yield SqlStorage.sqlite(new File(getDataFolder(), settings.sqliteFile()).toPath(),
                        settings.tablePrefix());
            }
            case "mysql" -> {
                PermsConfig.Mysql mysql = settings.mysql();
                yield SqlStorage.mysql(mysql.host(), mysql.port(), mysql.database(), mysql.user(),
                        mysql.password(), mysql.poolSize(), settings.tablePrefix());
            }
            default -> throw new IllegalArgumentException(
                    "storage.type must be sqlite or mysql, was '" + settings.storageType() + "'");
        };
    }
}
