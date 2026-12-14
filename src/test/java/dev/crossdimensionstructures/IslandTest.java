package dev.crossdimensionstructures;

import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.crossdimensionstructures.IslandState.Stage;

class IslandTest {
    private static IslandState firstKill() {
        var state=new IslandState();
        state.begin(100);
        for(var stage:List.of(Stage.SPIKES,Stage.PODIUM,Stage.FIGHT,Stage.KILLED))
            state.step(stage);
        return state;
    }
    private static IslandState opened() {
        var s=firstKill();
        s.eggIssued=true;
        s.rewardedKills=s.kills;
        s.step(Stage.OPEN);
        return IslandState.load(s.save());
    }
    private static List<UUID> crystals() {
        return List.of(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());
    }
    @Test void dynamicHeightAndSingleArena() {
        var s=new IslandState();
        assertEquals(Stage.OFF,s.stage);
        assertEquals(60,IslandState.height(-60,-64,320));
        assertEquals(100,IslandState.height(68,-64,320));
        assertEquals(224,IslandState.height(315,-64,320));
        s.begin(100);
        s.cursor=1324;
        assertThrows(IllegalStateException.class,()->s.begin(80));
        assertEquals(100,IslandState.load(s.save()).y);
        assertEquals(1324,IslandState.load(s.save()).cursor);
    }
    @Test void noDuplicateKillOrEarlyOpen() {
        var s=firstKill();
        assertEquals(1,s.kills);
        assertThrows(IllegalStateException.class,()->s.step(Stage.KILLED));
        assertThrows(IllegalStateException.class,()->s.step(Stage.OPEN));
        s.eggIssued=true;
        assertThrows(IllegalStateException.class,()->s.step(Stage.OPEN));
        s.rewardedKills=1;
        s.step(Stage.OPEN);
        assertThrows(IllegalStateException.class,()->s.step(Stage.KILLED));
    }
    @Test void abortPreservesRewardsAndRequiresFourDistinctCrystals() {
        var ids=crystals();
        var s=opened();
        assertThrows(IllegalStateException.class,()->s.startRitual(ids.subList(0,3)));
        assertThrows(IllegalStateException.class,()->s.startRitual(Collections.nCopies(4,ids.getFirst())));
        s.startRitual(ids);
        s.step(Stage.RESTORING);
        s.abortRitual();
        assertEquals(Stage.OPEN,s.stage);
        assertTrue(s.ritual.isEmpty() && s.eggIssued);
        assertEquals(1,s.rewardedKills);
        assertEquals(1,s.kills);
        s.startRitual(crystals());
        assertEquals(Stage.CHARGING,s.stage);
    }
    @Test void repeatedRitualRestoresSpikesAndDoesNotResetEgg() {
        var s=opened();
        for(int i=2;i<=12;i++) {
            var ids=crystals();
            s.startRitual(ids);
            s.step(Stage.RESTORING);
            s.cursor=9*1024+5;
            s.ticks=28;
            s=IslandState.load(s.save());
            assertEquals(ids,s.ritual);
            assertEquals(28,s.ticks);
            assertEquals(9*1024+5,s.cursor);
            s.step(Stage.SUMMONING);
            s.step(Stage.FIGHT);
            assertTrue(s.ritual.isEmpty());
            s.step(Stage.KILLED);
            assertEquals(i,s.kills);
            assertEquals(i-1,s.rewardedKills);
            assertTrue(s.eggIssued);
            s.rewardedKills=s.kills;
            s.step(Stage.OPEN);
            s=IslandState.load(s.save());
        }
        assertEquals(1,DragonRewards.STARS);
        assertEquals(4,DragonRewards.INGOTS);
        assertFalse(new IslandState().eggIssued);
    }
    @Test void legacyArenaMigratesAndMalformedRitualFailsClosed() {
        var old=opened().save();
        for(var k:List.of("kills","rewarded","eggIssued","ticks")) old.remove(k);
        var s=IslandState.load(old);
        assertEquals(1,s.rewardedKills);
        assertFalse(s.eggIssued);
        s.startRitual(crystals());
        var broken=s.save();
        broken.putUUID("crystal1",broken.getUUID("crystal0"));
        assertThrows(IllegalArgumentException.class,()->IslandState.load(broken));
    }
    @Test void upgradeFromSeedOnlyV4PreservesArenaAndProtectsV5EggFlag() {
        var d=new CdsSavedData();
        d.island=opened();
        var old=d.save(new net.minecraft.nbt.CompoundTag(),null);
        old.putInt("schemaVersion",4);
        for(String k:List.of("kills","rewarded","eggIssued","ticks")) old.getCompound("island").remove(k);
        var upgraded=CdsSavedData.load(old,null);
        assertEquals(Stage.OPEN,upgraded.island.stage);
        assertEquals(1,upgraded.island.kills);
        assertEquals(1,upgraded.island.rewardedKills);
        assertFalse(upgraded.island.eggIssued);
        var current=d.save(new net.minecraft.nbt.CompoundTag(),null);
        current.getCompound("island").remove("eggIssued");
        assertThrows(IllegalArgumentException.class,()->CdsSavedData.load(current,null));
    }
    @Test void altarAndRewardUseRealBlockEntitiesAndVanillaItems() throws IOException {
        var rewards=calls("dev/crossdimensionstructures/DragonRewards");
        assertTrue(rewards.containsAll(Set.of("setItem","setChanged","getPersistentData","setBlockAndUpdate")));
        var items=new HashSet<String>();
        for(var m:read("dev/crossdimensionstructures/DragonRewards").methods) for(var i:m.instructions)
            if(i instanceof FieldInsnNode f && f.owner.endsWith("/Items")) items.add(f.name);
        assertEquals(Set.of("NETHER_STAR","NETHERITE_INGOT"),items);
        assertTrue(calls("dev/crossdimensionstructures/OriginIsland").containsAll(Set.of(
            "startRitual","abortRitual","setBeamTarget","setInvulnerable","discard","releaseSpikes","give","trigger")));
    }

