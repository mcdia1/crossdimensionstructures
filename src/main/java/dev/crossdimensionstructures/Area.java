package dev.crossdimensionstructures;

import java.util.ArrayList;
import java.util.List;

/** Inclusive block coordinates. */
public record Area(int x0, int y0, int z0, int x1, int y1, int z1) {
    public Area {
        if (x0>x1 || y0>y1 || z0>z1 || (long)x1-x0>1024 || (long)z1-z0>1024 ||
            Math.abs((long)x0)>30001000 || Math.abs((long)x1)>30001000 ||
            Math.abs((long)z0)>30001000 || Math.abs((long)z1)>30001000)
            throw new IllegalArgumentException("Invalid or excessive footprint");
    }
    /** Min build height is reserved for the bottom layer. Max height is exclusive. */
    static Area writable(Kind kind,Area box,int minBuild,int maxBuild) {
        boolean portal=kind==Kind.RUINED_PORTAL_NETHER;
        int low=box.y0-(portal?12:1);
        if(kind==Kind.FORTRESS) low=minBuild+1;
        if(low<=minBuild || box.y1+2>=maxBuild) return null;
        return new Area(box.x0,low,box.z0,box.x1,box.y1+1,box.z1).expand(portal?15:1);
    }
    public Area expand(int n) { return new Area(x0-n,y0,z0-n,x1+n,y1,z1+n); }
    public boolean contains(int x,int y,int z) {
        return x>=x0 && x<=x1 && y>=y0 && y<=y1 && z>=z0 && z<=z1;
    }
    public boolean containsChunk(Point p) {
        return p.x()>=(x0>>4) && p.x()<=(x1>>4) && p.z()>=(z0>>4) && p.z()<=(z1>>4);
    }
    public List<Point> chunks() {
        var chunks = new ArrayList<Point>();
        for (int x=x0>>4; x<=x1>>4; ++x)
            for (int z=z0>>4; z<=z1>>4; ++z) chunks.add(new Point(x,z));
        return chunks;
    }
    public int[] encode() { return new int[]{x0,y0,z0,x1,y1,z1}; }
    public static Area decode(int[] a) { return new Area(a[0],a[1],a[2],a[3],a[4],a[5]); }
}
