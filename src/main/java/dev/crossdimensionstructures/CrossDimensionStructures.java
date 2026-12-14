package dev.crossdimensionstructures;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("crossdimensionstructures")
public final class CrossDimensionStructures {
    private GenerationScheduler scheduler;
    public CrossDimensionStructures(ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON,CdsConfig.SPEC,"crossdimensionstructures-seed-only-common.toml");
        var bus=NeoForge.EVENT_BUS;
        bus.addListener(this::started);
        bus.addListener(this::tick);
        bus.addListener(this::loaded);
        bus.addListener(this::watched);
        bus.addListener(this::potential);
        bus.addListener(this::placement);
        bus.addListener(this::finalizeSpawn);
        bus.addListener(this::stopping);
        bus.addListener(this::unload);
        bus.addListener(this::commands);
    }

    /** Old copies predate the sentry tag. Resolve those shulkers from saved piece bounds. */
    public static boolean citySentry(Shulker shulker) {
        if(!(shulker.level() instanceof ServerLevel world) || world.dimension()!=Level.OVERWORLD) return false;
        if(shulker.getTags().contains("cds_end_city_sentry")) return true;
        if(!world.getServer().isSameThread()) return false;
        var data=CdsSavedData.existing(world);
        if(data==null) return false;
        var p=shulker.blockPosition();
        for(var site:data.nearby(Point.block(p.getX(),p.getZ()))) {
            if(site.source.type()==Kind.END_CITY && site.contains(p.getX(),p.getY(),p.getZ())) {
                shulker.addTag("cds_end_city_sentry");
                return true;
            }
        }
        return false;
    }

    private boolean spawning(Object level) {
        return scheduler!=null && level==scheduler.level && scheduler.level.getServer().isSameThread() &&
            CdsConfig.SPEC.isLoaded() && CdsConfig.ENABLED.get() && CdsConfig.MOBS.get();
    }
    private void potential(LevelEvent.PotentialSpawns event) {
        if(spawning(event.getLevel())) StructureSpawns.potential(scheduler,event);
    }
    private void placement(MobSpawnEvent.SpawnPlacementCheck event) {
        if(spawning(event.getLevel())) StructureSpawns.placement(scheduler,event);
    }
    private void finalizeSpawn(FinalizeSpawnEvent event) {
        if(spawning(event.getLevel())) StructureSpawns.finalizeSpawn(scheduler,event);
    }
    private void started(ServerStartedEvent event) {
        try {
            scheduler=new GenerationScheduler(event.getServer().overworld());
        } catch(RuntimeException failure) {
            scheduler=null;
            CdsSavedData.LOG.error("CDS disabled. Check the overworld saved data before restarting.",failure);
        }
    }
    private void commands(RegisterCommandsEvent event) {
        CdsCommands.register(event.getDispatcher(),()->scheduler);
    }
    private void tick(ServerTickEvent.Post event) {
        if(scheduler!=null && scheduler.level==event.getServer().overworld()) scheduler.tick();
    }
    private void loaded(ChunkEvent.Load event) {
        // No level queries or loads inside this callback.
        if(event.getLevel() instanceof ServerLevel level && (level.dimension()==Level.OVERWORLD ||
           level.dimension()==Level.NETHER || level.dimension()==Level.END) &&
           level.getServer().isSameThread() && scheduler!=null && scheduler.level.getServer()==level.getServer() &&
           event.getChunk() instanceof LevelChunk chunk) scheduler.loaded(chunk,level==scheduler.level);
    }
    private void watched(ChunkWatchEvent.Watch event) {
        // Includes spawn chunks loaded before ServerStarted and prior ticket loads.
        if(scheduler!=null && scheduler.level==event.getLevel() && event.getLevel().getServer().isSameThread())
            scheduler.watched(Safety.point(event.getPos()));
    }
    private void stopping(ServerStoppingEvent event) {
        if(scheduler!=null && scheduler.level.getServer()==event.getServer()) shutdown();
    }
    private void unload(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level && scheduler!=null && scheduler.level==level) shutdown();
    }
    private void shutdown() {
        scheduler.stop();
        scheduler=null;
    }
}
