package dev.ninetwofive.permissions;

import dev.ninetwofive.permissions.api.GroupInfo;
import dev.ninetwofive.permissions.api.PermissionsApi;
import dev.ninetwofive.permissions.api.PlayerData;
import dev.ninetwofive.permissions.api.event.PlayerDataRecalculateEvent;
import dev.ninetwofive.permissions.calc.Resolver;
import dev.ninetwofive.permissions.calc.Snapshot;
import dev.ninetwofive.permissions.config.PermsConfig;
import dev.ninetwofive.permissions.inject.Injector;
import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Group;
import dev.ninetwofive.permissions.model.Node;
import dev.ninetwofive.permissions.model.NodeType;
import dev.ninetwofive.permissions.model.PermissionHolder;
import dev.ninetwofive.permissions.model.Track;
import dev.ninetwofive.permissions.model.User;
import dev.ninetwofive.permissions.storage.Storage;
import dev.ninetwofive.permissions.storage.YamlTransfer;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Holds every group, track and online player in memory, keeps each online player's {@link Snapshot} up to date,
 * and writes changes to storage on one background thread (so writes land in the order they were made).
 */
public final class PermissionService implements PermissionsApi {

    private final Plugin plugin;
    private final Logger logger;
    private final Storage storage;
    private final Injector injector;
    private final ExecutorService writer;

    private final Map<String, Group> groups = new ConcurrentHashMap<>();
    private final Map<String, Track> tracks = new ConcurrentHashMap<>();
    private final Map<UUID, User> users = new ConcurrentHashMap<>();
    private final Map<UUID, Snapshot> snapshots = new ConcurrentHashMap<>();

    private volatile PermsConfig config;
    private volatile Resolver resolver;

