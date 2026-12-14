package dev.crossdimensionstructures;

import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.phys.AABB;

/** Bound to one specific dragon, never installed as the ServerLevel's End fight.
 * The vanilla dragon owns movement, damage, healing, death animation and XP. */
public final class IslandFight extends EndDragonFight {
    static final String CRYSTAL="cds_origin_crystal";
    private final ServerLevel world;
    private final CdsSavedData save;
    private final Set<ServerPlayer> audience=new HashSet<>();
    private int crystals;

    static UUID id(ServerLevel level,int index) {
        return UUID.nameUUIDFromBytes(("crossdimensionstructures:origin:"+level.getSeed()+":"+index)
            .getBytes(StandardCharsets.UTF_8));
    }

    IslandFight(ServerLevel level,CdsSavedData save,BlockPos altar) {
        super(level,level.getSeed(),new Data(false,false,save.island.kills>0,false,Optional.of(id(level,-1)),
            Optional.of(altar),Optional.of(List.of())),altar.below(64));
        this.world=level;
        this.save=save;
    }
    void bind(EnderDragon dragon) {
        dragon.setFightOrigin(new BlockPos(0,save.island.y-64,0));
        dragon.setDragonFight(this);
    }
    void players(Set<ServerPlayer> current) {
        for(var player:audience) if(!current.contains(player)) removePlayer(player);
        for(var player:current) if(!audience.contains(player)) addPlayer(player);
        audience.clear();
        audience.addAll(current);
    }
    void countCrystals() {
        crystals=world.getEntitiesOfClass(EndCrystal.class,
            new AABB(-55,save.island.y-5,-55,55,save.island.y+64,55),
            c->c.isAlive() && c.getTags().contains(CRYSTAL)).size();
    }
    @Override public int getCrystalsAlive() { return crystals; }
    @Override public void onCrystalDestroyed(EndCrystal crystal,DamageSource damage) {
        countCrystals();
        if(world.getEntity(getDragonUUID()) instanceof EnderDragon dragon)
            dragon.onCrystalDestroyed(crystal,crystal.blockPosition(),damage);
    }
    @Override public void setDragonKilled(EnderDragon dragon) {
        if(save.island.stage!=IslandState.Stage.FIGHT || !dragon.getUUID().equals(getDragonUUID())) return;
        players(Set.of());
        save.island.step(IslandState.Stage.KILLED);
        save.setDirty();
    }
    public static EndDragonFight forCrystal(EndCrystal crystal,EndDragonFight normal) {
        if(normal==null && crystal.level() instanceof ServerLevel world && world.dimension()==Level.OVERWORLD &&
            crystal.getTags().contains(CRYSTAL) && world.getEntity(id(world,-1)) instanceof EnderDragon dragon &&
            dragon.getDragonFight() instanceof IslandFight fight) return fight;
        return normal;
    }
}
