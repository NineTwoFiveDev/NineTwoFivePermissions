package dev.ninetwofive.permissions.config;

import java.util.Locale;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;

/**
 * config.yml, read once into plain values.
 *
 * @param server         this server's name, for server contexts ({@code global} for none)
 * @param defaultGroup   the group players are in when they have no other
 * @param expandChildren whether plugin.yml child permissions are expanded
 * @param storageType    sqlite or mysql
 * @param tablePrefix    prefix for table names
 * @param sqliteFile     SQLite file name inside the plugin folder
 * @param mysql          MySQL settings
 */
public record PermsConfig(@NotNull String server, @NotNull String defaultGroup, boolean expandChildren,
        @NotNull String storageType, @NotNull String tablePrefix, @NotNull String sqliteFile, @NotNull Mysql mysql) {

    /**
     * MySQL connection settings.
     *
     * @param host     host
     * @param port     port
     * @param database database
     * @param user     user
     * @param password password
     * @param poolSize maximum connections
     */
    public record Mysql(@NotNull String host, int port, @NotNull String database, @NotNull String user,
            @NotNull String password, int poolSize) {
    }

    /**
     * @param config the loaded config.yml
     * @return the values
     */
    public static @NotNull PermsConfig read(@NotNull FileConfiguration config) {
        ConfigurationSection mysql = config.getConfigurationSection("storage.mysql");
        Mysql mysqlSettings = mysql == null
                ? new Mysql("localhost", 3306, "minecraft", "minecraft", "", 4)
                : new Mysql(mysql.getString("host", "localhost"), mysql.getInt("port", 3306),
                        mysql.getString("database", "minecraft"), mysql.getString("user", "minecraft"),
                        mysql.getString("password", ""), mysql.getInt("pool-size", 4));
        return new PermsConfig(
                config.getString("server", "global").trim().toLowerCase(Locale.ROOT),
                config.getString("default-group", "default").trim().toLowerCase(Locale.ROOT),
                config.getBoolean("expand-child-permissions", true),
                config.getString("storage.type", "sqlite").toLowerCase(Locale.ROOT),
                config.getString("storage.table-prefix", "ntfp_"),
                config.getString("storage.sqlite.file", "permissions.db"),
                mysqlSettings);
    }
}
