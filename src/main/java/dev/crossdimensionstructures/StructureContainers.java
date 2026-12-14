package dev.crossdimensionstructures;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootTable;
import static dev.crossdimensionstructures.Safety.require;

/** Owns only new containers for the current chunk slice. Vanilla template and DATA
 * marker calls write to detached block entities until all overlapping pieces finish. */
final class StructureContainers {
    private static final List<Block> BLOCKS=List.of(Blocks.CHEST,Blocks.ENDER_CHEST,Blocks.BREWING_STAND);
    private final Map<BlockPos,Entry> pending=new LinkedHashMap<>();
    private final Set<BlockPos> placed=new HashSet<>();
    private final ServerLevel level;
    private final SourceStart source;
    private record Entry(BlockState state,CompoundTag template,BlockEntity staging) {}

    StructureContainers(ServerLevel level,SourceStart source) {
        this.level=level;
        this.source=source;
    }

    void collect(StructurePiece piece,BoundingBox slice) {
        if(piece instanceof TemplateStructurePiece t)
            collect(t.template(),t.templatePosition(),t.placeSettings(),slice);
        else if(piece instanceof PoolElementStructurePiece p && p.getElement() instanceof SinglePoolElement single)
            collect(single.getTemplate(level.getStructureManager()),p.getPosition(),
                new StructurePlaceSettings().setRotation(p.getRotation()),slice);
    }

    private void collect(StructureTemplate template,BlockPos origin,StructurePlaceSettings transform,BoundingBox slice) {
        var local=new StructurePlaceSettings();
        for(Block target:BLOCKS) for(var block:template.filterBlocks(BlockPos.ZERO,local,target,false)) {
            BlockPos pos=StructureTemplate.calculateRelativePosition(transform,block.pos()).offset(origin);
            if(!slice.isInside(pos)) continue;
            var state=block.state().mirror(transform.getMirror()).rotate(level,pos,transform.getRotation());
            reserve(pos,state,block.nbt());
        }
    }

    private void reserve(BlockPos pos,BlockState state,CompoundTag nbt) {
        if(pending.containsKey(pos) || Safety.protectedBlock(level,pos,level.getBlockState(pos),false)) return;
        var key=pos.immutable();
        var entity=Objects.requireNonNull(((EntityBlock)state.getBlock()).newBlockEntity(key,state));
        pending.put(key,new Entry(state,nbt==null?new CompoundTag():nbt.copy(),entity));
    }

    BlockState visible(BlockPos pos) { return placed.contains(pos)?pending.get(pos).state():null; }
    boolean has(BlockPos pos) { return pending.containsKey(pos); }
    BlockEntity entity(BlockPos pos) { return pending.get(pos).staging(); }

    /** Fortress chests are procedural and have no template block to collect. */
    boolean intercept(BlockPos pos,BlockState state) {
        if(BLOCKS.contains(state.getBlock())) {
            reserve(pos,state,null);
            if(has(pos)) placed.add(pos.immutable());
        }
        return pending.containsKey(pos);
    }

    private ResourceKey<LootTable> loot(CompoundTag nbt) {
        if(nbt.contains("LootTable",8))
            return ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(nbt.getString("LootTable")));
        return switch(source.type()) {
            case END_CITY -> BuiltInLootTables.END_CITY_TREASURE;
            case FORTRESS -> BuiltInLootTables.NETHER_BRIDGE;
            case RUINED_PORTAL_NETHER -> BuiltInLootTables.RUINED_PORTAL;
            case BASTION_REMNANT -> BuiltInLootTables.BASTION_OTHER;
            default -> throw new IllegalStateException("Unexpected loot container");
        };
    }

    void commit() {
        for(var entry:pending.entrySet()) {
            BlockPos pos=entry.getKey();
            Entry item=entry.getValue();
            BlockState before=level.getBlockState(pos), target=item.state();
            if(Safety.protectedBlock(level,pos,before,false)) continue;
            require(level.setBlock(pos,target,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE),"container placement failed");
            var actual=level.getBlockEntity(pos);
            if(actual==null) {
                actual=Objects.requireNonNull(((EntityBlock)target.getBlock()).newBlockEntity(pos,target));
                level.setBlockEntity(actual);
            }
            require(actual.getType()==item.staging().getType() && level.getBlockEntity(pos)==actual,"invalid block entity");
            CompoundTag contents=item.staging().saveWithoutMetadata(level.registryAccess());
            if(actual instanceof BrewingStandBlockEntity stand) {
                // The ship uses component-based strong healing potions in slots 0 and 2.
                var template=item.template();
                stand.loadWithComponents(template.contains("Items",9)?template:contents,level.registryAccess());
                if(template.getList("Items",10).size()==2)
                    require(stand.getItem(0).is(Items.POTION) && stand.getItem(2).is(Items.POTION),"missing ship potions");
            } else if(actual instanceof RandomizableContainer chest) {
                actual.loadWithComponents(contents,level.registryAccess());
                var table=chest.getLootTable();
                if(table==null) table=loot(item.template());
                long seed=chest.getLootTableSeed();
                chest.setLootTable(table,seed==0?source.seed()^pos.asLong():seed);
                require(chest.getLootTable()!=null,"unbound loot chest");
            } else {
                require(actual instanceof EnderChestBlockEntity,"unexpected container type");
                // Ender chest contents are per-player, never world loot.
            }
            actual.setChanged();
            level.sendBlockUpdated(pos,before,target,Block.UPDATE_CLIENTS);
        }
        placed.clear();
        pending.clear();
    }
}
