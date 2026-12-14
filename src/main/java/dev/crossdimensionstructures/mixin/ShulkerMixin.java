package dev.crossdimensionstructures.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.crossdimensionstructures.CrossDimensionStructures;
import net.minecraft.world.entity.monster.Shulker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=Shulker.class,remap=false)
abstract class ShulkerMixin {
    @WrapOperation(method="hitByShulkerBullet",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/entity/monster/Shulker;teleportSomewhere()Z"))
    private boolean cds$noNewShulker(Shulker self,Operation<Boolean> teleport) {
        // Check the old position first. Preserve the normal teleport, skip its child branch.
        boolean sentry=CrossDimensionStructures.citySentry(self);
        return teleport.call(self) && !sentry;
    }
}
