package dev.ninetwofive.permissions.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.permissions.model.Context;
import dev.ninetwofive.permissions.model.Node;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqlStorageTest {

    private static final List<Node> VIP = List.of(
            Node.of("weight.10"),
            Node.group("default", Context.GLOBAL, 0),
            Node.prefix(100, "&6[VIP] ✦ ", Context.GLOBAL, 0),
            Node.meta("basics.homes", "5", Context.GLOBAL, 0),
            Node.of("claimme.fly", false, new Context("world_nether", "survival"), 0),
            Node.of("temp.perm", true, Context.GLOBAL, 4_102_444_800_000L));

    @Test
    void roundTripsGroupsPlayersNamesAndTracks(@TempDir Path dir) {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Path file = dir.resolve("perms.db");
        try (SqlStorage storage = SqlStorage.sqlite(file, "t_")) {
            storage.saveGroup("default", List.of());
            storage.saveGroup("vip", VIP);
            storage.saveUser(alice, List.of(Node.group("vip", Context.GLOBAL, 0), Node.of("a.b")));
            storage.saveUser(bob, List.of(Node.of("x")));
            storage.saveUser(bob, List.of());
            storage.saveName(alice, "Alice");
            storage.saveName(bob, "alice"); // Bob took the name; Alice's old record must be forgotten.
            storage.saveTrack("staff", List.of("helper", "mod"));
        }
        try (SqlStorage storage = SqlStorage.sqlite(file, "t_")) {
            Map<String, List<Node>> groups = storage.loadGroups();
            assertEquals(List.of(), groups.get("default"));
            assertEquals(VIP, groups.get("vip"));
            assertEquals(List.of(Node.group("vip", Context.GLOBAL, 0), Node.of("a.b")), storage.loadUser(alice));
            assertEquals(List.of(), storage.loadUser(bob));
            assertEquals(List.of(alice), storage.usersInGroup("vip"));
            assertEquals(Optional.of(bob), storage.lookupId("ALICE"));
            assertNull(storage.lookupName(alice));
            assertEquals(Map.of("staff", List.of("helper", "mod")), storage.loadTracks());
            assertEquals(1, storage.loadAllUsers().size());

            storage.deleteGroup("vip");
            storage.deleteTrack("staff");
            assertTrue(storage.loadGroups().containsKey("default"));
            assertEquals(1, storage.loadGroups().size());
            assertTrue(storage.loadTracks().isEmpty());
        }
    }

    @Test
    void yamlBackupRoundTrips(@TempDir Path dir) throws Exception {
        UUID alice = UUID.randomUUID();
        YamlTransfer.Data data = new YamlTransfer.Data(Map.of("vip", VIP),
                Map.of(alice, new YamlTransfer.UserEntry("Alice", List.of(Node.group("vip", Context.GLOBAL, 0)))),
                Map.of("staff", List.of("helper", "mod")));
        File file = dir.resolve("backup.yml").toFile();
        YamlTransfer.write(data, file);
        YamlTransfer.Data read = YamlTransfer.read(file);
        assertEquals(data, read);
    }
}
