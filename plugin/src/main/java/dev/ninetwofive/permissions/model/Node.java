package dev.ninetwofive.permissions.model;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One entry on a group or player: a key, a value, where it applies and when it expires. The key's shape decides
 * the {@link NodeType}; see that class for the formats. Immutable.
 */
public final class Node {

    private final String key;
    private final boolean value;
    private final Context context;
    private final long expiry;

    private final NodeType type;
    /** Group name, meta key or permission, depending on the type. */
    private final String name;
    /** Prefix/suffix text or meta value. */
    private final String text;
    /** Prefix/suffix priority or weight. */
    private final int number;

    private Node(String key, boolean value, Context context, long expiry, NodeType type, String name, String text,
            int number) {
        this.key = key;
        this.value = value;
        this.context = context;
        this.expiry = expiry;
        this.type = type;
        this.name = name;
        this.text = text;
        this.number = number;
    }

    /**
     * Parses a key. Permissions, group names and meta keys are made lower case; prefix, suffix and meta values
     * keep their case.
     *
     * @param key     the key
     * @param value   {@code true} to grant, {@code false} to deny
     * @param context where it applies
     * @param expiry  epoch millis when it expires, or 0 for never
     * @return the node
     * @throws IllegalArgumentException if the key is blank or malformed
     */
    public static @NotNull Node of(@NotNull String key, boolean value, @NotNull Context context, long expiry) {
        // Prefix, suffix and meta text keep trailing spaces ("&6[VIP] " is a common prefix).
        String trimmed = isTextType(key.stripLeading()) ? key.stripLeading() : key.strip();
        if (trimmed.isEmpty() || trimmed.indexOf(' ') >= 0 && !isTextType(trimmed)) {
            throw new IllegalArgumentException("Invalid node '" + key + "'");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        long exp = Math.max(0, expiry);
        if (lower.startsWith("group.") && lower.length() > 6) {
            String group = lower.substring(6);
            requireName(group);
            return new Node(lower, value, context, exp, NodeType.GROUP, group, null, 0);
        }
        if (lower.startsWith("prefix.") || lower.startsWith("suffix.")) {
            NodeType type = lower.startsWith("prefix.") ? NodeType.PREFIX : NodeType.SUFFIX;
            int dot = trimmed.indexOf('.', 7);
            if (dot < 0) {
                throw new IllegalArgumentException("Expected " + lower.substring(0, 6) + ".<priority>.<text>");
            }
            int priority = parseInt(trimmed.substring(7, dot), key);
            String body = trimmed.substring(dot + 1);
            String normalised = lower.substring(0, 7) + priority + "." + body;
            return new Node(normalised, value, context, exp, type, null, body, priority);
        }
        if (lower.startsWith("meta.")) {
            int eq = trimmed.indexOf('=');
            if (eq < 6) {
                throw new IllegalArgumentException("Expected meta.<key>=<value>");
            }
            String metaKey = lower.substring(5, eq);
            if (metaKey.indexOf(' ') >= 0) {
                throw new IllegalArgumentException("Meta keys cannot contain spaces");
            }
            String metaValue = trimmed.substring(eq + 1);
            return new Node("meta." + metaKey + "=" + metaValue, value, context, exp, NodeType.META, metaKey,
                    metaValue, 0);
        }
        if (lower.startsWith("weight.") && lower.length() > 7) {
            int weight = parseInt(lower.substring(7), key);
            return new Node("weight." + weight, value, context, exp, NodeType.WEIGHT, null, null, weight);
        }
        return new Node(lower, value, context, exp, NodeType.PERMISSION, lower, null, 0);
    }

    /** Shorthand for a permanent, global, granted node. */
    public static @NotNull Node of(@NotNull String key) {
        return of(key, true, Context.GLOBAL, 0);
    }

    /** @return a group membership node */
    public static @NotNull Node group(@NotNull String group, @NotNull Context context, long expiry) {
        return of("group." + group, true, context, expiry);
    }

    /** @return a prefix node */
    public static @NotNull Node prefix(int priority, @NotNull String text, @NotNull Context context, long expiry) {
        return of("prefix." + priority + "." + text, true, context, expiry);
    }

    /** @return a suffix node */
    public static @NotNull Node suffix(int priority, @NotNull String text, @NotNull Context context, long expiry) {
        return of("suffix." + priority + "." + text, true, context, expiry);
    }

    /** @return a meta node */
    public static @NotNull Node meta(@NotNull String key, @NotNull String value, @NotNull Context context,
            long expiry) {
        return of("meta." + key + "=" + value, true, context, expiry);
    }

    private static boolean isTextType(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.startsWith("prefix.") || lower.startsWith("suffix.") || lower.startsWith("meta.");
    }

    /**
     * Checks a group or track name.
     *
     * @param name the name
     * @throws IllegalArgumentException if it is not 1-36 of {@code a-z 0-9 _ -}
     */
    public static void requireName(@NotNull String name) {
        if (!name.matches("[a-z0-9_\\-]{1,36}")) {
            throw new IllegalArgumentException("Names may only use a-z, 0-9, _ and - (up to 36), got '" + name + "'");
        }
    }

    private static int parseInt(String number, String key) {
        try {
            return Integer.parseInt(number);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + number + "' in '" + key + "' is not a whole number", e);
        }
    }

    /** @return the normalised key, as stored */
    public @NotNull String key() {
        return key;
    }

    /** @return {@code true} if granted, {@code false} if negated */
    public boolean value() {
        return value;
    }

    /** @return where the node applies */
    public @NotNull Context context() {
        return context;
    }

    /** @return expiry in epoch millis, or 0 for permanent */
    public long expiry() {
        return expiry;
    }

    /** @return whether the node is temporary */
    public boolean isTemporary() {
        return expiry > 0;
    }

    /**
     * @param now epoch millis
     * @return whether the node has expired
     */
    public boolean isExpired(long now) {
        return expiry > 0 && expiry <= now;
    }

    /** @return the type */
    public @NotNull NodeType type() {
        return type;
    }

    /** @return the group name for {@link NodeType#GROUP}, the key for {@link NodeType#META}, the node for permissions */
    public @Nullable String name() {
        return name;
    }

    /** @return the text for prefixes and suffixes, the value for meta */
    public @Nullable String text() {
        return text;
    }

    /** @return the priority for prefixes and suffixes, the weight for weight nodes */
    public int number() {
        return number;
    }

    /**
     * What makes two nodes "the same slot": setting a node replaces any node with the same identity. A prefix's
     * slot is its priority, a meta value's slot is its key, a group has one weight.
     *
     * @return the identity string
     */
    public @NotNull String identity() {
        String slot = switch (type) {
            case PREFIX, SUFFIX -> type.name() + ":" + number;
            case META -> "META:" + name;
            case WEIGHT -> "WEIGHT";
            case GROUP, PERMISSION -> key;
        };
        return slot + "@" + context;
    }

    /**
     * @param newExpiry the new expiry
     * @return a copy with a different expiry
     */
    public @NotNull Node withExpiry(long newExpiry) {
        return new Node(key, value, context, Math.max(0, newExpiry), type, name, text, number);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Node other && value == other.value && expiry == other.expiry && key.equals(other.key)
                && context.equals(other.context);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, value, context, expiry);
    }

    @Override
    public @NotNull String toString() {
        return (value ? "" : "-") + key + (context.isGlobal() ? "" : " (" + context + ")")
                + (expiry > 0 ? " until " + expiry : "");
    }
}
