package dev.crossdimensionstructures.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.crossdimensionstructures.LayoutScope;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressPieces;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressPieces.PieceWeight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=NetherFortressPieces.StartPiece.class,remap=false)
abstract class FortressMixin {
    private static final String CLASS="Lnet/minecraft/world/level/levelgen/structure/structures/NetherFortressPieces";
    @ModifyExpressionValue(method="<init>(Lnet/minecraft/util/RandomSource;II)V",require=2,at={
        @At(value="FIELD",target=CLASS+";BRIDGE_PIECE_WEIGHTS:["+CLASS+"$PieceWeight;"),
        @At(value="FIELD",target=CLASS+";CASTLE_PIECE_WEIGHTS:["+CLASS+"$PieceWeight;")})
    private PieceWeight[] cds$isolate(PieceWeight[] weights) {
        if (LayoutScope.current()==null) return weights;
        PieceWeight[] copy=new PieceWeight[weights.length];
        for (int i=0;i<copy.length;i++) {
            PieceWeight w=weights[i];
            copy[i]=new PieceWeight(w.pieceClass,w.weight,w.maxPlaceCount,w.allowInRow);
        }
        return copy;
    }
}
