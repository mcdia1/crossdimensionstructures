package dev.crossdimensionstructures.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value=TheEndGatewayBlockEntity.class,remap=false)
public interface GatewayAccess {
    @Invoker("findOrCreateValidTeleportPos")
    static BlockPos cds$landing(ServerLevel end,BlockPos direction) { throw new AssertionError(); }
}