    private static ClassNode read(String path) throws IOException {
        ClassNode node=new ClassNode();
        try(var in=IslandTest.class.getResourceAsStream("/"+path+".class")) {
            new ClassReader(Objects.requireNonNull(in,path)).accept(node,ClassReader.SKIP_DEBUG);
        }
        return node;
    }
    private static Set<String> calls(String path) throws IOException {
        var names=new HashSet<String>();
        for(var method:read(path).methods) for(var ins:method.instructions)
            if(ins instanceof MethodInsnNode call) names.add(call.name);
        return names;
    }
    @Test void seedProbeUsesSourceWorldgenAndNeverLoadsSourceChunks() throws IOException {
        var names=calls("dev/crossdimensionstructures/SeedMirror");
        assertTrue(names.containsAll(Set.of("getGeneratorState","isStructureChunk","createStructures",
            "isValid","getAllStarts","getPieces","translate")));
        for(var excluded:List.of("getChunk","getChunkAt","addRegionTicket","roll","drawNether",
                "setBlock","getAllReferences","hasNeighbour","spaced")) assertFalse(names.contains(excluded));
        var methods=calls("dev/crossdimensionstructures/Safety");
        assertFalse(methods.contains("getAllReferences") || methods.contains("getInhabitedTime"));
    }
    @Test void gatewayAndCrystalMixinsMatchPatchedClasses() throws IOException {
        String path="net/minecraft/world/level/block/";
        String sig="(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;";
        assertTrue(read(path+"entity/TheEndGatewayBlockEntity").methods.stream().anyMatch(
            m->m.name.equals("findOrCreateValidTeleportPos") && m.desc.equals(sig)));
        assertTrue(read(path+"EndGatewayBlock").methods.stream().anyMatch(
            m->m.name.equals("getPortalDestination") && m.desc.equals("(Lnet/minecraft/server/level/ServerLevel;"+
                "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/portal/DimensionTransition;")));
        var names=new HashSet<String>();
        for(var m:read("net/minecraft/world/entity/boss/enderdragon/EndCrystal").methods)
            for(var ins:m.instructions) if(ins instanceof MethodInsnNode c && c.name.equals("getDragonFight") &&
                c.owner.equals("net/minecraft/server/level/ServerLevel")) names.add(m.name);
        assertEquals(Set.of("tick","onDestroyedBy"),names);
        assertTrue(calls("dev/crossdimensionstructures/mixin/GatewayMixin").containsAll(
            Set.of("getPersistentData","getLevel","cds$landing","setReturnValue")));
    }
    @Test void independentDragonAndNativeFeatures() throws IOException {
        var origin=calls("dev/crossdimensionstructures/OriginIsland");
        assertTrue(origin.containsAll(Set.of("getBaseColumn","getSpikesForLevel","place","getMinBuildHeight",
            "setPhase","setUUID","addFreshEntity","addRegionTicket","removeRegionTicket")));
        assertFalse(origin.contains("setDragonFight"));
        assertTrue(calls("net/minecraft/world/entity/boss/enderdragon/EnderDragon").contains("setDragonKilled"));
        for(var m:read("dev/crossdimensionstructures/IslandFight").methods)
            for(var ins:m.instructions) if(ins instanceof MethodInsnNode c && c.name.equals("setDragonFight"))
                assertEquals("net/minecraft/world/entity/boss/enderdragon/EnderDragon",c.owner);
    }
}
