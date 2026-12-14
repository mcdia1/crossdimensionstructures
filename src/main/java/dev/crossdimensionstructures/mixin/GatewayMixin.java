package dev.crossdimensionstructures.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=EndGatewayBlock.class,remap=false)
abstract class GatewayMixin {
    @Inject(method="getPortalDestination",at=@At("HEAD"),cancellable=true)
    private void cds$outer(ServerLevel source,Entity entity,BlockPos pos,
                           CallbackInfoReturnable<DimensionTransition> result) {
        if(source.dimension()!=Level.OVERWORLD ||
            !(source.getBlockEntity(pos) instanceof TheEndGatewayBlockEntity gate)) return;
        var tag=gate.getPersistentData();
        if(!tag.getBoolean("cds_origin_gateway")) return;
        var end=source.getServer().getLevel(Level.END);
        if(end==null) { result.setReturnValue(null); return; }
        // Use the actual End's vanilla outer-island search. No paired gateway is
        // created in the End, so no return link can point to a wrong dimension.
        BlockPos landing=tag.contains("cds_landing",4)?BlockPos.of(tag.getLong("cds_landing")):null;
        if(landing==null || !end.getBlockState(landing.below()).isCollisionShapeFullBlock(end,landing.below()) ||
                !end.isEmptyBlock(landing) || !end.isEmptyBlock(landing.above())) {
            landing=GatewayAccess.cds$landing(end,pos).above();
            tag.putLong("cds_landing",landing.asLong());
            gate.setChanged();
        }
        if(!end.getWorldBorder().isWithinBounds(landing)) { result.setReturnValue(null); return; }
        Vec3 movement=entity instanceof ThrownEnderpearl?new Vec3(0,-1,0):Vec3.ZERO;
        result.setReturnValue(new DimensionTransition(end,landing.getBottomCenter(),movement,
            entity.getYRot(),entity.getXRot(),DimensionTransition.PLACE_PORTAL_TICKET));
    }
}
