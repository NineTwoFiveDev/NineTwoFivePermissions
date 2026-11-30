package dev.ninetwofive.permissions.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Node;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Groups, players and tracks in SQLite or MySQL/MariaDB. */
public final class SqlStorage implements Storage {

    /** Which database dialect to speak. */
    public enum Dialect {
        /** A local file; the default. */
        SQLITE,
        /** MySQL or MariaDB. */
        MYSQL
    }

    private static final Logger LOGGER = Logger.getLogger("NineTwoFivePermissions");

    private final HikariDataSource dataSource;
    private final Dialect dialect;
    private final String groups;
    private final String groupNodes;
    private final String userNodes;
    private final String players;
    private final String tracks;

    private SqlStorage(HikariDataSource dataSource, Dialect dialect, String prefix) {
        this.dataSource = dataSource;
        this.dialect = dialect;
        this.groups = prefix + "groups";
        this.groupNodes = prefix + "group_nodes";
        this.userNodes = prefix + "user_nodes";
        this.players = prefix + "players";
        this.tracks = prefix + "tracks";
    }

    /**
     * Opens a SQLite file, creating tables if needed.
     *
     * @param file        the database file
     * @param tablePrefix prefix for table names
     * @return the storage
     */
    public static @NotNull SqlStorage sqlite(@NotNull Path file, @NotNull String tablePrefix) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("NineTwoFivePermissions-SQLite");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + file.toAbsolutePath());
        // SQLite allows one writer; a single connection avoids "database is locked".
        config.setMaximumPoolSize(1);
        config.setConnectionInitSql("PRAGMA journal_mode=WAL");
        return open(config, Dialect.SQLITE, tablePrefix);
    }

    /**
     * Connects to MySQL or MariaDB, creating tables if needed.
     *
     * @param host        host
     * @param port        port
     * @param database    database
     * @param user        user
     * @param password    password
     * @param poolSize    maximum connections
     * @param tablePrefix prefix for table names
     * @return the storage
     */
    public static @NotNull SqlStorage mysql(@NotNull String host, int port, @NotNull String database,
            @NotNull String user, @NotNull String password, int poolSize, @NotNull String tablePrefix) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("NineTwoFivePermissions-MySQL");
        config.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true");
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(Math.max(1, poolSize));
        return open(config, Dialect.MYSQL, tablePrefix);
    }

    private static SqlStorage open(HikariConfig config, Dialect dialect, String tablePrefix) {
        if (!tablePrefix.matches("[A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("table prefix may only contain letters, digits and _");
        }
        HikariDataSource dataSource = new HikariDataSource(config);
        SqlStorage storage = new SqlStorage(dataSource, dialect, tablePrefix);
        try {
            storage.createTables();
        } catch (RuntimeException e) {
            dataSource.close();
            throw e;
        }
        return storage;
    }

    private void createTables() {
        String nodeColumns = "node_key VARCHAR(512) NOT NULL, "
                + "node_value SMALLINT NOT NULL, "
                + "world VARCHAR(64) NOT NULL DEFAULT '', "
                + "server VARCHAR(64) NOT NULL DEFAULT '', "
                + "expiry BIGINT NOT NULL DEFAULT 0";
        List<String> sql = new ArrayList<>();
        String charset = dialect == Dialect.MYSQL ? " DEFAULT CHARSET=utf8mb4" : "";
        sql.add("CREATE TABLE IF NOT EXISTS " + groups + " (name VARCHAR(36) NOT NULL PRIMARY KEY)" + charset);
        sql.add("CREATE TABLE IF NOT EXISTS " + tracks + " (name VARCHAR(36) NOT NULL PRIMARY KEY, "
                + "group_list TEXT NOT NULL)" + charset);
        if (dialect == Dialect.MYSQL) {
            sql.add("CREATE TABLE IF NOT EXISTS " + groupNodes + " (group_name VARCHAR(36) NOT NULL, " + nodeColumns
                    + ", INDEX " + groupNodes + "_group (group_name))" + charset);
            sql.add("CREATE TABLE IF NOT EXISTS " + userNodes + " (uuid CHAR(36) NOT NULL, " + nodeColumns
                    + ", INDEX " + userNodes + "_uuid (uuid))" + charset);
            sql.add("CREATE TABLE IF NOT EXISTS " + players + " (uuid CHAR(36) NOT NULL PRIMARY KEY, "
                    + "name VARCHAR(16) NOT NULL, name_lower VARCHAR(16) NOT NULL, "
                    + "INDEX " + players + "_name (name_lower))" + charset);
        } else {
            sql.add("CREATE TABLE IF NOT EXISTS " + groupNodes + " (group_name VARCHAR(36) NOT NULL, "
                    + nodeColumns + ")");
            sql.add("CREATE INDEX IF NOT EXISTS " + groupNodes + "_group ON " + groupNodes + " (group_name)");
            sql.add("CREATE TABLE IF NOT EXISTS " + userNodes + " (uuid CHAR(36) NOT NULL, " + nodeColumns + ")");
            sql.add("CREATE INDEX IF NOT EXISTS " + userNodes + "_uuid ON " + userNodes + " (uuid)");
            sql.add("CREATE TABLE IF NOT EXISTS " + players + " (uuid CHAR(36) NOT NULL PRIMARY KEY, "
                    + "name VARCHAR(16) NOT NULL, name_lower VARCHAR(16) NOT NULL)");
            sql.add("CREATE INDEX IF NOT EXISTS " + players + "_name ON " + players + " (name_lower)");
        }
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            for (String create : sql) {
                statement.executeUpdate(create);
            }
        } catch (SQLException e) {
            throw new StorageException("Could not create tables", e);
        }
    }

    @Override
    public @NotNull Map<String, List<Node>> loadGroups() {
        Map<String, List<Node>> result = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            try (ResultSet rows = statement.executeQuery("SELECT name FROM " + groups)) {
                while (rows.next()) {
                    result.put(rows.getString(1), new ArrayList<>());
                }
            }
            try (ResultSet rows = statement.executeQuery("SELECT group_name, node_key, node_value, world, server, "
                    + "expiry FROM " + groupNodes)) {
                while (rows.next()) {
                    List<Node> nodes = result.get(rows.getString(1));
                    Node node = readNode(rows, 2, "group " + rows.getString(1));
                    if (nodes != null && node != null) {
                        nodes.add(node);
                    }
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Could not load groups", e);
        }
        return result;
    }

    @Override
    public void saveGroup(@NotNull String name, @NotNull List<Node> nodes) {
        String upsert = switch (dialect) {
            case SQLITE -> "INSERT INTO " + groups + " (name) VALUES (?) ON CONFLICT(name) DO NOTHING";
            case MYSQL -> "INSERT IGNORE INTO " + groups + " (name) VALUES (?)";
        };
        transaction("save group " + name, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(upsert)) {
                statement.setString(1, name);
                statement.executeUpdate();
            }
            replaceNodes(connection, groupNodes, "group_name", name, nodes);
        });
    }

    @Override
    public void deleteGroup(@NotNull String name) {
        transaction("delete group " + name, connection -> {
            for (String sql : List.of("DELETE FROM " + groupNodes + " WHERE group_name = ?",
                    "DELETE FROM " + groups + " WHERE name = ?")) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setString(1, name);
                    statement.executeUpdate();
                }
            }
        });
    }

    @Override
    public @NotNull List<Node> loadUser(@NotNull UUID playerId) {
        List<Node> nodes = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT uuid, node_key, node_value, "
                        + "world, server, expiry FROM " + userNodes + " WHERE uuid = ?")) {
            statement.setString(1, playerId.toString());
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Node node = readNode(rows, 2, "player " + playerId);
                    if (node != null) {
                        nodes.add(node);
                    }
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Could not load player " + playerId, e);
        }
        return nodes;
    }

    @Override
    public void saveUser(@NotNull UUID playerId, @NotNull List<Node> nodes) {
        transaction("save player " + playerId,
                connection -> replaceNodes(connection, userNodes, "uuid", playerId.toString(), nodes));
    }

    @Override
    public @NotNull Map<UUID, List<Node>> loadAllUsers() {
        Map<UUID, List<Node>> result = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT uuid, node_key, node_value, world, server, expiry "
                        + "FROM " + userNodes)) {
            while (rows.next()) {
                UUID id;
                try {
                    id = UUID.fromString(rows.getString(1));
                } catch (IllegalArgumentException e) {
                    continue;
                }
                Node node = readNode(rows, 2, "player " + id);
                if (node != null) {
                    result.computeIfAbsent(id, key -> new ArrayList<>()).add(node);
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Could not load players", e);
        }
        return result;
    }

    @Override
    public @NotNull List<UUID> usersInGroup(@NotNull String group) {
        List<UUID> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT DISTINCT uuid FROM " + userNodes
                        + " WHERE node_key = ? AND node_value = 1")) {
            statement.setString(1, "group." + group);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    try {
                        result.add(UUID.fromString(rows.getString(1)));
                    } catch (IllegalArgumentException ignored) {
                        // Skip malformed rows.
                    }
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Could not list members of " + group, e);
        }
        return result;
    }

    @Override
    public void saveName(@NotNull UUID playerId, @NotNull String name) {
        String sql = switch (dialect) {
            case SQLITE -> "INSERT INTO " + players + " (uuid, name, name_lower) VALUES (?, ?, ?) "
                    + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, name_lower = excluded.name_lower";
            case MYSQL -> "INSERT INTO " + players + " (uuid, name, name_lower) VALUES (?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE name = VALUES(name), name_lower = VALUES(name_lower)";
        };
        transaction("save name of " + playerId, connection -> {
            // A name belongs to one account at a time; forget it on whoever had it before.
            try (PreparedStatement clear = connection.prepareStatement("DELETE FROM " + players
                    + " WHERE name_lower = ? AND uuid <> ?")) {
                clear.setString(1, name.toLowerCase(Locale.ROOT));
                clear.setString(2, playerId.toString());
                clear.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, playerId.toString());
                statement.setString(2, name);
                statement.setString(3, name.toLowerCase(Locale.ROOT));
                statement.executeUpdate();
            }
        });
    }

    @Override
    public @NotNull Optional<UUID> lookupId(@NotNull String name) {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT uuid FROM " + players
                        + " WHERE name_lower = ?")) {
            statement.setString(1, name.toLowerCase(Locale.ROOT));
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(UUID.fromString(rows.getString(1))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new StorageException("Could not look up " + name, e);
        }
    }

    @Override
    public @Nullable String lookupName(@NotNull UUID playerId) {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT name FROM " + players
                        + " WHERE uuid = ?")) {
            statement.setString(1, playerId.toString());
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        } catch (SQLException e) {
            throw new StorageException("Could not look up " + playerId, e);
        }
    }

    @Override
    public @NotNull Map<String, List<String>> loadTracks() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT name, group_list FROM " + tracks)) {
            while (rows.next()) {
                List<String> list = Arrays.stream(rows.getString(2).split(","))
                        .map(String::trim).filter(s -> !s.isEmpty()).toList();
                result.put(rows.getString(1), list);
            }
        } catch (SQLException e) {
            throw new StorageException("Could not load tracks", e);
        }
        return result;
    }

    @Override
    public void saveTrack(@NotNull String name, @NotNull List<String> groupList) {
        String sql = switch (dialect) {
            case SQLITE -> "INSERT INTO " + tracks + " (name, group_list) VALUES (?, ?) "
                    + "ON CONFLICT(name) DO UPDATE SET group_list = excluded.group_list";
            case MYSQL -> "INSERT INTO " + tracks + " (name, group_list) VALUES (?, ?) "
                    + "ON DUPLICATE KEY UPDATE group_list = VALUES(group_list)";
        };
        transaction("save track " + name, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, name);
                statement.setString(2, String.join(",", groupList));
                statement.executeUpdate();
            }
        });
    }

    @Override
    public void deleteTrack(@NotNull String name) {
        transaction("delete track " + name, connection -> {
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM " + tracks
                    + " WHERE name = ?")) {
                statement.setString(1, name);
                statement.executeUpdate();
            }
        });
    }

    @Override
    public void close() {
        dataSource.close();
    }

    private void replaceNodes(Connection connection, String table, String ownerColumn, String owner,
            List<Node> nodes) throws SQLException {
        try (PreparedStatement delete = connection.prepareStatement("DELETE FROM " + table + " WHERE "
                + ownerColumn + " = ?")) {
            delete.setString(1, owner);
            delete.executeUpdate();
        }
        if (nodes.isEmpty()) {
            return;
        }
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO " + table + " (" + ownerColumn
                + ", node_key, node_value, world, server, expiry) VALUES (?, ?, ?, ?, ?, ?)")) {
            for (Node node : nodes) {
                insert.setString(1, owner);
                insert.setString(2, node.key());
                insert.setInt(3, node.value() ? 1 : 0);
                insert.setString(4, node.context().world() == null ? "" : node.context().world());
                insert.setString(5, node.context().server() == null ? "" : node.context().server());
                insert.setLong(6, node.expiry());
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    private static Node readNode(ResultSet rows, int first, String owner) throws SQLException {
        String key = rows.getString(first);
        try {
            return Node.of(key, rows.getInt(first + 1) != 0,
                    new Context(rows.getString(first + 2), rows.getString(first + 3)), rows.getLong(first + 4));
        } catch (IllegalArgumentException e) {
            LOGGER.log(Level.WARNING, "Skipping unreadable node '" + key + "' on " + owner, e);
            return null;
        }
    }

    @FunctionalInterface
    private interface Work {
        void run(Connection connection) throws SQLException;
    }

    private void transaction(String what, Work work) {
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                work.run(connection);
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) {
            throw new StorageException("Could not " + what, e);
        }
    }
}
