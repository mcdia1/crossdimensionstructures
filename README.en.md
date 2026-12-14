# Cross Dimension Structures – Seed Only 1.4.0

Minecraft Java 1.21.1, NeoForge 21.1.268, Java 21. Back up the full world before upgrading. Remove older JARs with the same mod ID. Install only `crossdimensionstructures-seed-only-1.4.0.jar` in `mods/`.

The server evaluates Nether and End structure starts using each save's generators and seed. Overworld copies retain X and Z, with a vertical shift to fit terrain. The five sources are fortresses, bastions, Nether fossils, Nether ruined portals and End cities. Scans run as chunks are loaded or tracked. The mod adds no placement rolls, distance filters or batch cap. End cities still require suitable outer End terrain. Vanilla Overworld structures remain independent. The copies are indexed by the mod and cannot be found through vanilla locate.

The mod has no generation or coordinate chat. Entering finished fortress, bastion and city components awards their vanilla location advancements once per player. Vanilla advancement announcements follow the game rule. Operators can request count-only status with `/cds status` and use `pause`, `resume` or `cancel` under the same root.

New placements stage chests, Ender chests and brewing stands until the chunk's overlapping pieces finish. Vanilla loot tables and ship potions are retained. Existing inventories and completed structures are left alone. Fortresses use vanilla monster overrides. Bastions receive a custom candidate list through natural spawning because vanilla bastions have no dedicated replenishment list. Nether fossils and portals use the matching Nether biome. Normal spawn limits apply. No End city restocking or bullet replication of copied sentries.

## Optional arena

From the title screen open Mods → Cross Dimension Structures - Seed Only → Config → Generate the main End island in the Overworld. Default off. Configuration lives in `config/crossdimensionstructures-seed-only-common.toml`. The common switch applies to local saves opened with this instance. Dedicated servers read their own config. Disabling new construction preserves existing arenas. Saved progress, queues and rewards belong to each individual save.

The arena at the Overworld origin has a terrain-dependent height, ten pillars, crystals and a separate dragon. Victory opens a portal to the real main End island and a gateway to the outer islands. The first eligible victory grants one egg per Overworld save. Each victory grants a chest near the altar with one Nether Star and four Netherite Ingots. Place one End crystal on the middle bedrock block of each cardinal rim to revive the dragon and restore the pillars. Destroying a ritual crystal aborts the ritual.

Existing builds can overlap new terrain, and dragon combat can damage nearby blocks. Removing the mod will not restore old terrain. Disrupted placements can remain partial. Save data version 5 imports previous versions. Restore a backup to downgrade.

Build with Java 21 and `./gradlew clean build`. Add `--offline` only when dependencies are cached. See docs for verification. No Minecraft client or server was started. In-game behavior remains unverified.
