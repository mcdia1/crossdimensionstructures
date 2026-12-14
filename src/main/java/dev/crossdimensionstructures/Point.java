package dev.crossdimensionstructures;

/** Signed chunk coordinates. Nether and End coordinates are never scaled. */
public record Point(int x,int z) {
    public long distance2(Point other) {
        long dx=(long)x-other.x,dz=(long)z-other.z;
        return dx*dx+dz*dz;
    }
    public long key() { return (x & 0xffffffffL) | ((long)z << 32); }
    public static Point from(long key) { return new Point((int)key,(int)(key >> 32)); }
    public static Point block(int x,int z) { return new Point(Math.floorDiv(x,16),Math.floorDiv(z,16)); }
    public boolean inWorld() { return Math.abs((long)x*16+8)<29999984 && Math.abs((long)z*16+8)<29999984; }
}
