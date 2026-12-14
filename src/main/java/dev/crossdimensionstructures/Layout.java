package dev.crossdimensionstructures;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;

/** Piece coordinates are final by the time a Layout is created. */
record Layout(Structure structure, PiecesContainer pieces, int fromY, int baseY) {
    Layout {
        if(pieces.isEmpty() || pieces.pieces().size()>512) throw new IllegalArgumentException("Invalid piece count");
        for(var piece:pieces.pieces()) {
            if (piece instanceof net.minecraft.world.level.levelgen.structure.TemplateStructurePiece t &&
                (t.template().getSize().getX()<1 || t.template().getSize().getY()<1 || t.template().getSize().getZ()<1))
                throw new IllegalStateException("Missing template");
        }
    }
    Layout fit(Kind kind,int min,int max) {
        var box=bounds();
        int low=min+(kind==Kind.RUINED_PORTAL_NETHER?13:2)-box.y0();
        int high=max-3-box.y1();
        Safety.require(low<=high,"structure exceeds dimension height");
        return translate(Math.clamp(0,low,high));
    }

    // Only called on a detached, single-use layout. Never mutate a real StructureStart.
    @SuppressWarnings("deprecation")
    Layout translate(int dy) {
        if(dy==0) return this;
        for(var piece:pieces.pieces()) {
            piece.move(0,dy,0);
            if(piece instanceof PoolElementStructurePiece pool)
                pool.getJunctions().replaceAll(j->new JigsawJunction(j.getSourceX(),j.getSourceGroundY()+dy,
                    j.getSourceZ(),j.getDeltaY(),j.getDestProjection()));
        }
        return new Layout(structure,pieces,fromY,baseY+dy);
    }

    static Area area(BoundingBox b) {
        return new Area(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ());
    }
    BlockPos reference() {
        var box=pieces.pieces().getFirst().getBoundingBox();
        return box.getCenter().atY(box.minY());
    }
    Area bounds() { return area(pieces.calculateBoundingBox()); }
    String rotation() {
        var first=pieces.pieces().getFirst();
        return first.getRotation().name() + (first.getOrientation()==null ? "" : "/"+first.getOrientation().getName());
    }
}
