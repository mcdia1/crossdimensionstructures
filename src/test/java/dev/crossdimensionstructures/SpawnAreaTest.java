package dev.crossdimensionstructures;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpawnAreaTest {
    private Site place(CdsSavedData data,Kind kind) {
        var bounds=new Area(-8,45,-8,8,70,8);
        var s=new Site(data.nextId++,new SourceStart(new Point(0,0),kind,42),45,1,"NONE",bounds,bounds);
        s.pieceBounds=List.of(new Area(-2,50,-2,2,60,2));
        s.sourceY=34;
        s.state=Site.State.COMPLETE;
        s.mirrored=true;
        data.reserve(s);
        return s;
    }
    @Test void localToCompletedPiecesAndBrickFloors() {
        for(Kind k:Kind.values()) {
            var data=new CdsSavedData();
            var s=place(data,k);
            assertSame(k==Kind.END_CITY?null:s,StructureSpawns.site(data,-1,54,0,false));
            assertNull(StructureSpawns.site(data,5,54,0,false));
            assertSame(k==Kind.FORTRESS?s:null,StructureSpawns.site(data,5,54,0,true));
            assertNull(StructureSpawns.site(data,0,73,0,true));
            s.state=Site.State.PARTIAL;
            assertNull(StructureSpawns.site(data,0,55,0,true));
        }
    }
    @Test void endCityNeverRestocksEvenWhenItOverlaps() {
        var d=new CdsSavedData();
        place(d,Kind.FORTRESS);
        place(d,Kind.END_CITY);
        assertNull(StructureSpawns.site(d,0,55,0,true));
    }
    @Test void savedHeightMappingIsSpecificToEachSite() {
        var d=new CdsSavedData();
        var s=place(d,Kind.NETHER_FOSSIL);
        var loaded=CdsSavedData.load(d.save(new CompoundTag(),null),null);
        assertEquals(34,StructureSpawns.site(loaded,0,55,0,false).sourceY);
        var old=s.save();
        old.remove("sourceY");
        assertEquals(64,Site.load(old).sourceY);
        assertNull(StructureSpawns.site(new CdsSavedData(),0,55,0,false));
    }
}
