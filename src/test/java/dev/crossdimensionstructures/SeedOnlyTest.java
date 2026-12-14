package dev.crossdimensionstructures;

import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

class SeedOnlyTest {
    private static final Point START=new Point(-117,713);
    private static final SourceStart FORT=new SourceStart(START,Kind.FORTRESS,8654021L);

    private static Site site(SourceStart source,Site.State state,boolean mirror) {
        int x=source.start().x()*16,z=source.start().z()*16;
        var bounds=new Area(x,0,z,x+23,42,z+9);
        Site site=new Site(1,source,0,1,"NONE",bounds,bounds.expand(2));
        site.pieceBounds=List.of(bounds);
        site.state=state;
        site.mirrored=mirror;
        return site;
    }
    private static CdsSavedData reload(CdsSavedData d) {
        return CdsSavedData.load(d.save(new CompoundTag(),null),null);
    }

    @Test void onlyVanillaSourcesInCorrectDimensions() {
        for(var kind:Kind.values()) {
            String id="minecraft:"+kind.id();
            boolean end=kind==Kind.END_CITY;
            assertEquals(kind,Kind.fromSource(end?"minecraft:the_end":"minecraft:the_nether",id));
            assertNull(Kind.fromSource(end?"minecraft:the_nether":"minecraft:the_end",id));
            assertNull(Kind.fromSource("minecraft:overworld",id));
            assertNull(Kind.fromSource("minecraft:the_nether","example:"+kind.id()));
            assertNull(Kind.fromSource("minecraft:the_end","example:"+kind.id()));
        }
        for(var path:List.of("ruined_portal","village_plains","stronghold","trial_chambers"))
            assertNull(Kind.fromSource("minecraft:the_nether","minecraft:"+path));
    }

    @Test void signedChunkCoordinatesAreNotScaled() {
        assertEquals(new Point(-1,-2),Point.block(-1,-17));
        assertEquals(new Point(-1,1),Point.block(-16,16));
        assertEquals(new Point(44,-28),Point.block(718,-433));
        for(var p:List.of(START,new Point(0,0),new Point(1874900,-1874900))) {
            assertEquals(p,Point.from(p.key()));
            for(var k:Kind.values()) {
                var source=new SourceStart(p,k,Long.MIN_VALUE);
                var task=new MirrorTask(1,source);
                assertEquals(task,MirrorTask.load(task.save(),4));
                assertEquals(p,task.source().start());
            }
        }
        assertThrows(IllegalArgumentException.class,()->new SourceStart(new Point(2000000,1),Kind.FORTRESS,9));
    }

    @Test void noRollNoRegionAndNoManualPlacementEntry() throws IOException {
        for(var name:List.of("Planner","Batch","FortressAdapter","BastionAdapter","EndCityAdapter","PortalAdapter","FossilAdapter"))
            assertNull(getClass().getResource(name+".class"));
        Set<String> labels=new HashSet<>();
        for(String name:List.of("SeedMirror","GenerationScheduler","CdsCommands","CdsConfig","Safety","MirrorTask")) {
            var node=read(name);
            for(var method:node.methods) for(var ins:method.instructions) {
                if(ins instanceof LdcInsnNode ld && ld.cst instanceof String value) labels.add(value);
                if(ins instanceof MethodInsnNode call) {
                    assertFalse(Set.of("nextInt","nextDouble","random","roll","draw","inRange","drawNether","around",
                        "generateStructures","getInhabitedTime","getAllReferences").contains(call.name),name+"."+call.name);
                    assertFalse(call.owner.contains("SplittableRandom"));
                }
            }
        }
        assertTrue(labels.containsAll(Set.of("status","pause","resume","cancel","generate_origin_island","structure_mob_spawning")));
        for(var key:List.of("random","check","locate","rescan","generation_chat","generate","test","weights","origin_island","min_region_chance_percent",
            "max_region_chance_percent","max_attempts_per_structure")) assertFalse(labels.contains(key),key);
    }

    static ClassNode read(String name) throws IOException {
        var node=new ClassNode();
        try(var in=Objects.requireNonNull(SeedOnlyTest.class.getResourceAsStream(name+".class"))) {
            new ClassReader(in).accept(node,ClassReader.SKIP_DEBUG);
        }
        return node;
    }

