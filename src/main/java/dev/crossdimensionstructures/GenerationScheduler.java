package dev.crossdimensionstructures;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.crossdimensionstructures.CdsSavedData.LOG;
import static dev.crossdimensionstructures.Safety.*;

final class GenerationScheduler {
    final ServerLevel level;
    final CdsSavedData data;
    private final Discovery discovery=new Discovery();
    private final SeedMirror mirror;
    private final OriginIsland island;
    private Job work;
    private long tick;

    GenerationScheduler(ServerLevel level) {
        this.level=level;
        data=CdsSavedData.open(level);
        mirror=new SeedMirror(level,data);
        island=new OriginIsland(level,data);
    }

    private boolean enabled() {
        return CdsConfig.SPEC.isLoaded() && CdsConfig.ENABLED.get();
    }

    void loaded(LevelChunk chunk,boolean overworld) {
        if(!enabled()) return;
        Point p=point(chunk.getPos());
        // Avoid recursively exploring new land via our own tickets. Watch events
        // cover chunks which a player later sees, including previously loaded ones.
        if(overworld) {
            if(work!=null && work.site().reserved.containsChunk(p)) return;
        } else if(chunk.getAllStarts().isEmpty()) return;
        mirror.offer(p);
    }

    void watched(Point p) {
        if(enabled()) mirror.offer(p);
    }

    void tick() {
        tick++;
        boolean on=enabled(),run=on && !data.paused;
        if(on) for(var player:level.players()) {
            if(!player.isSpectator() && player.isAlive() && !player.isRemoved() &&
                !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)) discovery.check(level,data,player);
        }
        if(run) mirror.tick();
        if(island.tick(run,run && CdsConfig.ISLAND.get(),work==null,tick)) return;
        if(work==null && !run) return;
        MirrorTask task=data.copies.peekFirst();
        if(task==null) return;
        Site completed;
        try {
            completed=advance(task);
        } catch(RuntimeException error) {
            String reason=Objects.toString(error.getMessage(),error.getClass().getSimpleName());
            data.lastFailure=reason;
            LOG.error("CDS copy #{} {} failed",task.id(),task.source().type(),error);
            abandon(reason,false);
            finish(task,"FAILED "+reason);
            return;
        }
        if(completed!=null) finish(task,"COMPLETE");
    }

    private final class Job {
        final Candidate plan;
        final ChunkTickets tickets;
        final long start=tick;
        final Rules rules;
        CompletableFuture<Void> written;
        Placement placement;
        Job(Candidate plan) {
            this.plan=plan;
            this.tickets=new ChunkTickets(level,plan);
            this.rules=CdsConfig.snapshot();
        }
        Site site() { return plan.site(); }
    }

    private Site advance(MirrorTask task) {
        if(work==null) {
            work=new Job(Safety.plan(level,data,task));
            data.reserve(work.site());
            return null;
        }
        require(tick-work.start<6000,"chunk/placement timeout");
        var budget=new Budget(work.rules);
        var site=work.site();
        protect(level,site.reserved);
        if(work.written==null) {
            if(!work.tickets.prepare(budget)) return null;
            site.state=Site.State.PLACING;
            data.setDirty();
            work.written=data.checkpoint(level);
            return null;
        }
        if(!work.written.isDone()) return null;
        work.written.join();
        if(work.placement==null) work.placement=new Placement(level,work.plan,work.tickets);
        if(!work.placement.advance(budget)) return null;
        work.tickets.close();
        site.state=Site.State.COMPLETE;
        work=null;
        data.setDirty();
        return site;
    }

    private void abandon(String reason,boolean cancelled) {
        if(work==null) return;
        Site site=work.site();
        site.reason=reason;
        if(work.placement!=null) {
            site.state=Site.State.PARTIAL;
            LOG.error("CDS #{} PARTIAL {}. Inspect manually. {}",site.batch,site.source.type(),reason);
        } else {
            site.state=cancelled?Site.State.CANCELLED:Site.State.FAILED;
            data.discard(site);
        }
        work.tickets.close();
        work=null;
        data.setDirty();
    }

    private void finish(MirrorTask task,String result) {
        data.finish(task);
        data.history.addLast("#"+task.id()+" "+task.source().type().id()+" "+result);
        if(data.history.size()>128) data.history.removeFirst();
    }

    void pause(boolean pause) {
        data.paused=pause;
        data.setDirty();
    }
    void cancel() {
        abandon("cancelled",true);
        data.cancelPending();
    }
    void stop() {
        island.close();
        abandon("server stopping",true);
        data.setDirty();
    }

    String status() {
        Map<Kind,Integer> counts=new EnumMap<>(Kind.class);
        for(Kind k:Kind.values()) counts.put(k,0);
        int partial=0;
        for(var s:data.sites) if(s.mirrored) {
            if(s.state==Site.State.COMPLETE) counts.merge(s.source.type(),1,Integer::sum);
            if(s.state==Site.State.PARTIAL) partial++;
        }
        var progress=work==null?"idle":"#"+work.site().batch+" "+work.site().source.type()+" "+work.site().state;
        return "CDS Seed Only 1.4.0 enabled="+enabled()+" paused="+data.paused+
            " tickets="+(work==null?0:work.tickets.size())+" queued="+data.copies.size()+
            " found="+mirror.found+" scanned="+mirror.checked+" scanQueue="+mirror.backlog()+
            " island="+data.island.stage+" kills="+data.island.kills+
            " partial="+partial+" "+progress+" "+counts;
    }
}
