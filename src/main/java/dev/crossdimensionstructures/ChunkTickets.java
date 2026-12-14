package dev.crossdimensionstructures;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.crossdimensionstructures.Safety.*;

final class ChunkTickets implements AutoCloseable {
    // Region distance zero requests FULL, without forcing block or entity ticks.
    private static final TicketType<Long> TYPE=TicketType.create("crossdimensionstructures",Long::compare,7200);
    private final ServerLevel level;
    private final long ticketId;
    private final List<Point> all;
    private final Set<Point> held=new LinkedHashSet<>();
    private final Map<Point,LevelChunk> validated=new HashMap<>();
    private int requested, checked;

    ChunkTickets(ServerLevel level,Candidate plan) {
        this.level=level;
        this.ticketId=plan.site().batch;
        all=new ArrayList<>(plan.site().reserved.chunks());
        all.sort(Comparator.comparingLong(p->p.distance2(plan.site().source.start())));
    }
    int size() { return held.size(); }
    boolean prepare(Budget budget) {
        while(requested<all.size() && budget.requests>0 && requested-checked<24) {
            var p=all.get(requested++);
            budget.requests--;
            if (held.add(p)) level.getChunkSource().addRegionTicket(TYPE,chunk(p),0,ticketId);
        }
        while(checked<requested && budget.scans>0) {
            var p=all.get(checked);
            var loaded=level.getChunkSource().getChunkNow(p.x(),p.z());
            if (loaded==null || !level.areEntitiesLoaded(p.key())) return false;
            budget.scans--;
            Safety.inspect(loaded);
            validated.put(p,loaded);
            checked++;
        }
        return checked==all.size();
    }

    LevelChunk verified(Point p) {
        var chunk=level.getChunkSource().getChunkNow(p.x(),p.z());
        require(chunk!=null && validated.get(p)==chunk && level.areEntitiesLoaded(p.key()),"lost ticket or reloaded chunk");
        return chunk;
    }
    @Override public void close() {
        for(var p:held) level.getChunkSource().removeRegionTicket(TYPE,chunk(p),0,ticketId);
        held.clear();
        validated.clear();
    }
}
