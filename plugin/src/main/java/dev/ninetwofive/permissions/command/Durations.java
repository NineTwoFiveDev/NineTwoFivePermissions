package dev.ninetwofive.permissions.command;

import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/** Parses and prints short durations like {@code 1w2d}, {@code 12h30m} or {@code 90s}. */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d+)([wdhms])");

    private Durations() {
    }

    /**
     * @param input text such as {@code 30d} or {@code 1h30m}
     * @return the duration, or empty if the text is not a positive duration
     */
    public static @NotNull Optional<Duration> parse(@NotNull String input) {
        String text = input.trim().toLowerCase(java.util.Locale.ROOT);
        Matcher matcher = PART.matcher(text);
        Duration total = Duration.ZERO;
        int end = 0;
        while (matcher.find()) {
            if (matcher.start() != end) {
                return Optional.empty();
            }
            end = matcher.end();
            long amount;
            try {
                amount = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
            try {
                total = total.plus(switch (matcher.group(2)) {
                    case "w" -> Duration.ofDays(Math.multiplyExact(amount, 7));
                    case "d" -> Duration.ofDays(amount);
                    case "h" -> Duration.ofHours(amount);
                    case "m" -> Duration.ofMinutes(amount);
                    default -> Duration.ofSeconds(amount);
                });
            } catch (ArithmeticException e) {
                return Optional.empty();
            }
        }
        if (end == 0 || end != text.length() || total.isZero()) {
            return Optional.empty();
        }
        return Optional.of(total);
    }

    /**
     * @param duration a duration
     * @return a short form such as {@code 2d 3h 5m}
     */
    public static @NotNull String format(@NotNull Duration duration) {
        long seconds = Math.max(0, duration.toSeconds());
        if (seconds == 0) {
            return "0s";
        }
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        long secs = seconds % 60;
        StringBuilder out = new StringBuilder();
        append(out, days, "d");
        append(out, hours, "h");
        append(out, minutes, "m");
        if (days == 0 && hours == 0) {
            append(out, secs, "s");
        }
        return out.toString().trim();
    }

    private static void append(StringBuilder out, long amount, String unit) {
        if (amount > 0) {
            out.append(amount).append(unit).append(' ');
        }
    }
}
