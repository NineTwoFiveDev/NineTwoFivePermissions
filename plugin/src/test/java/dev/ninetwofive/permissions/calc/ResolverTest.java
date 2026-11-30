package dev.ninetwofive.permissions.calc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.permissions.api.PlayerData;
import dev.ninetwofive.permissions.api.Tristate;
import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Group;
import dev.ninetwofive.permissions.model.Node;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResolverTest {

    private static final UUID ID = UUID.randomUUID();
    private static final Context OVERWORLD = new Context("world", "survival");

    private final Map<String, Group> groups = new HashMap<>();
    private Resolver resolver;

    @BeforeEach
    void setUp() {
        groups.clear();
        resolver = new Resolver(groups::get, "default", null);
        group("default", 0, Node.of("basics.spawn"), Node.prefix(1, "&7Member ", Context.GLOBAL, 0));
    }

    private Group group(String name, int weight, Node... nodes) {
        Group group = new Group(name);
        if (weight != 0) {
            group.set(Node.of("weight." + weight));
        }
        for (Node node : nodes) {
            group.set(node);
        }
        groups.put(name, group);
        return group;
    }

    private Snapshot resolve(Node... userNodes) {
        return resolver.resolve(ID, List.of(userNodes), OVERWORLD, System.currentTimeMillis());
    }

    @Test
    void playersWithoutGroupsGetTheDefaultGroup() {
        Snapshot data = resolve();
        assertEquals("default", data.primaryGroup());
        assertEquals(List.of("default"), data.groups());
        assertTrue(data.has("basics.spawn"));
        assertEquals("&7Member ", data.prefix());
    }

    @Test
    void inheritanceIsWalkedAndHigherWeightWins() {
        group("vip", 10, Node.group("default", Context.GLOBAL, 0), Node.of("claimme.fly"),
                Node.of("chat.color", false, Context.GLOBAL, 0), Node.prefix(10, "&6VIP ", Context.GLOBAL, 0));
        group("builder", 5, Node.of("chat.color"), Node.of("worldedit.use"));
        Snapshot data = resolve(Node.group("builder", Context.GLOBAL, 0), Node.group("vip", Context.GLOBAL, 0));

        assertEquals("vip", data.primaryGroup());
        assertEquals(List.of("vip", "builder", "default"), data.groups());
        assertTrue(data.has("claimme.fly"));
        assertTrue(data.has("worldedit.use"));
        assertTrue(data.has("basics.spawn"), "inherited through vip -> default");
        assertEquals(Tristate.FALSE, data.check("chat.color"), "vip (weight 10) beats builder (weight 5)");
        assertEquals("&6VIP ", data.prefix());
        assertTrue(data.inGroup("DEFAULT"));
    }

    @Test
    void playerNodesBeatGroupNodes() {
        group("vip", 10, Node.of("claimme.fly"), Node.meta("basics.homes", "5", Context.GLOBAL, 0));
        Snapshot data = resolve(Node.group("vip", Context.GLOBAL, 0),
                Node.of("claimme.fly", false, Context.GLOBAL, 0),
                Node.meta("basics.homes", "8", Context.GLOBAL, 0));
        assertEquals(Tristate.FALSE, data.check("claimme.fly"));
        assertEquals("8", data.meta("basics.homes"));
    }

    @Test
    void wildcardsAndNegationResolveMostSpecificFirst() {
        Snapshot data = resolve(Node.of("claimme.*"), Node.of("claimme.admin.*", false, Context.GLOBAL, 0));
        assertEquals(Tristate.TRUE, data.check("claimme.claim"));
        assertEquals(Tristate.TRUE, data.check("ClaimMe.Claim.Size"), "case-insensitive");
        assertEquals(Tristate.FALSE, data.check("claimme.admin.delete"));
        assertEquals(Tristate.UNDEFINED, data.check("other.thing"));

        Snapshot star = resolve(Node.of("*"));
        assertEquals(Tristate.TRUE, star.check("anything.at.all"));
    }

    @Test
    void contextsLimitWhereNodesApplyAndSpecificBeatsGlobal() {
        Snapshot data = resolve(
                Node.of("claimme.fly", false, Context.GLOBAL, 0),
                Node.of("claimme.fly", true, new Context("world", null), 0),
                Node.of("nether.only", true, new Context("world_nether", null), 0),
                Node.of("survival.only", true, new Context(null, "survival"), 0),
                Node.of("creative.only", true, new Context(null, "creative"), 0));
        assertEquals(Tristate.TRUE, data.check("claimme.fly"));
        assertEquals(Tristate.UNDEFINED, data.check("nether.only"));
        assertEquals(Tristate.TRUE, data.check("survival.only"));
        assertEquals(Tristate.UNDEFINED, data.check("creative.only"));
    }

    @Test
    void expiredNodesAreIgnoredAndValidUntilTracksTheNextExpiry() {
        long now = System.currentTimeMillis();
        group("vip", 10, Node.of("claimme.fly"));
        Snapshot data = resolve(Node.group("vip", Context.GLOBAL, now + 60_000),
                Node.of("old.perm", true, Context.GLOBAL, now - 1));
        assertTrue(data.has("claimme.fly"));
        assertFalse(data.has("old.perm"));
        assertEquals(now + 60_000, data.validUntil());

        Snapshot later = resolver.resolve(ID, List.of(Node.group("vip", Context.GLOBAL, now + 60_000)), OVERWORLD,
                now + 120_000);
        assertEquals("default", later.primaryGroup(), "membership expired, back to default");
    }

    @Test
    void inheritanceLoopsDoNotHang() {
        group("a", 1, Node.group("b", Context.GLOBAL, 0), Node.of("from.a"));
        group("b", 1, Node.group("a", Context.GLOBAL, 0), Node.of("from.b"));
        Snapshot data = resolve(Node.group("a", Context.GLOBAL, 0));
        assertTrue(data.has("from.a"));
        assertTrue(data.has("from.b"));
    }

    @Test
    void highestPriorityPrefixWinsAnywhere() {
        group("vip", 10, Node.prefix(10, "VIP", Context.GLOBAL, 0), Node.suffix(5, "*", Context.GLOBAL, 0));
        Snapshot data = resolve(Node.group("vip", Context.GLOBAL, 0), Node.prefix(5, "Mine", Context.GLOBAL, 0));
        assertEquals("VIP", data.prefix(), "priority 10 beats the player's priority 5");
        assertEquals("*", data.suffix());
    }

    @Test
    void limitsReadMetaThenUnlimitedThenHighestNumber() {
        assertEquals(1, resolve().limit("basics.homes", 1));
        assertEquals(3, resolve(Node.of("basics.homes.2"), Node.of("basics.homes.3")).limit("basics.homes", 1));
        assertEquals(2, resolve(Node.of("basics.homes.2"), Node.of("basics.homes.3", false, Context.GLOBAL, 0))
                .limit("basics.homes", 1));
        assertEquals(PlayerData.UNLIMITED, resolve(Node.of("basics.homes.unlimited"), Node.of("basics.homes.3"))
                .limit("basics.homes", 1));
        assertEquals(7, resolve(Node.meta("basics.homes", "7", Context.GLOBAL, 0), Node.of("basics.homes.20"))
                .limit("basics.homes", 1));
        assertEquals(1, resolve(Node.of("*")).limit("basics.homes", 1), "wildcards do not grant numbers");
        assertEquals(4, resolve(Node.meta("claims", "4", Context.GLOBAL, 0)).metaInt("claims", 0));
    }

    @Test
    void childPermissionsAreExpandedButExplicitNodesWin() {
        Map<String, Map<String, Boolean>> tree = Map.of(
                "ntfbanking.player", Map.of("ntfbanking.pay", true, "ntfbanking.baltop", true),
                "ntfbanking.pay", Map.of("ntfbanking.pay.offline", true));
        Resolver withChildren = new Resolver(groups::get, "default", node -> tree.getOrDefault(node, Map.of()));
        Snapshot data = withChildren.resolve(ID, List.of(Node.of("ntfbanking.player"),
                Node.of("ntfbanking.baltop", false, Context.GLOBAL, 0)), OVERWORLD, System.currentTimeMillis());
        assertTrue(data.has("ntfbanking.pay"));
        assertTrue(data.has("ntfbanking.pay.offline"), "grandchildren too");
        assertEquals(Tristate.FALSE, data.check("ntfbanking.baltop"));

        Snapshot negated = withChildren.resolve(ID, List.of(Node.of("ntfbanking.player", false, Context.GLOBAL, 0)),
                OVERWORLD, System.currentTimeMillis());
        assertEquals(Tristate.FALSE, negated.check("ntfbanking.pay"), "a negated parent negates its children");
    }

    @Test
    void emptySnapshotHasOnlyTheDefaultGroup() {
        Snapshot empty = Snapshot.empty(ID, "default");
        assertEquals("default", empty.primaryGroup());
        assertNull(empty.prefix());
        assertEquals(Tristate.UNDEFINED, empty.check("x"));
    }
}
