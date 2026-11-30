package dev.ninetwofive.permissions.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.permissions.model.Context;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DurationsTest {

    @Test
    void parsesCombinedUnits() {
        assertEquals(Optional.of(Duration.ofDays(30)), Durations.parse("30d"));
        assertEquals(Optional.of(Duration.ofDays(9)), Durations.parse("1w2d"));
        assertEquals(Optional.of(Duration.ofMinutes(90)), Durations.parse("1H30m"));
        assertEquals(Optional.of(Duration.ofSeconds(45)), Durations.parse("45s"));
    }

    @Test
    void rejectsJunk() {
        for (String bad : List.of("", "0d", "d", "10", "1x", "1d junk", "1d-2h", "99999999999999999999d")) {
            assertTrue(Durations.parse(bad).isEmpty(), bad);
        }
    }

    @Test
    void formatsShort() {
        assertEquals("2d 3h", Durations.format(Duration.ofHours(51)));
        assertEquals("5m 10s", Durations.format(Duration.ofSeconds(310)));
        assertEquals("0s", Durations.format(Duration.ZERO));
    }

    @Test
    void splitsTrailingContexts() {
        ContextArgs parsed = ContextArgs.parse("claimme.fly", "true", "world=World_Nether", "server=survival");
        assertEquals(List.of("claimme.fly", "true"), parsed.args());
        assertEquals(new Context("world_nether", "survival"), parsed.context());
        assertEquals(Context.GLOBAL, ContextArgs.parse("a", "b").context());
    }
}
