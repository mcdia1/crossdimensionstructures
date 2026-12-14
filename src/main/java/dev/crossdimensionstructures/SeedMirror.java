package dev.crossdimensionstructures;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;

/** Never requests a source chunk. The source generator performs its own set selection,
 * biome checks and terrain tests, writing only to a disposable ProtoChunk. */
final class SeedMirror {
    private final ServerLevel overworld;
    private final CdsSavedData data;
    private final LongLinkedOpenHashSet pending;
    private final LongLinkedOpenHashSet scanned=new LongLinkedOpenHashSet();
    long checked, found;
    SeedMirror(ServerLevel overworld,CdsSavedData data) {
        this.overworld=overworld;
        this.data=data;
        pending=data.probes;
    }

    void offer(Point p) {
        if(p.inWorld() && !scanned.contains(p.key()) && pending.add(p.key())) data.setDirty();
    }
    int backlog() { return pending.size(); }

    private static Kind kind(ServerLevel source,Structure structure) {
        var id=source.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(structure);
        return id==null?null:Kind.fromSource(source.dimension().location().toString(),id.toString());
    }

    private static boolean potential(ServerLevel level,Point p) {
        var state=level.getChunkSource().getGeneratorState();
        for(var set:state.possibleStructureSets()) {
            var value=set.value();
            if(!value.placement().isStructureChunk(state,p.x(),p.z())) continue;
            for(var entry:value.structures()) if(kind(level,entry.structure().value())!=null) return true;
        }
        return false;
    }

    private static Map<Kind,StructureStart> starts(ServerLevel level,Point p) {
        var registry=level.registryAccess();
        var source=level.getChunkSource();
        var scratch=new ProtoChunk(Safety.chunk(p),UpgradeData.EMPTY,level,registry.registryOrThrow(Registries.BIOME),null);
        LayoutScope.isolated(()->{
            source.getGenerator().createStructures(registry,source.getGeneratorState(),level.structureManager(),
                scratch,level.getStructureManager());
            return null;
        });
        Map<Kind,StructureStart> result=new EnumMap<>(Kind.class);
        scratch.getAllStarts().forEach((structure,start)->{
            if(!start.isValid() || start.getChunkPos().toLong()!=p.key()) return;
            Kind key=kind(level,structure);
            if(key!=null) result.put(key,start);
        });
        return result;
    }

    private ServerLevel[] dimensions() {
        var server=overworld.getServer();
        return new ServerLevel[]{server.getLevel(Level.NETHER),server.getLevel(Level.END)};
    }

    void tick() {
        if(pending.isEmpty()) return;
        ServerLevel[] levels=dimensions();
        if(levels[0]==null && levels[1]==null) return;
        int generated=0;
        long began=System.nanoTime();
        data.setDirty();
        for(int i=0;i<24 && !pending.isEmpty() && generated<2;i++) {
            long key=pending.removeFirstLong();
            Point p=Point.from(key);
            boolean failed=false;
            for(var source:levels) if(source!=null) {
                try {
                    if(!potential(source,p)) continue;
                    generated++;
                    long seed=source.getChunkSource().getGeneratorState().getLevelSeed();
                    for(Kind k:starts(source,p).keySet()) if(data.copy(new SourceStart(p,k,seed))) found++;
                } catch(RuntimeException e) {
                    failed=true;
                    data.lastFailure="Seed scan failed "+e.getMessage();
                    CdsSavedData.LOG.error("CDS source {}",source.dimension().location(),e);
                }
            }
            checked++;
            if(!failed) scanned.add(key);
            if(scanned.size()>131072) scanned.removeFirstLong();
            if(System.nanoTime()-began>3_000_000) break;
        }
    }

    static Layout layout(ServerLevel overworld,SourceStart requested,int y) {
        Kind k=requested.type();
        var source=overworld.getServer().getLevel(k==Kind.END_CITY?Level.END:Level.NETHER);
        Safety.require(source!=null && source.getChunkSource().getGeneratorState().getLevelSeed()==requested.seed(),
            "source unavailable or seed changed");
        var start=starts(source,requested.start()).get(k);
        Safety.require(start!=null,"no matching source start");
        var root=start.getPieces().getFirst();
        int base=root.getBoundingBox().minY();
        if(root instanceof PoolElementStructurePiece pool) base+=pool.getGroundLevelDelta();
        if(root instanceof TemplateStructurePiece template) base=template.templatePosition().getY();
        int target=switch(k) {
            case FORTRESS -> y+1;
            case RUINED_PORTAL_NETHER -> y-1;
            default -> y;
        };
        return new Layout(start.getStructure(),new PiecesContainer(start.getPieces()),base,base).translate(target-base);
    }
}
