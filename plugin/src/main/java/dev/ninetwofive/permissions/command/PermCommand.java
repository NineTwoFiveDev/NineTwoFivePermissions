package dev.ninetwofive.permissions.command;

import static dev.ninetwofive.permissions.config.Messages.text;

import dev.ninetwofive.permissions.PermissionService;
import dev.ninetwofive.permissions.PermissionsPlugin;
import dev.ninetwofive.permissions.api.PlayerData;
import dev.ninetwofive.permissions.api.Tristate;
import dev.ninetwofive.permissions.calc.Snapshot;
import dev.ninetwofive.permissions.config.Messages;
import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Group;
import dev.ninetwofive.permissions.model.Node;
import dev.ninetwofive.permissions.model.NodeType;
import dev.ninetwofive.permissions.model.PermissionHolder;
import dev.ninetwofive.permissions.model.Track;
import dev.ninetwofive.permissions.model.User;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.jetbrains.annotations.NotNull;

/** /perm: everything for managing groups, players and tracks. */
public final class PermCommand implements TabExecutor {

    private static final String VIEW = "ntfperms.view";
    private static final String EDIT = "ntfperms.edit";
    private static final String ADMIN = "ntfperms.admin";

    private static final List<String> ROOT = List.of("help", "user", "group", "creategroup", "deletegroup",
            "listgroups", "createtrack", "deletetrack", "listtracks", "promote", "demote", "info", "reload", "sync",
            "export", "import");
    private static final List<String> HOLDER_ACTIONS = List.of("info", "permission", "parent", "meta", "clear");
    private static final List<String> GROUP_ACTIONS = List.of("info", "permission", "parent", "meta", "clear",
            "setweight", "members");
    private static final List<String> PERMISSION_ACTIONS = List.of("set", "settemp", "unset", "check");
    private static final List<String> PARENT_ACTIONS = List.of("add", "addtemp", "remove", "set");
    private static final List<String> META_ACTIONS = List.of("setprefix", "setsuffix", "removeprefix",
            "removesuffix", "set", "unset");

    private final PermissionsPlugin plugin;

    /**
     * @param plugin the plugin
     */
    public PermCommand(@NotNull PermissionsPlugin plugin) {
        this.plugin = plugin;
    }

    private PermissionService service() {
        return plugin.service();
    }

    private Messages messages() {
        return plugin.messages();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
            @NotNull String[] args) {
        if (!sender.hasPermission(VIEW) && !sender.hasPermission(EDIT) && !sender.hasPermission(ADMIN)) {
            messages().send(sender, "no-permission");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            messages().send(sender, "help", text("label", label));
            return true;
        }
        try {
            dispatch(sender, label, args);
        } catch (IllegalArgumentException e) {
            messages().send(sender, "invalid", text("error", e.getMessage()));
        }
        return true;
    }

