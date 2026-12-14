package dev.crossdimensionstructures;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent.SpawnPlacementCheck;
import net.neoforged.neoforge.event.level.LevelEvent.PotentialSpawns;

/** Provide candidates to NaturalSpawner. Pack attempts, distance, caps, collision and
 * despawning stay with the normal server spawning pass. Never create mobs on a timer. */
final class StructureSpawns {
    // Bastions have no spawn_overrides. Reuse the template inhabitants in a local
    // natural spawn list. Keep objects stable for NaturalSpawner.canSpawnMobAt.
    private static final class Bastion {
        static final List<SpawnerData> MOBS=List.of(
            new SpawnerData(EntityType.PIGLIN,9,1,3),
            new SpawnerData(EntityType.HOGLIN,2,1,2),
            new SpawnerData(EntityType.PIGLIN_BRUTE,1,1,1),
            new SpawnerData(EntityType.MAGMA_CUBE,2,1,2));
    }

    static Site site(CdsSavedData data,int x,int y,int z,boolean netherBrickFloor) {
        Site result=null;
        for(var s:data.nearby(Point.block(x,z))) {
            if(s.state!=Site.State.COMPLETE || !s.bounds.contains(x,y,z)) continue;
            boolean piece=s.contains(x,y,z);
            if(s.source.type()==Kind.END_CITY && piece) return null;
            if(!piece && !(s.source.type()==Kind.FORTRESS && netherBrickFloor)) continue;
            if(result==null || s.source.type().ordinal()<result.source.type().ordinal()) result=s;
        }
        return result;
    }

    private static Site site(GenerationScheduler scheduler,BlockPos pos) {
        if(scheduler.data.nearby(Point.block(pos.getX(),pos.getZ())).isEmpty()) return null;
        return site(scheduler.data,pos.getX(),pos.getY(),pos.getZ(),
            scheduler.level.getBlockState(pos.below()).is(Blocks.NETHER_BRICKS));
    }

    static void potential(GenerationScheduler scheduler,PotentialSpawns event) {
        if(event.getMobCategory()!=MobCategory.MONSTER) return;
        Site site=site(scheduler,event.getPos());
        if(site==null) return;
        List<SpawnerData> mobs;
        switch(site.source.type()) {
            case FORTRESS -> {
                var structure=scheduler.level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                    .getOrThrow(BuiltinStructures.FORTRESS);
                var override=structure.spawnOverrides().get(MobCategory.MONSTER);
                if(override==null) return;
                mobs=override.spawns().unwrap();
            }
            case BASTION_REMNANT -> mobs=Bastion.MOBS;
            case NETHER_FOSSIL,RUINED_PORTAL_NETHER -> {
                // No dedicated overrides. Use the source Nether biome at the corresponding height.
                var nether=scheduler.level.getServer().getLevel(Level.NETHER);
                if(nether==null) return;
                var source=nether.getChunkSource();
                var p=event.getPos();
                var biome=source.getGenerator().getBiomeSource().getNoiseBiome(
                    QuartPos.fromBlock(p.getX()),QuartPos.fromBlock(p.getY()-site.y+site.sourceY),
                    QuartPos.fromBlock(p.getZ()),source.randomState().sampler());
                mobs=biome.value().getMobSettings().getMobs(MobCategory.MONSTER).unwrap();
            }
            default -> { return; }
        }
        for(var existing:List.copyOf(event.getSpawnerDataList())) event.removeSpawnerData(existing);
        for(var candidate:mobs) if(candidate.type!=EntityType.SHULKER) event.addSpawnerData(candidate);
    }

    static void placement(GenerationScheduler scheduler,SpawnPlacementCheck event) {
        if(event.getSpawnType()!=MobSpawnType.NATURAL || event.getResult()!=SpawnPlacementCheck.Result.DEFAULT) return;
        var type=event.getEntityType();
        if(type!=EntityType.PIGLIN_BRUTE && type!=EntityType.WITHER_SKELETON && type!=EntityType.SKELETON) return;
        BlockPos pos=event.getPos();
        Site s=site(scheduler,pos);
        if(s==null) return;
        ServerLevel world=scheduler.level;
        if(type==EntityType.PIGLIN_BRUTE) {
            if(s.source.type()==Kind.BASTION_REMNANT && !SpawnPlacementTypes.ON_GROUND.isSpawnPositionOk(world,pos,type))
                event.setResult(SpawnPlacementCheck.Result.FAIL);
            return;
        }
        // The Nether has no sky light and uses its dimension's block-light threshold.
        var nether=world.getServer().getLevel(Level.NETHER);
        if(nether==null || world.getDifficulty()==Difficulty.PEACEFUL) return;
        var dim=nether.dimensionType();
        int light=world.getBrightness(LightLayer.BLOCK,pos);
        boolean valid=light<=dim.monsterSpawnBlockLightLimit() &&
            light<=dim.monsterSpawnLightTest().sample(event.getRandom()) &&
            SpawnPlacementTypes.ON_GROUND.isSpawnPositionOk(world,pos,type);
        event.setResult(valid?SpawnPlacementCheck.Result.SUCCEED:SpawnPlacementCheck.Result.FAIL);
    }

    static void finalizeSpawn(GenerationScheduler scheduler,FinalizeSpawnEvent event) {
        if(event.getSpawnType()!=MobSpawnType.NATURAL) return;
        var mob=event.getEntity();
        if((mob instanceof AbstractPiglin || mob instanceof Hoglin) && site(scheduler,mob.blockPosition())!=null)
            adapt(mob);
    }

    static void adapt(Entity entity) {
        if(entity instanceof AbstractPiglin piglin) piglin.setImmuneToZombification(true);
        if(entity instanceof Hoglin hoglin) hoglin.setImmuneToZombification(true);
    }
}
