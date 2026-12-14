package dev.crossdimensionstructures;

import net.minecraft.nbt.CompoundTag;
import java.util.*;

final class Site {
    enum State { PLANNED, VALIDATED, PLACING, COMPLETE, PARTIAL, FAILED, CANCELLED }
    final long batch;
    final SourceStart source;
    final int y, pieces;
    final String rotation;
    final Area bounds, reserved;
    List<Area> pieceBounds=List.of();
    boolean mirrored;
    int sourceY=64;
    State state = State.PLANNED;
    String reason = "";

    Site(long batch, SourceStart source, int y, int pieces, String rotation, Area bounds, Area reserved) {
        this.batch=batch;
        this.source=source;
        this.y=y;
        this.pieces=pieces;
        this.rotation=rotation;
        this.bounds=bounds;
        this.reserved=reserved;
    }

    boolean contains(int x,int y,int z) {
        if(state!=State.COMPLETE || !bounds.contains(x,y,z)) return false;
        for(var box:pieceBounds) if(box.contains(x,y,z)) return true;
        return false;
    }

    void capture(Layout layout) {
        if(!layout.bounds().equals(bounds) || layout.pieces().pieces().size()!=pieces || !rotation.equals(layout.rotation()))
            throw new IllegalArgumentException("Legacy layout mismatch");
        sourceY=layout.fromY();
        pieceBounds=layout.pieces().pieces().stream().map(p->Layout.area(p.getBoundingBox())).toList();
    }

    CompoundTag save() {
        var t=new CompoundTag();
        t.putLong("batch",batch);
        t.putBoolean("mirrored",mirrored);
        t.putString("type",source.type().name());
        t.putLong("start",source.start().key());
        t.putLong("layoutSeed",source.seed());
        t.putInt("y",y);
        t.putInt("sourceY",sourceY);
        t.putInt("pieces",pieces);
        t.putString("rotation",rotation);
        t.putIntArray("bounds",bounds.encode());
        if(!pieceBounds.isEmpty()) t.putIntArray("components",pieceBounds.stream()
            .flatMapToInt(a->Arrays.stream(a.encode())).toArray());
        t.putIntArray("reserved",reserved.encode());
        t.putLongArray("chunks",reserved.chunks().stream().mapToLong(Point::key).toArray());
        t.putString("state",state.name());
        t.putString("reason",reason);
        return t;
    }

    static Site load(CompoundTag t) {
        var c = new SourceStart(Point.from(t.getLong("start")),Kind.valueOf(t.getString("type")),t.getLong("layoutSeed"));
        var s = new Site(t.getLong("batch"),c,t.getInt("y"),t.getInt("pieces"),t.getString("rotation"),
            Area.decode(t.getIntArray("bounds")),Area.decode(t.getIntArray("reserved")));
        if (s.batch<1 || !c.start().inWorld() || s.pieces<1 || !t.contains("layoutSeed",4) ||
                !t.contains("start",4) || !t.contains("y",3) || s.rotation.isEmpty() ||
                s.reserved.x0()>s.bounds.x0() || s.reserved.x1()<s.bounds.x1() ||
                s.reserved.z0()>s.bounds.z0() || s.reserved.z1()<s.bounds.z1() ||
                !java.util.Arrays.equals(t.getLongArray("chunks"),s.reserved.chunks().stream().mapToLong(Point::key).toArray()))
            throw new IllegalArgumentException("Corrupt CDS site");
        if(t.contains("components")) {
            int[] boxes=t.getIntArray("components");
            if(s.pieces>512 || boxes.length!=6*s.pieces) throw new IllegalArgumentException("Corrupt components");
            List<Area> decoded=new ArrayList<>();
            for(int i=0;i<boxes.length;i+=6) {
                Area box=Area.decode(Arrays.copyOfRange(boxes,i,i+6));
                if(!s.bounds.contains(box.x0(),box.y0(),box.z0()) || !s.bounds.contains(box.x1(),box.y1(),box.z1()))
                    throw new IllegalArgumentException("Component outside site");
                decoded.add(box);
            }
            s.pieceBounds=List.copyOf(decoded);
        }
        if(t.contains("sourceY",3)) s.sourceY=t.getInt("sourceY");
        s.mirrored=t.getBoolean("mirrored");
        s.state = State.valueOf(t.getString("state"));
        s.reason = t.getString("reason");
        return s;
    }
}
