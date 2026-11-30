package dev.ninetwofive.permissions.command;

import dev.ninetwofive.permissions.model.Context;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * Splits trailing {@code world=<name>} and {@code server=<name>} arguments off a command.
 *
 * @param args    the arguments without the context ones
 * @param context the context they described ({@link Context#GLOBAL} if none)
 */
public record ContextArgs(@NotNull List<String> args, @NotNull Context context) {

    /**
     * @param args all arguments
     * @return the split
     */
    public static @NotNull ContextArgs parse(@NotNull List<String> args) {
        List<String> rest = new ArrayList<>(args);
        String world = null;
        String server = null;
        while (!rest.isEmpty()) {
            String last = rest.getLast().toLowerCase(Locale.ROOT);
            if (last.startsWith("world=") && world == null) {
                world = last.substring(6);
            } else if (last.startsWith("server=") && server == null) {
                server = last.substring(7);
            } else {
                break;
            }
            rest.removeLast();
        }
        return new ContextArgs(rest, new Context(world, server));
    }

    /**
     * @param args all arguments
     * @return the split
     */
    public static @NotNull ContextArgs parse(@NotNull String... args) {
        return parse(Arrays.asList(args));
    }

    /** @return " (world=x)" style text for messages, or empty for global */
    public @NotNull String describe() {
        return describe(context);
    }

    /**
     * @param context a context
     * @return " (world=x)" style text for messages, or empty for global
     */
    public static @NotNull String describe(@NotNull Context context) {
        return context.isGlobal() ? "" : " (" + context + ")";
    }
}