    @Test void probeOnlyQueuesFromVanillaStarts() throws IOException {
        var node=read("SeedMirror");
        for(var method:node.methods) {
            var calls=new HashSet<String>();
            for(var ins:method.instructions) if(ins instanceof MethodInsnNode m) calls.add(m.name);
            if(method.name.equals("tick")) assertTrue(calls.containsAll(Set.of("potential","starts","copy","getLevelSeed")));
            assertFalse(Set.of("inspect","rescan").contains(method.name));
            if(method.name.equals("layout")) assertTrue(calls.containsAll(Set.of("starts","require","getLevelSeed","getPieces","translate")));
        }
    }

    @Test void noHitOnlyScansAnExactCoordinate() {
        CdsSavedData d=new CdsSavedData();
        SeedMirror mirror=new SeedMirror(null,d);
        mirror.offer(START);
        mirror.offer(START);
        assertEquals(1,mirror.backlog());
        assertEquals(START,Point.from(d.probes.firstLong()));
        assertTrue(d.copies.isEmpty());
        var other=new Point(18,-99);
        mirror.offer(other);
        mirror.offer(other);
        assertEquals(2,mirror.backlog());
        assertEquals(other,Point.from(d.probes.lastLong()));
        assertArrayEquals(d.probes.toLongArray(),reload(d).probes.toLongArray());
        assertTrue(d.copies.isEmpty());
    }

    @Test void separateSavesNeverShareMirrorsOrQueue() {
        var a=new CdsSavedData();
        var b=new CdsSavedData();
        a.reserve(site(FORT,Site.State.COMPLETE,true));
        assertFalse(a.copy(FORT));
        assertTrue(b.copy(FORT));
        var second=new SourceStart(new Point(1,2),Kind.END_CITY,-9);
        assertTrue(a.copy(second));
        assertTrue(b.copy(second));
        a.cancelPending();
        assertEquals(2,reload(b).copies.size());
        assertTrue(reload(a).copies.isEmpty());
        assertTrue(reload(a).known(FORT));
        assertFalse(reload(b).known(FORT));
    }

    @Test void noDistanceOrOtherStructureRejection() {
        var d=new CdsSavedData();
        d.reserve(site(FORT,Site.State.COMPLETE,false));
        for(var k:Kind.values()) {
            var s=new SourceStart(START,k,FORT.seed());
            assertTrue(d.copy(s));
            assertFalse(d.copy(s));
        }
        assertTrue(d.copy(new SourceStart(new Point(START.x()+1,START.z()),Kind.FORTRESS,FORT.seed())));
        assertEquals(6,reload(d).copies.size());
    }

    @Test void migrationDropsOldDrawsKeepsMirrorsAndProgress() {
        CdsSavedData d=new CdsSavedData();
        d.nextId=12;
        var player=UUID.randomUUID();
        d.remember(player,Kind.BASTION_REMNANT);
        d.reserve(site(FORT,Site.State.COMPLETE,false));
        d.probes.add(START.key());
        var old=d.save(new CompoundTag(),null);
        old.putInt("schemaVersion",3);
        old.putLongArray("explored",new long[]{0,42});
        var entries=new ListTag();
        for(int id=1;id<=3;id++) {
            var item=new CompoundTag();
            item.putLong("id",id);
            item.putBoolean("mirror",id==3);
            item.putLong("anchor",START.key());
            item.putLong("seed",FORT.seed());
            if(id>1) item.putString("forced","FORTRESS");
            entries.add(item);
        }
        old.put("queue",entries);
        var result=CdsSavedData.load(old,null);
        assertTrue(result.alreadyEarned(player,Kind.BASTION_REMNANT));
        assertEquals(List.of(new MirrorTask(3,FORT)),List.copyOf(result.copies));
        assertFalse(result.copy(FORT));
        assertEquals(1,result.sites.size());
        assertEquals(START.key(),result.probes.firstLong());
        var saved=result.save(new CompoundTag(),null);
        assertFalse(saved.contains("explored"));
        assertEquals(5,saved.getInt("schemaVersion"));
        assertEquals(Set.of("id","seed","start","type"),saved.getList("queue",10).getCompound(0).getAllKeys());
    }

