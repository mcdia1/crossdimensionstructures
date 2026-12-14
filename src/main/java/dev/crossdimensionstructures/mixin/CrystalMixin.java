package dev.crossdimensionstructures.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.crossdimensionstructures.IslandFight;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=EndCrystal.class,remap=false)
abstract class CrystalMixin {
    @ModifyExpressionValue(method={"tick","onDestroyedBy"},require=2,at=@At(value="INVOKE",
        target="Lnet/minecraft/server/level/ServerLevel;getDragonFight()Lnet/minecraft/world/level/dimension/end/EndDragonFight;"))
    private EndDragonFight cds$originFight(EndDragonFight original) {
        return IslandFight.forCrystal((EndCrystal)(Object)this,original);
    }
}
