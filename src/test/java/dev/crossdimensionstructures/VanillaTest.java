package dev.crossdimensionstructures;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipFile;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** Reads class files and vanilla data, without creating a game, registries or world. */
class VanillaTest {
    static final String PKG="net/minecraft/world/level/levelgen/structure/structures/";

    private static JsonObject resource(String path) throws IOException {
        try(var z=new ZipFile(System.getProperty("cds.resources"));
            var in=z.getInputStream(z.getEntry("data/minecraft/worldgen/"+path+".json"))) {
            return JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static CompoundTag template(String path) throws IOException {
        try(var z=new ZipFile(System.getProperty("cds.resources"));
            var in=z.getInputStream(z.getEntry("data/minecraft/structure/"+path+".nbt"))) {
            return NbtIo.readCompressed(in,NbtAccounter.unlimitedHeap());
        }
    }

    private static ClassNode read(String path) throws IOException {
        ClassNode node=new ClassNode();
        try(var in=VanillaTest.class.getResourceAsStream("/"+path+".class")) {
            new ClassReader(Objects.requireNonNull(in,path)).accept(node,ClassReader.SKIP_DEBUG);
        }
        return node;
    }

    private static long fields(String path,String field,int opcode) throws IOException {
        int n=0;
        for(MethodNode m:read(PKG+path).methods) for(var ins:m.instructions)
            if(ins instanceof FieldInsnNode f && f.name.equals(field) && ins.getOpcode()==opcode) n++;
        return n;
    }

    private static void calls(String path,String owner,String name) throws IOException {
        for(MethodNode m:read(path).methods) for(var ins:m.instructions)
            if(ins instanceof MethodInsnNode call && call.owner.endsWith("/"+owner) && call.name.equals(name)) return;
        fail(path+" does not call "+owner+"."+name);
    }

    @Test void sourceSetsCoverAllFiveKindsAndExcludeOverworldVariants() throws IOException {
        var kinds=new HashSet<String>();
        for(var key:List.of("nether_complexes","nether_fossils","ruined_portals","end_cities")) {
            var set=resource("structure_set/"+key);
            for(var entry:set.getAsJsonArray("structures")) {
                String id=entry.getAsJsonObject().get("structure").getAsString();
                if(!id.startsWith("minecraft:ruined_portal") || id.equals("minecraft:ruined_portal_nether"))
                    kinds.add(id);
            }
        }
        assertEquals(5,kinds.size());
        for(Kind k:Kind.values()) assertTrue(kinds.contains("minecraft:"+k.id()));
        calls("net/minecraft/world/level/chunk/ChunkGenerator","Structure","generate");
        calls("dev/crossdimensionstructures/SeedMirror","ChunkGenerator","createStructures");
        calls("dev/crossdimensionstructures/Layout","StructurePiece","move");
        calls("dev/crossdimensionstructures/Layout","PoolElementStructurePiece","getJunctions");
    }

    @Test void endcity() throws IOException {
        calls(PKG+"EndCityStructure","EndCityPieces","startHouseTower");
        calls(PKG+"EndCityPieces","EndCityPieces","recursiveChildren");
        assertEquals(1,fields("EndCityPieces$3","shipCreated",180));
        assertEquals(2,fields("EndCityPieces$3","shipCreated",181));
        Set<String> markers=new HashSet<>();
        for(Tag block:template("end_city/ship").getList("blocks",10)) {
            var nbt=((CompoundTag)block).getCompound("nbt");
            if(nbt.contains("metadata")) markers.add(nbt.getString("metadata"));
        }
        assertTrue(markers.containsAll(List.of("Elytra","Chest","Sentry")),markers.toString());
        assertFalse(template("end_city/base_floor").getList("blocks",10).isEmpty());
        assertNull(LayoutScope.current());
        assertThrows(IllegalArgumentException.class,()->LayoutScope.isolated(()->{
            LayoutScope.current().ship=true;
            throw new IllegalArgumentException();
        }));
        assertNull(LayoutScope.current());
    }

    @Test void fortress() throws IOException {
        calls("dev/crossdimensionstructures/SeedMirror","Layout","translate");
        calls(PKG+"NetherFortressStructure","StructurePiecesBuilder","moveInsideHeights");
        calls(PKG+"NetherFortressStructure","StructurePiece","addChildren");
        assertEquals(1,fields("NetherFortressPieces$StartPiece","BRIDGE_PIECE_WEIGHTS",178));
        assertEquals(1,fields("NetherFortressPieces$StartPiece","CASTLE_PIECE_WEIGHTS",178));
        assertTrue(resource("structure/fortress").getAsJsonObject("spawn_overrides").has("monster"));
    }

    @Test void bastion() throws IOException {
        calls(PKG+"JigsawStructure","JigsawPlacement","addPieces");
        var config=resource("structure/bastion_remnant");
        assertEquals(6,config.get("size").getAsInt());
        assertEquals(80,config.get("max_distance_from_center").getAsInt());
        assertEquals(33,config.getAsJsonObject("start_height").get("absolute").getAsInt());
        Set<String> roots=new HashSet<>();
        for(var e:resource("template_pool/bastion/starts").getAsJsonArray("elements")) {
            assertEquals(1,e.getAsJsonObject().get("weight").getAsInt());
            var entry=e.getAsJsonObject().getAsJsonObject("element");
            String path=entry.get("location").getAsString().substring(10);
            roots.add(path.split("/")[1]);
            assertFalse(template(path).getList("blocks",10).isEmpty());
            assertTrue(entry.has("processors"));
        }
        assertEquals(Set.of("units","bridge","treasure","hoglin_stable"),roots);
    }

    @Test void fossil() throws IOException {
        calls(PKG+"NetherFossilStructure","NetherFossilPieces","addPieces");
        calls(PKG+"NetherFossilPieces","Rotation","getRandom");
        for(int i=1;i<=14;i++) {
            var fossil=template("nether_fossils/fossil_"+i);
            assertTrue(fossil.getList("palette",10).toString().contains("bone_block"));
            assertFalse(fossil.getList("blocks",10).isEmpty());
        }
    }

    @Test void portal() throws IOException {
        calls(PKG+"RuinedPortalStructure","RuinedPortalPiece","<init>");
        var setup=resource("structure/ruined_portal_nether").getAsJsonArray("setups").get(0).getAsJsonObject();
        assertEquals("in_nether",setup.get("placement").getAsString());
        assertTrue(setup.get("replace_with_blackstone").getAsBoolean());
        assertFalse(setup.get("vines").getAsBoolean());
        assertFalse(setup.get("overgrown").getAsBoolean());
        for(int i=1;i<=13;i++) {
            var portal=template("ruined_portal/"+(i<=10?"portal_"+i:"giant_portal_"+(i-10)));
            assertTrue(portal.getList("blocks",10).toString().contains("ruined_portal"),"loot table "+i);
        }
        for(String name:List.of("spreadNetherrack","addNetherrackDripColumnsBelowPortal"))
            assertTrue(read(PKG+"RuinedPortalPiece").methods.stream().anyMatch(m->m.name.equals(name) && (m.access&1)!=0));
    }

    @Test void cityChestsHaveSupportInTemplate() throws IOException {
        int count=0;
        try(var z=new ZipFile(System.getProperty("cds.resources"))) {
            for(var path:z.stream().map(java.util.zip.ZipEntry::getName)
                    .filter(n->n.startsWith("data/minecraft/structure/end_city/") && n.endsWith(".nbt")).toList()) {
                var data=template(path.substring("data/minecraft/structure/".length(),path.length()-4));
                var palette=data.getList("palette",Tag.TAG_COMPOUND);
                var blocks=data.getList("blocks",Tag.TAG_COMPOUND);
                Set<String> chests=new HashSet<>();
                for(Tag b:blocks) {
                    CompoundTag block=(CompoundTag)b;
                    if(palette.getCompound(block.getInt("state")).getString("Name").equals("minecraft:chest"))
                        chests.add(block.getList("pos",Tag.TAG_INT).toString());
                }
                for(Tag b:blocks) {
                    CompoundTag block=(CompoundTag)b;
                    if(block.getCompound("nbt").getString("metadata").startsWith("Chest")) {
                        var pos=block.getList("pos",Tag.TAG_INT).copy();
                        pos.set(1,IntTag.valueOf(pos.getInt(1)-1));
                        assertTrue(chests.contains(pos.toString()),path+" "+pos);
                        count++;
                    }
                }
            }
        }
        assertEquals(5,count);
    }

    @Test void shipBrewingAndEnderChestKeepTemplateData() throws IOException {
        Set<String> found=new HashSet<>();
        for(var name:List.of("ship","third_floor_2")) {
            var data=template("end_city/"+name);
            var palette=data.getList("palette",10);
            for(Tag b:data.getList("blocks",10)) {
                var block=(CompoundTag)b;
                var kind=palette.getCompound(block.getInt("state")).getString("Name");
                if(kind.equals("minecraft:ender_chest")) {
                    assertEquals("third_floor_2",name);
                    found.add(kind);
                }
                if(!kind.equals("minecraft:brewing_stand")) continue;
                assertEquals("ship",name);
                found.add(kind);
                Set<Integer> slots=new HashSet<>();
                for(Tag item:block.getCompound("nbt").getList("Items",10)) {
                    var potion=(CompoundTag)item;
                    slots.add(potion.getInt("Slot"));
                    assertEquals("minecraft:potion",potion.getString("id"));
                    assertEquals("minecraft:strong_healing",potion.getCompound("components")
                        .getCompound("minecraft:potion_contents").getString("potion"));
                }
                assertEquals(Set.of(0,2),slots);
            }
        }
        assertEquals(Set.of("minecraft:ender_chest","minecraft:brewing_stand"),found);
    }

    @Test void allBastionAndPortalTemplateTablesArePreserved() throws IOException {
        var tables=new HashMap<String,Integer>();
        String prefix="data/minecraft/structure/";
        try(var zip=new ZipFile(System.getProperty("cds.resources"))) {
            for(var file:zip.stream().map(java.util.zip.ZipEntry::getName)
                .filter(n->(n.startsWith(prefix+"bastion/") || n.startsWith(prefix+"ruined_portal/")) && n.endsWith(".nbt")).toList()) {
                var data=template(file.substring(prefix.length(),file.length()-4));
                var palette=data.getList("palette",10);
                for(Tag b:data.getList("blocks",10)) {
                    var block=(CompoundTag)b;
                    if(!palette.getCompound(block.getInt("state")).getString("Name").equals("minecraft:chest")) continue;
                    String table=block.getCompound("nbt").getString("LootTable");
                    assertTrue(table.startsWith("minecraft:chests/"));
                    assertNotNull(zip.getEntry("data/minecraft/loot_table/"+table.substring(10)+".json"),table);
                    tables.merge(table.substring("minecraft:chests/".length()),1,Integer::sum);
                }
            }
        }
        assertEquals(Map.of("bastion_other",29,"bastion_treasure",5,"bastion_bridge",1,
            "bastion_hoglin_stable",2,"ruined_portal",13),tables);
    }

    @Test void containerCommitFollowsEveryOverlappingPiece() throws IOException {
        String pkg="dev/crossdimensionstructures/";
        var calls=new ArrayList<String>();
        for(var m:read(pkg+"Placement").methods) if(m.name.equals("placeChunk"))
            for(var ins:m.instructions) if(ins instanceof MethodInsnNode i) calls.add(i.name);
        assertTrue(calls.contains("collect") && calls.indexOf("collect")<calls.indexOf("postProcess"));
        assertTrue(calls.indexOf("commit")>calls.indexOf("afterPlace"));
        calls(pkg+"StructureContainers","SinglePoolElement","getTemplate");
        calls(pkg+"StructureContainers","BrewingStandBlockEntity","loadWithComponents");
        calls(pkg+"StructureContainers","RandomizableContainer","setLootTable");
        calls(pkg+"StructureContainers","ServerLevel","sendBlockUpdated");
        var tables=new HashSet<String>();
        for(var m:read(pkg+"StructureContainers").methods) for(var i:m.instructions)
            if(i instanceof FieldInsnNode f && f.owner.endsWith("/BuiltInLootTables")) tables.add(f.name);
        assertEquals(Set.of("END_CITY_TREASURE","BASTION_OTHER","NETHER_BRIDGE","RUINED_PORTAL"),tables);
    }

    @Test void naturalSpawnerAndShulkerHookMatchThisVersion() throws IOException {
        calls("net/minecraft/world/level/NaturalSpawner","EventHooks","getPotentialSpawns");
        var actual=read("net/minecraft/world/entity/monster/Shulker");
        assertTrue(actual.methods.stream().anyMatch(m->m.name.equals("hitByShulkerBullet") && m.desc.equals("()V")));
        int teleports=0;
        for(var m:actual.methods) if(m.name.equals("hitByShulkerBullet")) for(var i:m.instructions)
            if(i instanceof MethodInsnNode call && call.owner.equals(actual.name)
                    && call.name.equals("teleportSomewhere") && call.desc.equals("()Z")) teleports++;
        assertEquals(1,teleports);
        var vanilla=resource("structure/fortress").getAsJsonObject("spawn_overrides")
            .getAsJsonObject("monster").getAsJsonArray("spawns");
        Set<String> names=new HashSet<>();
        for(var entry:vanilla) names.add(entry.getAsJsonObject().get("type").getAsString());
        assertTrue(names.containsAll(Set.of("minecraft:wither_skeleton","minecraft:blaze","minecraft:zombified_piglin")));
        assertEquals(0,resource("structure/bastion_remnant").getAsJsonObject("spawn_overrides").size());
        calls("dev/crossdimensionstructures/StructureSpawns","Structure","spawnOverrides");
        calls("dev/crossdimensionstructures/StructureSpawns","AbstractPiglin","setImmuneToZombification");
        calls("dev/crossdimensionstructures/StructureSpawns","Hoglin","setImmuneToZombification");
        for(String name:List.of("StructureSpawns","StructureSpawns$Bastion"))
            for(var m:read("dev/crossdimensionstructures/"+name).methods) for(var i:m.instructions) {
                if(i instanceof FieldInsnNode f && name.endsWith("Bastion")) assertNotEquals("SHULKER",f.name);
                if(i instanceof MethodInsnNode c) assertNotEquals("addFreshEntity",c.name);
            }
    }

    @Test void placementInterfaceAndSinglePath() throws Exception {
        var view=net.minecraft.world.level.WorldGenLevel.class;
        var proxy=java.lang.reflect.Proxy.newProxyInstance(view.getClassLoader(),new Class<?>[]{view},
            (p,m,a)->{ throw new AssertionError("Unexpected world access"); });
        assertTrue(view.isInstance(proxy));
        assertEquals(net.minecraft.world.level.chunk.ChunkAccess.class,
            view.getMethod("getChunk",net.minecraft.core.BlockPos.class).getReturnType());
        calls("dev/crossdimensionstructures/Safety","SeedMirror","layout");
        calls("dev/crossdimensionstructures/SeedMirror","StructureStart","getChunkPos");
        calls("dev/crossdimensionstructures/SeedMirror","ChunkGeneratorStructureState","getLevelSeed");
        for(String method:List.of("addNetherrackDripColumnsBelowPortal","spreadNetherrack"))
            calls("dev/crossdimensionstructures/Placement","RuinedPortalPiece",method);
        calls("dev/crossdimensionstructures/Placement","Structure","afterPlace");
        calls("dev/crossdimensionstructures/Placement","StructurePiece","postProcess");
        calls("dev/crossdimensionstructures/Placement","StructureTemplate","placeInWorld");
    }
}