    /**
     * @param plugin   the plugin
     * @param storage  the storage
     * @param injector applies snapshots to players
     * @param config   the config
     */
    public PermissionService(@NotNull Plugin plugin, @NotNull Storage storage, @NotNull Injector injector,
            @NotNull PermsConfig config) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
        this.storage = storage;
        this.injector = injector;
        this.writer = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "NineTwoFivePermissions-Writer");
            thread.setDaemon(true);
            return thread;
        });
        configure(config);
    }

    // ---------------------------------------------------------------- lifecycle

    /** Loads groups and tracks from storage, creating the default group if needed. Blocks. */
    public void loadAll() {
        Map<String, List<Node>> storedGroups = storage.loadGroups();
        Map<String, List<String>> storedTracks = storage.loadTracks();
        Map<String, Group> loaded = new LinkedHashMap<>();
        for (Map.Entry<String, List<Node>> entry : storedGroups.entrySet()) {
            try {
                Group group = new Group(entry.getKey());
                group.replaceAll(entry.getValue());
                loaded.put(group.name(), group);
            } catch (IllegalArgumentException e) {
                logger.warning("Skipping group with an invalid name: " + entry.getKey());
            }
        }
        groups.keySet().retainAll(loaded.keySet());
        groups.putAll(loaded);
        tracks.clear();
        for (Map.Entry<String, List<String>> entry : storedTracks.entrySet()) {
            try {
                tracks.put(entry.getKey(), new Track(entry.getKey(), entry.getValue()));
            } catch (IllegalArgumentException e) {
                logger.warning("Skipping invalid track " + entry.getKey() + ": " + e.getMessage());
            }
        }
        String defaultGroup = config.defaultGroup();
        if (!groups.containsKey(defaultGroup)) {
            Group group = new Group(defaultGroup);
            groups.put(defaultGroup, group);
            storage.saveGroup(defaultGroup, group.nodes());
        }
    }

    /**
     * Applies new settings (storage settings are ignored until restart) and refreshes everyone.
     *
     * @param updated the config
     */
    public void configure(@NotNull PermsConfig updated) {
        this.config = updated;
        Resolver.ChildProvider children = updated.expandChildren() ? PermissionService::bukkitChildren : null;
        this.resolver = new Resolver(groups::get, updated.defaultGroup(), children);
        if (!groups.isEmpty() && !groups.containsKey(updated.defaultGroup())) {
            Group group = new Group(updated.defaultGroup());
            groups.put(group.name(), group);
            save(group);
        }
        recalculateAll();
    }

    private static Map<String, Boolean> bukkitChildren(String node) {
        Permission permission = Bukkit.getPluginManager().getPermission(node);
        return permission == null ? Map.of() : permission.getChildren();
    }

    /** Waits up to 10 seconds for pending writes, then stops the writer. */
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.severe("Some permission changes were still being saved at shutdown and may be lost.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---------------------------------------------------------------- players

    /**
     * Loads a joining player's nodes and remembers their name. Blocks; call from the async pre-login event.
     *
     * @param playerId the player
     * @param name     their name
     */
    public void loadOnline(@NotNull UUID playerId, @NotNull String name) {
        User user = new User(playerId, name);
        user.replaceAll(storage.loadUser(playerId));
        user.removeExpired(System.currentTimeMillis());
        storage.saveName(playerId, name);
        users.put(playerId, user);
    }

    /**
     * Sets a player up once they are on the server: builds their snapshot and injects it.
     *
     * @param player the player
     */
    public void attach(@NotNull Player player) {
        users.computeIfAbsent(player.getUniqueId(), id -> {
            // Pre-login was skipped or failed quietly; never leave a player without data.
            logger.warning(player.getName() + " joined before their permissions loaded; loading now");
            User user = new User(id, player.getName());
            try {
                user.replaceAll(storage.loadUser(id));
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Could not load permissions for " + player.getName(), e);
            }
            return user;
        });
        recalculate(player);
    }

    /**
     * Forgets a player who left, or whose login was refused.
     *
     * @param playerId the player
     */
    public void forget(@NotNull UUID playerId) {
        users.remove(playerId);
        snapshots.remove(playerId);
    }

    /**
     * Restores a player's Bukkit permissions, on quit or shutdown.
     *
     * @param player the player
     */
    public void detach(@NotNull Player player) {
        injector.remove(player);
        forget(player.getUniqueId());
    }

    /**
     * Rebuilds a player's snapshot and applies it.
     *
     * @param player the player
     */
    public void recalculate(@NotNull Player player) {
        User user = users.get(player.getUniqueId());
        if (user == null) {
            return;
        }
        Snapshot snapshot;
        synchronized (user) {
            snapshot = resolver.resolve(user.id(), user.nodes(),
                    new Context(player.getWorld().getName(), config.server()), System.currentTimeMillis());
            snapshots.put(user.id(), snapshot);
            injector.apply(player, snapshot);
        }
        if (plugin.isEnabled()) {
            try {
                Bukkit.getPluginManager().callEvent(new PlayerDataRecalculateEvent(player, snapshot,
                        !Bukkit.isPrimaryThread()));
            } catch (RuntimeException e) {
                logger.log(Level.WARNING, "A PlayerDataRecalculateEvent listener failed", e);
            }
        }
    }

    /** Rebuilds every online player's snapshot. */
    public void recalculateAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            recalculate(player);
        }
    }

    /**
     * Rebuilds only the players a group change can affect: those who have the group, directly or inherited.
     *
     * @param group the group
     */
    public void recalculateMembers(@NotNull String group) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Snapshot snapshot = snapshots.get(player.getUniqueId());
            if (snapshot == null || snapshot.groupSet().contains(group)) {
                recalculate(player);
            }
        }
    }

    /**
     * Finds a player by name or UUID, online or not.
     *
     * @param input a name or UUID
     * @return the player, or empty if never seen
     */
    public @NotNull CompletableFuture<Optional<User>> findUser(@NotNull String input) {
        Player online = Bukkit.getPlayerExact(input);
        if (online != null && users.containsKey(online.getUniqueId())) {
            return CompletableFuture.completedFuture(Optional.of(users.get(online.getUniqueId())));
        }
        return CompletableFuture.supplyAsync(() -> {
            UUID id;
            try {
                id = UUID.fromString(input);
            } catch (IllegalArgumentException e) {
                Optional<UUID> found = storage.lookupId(input);
                if (found.isEmpty()) {
                    return Optional.<UUID>empty();
                }
                id = found.get();
            }
            return Optional.of(id);
        }, writer).thenCompose(id -> id.isEmpty()
                ? CompletableFuture.completedFuture(Optional.empty())
                : user(id.get()).thenApply(Optional::of));
    }

    /**
     * Returns a player's data object: the live one if online, otherwise a fresh copy read from storage. Changes
     * to an offline copy must be passed to {@link #save(PermissionHolder)}.
     *
     * @param playerId the player
     * @return the player
     */
    public @NotNull CompletableFuture<User> user(@NotNull UUID playerId) {
        User online = users.get(playerId);
        if (online != null) {
            return CompletableFuture.completedFuture(online);
        }
        // Reads go through the writer too, so they always see earlier writes.
        return CompletableFuture.supplyAsync(() -> {
            User live = users.get(playerId);
            if (live != null) {
                return live;
            }
            User user = new User(playerId, storage.lookupName(playerId));
            user.replaceAll(storage.loadUser(playerId));
            return user;
        }, writer);
    }

    // ---------------------------------------------------------------- changes

    /**
     * Saves a changed group or player in the background and refreshes whoever it affects. Memory is updated
     * first, so players see the change at once even if storage is slow.
     *
     * @param holder the holder that changed
     * @return completes when written
     */
    public @NotNull CompletableFuture<Void> save(@NotNull PermissionHolder holder) {
        List<Node> nodes = holder.nodes();
        CompletableFuture<Void> write;
        if (holder instanceof Group group) {
            write = submit("save group " + group.name(), () -> storage.saveGroup(group.name(), nodes));
            recalculateMembers(group.name());
        } else if (holder instanceof User user) {
            write = submit("save " + user.displayName(), () -> storage.saveUser(user.id(), nodes));
            Player player = Bukkit.getPlayer(user.id());
            if (player != null) {
                recalculate(player);
            }
        } else {
            throw new IllegalArgumentException("Unknown holder " + holder);
        }
        return write;
    }

    /**
     * @param name a group name
     * @return the group, or {@code null}
     */
    public @Nullable Group groupOrNull(@NotNull String name) {
        return groups.get(name.toLowerCase(Locale.ROOT));
    }

    /** @return every group, highest weight first */
    public @NotNull List<Group> sortedGroups() {
        List<Group> list = new ArrayList<>(groups.values());
        list.sort(Comparator.comparingInt(Group::weight).reversed().thenComparing(Group::name));
        return list;
    }

    /**
     * Creates a group.
     *
     * @param name   the name
     * @param weight its weight
     * @return the group, or {@code null} if it already exists
     */
    public @Nullable Group createGroup(@NotNull String name, int weight) {
        String lower = name.toLowerCase(Locale.ROOT);
        Group group = new Group(lower);
        if (weight != 0) {
            group.set(Node.of("weight." + weight));
        }
        if (groups.putIfAbsent(lower, group) != null) {
            return null;
        }
        save(group);
        return group;
    }

    /**
     * Deletes a group and removes it from other groups' parents. Players keep their (now inert) node.
     *
     * @param name the group
     * @return whether it existed
     * @throws IllegalArgumentException for the default group
     */
    public boolean deleteGroup(@NotNull String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals(config.defaultGroup())) {
            throw new IllegalArgumentException("The default group cannot be deleted");
        }
        Group removed = groups.remove(lower);
        if (removed == null) {
            return false;
        }
        submit("delete group " + lower, () -> storage.deleteGroup(lower));
        for (Group other : groups.values()) {
            if (other.unset(node -> node.type() == NodeType.GROUP && lower.equals(node.name())) > 0) {
                save(other);
            }
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            Snapshot snapshot = snapshots.get(player.getUniqueId());
            if (snapshot == null || snapshot.groupSet().contains(lower)) {
                recalculate(player);
            }
        }
        return true;
    }

    /**
     * @param group a group
     * @return players who have the group directly
     */
    public @NotNull CompletableFuture<List<UUID>> members(@NotNull String group) {
        return CompletableFuture.supplyAsync(() -> storage.usersInGroup(group), writer);
    }

    /**
     * @param id a player
     * @return their last known name
     */
    public @NotNull CompletableFuture<String> nameOf(@NotNull UUID id) {
        Player online = Bukkit.getPlayer(id);
        if (online != null) {
            return CompletableFuture.completedFuture(online.getName());
        }
        return CompletableFuture.supplyAsync(() -> {
            String name = storage.lookupName(id);
            return name == null ? id.toString() : name;
        }, writer);
    }

    /** @return every track */
    public @NotNull Collection<Track> tracks() {
        return List.copyOf(tracks.values());
    }

    /**
     * @param name a track name
     * @return the track, or {@code null}
     */
    public @Nullable Track track(@NotNull String name) {
        return tracks.get(name.toLowerCase(Locale.ROOT));
    }

    /** @param track a new or changed track */
    public void saveTrack(@NotNull Track track) {
        tracks.put(track.name(), track);
        submit("save track " + track.name(), () -> storage.saveTrack(track.name(), track.groups()));
    }

    /**
     * @param name a track
     * @return whether it existed
     */
    public boolean deleteTrack(@NotNull String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (tracks.remove(lower) == null) {
            return false;
        }
        submit("delete track " + lower, () -> storage.deleteTrack(lower));
        return true;
    }

    /** Drops expired temporary nodes from groups and online players. Cheap when nothing has expired. */
    public void sweepExpired() {
        long now = System.currentTimeMillis();
        for (Group group : groups.values()) {
            if (group.removeExpired(now)) {
                save(group);
            }
        }
        for (User user : users.values()) {
            if (user.removeExpired(now)) {
                save(user);
            }
        }
    }

    /**
     * Re-reads groups and tracks from storage (after editing the database, or from another server sharing it)
     * and refreshes everyone.
     *
     * @return completes when done
     */
    public @NotNull CompletableFuture<Void> sync() {
        return CompletableFuture.runAsync(() -> {
            loadAll();
            for (User user : users.values()) {
                user.replaceAll(storage.loadUser(user.id()));
            }
        }, writer).thenRun(this::recalculateAll);
    }

    /**
     * Writes a full backup.
     *
     * @param file the file
     * @return completes with the number of players written
     */
    public @NotNull CompletableFuture<Integer> export(@NotNull File file) {
        Map<String, List<Node>> groupData = new LinkedHashMap<>();
        for (Group group : sortedGroups()) {
            groupData.put(group.name(), group.nodes());
        }
        Map<String, List<String>> trackData = new LinkedHashMap<>();
        for (Track track : tracks.values()) {
            trackData.put(track.name(), track.groups());
        }
        return CompletableFuture.supplyAsync(() -> {
            Map<UUID, YamlTransfer.UserEntry> userData = new LinkedHashMap<>();
            for (Map.Entry<UUID, List<Node>> entry : storage.loadAllUsers().entrySet()) {
                userData.put(entry.getKey(), new YamlTransfer.UserEntry(storage.lookupName(entry.getKey()),
                        entry.getValue()));
            }
            try {
                YamlTransfer.write(new YamlTransfer.Data(groupData, userData, trackData), file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return userData.size();
        }, writer);
    }

    /**
     * Restores a backup. Groups, players and tracks in the file replace the current ones with the same name;
     * anything not in the file is left alone.
     *
     * @param file the file
     * @return completes with the backup's contents
     */
    public @NotNull CompletableFuture<YamlTransfer.Data> importFrom(@NotNull File file) {
        return CompletableFuture.supplyAsync(() -> {
            YamlTransfer.Data data;
            try {
                data = YamlTransfer.read(file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            for (Map.Entry<String, List<Node>> entry : data.groups().entrySet()) {
                Group group = groups.computeIfAbsent(entry.getKey().toLowerCase(Locale.ROOT), Group::new);
                group.replaceAll(entry.getValue());
                storage.saveGroup(group.name(), group.nodes());
            }
            for (Map.Entry<String, List<String>> entry : data.tracks().entrySet()) {
                Track track = new Track(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
                tracks.put(track.name(), track);
                storage.saveTrack(track.name(), track.groups());
            }
            for (Map.Entry<UUID, YamlTransfer.UserEntry> entry : data.users().entrySet()) {
                storage.saveUser(entry.getKey(), entry.getValue().nodes());
                if (entry.getValue().name() != null) {
                    storage.saveName(entry.getKey(), entry.getValue().name());
                }
                User live = users.get(entry.getKey());
                if (live != null) {
                    live.replaceAll(entry.getValue().nodes());
                }
            }
            return data;
        }, writer).thenApply(data -> {
            recalculateAll();
            return data;
        });
    }

    /** @return the current config */
    public @NotNull PermsConfig config() {
        return config;
    }

    /** @return how many players are loaded */
    public int onlineCount() {
        return users.size();
    }

    private CompletableFuture<Void> submit(String what, Runnable work) {
        return CompletableFuture.runAsync(work, writer).whenComplete((ignored, error) -> {
            if (error != null) {
                logger.log(Level.SEVERE, "Could not " + what, error instanceof CompletionException
                        ? error.getCause() : error);
            }
        });
    }

    // ---------------------------------------------------------------- API

    @Override
    public @NotNull PlayerData data(@NotNull Player player) {
        Snapshot snapshot = snapshots.get(player.getUniqueId());
        return snapshot != null ? snapshot : Snapshot.empty(player.getUniqueId(), config.defaultGroup());
    }

    /**
     * @param playerId a player
     * @return their snapshot, if online
     */
    public @Nullable Snapshot snapshot(@NotNull UUID playerId) {
        return snapshots.get(playerId);
    }

    /**
     * Resolves a player without a world, as for offline lookups.
     *
     * @param user the player
     * @return the snapshot
     */
    public @NotNull Snapshot resolveOffline(@NotNull User user) {
        return resolver.resolve(user.id(), user.nodes(), new Context(null, config.server()),
                System.currentTimeMillis());
    }

    @Override
    public @NotNull CompletableFuture<PlayerData> loadData(@NotNull UUID playerId) {
        Snapshot online = snapshots.get(playerId);
        if (online != null) {
            return CompletableFuture.completedFuture(online);
        }
        return user(playerId).thenApply(this::resolveOffline);
    }

    @Override
    public @NotNull Optional<GroupInfo> group(@NotNull String name) {
        return Optional.ofNullable(groupOrNull(name));
    }

    @Override
    public @NotNull List<GroupInfo> groups() {
        return List.copyOf(sortedGroups());
    }

    @Override
    public @NotNull CompletableFuture<Void> addGroup(@NotNull UUID playerId, @NotNull String group,
            @Nullable Duration duration) {
        Group target = groupOrNull(group);
        if (target == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unknown group " + group));
        }
        long expiry = expiryOf(duration);
        return user(playerId).thenCompose(user -> {
            user.set(Node.group(target.name(), Context.GLOBAL, expiry));
            return save(user);
        });
    }

    @Override
    public @NotNull CompletableFuture<Boolean> removeGroup(@NotNull UUID playerId, @NotNull String group) {
        String lower = group.toLowerCase(Locale.ROOT);
        return user(playerId).thenCompose(user -> {
            boolean removed = user.unset(node -> node.type() == NodeType.GROUP && lower.equals(node.name())
                    && node.context().isGlobal()) > 0;
            return removed ? save(user).thenApply(ignored -> true) : CompletableFuture.completedFuture(false);
        });
    }

    @Override
    public @NotNull CompletableFuture<Void> setPermission(@NotNull UUID playerId, @NotNull String permission,
            boolean value, @Nullable Duration duration) {
        Node node;
        try {
            node = Node.of(permission, value, Context.GLOBAL, expiryOf(duration));
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(e);
        }
        return user(playerId).thenCompose(user -> {
            user.set(node);
            return save(user);
        });
    }

    @Override
    public @NotNull CompletableFuture<Boolean> unsetPermission(@NotNull UUID playerId, @NotNull String permission) {
        String lower = permission.toLowerCase(Locale.ROOT);
        return user(playerId).thenCompose(user -> {
            boolean removed = user.unset(node -> node.key().equals(lower) && node.context().isGlobal()) > 0;
            return removed ? save(user).thenApply(ignored -> true) : CompletableFuture.completedFuture(false);
        });
    }

    @Override
    public @NotNull CompletableFuture<Void> setMeta(@NotNull UUID playerId, @NotNull String key,
            @Nullable String value) {
        String lower = key.toLowerCase(Locale.ROOT);
        return user(playerId).thenCompose(user -> {
            if (value == null) {
                user.unset(node -> node.type() == NodeType.META && lower.equals(node.name())
                        && node.context().isGlobal());
            } else {
                user.set(Node.meta(lower, value, Context.GLOBAL, 0));
            }
            return save(user);
        });
    }

    private static long expiryOf(@Nullable Duration duration) {
        return duration == null ? 0 : System.currentTimeMillis() + duration.toMillis();
    }
}
