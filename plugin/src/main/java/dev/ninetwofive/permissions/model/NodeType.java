package dev.ninetwofive.permissions.model;

/** What a node means, decided by the shape of its key. */
public enum NodeType {
    /** A permission, possibly a wildcard such as {@code a.b.*} or {@code *}. */
    PERMISSION,
    /** {@code group.<name>}: membership of (inheritance from) a group. */
    GROUP,
    /** {@code prefix.<priority>.<text>}. */
    PREFIX,
    /** {@code suffix.<priority>.<text>}. */
    SUFFIX,
    /** {@code meta.<key>=<value>}. */
    META,
    /** {@code weight.<n>}: a group's weight. */
    WEIGHT
}
