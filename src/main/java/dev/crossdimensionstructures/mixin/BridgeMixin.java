package dev.crossdimensionstructures.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.crossdimensionstructures.LayoutScope;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Mixin(targets="net.minecraft.world.level.levelgen.structure.structures.EndCityPieces$3",remap=false)
abstract class BridgeMixin {
    private static final String FIELD="Lnet/minecraft/world/level/levelgen/structure/structures/EndCityPieces$3;shipCreated:Z";

    @WrapOperation(method="generate",at=@At(value="FIELD",target=FIELD,opcode=Opcodes.GETFIELD))
    private boolean cds$read(@Coerce Object generator,Operation<Boolean> original) {
        var layout=LayoutScope.current();
        return layout==null ? original.call(generator) : layout.ship;
    }

    @WrapOperation(method={"init","generate"},at=@At(value="FIELD",target=FIELD,opcode=Opcodes.PUTFIELD),require=2)
    private void cds$write(@Coerce Object generator,boolean ship,Operation<Void> original) {
        var layout=LayoutScope.current();
        if (layout==null) original.call(generator,ship);
        else layout.ship=ship;
    }
}
