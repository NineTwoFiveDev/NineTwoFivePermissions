# NineTwoFivePermissions

Groups, permissions, prefixes, suffixes and meta for Paper and Folia 1.21.4+ (Java 21). It replaces LuckPerms
for the NineTwoFive plugins (NineTwoFiveBasics, ClaimMe, ClaimMarket) and offers a small API they use directly.

## For server owners

1. Remove LuckPerms, drop `NineTwoFivePermissions-<version>.jar` into `plugins/` and start the server.
2. Optional: edit `plugins/NineTwoFivePermissions/config.yml` (server name, storage) and run `/perm reload`.

Every change applies at once and is saved in the background. Storage is SQLite by default or MySQL/MariaDB.
Servers can share a MySQL database: use `server=<name>` contexts for per-server nodes and run `/perm sync`
after editing on another server (live cross-server sync is not in v1).

### Quick start

```
/perm creategroup member 10
/perm creategroup vip 20
/perm group member parent add default
/perm group vip parent add member
/perm group default meta setprefix 10 "&7"
/perm group vip meta setprefix 20 "&6[VIP] "
/perm group default permission set basics.homes.1
/perm group vip meta set basics.homes 5
/perm group vip permission set claimme.fly true world=world
/perm createtrack ranks default member vip
/perm promote Steve ranks
/perm user Steve parent addtemp vip 30d
/perm user Steve permission check claimme.fly
```

### How permissions are decided

- A player's own nodes beat their groups'. Among groups, the higher **weight** wins, and a group's parents are
  checked right after the group itself.
- `-node` (value `false`) denies. Wildcards work: `claimme.*`, `*`. The most specific match wins.
- `world=<world>` and `server=<name>` contexts limit where a node applies, and beat the same node without one.
- Temporary nodes and memberships (`settemp`, `addtemp`) expire on their own, to the second.
- Players with no group are in `default` (configurable).
- Children of plugin.yml parent permissions are granted too (for example `ntfbanking.player`).
- Anything this plugin does not set falls back to Bukkit: op and plugin.yml defaults still work.

**Prefix and suffix:** the highest priority anywhere in the player's groups wins. The text is stored exactly as
typed (use `"..."` to keep a trailing space); the plugin that displays it decides the format (`&` codes or
MiniMessage).

**Limits** (homes, claims, ...) follow one rule in every NineTwoFive plugin: meta `<key>` if set, otherwise
`<key>.unlimited`, otherwise the highest granted `<key>.<n>`. So either `meta set basics.homes 5` or
`permission set basics.homes.5` gives five homes.

### Commands

Everything is under `/perm` (aliases `/np`, `/ntfperms`, `/perms`). `/perm help` lists it all.

| Command | Permission |
| --- | --- |
| `/perm user <player> \| group <group> info` | `ntfperms.view` |
| `... permission set <node> [true\|false] [world=..] [server=..]` | `ntfperms.edit` |
| `... permission settemp <node> <true\|false> <duration>` | `ntfperms.edit` |
| `... permission unset <node>` / `permission check <node>` | `ntfperms.edit` / `ntfperms.view` |
| `... parent add\|remove\|set <group>` / `parent addtemp <group> <duration>` | `ntfperms.edit` |
| `... meta setprefix\|setsuffix <priority> <text>` / `removeprefix\|removesuffix [priority]` | `ntfperms.edit` |
| `... meta set <key> <value>` / `meta unset <key>` | `ntfperms.edit` |
| `... clear` | `ntfperms.edit` |
| `/perm group <group> setweight <n>` / `members` | `ntfperms.edit` / `ntfperms.view` |
| `/perm creategroup <name> [weight]` / `deletegroup` / `listgroups` | `ntfperms.edit` / `ntfperms.view` |
| `/perm createtrack <name> <groups...>` / `deletetrack` / `listtracks` | `ntfperms.edit` / `ntfperms.view` |
| `/perm promote\|demote <player> <track>` | `ntfperms.edit` |
| `/perm export [name]` / `import <file>` / `sync` / `reload` / `info` | `ntfperms.admin` |

Durations look like `30d`, `12h`, `1w2d`, `90s`. Backups go to `plugins/NineTwoFivePermissions/backups/`.
`ntfperms.admin` includes edit and view; all three default to op.

### Placeholders (PlaceholderAPI)

`%ntfp_prefix%`, `%ntfp_suffix%`, `%ntfp_group%`, `%ntfp_groups%`, `%ntfp_meta_<key>%`, `%ntfp_limit_<key>%`,
`%ntfp_has_<node>%`, `%ntfp_ingroup_<group>%`.

## For plugin developers

Add `NineTwoFivePermissions` to `depend` or `softdepend` in your plugin.yml and compile against the API jar
(`api/build/libs/NineTwoFivePermissions-API-<version>.jar`, or `./gradlew :api:publishToMavenLocal` and depend
on `dev.ninetwofive:ninetwofivepermissions-api`). Never shade it.

```java
PermissionsApi perms = Permissions.api(); // or Permissions.apiOrNull() for a soft dependency

PlayerData data = perms.data(player);       // in-memory, any thread
String prefix = data.prefix();              // may be null
int homes = data.limit("basics.homes", 1);  // PlayerData.UNLIMITED for no limit
boolean staff = data.inGroup("staff");

// Offline players (ClaimMe claim limits, for example). Never join() on the main thread.
perms.loadData(ownerId).thenAccept(owner -> owner.limit("claimme.claims", 3));

perms.addGroup(playerId, "vip", Duration.ofDays(30)); // saves and updates the player if online
```

- Use `player.hasPermission(...)` for plain permission checks; it already goes through this plugin.
- Listen to `PlayerDataRecalculateEvent` to refresh chat names or tab lists when a player's groups, prefix or
  meta change. It may be asynchronous.
- `PlayerData` is an immutable snapshot. Ask `perms.data(player)` again rather than keeping it.

## Why it is fast

- When a player joins, changes world, or their data changes, everything they inherit is flattened once into
  one hash map. `hasPermission` is then a single lookup, with no inheritance walk; wildcard answers are memoised.
- The plugin replaces the player's Bukkit permissible (as LuckPerms does), so Bukkit never rebuilds its own
  permission map. If the server's internals ever change, it falls back to a Bukkit attachment automatically.
- Data loads in the async pre-login event, so joining never waits on the database on the main thread. Writes
  go to one background thread, in order.
- Editing a group only recalculates the online players who have that group.
- Prefix, suffix, meta and limits are part of the same snapshot, so chat formatting costs nothing extra.

## Building

```
./gradlew build
```

The plugin jar is `plugin/build/libs/NineTwoFivePermissions-<version>.jar`. `./gradlew :plugin:runServer` starts a
dev server with it installed.
