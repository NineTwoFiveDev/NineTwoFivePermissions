package dev.ninetwofive.permissions.model;

import dev.ninetwofive.permissions.api.GroupInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** A named group. Its weight is its global {@code weight.<n>} node (0 if none). */
public final class Group extends PermissionHolder implements GroupInfo {

    private final String name;

    /**
     * @param name the group name (checked with {@link Node#requireName})
     */
    public Group(@NotNull String name) {
        Node.requireName(name);
        this.name = name;
    }

    @Override
    public @NotNull String name() {
        return name;
    }

    @Override
    public @NotNull String displayName() {
        return name;
    }

    @Override
    public int weight() {
        for (Node node : nodes()) {
            if (node.type() == NodeType.WEIGHT && node.context().isGlobal() && node.value()) {
                return node.number();
            }
        }
        return 0;
    }

    @Override
    public @Nullable String prefix() {
        return best(NodeType.PREFIX);
    }

    @Override
    public @Nullable String suffix() {
        return best(NodeType.SUFFIX);
    }

    private String best(NodeType type) {
        Node best = null;
        for (Node node : nodes()) {
            if (node.type() == type && node.value() && node.context().isGlobal()
                    && (best == null || node.number() > best.number())) {
                best = node;
            }
        }
        return best == null ? null : best.text();
    }

    @Override
    public @NotNull Map<String, String> meta() {
        Map<String, String> meta = new LinkedHashMap<>();
        for (Node node : nodes()) {
            if (node.type() == NodeType.META && node.value() && node.context().isGlobal()) {
                meta.putIfAbsent(node.name(), node.text());
            }
        }
        return meta;
    }

    @Override
    public @NotNull List<String> parents() {
        List<String> parents = new ArrayList<>();
        for (Node node : nodes()) {
            if (node.type() == NodeType.GROUP && node.value()) {
                parents.add(node.name());
            }
        }
        return parents;
    }
}
