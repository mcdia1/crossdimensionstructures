package dev.crossdimensionstructures;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

final class Safety {
    static final class Rejected extends RuntimeException {
        Rejected(String reason) { super(reason,null,false,false); }
    }
    static void require(boolean ok,String reason) { if (!ok) throw new Rejected(reason); }
    static Point point(ChunkPos pos) { return new Point(pos.x,pos.z); }
    static ChunkPos chunk(Point p) { return new ChunkPos(p.x(),p.z()); }
    static final int MAX_CHUNKS=576;

    static int base(ServerLevel level,int x,int z) {
        var source=level.getChunkSource();
        return source.getGenerator().getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,level,source.randomState());
    }

    record Candidate(Layout layout, Site site, Area write) {}

    static Candidate plan(ServerLevel level,CdsSavedData data,MirrorTask task) {
        SourceStart source=task.source();
        Point start=source.start();
        require(!data.known(source),"already recorded");
        var pos=chunk(start);
        int y=Math.clamp(base(level,pos.getMiddleBlockX(),pos.getMiddleBlockZ()),
            level.getMinBuildHeight()+2,level.getMaxBuildHeight()-3);
        Layout layout=SeedMirror.layout(level,source,y).fit(source.type(),level.getMinBuildHeight(),level.getMaxBuildHeight());
        Area bounds=layout.bounds();
        Area write=Area.writable(source.type(),bounds,level.getMinBuildHeight(),level.getMaxBuildHeight());
        require(write!=null,"foundation/height limit");
        Area reserved=write.expand(2);
        require(reserved.chunks().size()<=MAX_CHUNKS,"ticket limit");
        protect(level,reserved);
        var site=new Site(task.id(),source,layout.baseY(),layout.pieces().pieces().size(),layout.rotation(),bounds,reserved);
        site.mirrored=true;
        site.capture(layout);
        return new Candidate(layout,site,write);
    }

    static void protect(ServerLevel level,Area a) {
        require(a.x0()>=-29999984 && a.x1()<29999984 && a.z0()>=-29999984 && a.z1()<29999984 &&
            level.getWorldBorder().isWithinBounds(a.x0(),a.z0()) &&
            level.getWorldBorder().isWithinBounds(a.x1()+0.999,a.z1()+0.999),"world border");
    }

    static void inspect(LevelChunk chunk) {
        require(chunk.getPersistedStatus()==net.minecraft.world.level.chunk.status.ChunkStatus.FULL,"not FULL");
    }

    static boolean protectedBlock(ServerLevel level,BlockPos pos,BlockState before,boolean owned) {
        if(before.is(Blocks.BEDROCK) || (!owned && (before.hasBlockEntity() ||
            before.is(BlockTags.FEATURES_CANNOT_REPLACE)))) return true;
        for(var player:level.players()) if(!player.isSpectator() && !player.isRemoved()
            && player.getBoundingBox().intersects(pos.getX(),pos.getY(),pos.getZ(),
                pos.getX()+1,pos.getY()+2,pos.getZ()+1)) return true;
        return false;
    }
}
