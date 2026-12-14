package dev.crossdimensionstructures;

import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;

/** COMMON is loaded at the title screen. Only the logical server reads gameplay settings. */
public final class CdsConfig {
    private static final ModConfigSpec.Builder B=new ModConfigSpec.Builder();
    static final BooleanValue ISLAND=B.comment("Allow a new dragon island at Overworld X=0 Z=0. Back up saves first.")
        .define("generate_origin_island",false);
    static final BooleanValue ENABLED=B.define("enabled",true);
    static final BooleanValue MOBS=B.define("structure_mob_spawning",true);
    static { B.push("safety"); }
    private static final IntValue REQUESTS=B.defineInRange("max_chunk_requests_per_tick",2,1,8);
    private static final IntValue PLACEMENTS=B.defineInRange("max_placement_chunks_per_tick",1,1,4);
    static final ModConfigSpec SPEC=B.pop().build();

    static Rules snapshot() { return new Rules(REQUESTS.get(),PLACEMENTS.get()); }
}
