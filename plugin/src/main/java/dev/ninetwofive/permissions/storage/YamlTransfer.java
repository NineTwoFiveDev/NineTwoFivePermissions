package dev.ninetwofive.permissions.storage;

import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Node;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Reads and writes a full backup as YAML, for /perm export and /perm import. */
public final class YamlTransfer {

    /**
     * Everything in a backup.
     *
     * @param groups group name to nodes
     * @param users  player to name and nodes
     * @param tracks track name to groups
     */
    public record Data(@NotNull Map<String, List<Node>> groups, @NotNull Map<UUID, UserEntry> users,
            @NotNull Map<String, List<String>> tracks) {
    }

    /**
     * One player in a backup.
     *
     * @param name  the last known name, or {@code null}
     * @param nodes the player's nodes
     */
    public record UserEntry(@Nullable String name, @NotNull List<Node> nodes) {
    }

    private YamlTransfer() {
    }

    /**
     * @param data the data
     * @param file where to write
     * @throws IOException if writing fails
     */
    public static void write(@NotNull Data data, @NotNull File file) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of("NineTwoFivePermissions backup. Restore with /perm import <file>."));
        for (Map.Entry<String, List<Node>> group : data.groups().entrySet()) {
            yaml.set("groups." + group.getKey() + ".nodes", toMaps(group.getValue()));
        }
        for (Map.Entry<UUID, UserEntry> user : data.users().entrySet()) {
            String path = "users." + user.getKey();
            if (user.getValue().name() != null) {
                yaml.set(path + ".name", user.getValue().name());
            }
            yaml.set(path + ".nodes", toMaps(user.getValue().nodes()));
        }
        for (Map.Entry<String, List<String>> track : data.tracks().entrySet()) {
            yaml.set("tracks." + track.getKey(), track.getValue());
        }
        yaml.save(file);
    }

    /**
     * @param file the backup
     * @return its contents
     * @throws IOException if reading fails or the file is not valid YAML
     */
    public static @NotNull Data read(@NotNull File file) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (InvalidConfigurationException e) {
            throw new IOException("Not a valid backup: " + e.getMessage(), e);
        }
        Map<String, List<Node>> groups = new LinkedHashMap<>();
        ConfigurationSection groupSection = yaml.getConfigurationSection("groups");
        if (groupSection != null) {
            for (String name : groupSection.getKeys(false)) {
                groups.put(name, fromMaps(groupSection.getMapList(name + ".nodes")));
            }
        }
        Map<UUID, UserEntry> users = new LinkedHashMap<>();
        ConfigurationSection userSection = yaml.getConfigurationSection("users");
        if (userSection != null) {
            for (String id : userSection.getKeys(false)) {
                try {
                    users.put(UUID.fromString(id), new UserEntry(userSection.getString(id + ".name"),
                            fromMaps(userSection.getMapList(id + ".nodes"))));
                } catch (IllegalArgumentException e) {
                    throw new IOException("'" + id + "' under users is not a UUID", e);
                }
            }
        }
        Map<String, List<String>> tracks = new LinkedHashMap<>();
        ConfigurationSection trackSection = yaml.getConfigurationSection("tracks");
        if (trackSection != null) {
            for (String name : trackSection.getKeys(false)) {
                tracks.put(name, trackSection.getStringList(name));
            }
        }
        return new Data(groups, users, tracks);
    }

    private static List<Map<String, Object>> toMaps(List<Node> nodes) {
        List<Map<String, Object>> maps = new ArrayList<>(nodes.size());
        for (Node node : nodes) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", node.key());
            if (!node.value()) {
                map.put("value", false);
            }
            if (node.context().world() != null) {
                map.put("world", node.context().world());
            }
            if (node.context().server() != null) {
                map.put("server", node.context().server());
            }
            if (node.isTemporary()) {
                map.put("expiry", node.expiry());
            }
            maps.add(map);
        }
        return maps;
    }

    private static List<Node> fromMaps(List<Map<?, ?>> maps) throws IOException {
        List<Node> nodes = new ArrayList<>(maps.size());
        for (Map<?, ?> map : maps) {
            Object key = map.get("key");
            if (key == null) {
                throw new IOException("A node is missing its key: " + map);
            }
            Object value = map.get("value");
            Object world = map.get("world");
            Object server = map.get("server");
            Object expiry = map.get("expiry");
            try {
                nodes.add(Node.of(String.valueOf(key), value == null || Boolean.parseBoolean(String.valueOf(value)),
                        new Context(world == null ? null : String.valueOf(world),
                                server == null ? null : String.valueOf(server)),
                        expiry instanceof Number number ? number.longValue() : 0));
            } catch (IllegalArgumentException e) {
                throw new IOException("Bad node " + map + ": " + e.getMessage(), e);
            }
        }
        return nodes;
    }
}