    private void dispatch(CommandSender sender, String label, String[] args) {
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "user" -> {
                if (args.length < 2) {
                    usage(sender, "/" + label + " user <player> <info|permission|parent|meta|clear> ...");
                    return;
                }
                String[] rest = Arrays.copyOfRange(args, 2, args.length);
                service().findUser(args[1]).whenComplete((found, error) -> {
                    if (error != null) {
                        fail(sender, error);
                    } else if (found.isEmpty()) {
                        messages().send(sender, "unknown-player", text("input", args[1]));
                    } else {
                        runSafely(sender, () -> holder(sender, label, found.get(), rest));
                    }
                });
            }
            case "group" -> {
                if (args.length < 2) {
                    usage(sender, "/" + label + " group <group> <info|permission|parent|meta|setweight|members"
                            + "|clear> ...");
                    return;
                }
                Group group = service().groupOrNull(args[1]);
                if (group == null) {
                    messages().send(sender, "unknown-group", text("input", args[1]));
                    return;
                }
                holder(sender, label, group, Arrays.copyOfRange(args, 2, args.length));
            }
            case "creategroup" -> createGroup(sender, label, args);
            case "deletegroup" -> deleteGroup(sender, label, args);
            case "listgroups" -> listGroups(sender);
            case "createtrack" -> createTrack(sender, label, args);
            case "deletetrack" -> deleteTrack(sender, label, args);
            case "listtracks" -> listTracks(sender);
            case "promote", "demote" -> promote(sender, label, args, sub.equals("promote"));
            case "info" -> messages().send(sender, "plugin-info",
                    text("version", plugin.getPluginMeta().getVersion()),
                    text("groups", service().sortedGroups().size()),
                    text("tracks", service().tracks().size()),
                    text("players", service().onlineCount()),
                    text("storage", service().config().storageType()),
                    text("mode", plugin.injector().isInjecting() ? "fast (injected)" : "fallback (attachments)"));
            case "reload" -> {
                if (require(sender, ADMIN)) {
                    plugin.reload();
                    messages().send(sender, "reloaded");
                }
            }
            case "sync" -> {
                if (require(sender, ADMIN)) {
                    service().sync().whenComplete((ignored, error) -> {
                        if (error != null) {
                            fail(sender, error);
                        } else {
                            messages().send(sender, "synced");
                        }
                    });
                }
            }
            case "export" -> exportData(sender, args);
            case "import" -> importData(sender, label, args);
            default -> messages().send(sender, "help", text("label", label));
        }
    }

    // ------------------------------------------------------------------ holders

    private void holder(CommandSender sender, String label, PermissionHolder holder, String[] args) {
        boolean isGroup = holder instanceof Group;
        String base = "/" + label + (isGroup ? " group " : " user ") + holder.displayName();
        if (args.length == 0 || args[0].equalsIgnoreCase("info")) {
            if (require(sender, VIEW)) {
                info(sender, holder);
            }
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        List<String> rest = List.of(args).subList(1, args.length);
        switch (action) {
            case "permission", "perm", "p" -> permission(sender, base, holder, rest);
            case "parent" -> parent(sender, base, holder, rest);
            case "meta" -> meta(sender, base, holder, rest);
            case "clear" -> {
                if (require(sender, EDIT)) {
                    int removed = holder.unset(node -> true);
                    save(sender, holder);
                    messages().send(sender, "holder-cleared", text("target", holder.displayName()),
                            text("count", removed));
                }
            }
            case "setweight" -> {
                if (!isGroup) {
                    usage(sender, base + " <info|permission|parent|meta|clear>");
                    return;
                }
                if (!require(sender, EDIT)) {
                    return;
                }
                if (rest.size() != 1) {
                    usage(sender, base + " setweight <number>");
                    return;
                }
                int weight = integer(rest.getFirst());
                holder.unset(node -> node.type() == NodeType.WEIGHT);
                if (weight != 0) {
                    holder.set(Node.of("weight." + weight));
                }
                save(sender, holder);
                messages().send(sender, "weight-set", text("target", holder.displayName()), text("weight", weight));
            }
            case "members" -> {
                if (!isGroup) {
                    usage(sender, base + " <info|permission|parent|meta|clear>");
                    return;
                }
                if (require(sender, VIEW)) {
                    members(sender, (Group) holder);
                }
            }
            default -> usage(sender, base + " <" + String.join("|", isGroup ? GROUP_ACTIONS : HOLDER_ACTIONS) + ">");
        }
    }

    private void info(CommandSender sender, PermissionHolder holder) {
        messages().send(sender, "info-header", text("type", holder instanceof Group ? "Group" : "Player"),
                text("target", holder.displayName()));
        if (holder instanceof Group group) {
            line(sender, "Weight", group.weight());
            line(sender, "Parents", group.parents().isEmpty() ? "none" : String.join(", ", group.parents()));
            line(sender, "Prefix", group.prefix() == null ? "none" : group.prefix());
            line(sender, "Suffix", group.suffix() == null ? "none" : group.suffix());
        } else if (holder instanceof User user) {
            Snapshot snapshot = service().snapshot(user.id());
            PlayerData data = snapshot != null ? snapshot : service().resolveOffline(user);
            line(sender, "UUID", user.id());
            line(sender, "Online", snapshot != null ? "yes" : "no");
            line(sender, "Primary group", data.primaryGroup());
            line(sender, "All groups", String.join(", ", data.groups()));
            line(sender, "Prefix", data.prefix() == null ? "none" : data.prefix());
            line(sender, "Suffix", data.suffix() == null ? "none" : data.suffix());
            if (!data.allMeta().isEmpty()) {
                line(sender, "Meta", data.allMeta().toString());
            }
        }
        List<Node> nodes = holder.nodes();
        messages().send(sender, "info-nodes", text("count", nodes.size()));
        long now = System.currentTimeMillis();
        for (Node node : nodes) {
            String extra = ContextArgs.describe(node.context());
            if (node.isTemporary()) {
                extra += " [" + Durations.format(Duration.ofMillis(node.expiry() - now)) + " left]";
            }
            messages().send(sender, node.value() ? "info-node" : "info-node-negated", text("node", node.key()),
                    text("extra", extra));
        }
    }

    private void line(CommandSender sender, String label, Object value) {
        messages().send(sender, "info-line", text("label", label), text("value", value));
    }

    private void permission(CommandSender sender, String base, PermissionHolder holder, List<String> args) {
        String usage = base + " permission <set|settemp|unset|check> <node> ...";
        if (args.isEmpty()) {
            usage(sender, usage);
            return;
        }
        String action = args.getFirst().toLowerCase(Locale.ROOT);
        ContextArgs parsed = ContextArgs.parse(args.subList(1, args.size()));
        List<String> rest = parsed.args();
        Context context = parsed.context();
        switch (action) {
            case "set" -> {
                if (!require(sender, EDIT)) {
                    return;
                }
                if (rest.isEmpty() || rest.size() > 2) {
                    usage(sender, base + " permission set <node> [true|false] [world=<world>] [server=<server>]");
                    return;
                }
                boolean value = rest.size() < 2 || bool(rest.get(1));
                Node node = Node.of(rest.getFirst(), value, context, 0);
                requirePermissionType(node);
                holder.set(node);
                save(sender, holder);
                messages().send(sender, "node-set", text("node", node.key()), text("value", value),
                        text("target", holder.displayName()), text("context", parsed.describe()));
            }
            case "settemp" -> {
                if (!require(sender, EDIT)) {
                    return;
                }
                if (rest.size() != 3) {
                    usage(sender, base + " permission settemp <node> <true|false> <duration> [world=<world>]");
                    return;
                }
                Duration duration = duration(rest.get(2));
                boolean value = bool(rest.get(1));
                Node node = Node.of(rest.getFirst(), value, context, System.currentTimeMillis() + duration.toMillis());
                requirePermissionType(node);
                holder.set(node);
                save(sender, holder);
                messages().send(sender, "node-set-temp", text("node", node.key()), text("value", value),
                        text("target", holder.displayName()), text("context", parsed.describe()),
                        text("duration", Durations.format(duration)));
            }
            case "unset" -> {
                if (!require(sender, EDIT)) {
                    return;
                }
                if (rest.size() != 1) {
                    usage(sender, base + " permission unset <node> [world=<world>] [server=<server>]");
                    return;
                }
                String key = Node.of(rest.getFirst()).key();
                int removed = holder.unset(node -> node.key().equals(key) && node.context().equals(context));
                if (removed == 0) {
                    messages().send(sender, "node-missing", text("node", key), text("target", holder.displayName()),
                            text("context", parsed.describe()));
                    return;
                }
                save(sender, holder);
                messages().send(sender, "node-unset", text("node", key), text("target", holder.displayName()),
                        text("context", parsed.describe()));
            }
            case "check" -> {
                if (!require(sender, VIEW)) {
                    return;
                }
                if (rest.size() != 1) {
                    usage(sender, base + " permission check <node>");
                    return;
                }
                check(sender, holder, rest.getFirst());
            }
            default -> usage(sender, usage);
        }
    }

    private static void requirePermissionType(Node node) {
        if (node.type() != NodeType.PERMISSION) {
            throw new IllegalArgumentException("Use the parent or meta commands for " + node.key());
        }
    }

    private void check(CommandSender sender, PermissionHolder holder, String node) {
        String key = node.toLowerCase(Locale.ROOT);
        Tristate value;
        String detail = "";
        if (holder instanceof User user) {
            Snapshot snapshot = service().snapshot(user.id());
            value = (snapshot != null ? snapshot : service().resolveOffline(user)).check(key);
            Player player = Bukkit.getPlayer(user.id());
            if (player != null && value == Tristate.UNDEFINED) {
                detail = " (Bukkit default: " + player.hasPermission(key) + ")";
            }
        } else {
            User probe = new User(new java.util.UUID(0, 0), null);
            probe.set(Node.group(((Group) holder).name(), Context.GLOBAL, 0));
            value = service().resolveOffline(probe).check(key);
            detail = " (with inheritance, any world)";
        }
        messages().send(sender, "check-result", text("target", holder.displayName()), text("node", key),
                text("value", value.name().toLowerCase(Locale.ROOT)), text("detail", detail));
    }

    private void parent(CommandSender sender, String base, PermissionHolder holder, List<String> args) {
        String usage = base + " parent <add|addtemp|remove|set> <group> ...";
        if (args.isEmpty()) {
            usage(sender, usage);
            return;
        }
        if (!require(sender, EDIT)) {
            return;
        }
        String action = args.getFirst().toLowerCase(Locale.ROOT);
        ContextArgs parsed = ContextArgs.parse(args.subList(1, args.size()));
        List<String> rest = parsed.args();
        Context context = parsed.context();
        int expected = action.equals("addtemp") ? 2 : 1;
        if (!PARENT_ACTIONS.contains(action) || rest.size() != expected) {
            usage(sender, action.equals("addtemp") ? base + " parent addtemp <group> <duration>" : usage);
            return;
        }
        String groupName = rest.getFirst().toLowerCase(Locale.ROOT);
        Group group = service().groupOrNull(groupName);
        if (group == null && !action.equals("remove")) {
            messages().send(sender, "unknown-group", text("input", rest.getFirst()));
            return;
        }
        if (holder instanceof Group self && self.name().equals(groupName)) {
            throw new IllegalArgumentException("A group cannot inherit from itself");
        }
        switch (action) {
            case "add", "set" -> {
                if (action.equals("set")) {
                    holder.unset(node -> node.type() == NodeType.GROUP && node.context().equals(context));
                }
                holder.set(Node.group(groupName, context, 0));
                save(sender, holder);
                messages().send(sender, action.equals("set") ? "parent-set" : "parent-added",
                        text("target", holder.displayName()), text("group", groupName),
                        text("context", parsed.describe()), text("time", ""));
            }
            case "addtemp" -> {
                Duration duration = duration(rest.get(1));
                holder.set(Node.group(groupName, context, System.currentTimeMillis() + duration.toMillis()));
                save(sender, holder);
                messages().send(sender, "parent-added", text("target", holder.displayName()),
                        text("group", groupName), text("context", parsed.describe()),
                        text("time", " for " + Durations.format(duration)));
            }
            case "remove" -> {
                int removed = holder.unset(node -> node.type() == NodeType.GROUP && groupName.equals(node.name())
                        && node.context().equals(context));
                if (removed == 0) {
                    messages().send(sender, "parent-missing", text("target", holder.displayName()),
                            text("group", groupName), text("context", parsed.describe()));
                    return;
                }
                save(sender, holder);
                messages().send(sender, "parent-removed", text("target", holder.displayName()),
                        text("group", groupName), text("context", parsed.describe()));
            }
            default -> usage(sender, usage);
        }
    }

    private void meta(CommandSender sender, String base, PermissionHolder holder, List<String> args) {
        String usage = base + " meta <setprefix|setsuffix|removeprefix|removesuffix|set|unset> ...";
        if (args.isEmpty()) {
            usage(sender, usage);
            return;
        }
        if (!require(sender, EDIT)) {
            return;
        }
        String action = args.getFirst().toLowerCase(Locale.ROOT);
        ContextArgs parsed = ContextArgs.parse(args.subList(1, args.size()));
        List<String> rest = parsed.args();
        Context context = parsed.context();
        switch (action) {
            case "setprefix", "setsuffix" -> {
                boolean prefix = action.equals("setprefix");
                if (rest.size() < 2) {
                    usage(sender, base + " meta " + action + " <priority> <text>");
                    return;
                }
                int priority = integer(rest.getFirst());
                String value = unquote(String.join(" ", rest.subList(1, rest.size())));
                holder.set(prefix ? Node.prefix(priority, value, context, 0) : Node.suffix(priority, value, context, 0));
                save(sender, holder);
                messages().send(sender, "affix-set", text("type", prefix ? "prefix" : "suffix"),
                        text("text", value), text("priority", priority), text("target", holder.displayName()),
                        text("context", parsed.describe()));
            }
            case "removeprefix", "removesuffix" -> {
                NodeType type = action.equals("removeprefix") ? NodeType.PREFIX : NodeType.SUFFIX;
                if (rest.size() > 1) {
                    usage(sender, base + " meta " + action + " [priority]");
                    return;
                }
                Integer priority = rest.isEmpty() ? null : integer(rest.getFirst());
                int removed = holder.unset(node -> node.type() == type && node.context().equals(context)
                        && (priority == null || node.number() == priority));
                String typeName = type.name().toLowerCase(Locale.ROOT);
                if (removed == 0) {
                    messages().send(sender, "affix-missing", text("type", typeName),
                            text("target", holder.displayName()), text("context", parsed.describe()));
                    return;
                }
                save(sender, holder);
                messages().send(sender, "affix-removed", text("type", typeName), text("count", removed),
                        text("target", holder.displayName()), text("context", parsed.describe()));
            }
            case "set" -> {
                if (rest.size() < 2) {
                    usage(sender, base + " meta set <key> <value>");
                    return;
                }
                String key = rest.getFirst().toLowerCase(Locale.ROOT);
                if (key.contains("=")) {
                    throw new IllegalArgumentException("Meta keys cannot contain =");
                }
                String value = unquote(String.join(" ", rest.subList(1, rest.size())));
                holder.set(Node.meta(key, value, context, 0));
                save(sender, holder);
                messages().send(sender, "meta-set", text("key", key), text("value", value),
                        text("target", holder.displayName()), text("context", parsed.describe()));
            }
            case "unset" -> {
                if (rest.size() != 1) {
                    usage(sender, base + " meta unset <key>");
                    return;
                }
                String key = rest.getFirst().toLowerCase(Locale.ROOT);
                int removed = holder.unset(node -> node.type() == NodeType.META && key.equals(node.name())
                        && node.context().equals(context));
                if (removed == 0) {
                    messages().send(sender, "meta-missing", text("key", key), text("target", holder.displayName()),
                            text("context", parsed.describe()));
                    return;
                }
                save(sender, holder);
                messages().send(sender, "meta-unset", text("key", key), text("target", holder.displayName()),
                        text("context", parsed.describe()));
            }
            default -> usage(sender, usage);
        }
    }

    private void members(CommandSender sender, Group group) {
        service().members(group.name())
                .thenCompose(ids -> {
                    List<CompletableFuture<String>> names = ids.stream().map(service()::nameOf).toList();
                    return CompletableFuture.allOf(names.toArray(CompletableFuture[]::new))
                            .thenApply(ignored -> names.stream().map(CompletableFuture::join).sorted().toList());
                })
                .whenComplete((names, error) -> {
                    if (error != null) {
                        fail(sender, error);
                    } else if (names.isEmpty()) {
                        messages().send(sender, "members-none", text("group", group.name()));
                    } else {
                        messages().send(sender, "members", text("group", group.name()), text("count", names.size()),
                                text("players", String.join(", ", names)));
                    }
                });
    }

    // ------------------------------------------------------------------ groups and tracks

    private void createGroup(CommandSender sender, String label, String[] args) {
        if (!require(sender, EDIT)) {
            return;
        }
        if (args.length < 2 || args.length > 3) {
            usage(sender, "/" + label + " creategroup <name> [weight]");
            return;
        }
        int weight = args.length == 3 ? integer(args[2]) : 0;
        Group group = service().createGroup(args[1], weight);
        if (group == null) {
            messages().send(sender, "group-exists", text("group", args[1].toLowerCase(Locale.ROOT)));
            return;
        }
        messages().send(sender, "group-created", text("group", group.name()), text("weight", weight));
    }

    private void deleteGroup(CommandSender sender, String label, String[] args) {
        if (!require(sender, EDIT)) {
            return;
        }
        if (args.length != 2) {
            usage(sender, "/" + label + " deletegroup <name>");
            return;
        }
        if (!service().deleteGroup(args[1])) {
            messages().send(sender, "unknown-group", text("input", args[1]));
            return;
        }
        messages().send(sender, "group-deleted", text("group", args[1].toLowerCase(Locale.ROOT)));
    }

    private void listGroups(CommandSender sender) {
        if (!require(sender, VIEW)) {
            return;
        }
        List<Group> groups = service().sortedGroups();
        messages().send(sender, "groups-header", text("count", groups.size()));
        for (Group group : groups) {
            messages().send(sender, "groups-line", text("group", group.name()), text("weight", group.weight()),
                    text("affix", group.prefix() == null ? "" : group.prefix()));
        }
    }

    private void createTrack(CommandSender sender, String label, String[] args) {
        if (!require(sender, EDIT)) {
            return;
        }
        if (args.length < 3) {
            usage(sender, "/" + label + " createtrack <name> <group1> <group2> ... (lowest first)");
            return;
        }
        List<String> groups = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            Group group = service().groupOrNull(args[i]);
            if (group == null) {
                messages().send(sender, "unknown-group", text("input", args[i]));
                return;
            }
            groups.add(group.name());
        }
        Track track = new Track(args[1].toLowerCase(Locale.ROOT), groups);
        service().saveTrack(track);
        messages().send(sender, "track-saved", text("track", track.name()),
                text("groups", String.join(" > ", track.groups())));
    }

    private void deleteTrack(CommandSender sender, String label, String[] args) {
        if (!require(sender, EDIT)) {
            return;
        }
        if (args.length != 2) {
            usage(sender, "/" + label + " deletetrack <name>");
            return;
        }
        if (!service().deleteTrack(args[1])) {
            messages().send(sender, "unknown-track", text("input", args[1]));
            return;
        }
        messages().send(sender, "track-deleted", text("track", args[1].toLowerCase(Locale.ROOT)));
    }

    private void listTracks(CommandSender sender) {
        if (!require(sender, VIEW)) {
            return;
        }
        Collection<Track> tracks = service().tracks();
        messages().send(sender, "tracks-header", text("count", tracks.size()));
        for (Track track : tracks) {
            messages().send(sender, "tracks-line", text("track", track.name()),
                    text("groups", String.join(" > ", track.groups())));
        }
    }

    private void promote(CommandSender sender, String label, String[] args, boolean up) {
        if (!require(sender, EDIT)) {
            return;
        }
        if (args.length != 3) {
            usage(sender, "/" + label + " " + (up ? "promote" : "demote") + " <player> <track>");
            return;
        }
        Track track = service().track(args[2]);
        if (track == null) {
            messages().send(sender, "unknown-track", text("input", args[2]));
            return;
        }
        service().findUser(args[1]).whenComplete((found, error) -> {
            if (error != null) {
                fail(sender, error);
            } else if (found.isEmpty()) {
                messages().send(sender, "unknown-player", text("input", args[1]));
            } else {
                runSafely(sender, () -> moveOnTrack(sender, found.get(), track, up));
            }
        });
    }

    private void moveOnTrack(CommandSender sender, User user, Track track, boolean up) {
        List<String> ladder = track.groups();
        int current = -1;
        for (Node node : user.nodes()) {
            if (node.type() == NodeType.GROUP && node.value() && node.context().isGlobal()) {
                current = Math.max(current, ladder.indexOf(node.name()));
            }
        }
        String player = user.displayName();
        String from = current >= 0 ? ladder.get(current) : null;
        if (up) {
            if (current == ladder.size() - 1) {
                messages().send(sender, "promote-top", text("player", player), text("track", track.name()));
                return;
            }
            String to = ladder.get(current + 1);
            if (service().groupOrNull(to) == null) {
                messages().send(sender, "unknown-group", text("input", to));
                return;
            }
            removeGlobalGroup(user, from);
            user.set(Node.group(to, Context.GLOBAL, 0));
            save(sender, user);
            messages().send(sender, "promoted", text("player", player), text("group", to),
                    text("track", track.name()));
            return;
        }
        if (current < 0) {
            messages().send(sender, "not-on-track", text("player", player), text("track", track.name()));
            return;
        }
        removeGlobalGroup(user, from);
        if (current == 0) {
            save(sender, user);
            messages().send(sender, "demoted-off", text("player", player), text("group", from),
                    text("track", track.name()));
            return;
        }
        String to = ladder.get(current - 1);
        user.set(Node.group(to, Context.GLOBAL, 0));
        save(sender, user);
        messages().send(sender, "demoted", text("player", player), text("group", to), text("track", track.name()));
    }

    private static void removeGlobalGroup(User user, String group) {
        if (group != null) {
            user.unset(node -> node.type() == NodeType.GROUP && group.equals(node.name())
                    && node.context().isGlobal());
        }
    }

    // ------------------------------------------------------------------ backups

    private void exportData(CommandSender sender, String[] args) {
        if (!require(sender, ADMIN)) {
            return;
        }
        String name = args.length > 1 ? fileName(args[1]) : "backup-" + System.currentTimeMillis();
        File file = backupFile(name);
        service().export(file).whenComplete((players, error) -> {
            if (error != null) {
                fail(sender, error);
            } else {
                messages().send(sender, "exported", text("file", "backups/" + file.getName()),
                        text("players", players));
            }
        });
    }

    private void importData(CommandSender sender, String label, String[] args) {
        if (!require(sender, ADMIN)) {
            return;
        }
        if (args.length != 2) {
            usage(sender, "/" + label + " import <file>");
            return;
        }
        File file = backupFile(fileName(args[1]));
        if (!file.isFile()) {
            messages().send(sender, "import-missing", text("file", "backups/" + file.getName()));
            return;
        }
        service().importFrom(file).whenComplete((data, error) -> {
            if (error != null) {
                fail(sender, error);
            } else {
                messages().send(sender, "imported", text("groups", data.groups().size()),
                        text("players", data.users().size()), text("tracks", data.tracks().size()));
            }
        });
    }

    private File backupFile(String name) {
        File folder = new File(plugin.getDataFolder(), "backups");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IllegalArgumentException("Could not create " + folder);
        }
        return new File(folder, name.endsWith(".yml") ? name : name + ".yml");
    }

    private static String fileName(String input) {
        if (!input.matches("[A-Za-z0-9_.\\-]{1,64}") || input.contains("..")) {
            throw new IllegalArgumentException("File names may only use letters, digits, _ - and .");
        }
        return input;
    }

    // ------------------------------------------------------------------ helpers

    private void save(CommandSender sender, PermissionHolder holder) {
        service().save(holder).whenComplete((ignored, error) -> {
            if (error != null) {
                messages().send(sender, "save-failed", text("target", holder.displayName()));
            }
        });
    }

    private boolean require(CommandSender sender, String permission) {
        if (sender.hasPermission(permission) || sender.hasPermission(ADMIN)) {
            return true;
        }
        messages().send(sender, "no-permission");
        return false;
    }

    private void usage(CommandSender sender, String usage) {
        messages().send(sender, "usage", text("usage", usage));
    }

    private void runSafely(CommandSender sender, Runnable work) {
        try {
            work.run();
        } catch (IllegalArgumentException e) {
            messages().send(sender, "invalid", text("error", e.getMessage()));
        } catch (RuntimeException e) {
            fail(sender, e);
        }
    }

    private void fail(CommandSender sender, Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof IllegalArgumentException) {
            messages().send(sender, "invalid", text("error", cause.getMessage()));
            return;
        }
        plugin.getLogger().log(Level.SEVERE, "A /perm command failed", cause);
        messages().send(sender, "error", text("error", String.valueOf(cause.getMessage())));
    }

    private static int integer(String input) {
        try {
            return Integer.parseInt(input);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + input + "' is not a whole number", e);
        }
    }

    private static boolean bool(String input) {
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "true", "yes", "allow", "1" -> true;
            case "false", "no", "deny", "0" -> false;
            default -> throw new IllegalArgumentException("'" + input + "' must be true or false");
        };
    }

    private static Duration duration(String input) {
        Optional<Duration> parsed = Durations.parse(input);
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("'" + input + "' is not a duration; use something like 30d, 12h or 1w2d");
        }
        return parsed.get();
    }

    private static String unquote(String text) {
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            return text.substring(1, text.length() - 1);
        }
        return text;
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission(VIEW) && !sender.hasPermission(EDIT) && !sender.hasPermission(ADMIN)) {
            return List.of();
        }
        return filter(suggest(args), args[args.length - 1]);
    }

    private List<String> suggest(String[] args) {
        int n = args.length;
        if (n == 1) {
            return ROOT;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "user" -> {
                return n == 2 ? playerNames() : holderSuggestions(args, false);
            }
            case "group" -> {
                return n == 2 ? groupNames() : holderSuggestions(args, true);
            }
            case "deletegroup" -> {
                return n == 2 ? groupNames() : List.of();
            }
            case "createtrack" -> {
                return n >= 3 ? groupNames() : List.of();
            }
            case "deletetrack" -> {
                return n == 2 ? trackNames() : List.of();
            }
            case "promote", "demote" -> {
                return n == 2 ? playerNames() : n == 3 ? trackNames() : List.of();
            }
            case "import" -> {
                return n == 2 ? backupNames() : List.of();
            }
            default -> {
                return List.of();
            }
        }
    }

    private List<String> holderSuggestions(String[] args, boolean group) {
        int n = args.length;
        if (n == 3) {
            return group ? GROUP_ACTIONS : HOLDER_ACTIONS;
        }
        String action = args[2].toLowerCase(Locale.ROOT);
        String verb = n >= 4 ? args[3].toLowerCase(Locale.ROOT) : "";
        if (args[n - 1].contains("=")) {
            return contextSuggestions();
        }
        return switch (action) {
            case "permission", "perm", "p" -> switch (n) {
                case 4 -> PERMISSION_ACTIONS;
                case 5 -> permissionNames(args[4]);
                case 6 -> verb.equals("check") ? List.of() : List.of("true", "false");
                case 7 -> verb.equals("settemp") ? List.of("1h", "1d", "7d", "30d") : contextSuggestions();
                default -> contextSuggestions();
            };
            case "parent" -> switch (n) {
                case 4 -> PARENT_ACTIONS;
                case 5 -> groupNames();
                case 6 -> verb.equals("addtemp") ? List.of("1h", "1d", "7d", "30d") : contextSuggestions();
                default -> contextSuggestions();
            };
            case "meta" -> switch (n) {
                case 4 -> META_ACTIONS;
                case 5 -> verb.startsWith("set") && !verb.equals("set") ? List.of("100", "50", "10") : List.of();
                default -> List.of();
            };
            default -> List.of();
        };
    }

    private List<String> contextSuggestions() {
        List<String> out = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            out.add("world=" + world.getName().toLowerCase(Locale.ROOT));
        }
        out.add("server=" + service().config().server());
        return out;
    }

    private static List<String> permissionNames(String typed) {
        String lower = typed.toLowerCase(Locale.ROOT);
        return Bukkit.getPluginManager().getPermissions().stream()
                .map(Permission::getName)
                .filter(name -> name.startsWith(lower))
                .sorted()
                .limit(50)
                .toList();
    }

    private List<String> groupNames() {
        return service().sortedGroups().stream().map(Group::name).toList();
    }

    private List<String> trackNames() {
        return service().tracks().stream().map(Track::name).sorted().toList();
    }

    private static List<String> playerNames() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
    }

    private List<String> backupNames() {
        File[] files = new File(plugin.getDataFolder(), "backups").listFiles((dir, name) -> name.endsWith(".yml"));
        return files == null ? List.of() : Stream.of(files).map(File::getName).sorted().toList();
    }

    private static List<String> filter(List<String> options, String typed) {
        String lower = typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(option);
            }
        }
        return out;
    }
}
