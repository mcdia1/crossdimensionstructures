package dev.crossdimensionstructures;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipFile;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

class DiscoveryTest {
    @Test void onlyVanillaLocationAdvancements() throws IOException {
        Set<Kind> eligible=EnumSet.noneOf(Kind.class);
        try(var z=new ZipFile(System.getProperty("cds.resources"))) {
            for(Kind kind:Kind.values()) {
                var trigger=Discovery.trigger(kind);
                if(trigger==null) continue;
                eligible.add(kind);
                var entry=z.getEntry("data/minecraft/advancement/"+trigger.id()+".json");
                assertNotNull(entry);
                try(var in=z.getInputStream(entry)) {
                    var json=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
                    var criteria=json.getAsJsonObject("criteria");
                    assertEquals(Set.of(trigger.criterion()),criteria.keySet());
                    var rule=criteria.getAsJsonObject(trigger.criterion());
                    assertEquals("minecraft:location",rule.get("trigger").getAsString());
                    var location=rule.getAsJsonObject("conditions").getAsJsonArray("player").get(0)
                        .getAsJsonObject().getAsJsonObject("predicate").getAsJsonObject("location");
                    assertEquals("minecraft:"+kind.id(),location.get("structures").getAsString());
                }
            }
        }
        assertEquals(Set.of(Kind.FORTRESS,Kind.BASTION_REMNANT,Kind.END_CITY),eligible);
    }

    @Test void onlyCompletedComponentsAndOncePerPlayer() {
        var d=new CdsSavedData();
        Area all=new Area(-16,-4,0,15,24,12);
        var s=new Site(1,new SourceStart(new Point(-1,0),Kind.FORTRESS,17),0,2,"NONE",all,all.expand(16));
        s.pieceBounds=List.of(new Area(-16,-4,0,-10,4,12),new Area(10,10,0,15,24,12));
        d.reserve(s);
        assertFalse(s.contains(-10,4,0));
        s.state=Site.State.PARTIAL;
        assertFalse(s.contains(-10,4,0));
        s.state=Site.State.COMPLETE;
        assertTrue(s.contains(-10,4,0));
        assertFalse(s.contains(-10,5,0));
        assertFalse(s.contains(0,0,0));
        assertFalse(s.contains(-17,0,0));
        assertTrue(s.contains(15,24,12));
        UUID first=UUID.randomUUID(),second=UUID.randomUUID();
        assertFalse(d.alreadyEarned(first,Kind.FORTRESS));
        d.remember(first,Kind.FORTRESS);
        d.remember(first,Kind.FORTRESS);
        var restored=CdsSavedData.load(d.save(new CompoundTag(),null),null);
        assertTrue(restored.alreadyEarned(first,Kind.FORTRESS));
        assertEquals(1,restored.earned.get(first).size());
        assertFalse(restored.alreadyEarned(second,Kind.FORTRESS));
        assertFalse(restored.alreadyEarned(first,Kind.END_CITY));
        var actual=restored.nearby(new Point(-1,0)).iterator().next();
        assertEquals(s.pieceBounds,actual.pieceBounds);
        assertFalse(actual.contains(0,0,0));
    }

    @Test void awardUsesRegisteredAdvancementWithoutGenerationOrCoordinateChat() throws IOException {
        var names=new HashSet<String>();
        for(String name:List.of("Discovery","GenerationScheduler","SeedMirror","Placement","OriginIsland","DragonRewards")) {
            var node=new ClassNode();
            try(var in=getClass().getResourceAsStream(name+".class")) {
                new ClassReader(Objects.requireNonNull(in)).accept(node,ClassReader.SKIP_DEBUG);
            }
            for(var m:node.methods) for(var ins:m.instructions)
                if(ins instanceof MethodInsnNode call) {
                    assertFalse(call.owner.endsWith("/DisplayInfo") || call.name.equals("quiet"));
                    names.add(call.name);
                }
        }
        assertTrue(names.containsAll(Set.of("award","getOrStartProgress")));
        assertTrue(Collections.disjoint(names,Set.of("sendSystemMessage","sendSuccess","displayClientMessage","broadcastSystemMessage")));
        assertNull(getClass().getResource("GenerationChat.class"));
    }

    @Test void commonSettingsUseNativeClientScreen() throws IOException {
        var node=SeedOnlyTest.read("CdsConfigScreen");
        assertTrue(node.visibleAnnotations.stream().anyMatch(a->a.desc.endsWith("/Mod;")));
        boolean registered=false,common=false;
        for(var m:node.methods) for(var i:m.instructions)
            if(i instanceof MethodInsnNode c && c.name.equals("registerExtensionPoint")) registered=true;
        for(var m:SeedOnlyTest.read("CrossDimensionStructures").methods) for(var i:m.instructions)
            if(i instanceof FieldInsnNode f && f.owner.endsWith("/ModConfig$Type") && f.name.equals("COMMON")) common=true;
        assertTrue(registered && common);
    }

    @Test void bothLanguagesCoverSettingsAndOnlyManualFeedback() throws Exception {
        for(String lang:List.of("en_us","zh_cn")) {
            var path="/assets/crossdimensionstructures/lang/"+lang+".json";
            try(var in=Objects.requireNonNull(getClass().getResourceAsStream(path))) {
                var json=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
                for(var key:List.of("generate_origin_island","enabled","structure_mob_spawning","safety",
                    "max_chunk_requests_per_tick","max_placement_chunks_per_tick")) {
                    var k="crossdimensionstructures.configuration."+key;
                    assertTrue(json.has(k) && json.has(k+".tooltip"));
                }
                assertEquals(Set.of("cds.pause","cds.resume","cds.cancel","cds.unavailable"),
                    json.keySet().stream().filter(k->k.startsWith("cds.")).collect(java.util.stream.Collectors.toSet()));
            }
        }
    }
}
