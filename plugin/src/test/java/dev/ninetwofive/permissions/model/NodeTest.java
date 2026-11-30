package dev.ninetwofive.permissions.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class NodeTest {

    @Test
    void parsesEachType() {
        assertEquals(NodeType.PERMISSION, Node.of("Claimme.Fly").type());
        assertEquals("claimme.fly", Node.of("Claimme.Fly").key());

        Node group = Node.of("group.VIP");
        assertEquals(NodeType.GROUP, group.type());
        assertEquals("vip", group.name());

        Node prefix = Node.of("prefix.100.&6[VIP] &f");
        assertEquals(NodeType.PREFIX, prefix.type());
        assertEquals(100, prefix.number());
        assertEquals("&6[VIP] &f", prefix.text(), "text keeps case, spaces and dots");

        Node meta = Node.of("meta.Basics.Homes=Five");
        assertEquals(NodeType.META, meta.type());
        assertEquals("basics.homes", meta.name());
        assertEquals("Five", meta.text());

        Node weight = Node.of("weight.50");
        assertEquals(NodeType.WEIGHT, weight.type());
        assertEquals(50, weight.number());
    }

    @Test
    void rejectsMalformedKeys() {
        assertThrows(IllegalArgumentException.class, () -> Node.of(""));
        assertThrows(IllegalArgumentException.class, () -> Node.of("has space"));
        assertThrows(IllegalArgumentException.class, () -> Node.of("prefix.abc.text"));
        assertThrows(IllegalArgumentException.class, () -> Node.of("meta.novalue"));
        assertThrows(IllegalArgumentException.class, () -> Node.of("group.bad name!"));
    }

    @Test
    void identityDecidesWhatReplacesWhat() {
        PermissionHolder holder = new Group("test");
        holder.set(Node.prefix(10, "A", Context.GLOBAL, 0));
        holder.set(Node.prefix(10, "B", Context.GLOBAL, 0));
        holder.set(Node.prefix(20, "C", Context.GLOBAL, 0));
        holder.set(Node.meta("homes", "1", Context.GLOBAL, 0));
        holder.set(Node.meta("homes", "2", Context.GLOBAL, 0));
        holder.set(Node.of("fly", true, Context.GLOBAL, 0));
        holder.set(Node.of("fly", false, Context.GLOBAL, 0));
        holder.set(Node.of("fly", true, new Context("nether", null), 0));
        List<String> keys = holder.nodes().stream().map(Node::toString).toList();
        assertEquals(List.of("prefix.10.B", "prefix.20.C", "meta.homes=2", "-fly", "fly (world=nether)"), keys);
    }

    @Test
    void expiryIsTracked() {
        PermissionHolder holder = new Group("test");
        long now = System.currentTimeMillis();
        holder.set(Node.of("a", true, Context.GLOBAL, now + 1000));
        holder.set(Node.of("b", true, Context.GLOBAL, now + 500));
        assertEquals(now + 500, holder.nextExpiry());
        assertFalse(holder.removeExpired(now));
        assertTrue(holder.removeExpired(now + 600));
        assertEquals(1, holder.nodes().size());
        assertEquals(now + 1000, holder.nextExpiry());
    }

    @Test
    void contextsNormalise() {
        assertEquals(Context.GLOBAL, new Context("global", " "));
        assertEquals(new Context("world", null), new Context("WORLD", "Global"));
        assertNotEquals(new Context("world", null), new Context(null, "world"));
        assertTrue(new Context("world", null).appliesIn(new Context("world", "s1")));
        assertFalse(new Context("world", null).appliesIn(new Context(null, "s1")));
    }
}