    @Test void olderSavesRetainHistoryButNeverResumeRandomBatches() {
        for(int version:new int[]{1,2}) {
            var d=new CdsSavedData();
            d.reserve(site(FORT,Site.State.COMPLETE,false));
            var old=d.save(new CompoundTag(),null);
            old.putInt("schemaVersion",version);
            old.remove("island");
            old.remove("probes");
            old.put("anchors",new CompoundTag());
            var pending=new ListTag();
            pending.add(new CompoundTag());
            old.put("queue",pending);
            var result=CdsSavedData.load(old,null);
            assertTrue(result.copies.isEmpty());
            assertEquals(1,result.sites.size());
            assertTrue(result.copy(FORT));
        }
    }

    @Test void interruptedWriteNeverReplaysEvenWithSavedQueue() {
        for(var status:List.of(Site.State.COMPLETE,Site.State.PLACING,Site.State.PARTIAL)) {
            var d=new CdsSavedData();
            d.copy(FORT);
            d.reserve(site(FORT,status,true));
            var restored=reload(d);
            assertTrue(restored.copies.isEmpty());
            assertFalse(restored.copy(FORT));
            assertEquals(status==Site.State.PLACING?Site.State.PARTIAL:status,restored.sites.iterator().next().state);
        }
    }

    @Test void unstartedPlanCanResumeAtTheExactSamePosition() {
        var d=new CdsSavedData();
        d.copy(FORT);
        d.reserve(site(FORT,Site.State.PLANNED,true));
        var restored=reload(d);
        assertTrue(restored.sites.isEmpty());
        assertEquals(Site.State.CANCELLED,restored.rejected.getFirst().state);
        assertEquals(FORT,restored.copies.getFirst().source());
        restored.finish(restored.copies.getFirst());
        assertTrue(restored.copy(FORT));
    }

    @Test void corruptStartOrWrongSchemaDoesNotBecomeAnArbitraryPlacement() {
        var d=new CdsSavedData();
        d.copy(FORT);
        var old=d.save(new CompoundTag(),null);
        old.getList("queue",10).getCompound(0).remove("start");
        assertThrows(IllegalArgumentException.class,()->CdsSavedData.load(old,null));
        assertThrows(IllegalStateException.class,()->CdsSavedData.load(new CompoundTag(),null));
        var broken=site(FORT,Site.State.COMPLETE,true).save();
        broken.remove("chunks");
        assertThrows(IllegalArgumentException.class,()->Site.load(broken));
    }

    @Test void ownTicketsOnlySuppressTheirExactFootprint() {
        var bounds=new Area(-17,0,-16,15,43,16);
        var chunks=bounds.chunks();
        for(int x=-4;x<5;x++) for(int z=-4;z<5;z++) {
            var p=new Point(x,z);
            assertEquals(chunks.contains(p),bounds.containsChunk(p));
        }
        assertEquals(9,chunks.size());
    }

    @Test void verticalWritesFitFlatTerrainAndAvoidTheBedrockFloor() {
        var city=new Area(-16,0,5,10,82,50);
        assertEquals(-1,Area.writable(Kind.END_CITY,city,-64,320).y0());
        var low=new Area(-16,-60,5,10,22,50);
        assertNotNull(Area.writable(Kind.END_CITY,low,-64,320));
        assertNull(Area.writable(Kind.RUINED_PORTAL_NETHER,low,-64,320));
        var portal=Area.writable(Kind.RUINED_PORTAL_NETHER,new Area(2,-1,4,12,8,9),-64,320);
        assertEquals(-13,portal.y0());
        assertEquals(27,portal.x1());
        assertEquals(-63,Area.writable(Kind.FORTRESS,city,-64,320).y0());
        assertNull(Area.writable(Kind.END_CITY,new Area(0,223,0,20,320,20),-64,320));
    }

    @Test void noFixedQueueLimitAndBudgetsOnlyThrottleWork() {
        var d=new CdsSavedData();
        for(int i=0;i<1000;i++) assertTrue(d.copy(new SourceStart(new Point(-i,17),Kind.FORTRESS,42)));
        var restored=reload(d);
        assertEquals(1000,restored.copies.size());
        assertEquals(1000,restored.copies.getLast().id());
        assertThrows(IllegalArgumentException.class,()->new Rules(0,1));
        assertThrows(IllegalArgumentException.class,()->new Rules(1,5));
        var budget=new Budget(new Rules(2,1));
        assertEquals(2,budget.requests);
        assertEquals(1,budget.placements);
    }
}
