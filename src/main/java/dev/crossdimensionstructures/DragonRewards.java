package dev.crossdimensionstructures;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import static dev.crossdimensionstructures.Safety.require;

final class DragonRewards {
    private static final String ROUND="cds_origin_reward";
    static final int STARS=1, INGOTS=4;

    static void give(ServerLevel level,CdsSavedData data,BlockPos altar) {
        var state=data.island;
        require(state.stage==IslandState.Stage.KILLED,"no completed fight");
        if(!state.eggIssued) {
            var top=altar.above(4);
            require(level.getBlockState(top).is(Blocks.DRAGON_EGG) ||
                (available(level,top) && level.setBlockAndUpdate(top,Blocks.DRAGON_EGG.defaultBlockState())),
                "clear the top of the altar for the egg");
            state.eggIssued=true;
            data.setDirty();
        }
        if(state.rewardedKills==state.kills) return;
        BlockPos spot=null;
        // Search the entire ring for an already delivered chest before committing a retry.
        for(int r=4;r<=12;r++) for(int x=-r;x<=r;x++) for(int z=-r;z<=r;z++) {
            if(Math.max(Math.abs(x),Math.abs(z))!=r) continue;
            for(int dy=0;dy<=4;dy++) {
                var p=altar.offset(x,dy,z);
                if(level.getBlockEntity(p) instanceof ChestBlockEntity chest &&
                    chest.getPersistentData().getInt(ROUND)==state.kills) {
                    state.rewardedKills=state.kills;
                    data.setDirty();
                    return;
                }
                if(spot==null && canPlace(level,p,dy==0)) spot=p;
            }
        }
        require(spot!=null,"no space by the altar for the reward chest");
        if(level.isEmptyBlock(spot.below()))
            require(level.setBlockAndUpdate(spot.below(),Blocks.END_STONE.defaultBlockState()),"chest support blocked");
        Direction facing=Math.abs(spot.getX())>Math.abs(spot.getZ()) ?
            (spot.getX()>0?Direction.WEST:Direction.EAST):(spot.getZ()>0?Direction.NORTH:Direction.SOUTH);
        require(level.setBlockAndUpdate(spot,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,facing)),
            "reward chest blocked");
        if(!(level.getBlockEntity(spot) instanceof ChestBlockEntity chest))
            throw new IllegalStateException("missing reward chest");
        chest.setItem(12,new ItemStack(Items.NETHER_STAR,STARS));
        chest.setItem(14,new ItemStack(Items.NETHERITE_INGOT,INGOTS));
        chest.getPersistentData().putInt(ROUND,state.kills);
        chest.setChanged();
        state.rewardedKills=state.kills;
        data.setDirty();
    }
    private static boolean available(ServerLevel level,BlockPos p) {
        return level.isEmptyBlock(p) && !Safety.protectedBlock(level,p,level.getBlockState(p),false);
    }
    private static boolean canPlace(ServerLevel level,BlockPos p,boolean support) {
        if(!available(level,p) || !level.isEmptyBlock(p.above())) return false;
        for(Direction d:Direction.Plane.HORIZONTAL) if(level.getBlockState(p.relative(d)).is(Blocks.CHEST)) return false;
        var floor=level.getBlockState(p.below());
        return !floor.hasBlockEntity() && (floor.isFaceSturdy(level,p.below(),Direction.UP) ||
            support && available(level,p.below()));
    }
}
