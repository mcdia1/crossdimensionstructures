package dev.crossdimensionstructures;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.*;
import static dev.crossdimensionstructures.IslandState.Stage;
import static dev.crossdimensionstructures.Safety.require;

/** One opt-in arena per save. A loaded, idle altar holds no chunk tickets. */
final class OriginIsland implements AutoCloseable {
    private static final TicketType<Integer> TICKET=TicketType.create("cds_origin",Integer::compare);
    private static final ChunkPos CENTER=new ChunkPos(0,0);
    private static final int RADIUS=96, SIDE=2*RADIUS;
    private final ServerLevel level;
    private final CdsSavedData data;
    private final IslandState state;
    private final UUID dragonId;
    private final WorldGenLevel view;
    private IslandFight fight;
    private boolean held;
    private int capMin, spikeIndex;
    private long retry, waitingSince=-1;
    private String failure="";
    private Integer endSurface;

    OriginIsland(ServerLevel level,CdsSavedData data) {
        this.level=level;
        this.data=data;
        this.state=data.island;
        this.dragonId=IslandFight.id(level,-1);
        this.view=(WorldGenLevel)Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
            new Class<?>[]{WorldGenLevel.class},this::invoke);
    }


    private BlockPos altar() { return new BlockPos(0,state.y,0); }
    private IslandFight fight() {
        if(fight==null) fight=new IslandFight(level,data,altar());
        return fight;
    }
    private boolean ready() {
        if(waitingSince<0) waitingSince=level.getGameTime();
        require(level.getGameTime()-waitingSince<6000,"arena ticket timeout");
        var source=level.getChunkSource();
        if(!held) {
            source.addRegionTicket(TICKET,CENTER,8,0);
            held=true;
            return false;
        }
        for(int x=-6;x<=6;x++) for(int z=-6;z<=6;z++)
            if(source.getChunkNow(x,z)==null || !level.areEntitiesLoaded(ChunkPos.asLong(x,z))) return false;
        waitingSince=-1;
        return true;
    }
    @Override public void close() {
        if(held) level.getChunkSource().removeRegionTicket(TICKET,CENTER,8,0);
        held=false;
        waitingSince=-1;
        if(fight!=null) fight.players(Set.of());
    }

    /** Only serialize construction with structure writes. Combat can run alongside the queues. */
    boolean tick(boolean enabled,boolean allowNew,boolean idle,long tick) {
        if(tick<retry) return false;
        if(state.stage==Stage.OFF && !allowNew) {
            if(held) close();
            return false;
        }
        try {
            if(state.stage==Stage.FIGHT) {
                // Reattach after a chunk reload, even when new construction is paused.
                if(level.getEntity(dragonId) instanceof EnderDragon dragon && dragon.getDragonFight()!=fight())
                    fight.bind(dragon);
                if(enabled && tick%10==0) watchFight();
                else if(!enabled && held) close();
                return false;
            }
            if(!enabled) {
                if(held) close();
                return false;
            }
            if(state.stage==Stage.OPEN) {
                if(tick%10!=0 || !detectRitual()) return false;
                data.setDirty();
            }
            if(!idle) return false;
            ServerLevel end=level.getServer().getLevel(Level.END);
            require(end!=null,"End unavailable");
            Safety.protect(level,new Area(-RADIUS,0,-RADIUS,RADIUS,0,RADIUS));
            if(!ready()) return true;
            switch(state.stage) {
                case OFF -> {
                    int top=level.getMinBuildHeight();
                    for(int x=-48;x<=48;x+=16) for(int z=-48;z<=48;z+=16)
                        top=Math.max(top,level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z));
                    state.begin(IslandState.height(top,level.getMinBuildHeight(),level.getMaxBuildHeight()));
                }
                case CHARGING,RESTORING,SUMMONING -> ritual();
                case TERRAIN -> terrain(end);
                case SPIKES -> spike();
                case PODIUM -> summon();
                case KILLED -> open();
                default -> throw new IllegalStateException("Unexpected island state");
            }
            data.setDirty();
            failure="";
            return true;
        } catch(RuntimeException e) {
            if(failure.isEmpty()) CdsSavedData.LOG.error("CDS island paused, retrying in 30s",e);
            failure=Objects.toString(e.getMessage(),e.getClass().getSimpleName());
            data.lastFailure=failure;
            data.setDirty();
            close();
            retry=tick+600;
            return false;
        }
    }

    private static final List<Direction> SIDES=List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST);

    private boolean detectRitual() {
        for(int x=-1;x<=0;x++) for(int z=-1;z<=0;z++)
            if(level.getChunkSource().getChunkNow(x,z)==null || !level.areEntitiesLoaded(ChunkPos.asLong(x,z))) return false;
        if(!level.getBlockState(altar().east()).is(Blocks.END_PORTAL)) return false;
        List<UUID> ids=new ArrayList<>();
        for(Direction dir:SIDES) {
            var base=altar().relative(dir,3);
            if(!level.getBlockState(base).is(Blocks.BEDROCK)) return false;
            var crystals=level.getEntitiesOfClass(EndCrystal.class,new AABB(base.above()),c->
                c.isAlive() && c.blockPosition().equals(base.above()) && !c.getTags().contains(IslandFight.CRYSTAL));
            if(crystals.size()!=1) return false;
            ids.add(crystals.getFirst().getUUID());
        }
        state.startRitual(ids);
        return true;
    }

    private void ritual() {
        var focus=altar().above(64);
        List<EndCrystal> crystals=new ArrayList<>();
        for(int i=0;i<4;i++) {
            var expected=altar().relative(SIDES.get(i),3).above();
            if(level.getEntity(state.ritual.get(i)) instanceof EndCrystal c && c.isAlive() &&
                expected.equals(c.blockPosition())) crystals.add(c);
        }
        if(crystals.size()!=4) {
            for(var id:state.ritual) if(level.getEntity(id) instanceof EndCrystal c) c.setBeamTarget(null);
            releaseSpikes();
            podium(true);
            state.abortRitual();
            close();
            return;
        }
        if(state.stage==Stage.CHARGING) {
            if(state.ticks==0) {
                podium(false);
                crystals.forEach(c->c.setBeamTarget(focus));
            }
            if(state.ticks%20==0) level.levelEvent(3001,focus,0);
            if(++state.ticks>=100) state.step(Stage.RESTORING);
        } else if(state.stage==Stage.RESTORING) {
            var spike=SpikeFeature.getSpikesForLevel(level).get(state.cursor/1024);
            var target=new BlockPos(spike.getCenterX(),state.y+spike.getHeight()-63,spike.getCenterZ());
            if(state.ticks==0) crystals.forEach(c->c.setBeamTarget(target));
            if(++state.ticks<24) return;
            int index=state.cursor/1024;
            spike();
            if(state.stage==Stage.SUMMONING || state.cursor/1024!=index) {
                state.ticks=0;
                level.levelEvent(3001,target,0);
            }
        } else {
            if(state.ticks==0) crystals.forEach(c->c.setBeamTarget(focus));
            if(state.ticks%10==0) level.levelEvent(3001,focus,0);
            if(++state.ticks>=100) {
                summon();
                for(var c:crystals) c.discard();
                releaseSpikes();
                if(level.getEntity(dragonId) instanceof EnderDragon dragon)
                    for(var player:participants()) CriteriaTriggers.SUMMONED_ENTITY.trigger(player,dragon);
            }
        }
    }
    private void releaseSpikes() {
        for(int i=0;i<10;i++) if(level.getEntity(IslandFight.id(level,i)) instanceof EndCrystal c) {
            c.setInvulnerable(false);
            c.setBeamTarget(null);
        }
    }

    private Set<ServerPlayer> participants() {
        Set<ServerPlayer> players=new HashSet<>();
        for(var player:level.players()) if(player.isAlive() && !player.isSpectator() &&
            player.distanceToSqr(0,state.y+32,0)<192*192) players.add(player);
        return players;
    }

    private void watchFight() {
        var players=participants();
        if(players.isEmpty()) { close(); return; }
        if(!ready()) return;
        if(level.getEntity(dragonId) instanceof EnderDragon dragon) {
            fight().bind(dragon);
            fight.countCrystals();
            fight.players(players);
            fight.updateDragon(dragon);
        } else fight().players(Set.of()); // An unloaded dragon must never cause a second spawn.
    }

    // Sample only the native End's central land mass, without creating any End chunks.
    // The cursor is the next complete column to generate, not a time-based estimate.
    private void terrain(ServerLevel end) {
        if(endSurface==null) endSurface=Safety.base(end,0,0);
        var source=end.getChunkSource();
        var pos=new BlockPos.MutableBlockPos();
        long start=System.nanoTime();
        for(int n=0;n<48 && state.cursor<SIDE*SIDE;n++) {
            int x=state.cursor%SIDE-RADIUS, z=state.cursor/SIDE-RADIUS;
            if(x*x+z*z<=RADIUS*RADIUS) {
                var column=source.getGenerator().getBaseColumn(x,z,end,source.randomState());
                for(int h=Math.max(end.getMinBuildHeight(),endSurface-80);
                    h<Math.min(end.getMaxBuildHeight(),endSurface+32);h++) {
                    if(!column.getBlock(h).is(Blocks.END_STONE)) continue;
                    int y=state.y+h-endSurface;
                    if(y>level.getMinBuildHeight()) write(pos.set(x,y,z),Blocks.END_STONE.defaultBlockState());
                }
            }
            state.cursor++;
            if(System.nanoTime()-start>4_000_000) break;
        }
        if(state.cursor==SIDE*SIDE) state.step(Stage.SPIKES);
    }

    private boolean write(BlockPos pos,BlockState target) {
        var before=level.getBlockState(pos);
        if(before==target) return true;
        if(Safety.protectedBlock(level,pos,before,false)) return false;
        return level.setBlock(pos,target,18);
    }

    private void spike() {
        var spikes=SpikeFeature.getSpikesForLevel(level);
        // Encode index and vertical slice in the persisted cursor.
        spikeIndex=state.cursor/1024;
        var nativeSpike=spikes.get(spikeIndex);
        int x=nativeSpike.getCenterX(),z=nativeSpike.getCenterZ(),r=nativeSpike.getRadius();
        int top=state.y+nativeSpike.getHeight()-64;
        int bottom=level.getMinBuildHeight()+1+16*(state.cursor%1024);
        if(bottom<top-2) {
            var pos=new BlockPos.MutableBlockPos();
            for(int a=-r;a<=r;a++) for(int b=-r;b<=r;b++) if(a*a+b*b<=r*r+1)
                for(int y=bottom;y<Math.min(top-2,bottom+16);y++)
                    write(pos.set(x+a,y,z+b),Blocks.OBSIDIAN.defaultBlockState());
            state.cursor++;
            return;
        }
        // The native feature supplies its cap, cage, fire and crystal. Restrict its
        // scan to the cap so the feature cannot remove bedrock or clear the terrain below it.
        var moved=new SpikeFeature.EndSpike(x,z,r,top,nativeSpike.isGuarded());
        var config=new SpikeConfiguration(state.respawning(),List.of(moved),state.respawning()?altar().above(64):null);
        capMin=top-2;
        try {
            require(Feature.END_SPIKE.place(config,view,level.getChunkSource().getGenerator(),
                RandomSource.create(level.getSeed()^spikeIndex),new BlockPos(x,top,z)),"spike failed");
        } finally { capMin=0; }
        require(level.getEntity(IslandFight.id(level,spikeIndex)) instanceof EndCrystal,"missing crystal");
        if(spikeIndex+1==spikes.size()) state.step(state.respawning()?Stage.SUMMONING:Stage.PODIUM);
        else state.cursor=(spikeIndex+1)*1024;
    }

    private void podium(boolean active) {
        // Only our own activation disk may be cleared despite its portal block entities.
        if(!active && state.respawning()) for(int x=-2;x<=2;x++) for(int z=-2;z<=2;z++) {
            var p=altar().offset(x,0,z);
            if(x*x+z*z<=6 && level.getBlockState(p).is(Blocks.END_PORTAL))
                level.setBlock(p,Blocks.AIR.defaultBlockState(),18);
        }
        require(new EndPodiumFeature(active).place(NoneFeatureConfiguration.INSTANCE,view,
            level.getChunkSource().getGenerator(),RandomSource.create(level.getSeed()),altar()),"altar failed");
    }
    private void summon() {
        podium(false);
        if(level.getEntity(dragonId) instanceof EnderDragon existing) fight().bind(existing);
        else {
            EnderDragon dragon=Objects.requireNonNull(EntityType.ENDER_DRAGON.create(level));
            dragon.setUUID(dragonId);
            dragon.addTag("cds_origin_dragon");
            fight().bind(dragon);
            dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
            dragon.moveTo(0.5,state.y+64,0.5,0,0);
            require(level.addFreshEntity(dragon),"dragon spawn refused");
        }
        fight().countCrystals();
        state.step(Stage.FIGHT);
    }

    private void open() {
        podium(true);
        require(level.getBlockState(altar().east()).is(Blocks.END_PORTAL),"main portal obstructed");
        DragonRewards.give(level,data,altar());
        BlockPos center=altar().offset(80,8,0);
        for(int x=-4;x<=4;x++) for(int z=-4;z<=4;z++) if(x*x+z*z<=16)
            write(center.offset(x,-3,z),Blocks.END_STONE.defaultBlockState());
        require(Feature.END_GATEWAY.place(EndGatewayConfiguration.delayedExitSearch(),view,
            level.getChunkSource().getGenerator(),RandomSource.create(level.getSeed()),center),"gateway failed");
        if(!(level.getBlockEntity(center) instanceof TheEndGatewayBlockEntity gate))
            throw new IllegalStateException("outer gateway obstructed");
        gate.getPersistentData().putBoolean("cds_origin_gateway",true);
        gate.setChanged();
        state.step(Stage.OPEN);
        fight=null;
        close();
    }

    private Object invoke(Object proxy,Method method,Object[] args) throws Throwable {
        switch(method.getName()) {
            case "getMinBuildHeight": return capMin!=0?capMin:level.getMinBuildHeight();
            case "setBlock": return write((BlockPos)args[0],(BlockState)args[1]);
            case "addFreshEntity":
                EndCrystal crystal=(EndCrystal)args[0];
                UUID id=IslandFight.id(level,spikeIndex);
                if(level.getEntity(id) instanceof EndCrystal existing) {
                    existing.moveTo(crystal.getX(),crystal.getY(),crystal.getZ());
                    existing.setInvulnerable(crystal.isInvulnerable());
                    existing.setBeamTarget(crystal.getBeamTarget());
                    return true;
                }
                crystal.setUUID(id);
                crystal.addTag(IslandFight.CRYSTAL);
                return level.addFreshEntity(crystal);
        }
        try { return method.invoke(level,args); }
        catch(InvocationTargetException e) { throw e.getCause(); }
    }
}
