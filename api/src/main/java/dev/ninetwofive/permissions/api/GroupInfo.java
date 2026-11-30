package dev.ninetwofive.permissions.api;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** A read-only view of a group's own settings (not including what it inherits). */
public interface GroupInfo {

    /** @return the lower-case group name */
    @NotNull String name();

    /** @return the weight; higher wins when groups disagree */
    int weight();

    /** @return the group's own highest-priority prefix, or {@code null} */
    @Nullable String prefix();

    /** @return the group's own highest-priority suffix, or {@code null} */
    @Nullable String suffix();

    /** @return the group's own meta values */
    @NotNull Map<String, String> meta();

    /** @return the groups this group inherits from directly */
    @NotNull List<String> parents();
}
