package dev.ninetwofive.permissions.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;

/**
 * A group or a player: a list of nodes. Reads are lock-free (an immutable list behind a volatile field); writes
 * are synchronized and copy the list. Holders have few nodes and change rarely, so this is the cheapest option.
 */
public abstract class PermissionHolder {

    private volatile List<Node> nodes = List.of();
    private volatile long nextExpiry = Long.MAX_VALUE;

    /** @return a short label for messages, such as the group name or player name */
    public abstract @NotNull String displayName();

    /** @return the current nodes (immutable) */
    public @NotNull List<Node> nodes() {
        return nodes;
    }

    /** @return the earliest expiry among temporary nodes, or {@link Long#MAX_VALUE} */
    public long nextExpiry() {
        return nextExpiry;
    }

    /**
     * Adds a node, replacing any node in the same slot (see {@link Node#identity()}).
     *
     * @param node the node
     * @return {@code false} if exactly this node was already present
     */
    public synchronized boolean set(@NotNull Node node) {
        List<Node> current = nodes;
        if (current.contains(node)) {
            return false;
        }
        String identity = node.identity();
        List<Node> updated = new ArrayList<>(current.size() + 1);
        for (Node existing : current) {
            if (!existing.identity().equals(identity)) {
                updated.add(existing);
            }
        }
        updated.add(node);
        publish(updated);
        return true;
    }

    /**
     * Removes matching nodes.
     *
     * @param filter which nodes to remove
     * @return how many were removed
     */
    public synchronized int unset(@NotNull Predicate<Node> filter) {
        List<Node> current = nodes;
        List<Node> updated = new ArrayList<>(current.size());
        for (Node node : current) {
            if (!filter.test(node)) {
                updated.add(node);
            }
        }
        int removed = current.size() - updated.size();
        if (removed > 0) {
            publish(updated);
        }
        return removed;
    }

    /**
     * Replaces every node.
     *
     * @param replacement the new nodes
     */
    public synchronized void replaceAll(@NotNull Collection<Node> replacement) {
        publish(new ArrayList<>(replacement));
    }

    /**
     * Drops expired nodes.
     *
     * @param now epoch millis
     * @return whether anything was removed
     */
    public boolean removeExpired(long now) {
        if (nextExpiry > now) {
            return false;
        }
        return unset(node -> node.isExpired(now)) > 0;
    }

    private void publish(List<Node> updated) {
        long earliest = Long.MAX_VALUE;
        for (Node node : updated) {
            if (node.isTemporary()) {
                earliest = Math.min(earliest, node.expiry());
            }
        }
        nodes = List.copyOf(updated);
        nextExpiry = earliest;
    }
}
