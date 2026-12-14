package dev.crossdimensionstructures;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.structures.NetherFossilPieces;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalPiece;
import static dev.crossdimensionstructures.Safety.*;

/** One pass per intersecting chunk. Never re-enter a partially processed chunk. */
final class Placement implements InvocationHandler {
    private final ServerLevel level;
    private final Candidate plan;
    private final Layout layout;
    private final ChunkTickets tickets;
    private final WorldGenLevel view;
    private final StructureContainers containers;
    private final Deque<Point> todo=new ArrayDeque<>();
    private final Map<Point,Map<BlockPos,BlockState>> spread=new LinkedHashMap<>();
    private final Map<Point,Set<BlockPos>> shapes=new LinkedHashMap<>();
    private final Set<BlockPos> ownEntities=new HashSet<>();
    private final Map<Point,List<BlockPos>> witnesses=new LinkedHashMap<>();
    private final Set<UUID> uuids=new HashSet<>();
    private boolean decorated, buffering;
    private int sentries, wings;
    private int checkedChunks;
    private boolean confirmed;
    private Point current;
    private RandomSource random;
    private ImposterProtoChunk facade;
    int changes;

    Placement(ServerLevel level,Candidate plan,ChunkTickets tickets) {
        this.level=level;
        this.plan=plan;
        this.layout=plan.layout();
        this.tickets=tickets;
        containers=new StructureContainers(level,plan.site().source);
        view=(WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),new Class<?>[]{WorldGenLevel.class},this);
        for(var p:plan.site().bounds.chunks()) {
            BoundingBox slice=clip(p);
            if(layout.pieces().pieces().stream().anyMatch(piece->piece.getBoundingBox().intersects(slice))) todo.add(p);
        }
        require(!todo.isEmpty(),"empty placement");
    }

    private BoundingBox clip(Point p) {
        var cp=chunk(p);
        return new BoundingBox(cp.getMinBlockX(),level.getMinBuildHeight(),cp.getMinBlockZ(),
            cp.getMaxBlockX(),level.getMaxBuildHeight()-1,cp.getMaxBlockZ());
    }

    private void select(Point p) {
        current=p;
        facade=null;
        random=RandomSource.create(plan.site().source.seed() ^ Long.rotateLeft(p.key()*0x9e3779b97f4a7c15L,19));
        tickets.verified(p);
    }

    boolean advance(Budget budget) {
        require(level.getServer().isSameThread(),"off-thread placement");
        while (budget.placements>0) {
            if (!todo.isEmpty()) {
                budget.placements--;
                select(todo.removeFirst());
                Safety.inspect(tickets.verified(current));
                placeChunk();
                continue;
            }
            if(!decorated) {
                decorated=true;
                if(layout.pieces().pieces().getFirst() instanceof RuinedPortalPiece portal) {
                    // Use the original spread and drip algorithms, including their random draws.
                    // Record their exact output once, then apply it in bounded chunk slices.
                    buffering=true;
                    try {
                        random=RandomSource.create(plan.site().source.seed() ^ 0x706f7274616cL);
                        portal.spreadNetherrack(random,view);
                        portal.addNetherrackDripColumnsBelowPortal(random,view);
                    } finally { buffering=false; }
                }
            }
            if(!spread.isEmpty()) {
                budget.placements--;
                select(spread.keySet().iterator().next());
                for(var entry:spread.remove(current).entrySet()) view.setBlock(entry.getKey(),entry.getValue(),3);
                continue;
            }
            if(!shapes.isEmpty()) {
                budget.placements--;
                select(shapes.keySet().iterator().next());
                for(BlockPos p:shapes.remove(current)) {
                    BlockState old=level.getBlockState(p);
                    BlockState updated=Block.updateFromNeighbourShapes(old,level,p);
                    if(old!=updated) setBlock(p,updated,20,512);
                }
                continue;
            }
            require(changes>0 && (checkedChunks>0 || !witnesses.isEmpty()),"no material placed");
            while (!witnesses.isEmpty() && budget.scans>0) {
                budget.scans--;
                var key=witnesses.keySet().iterator().next();
                var lc=tickets.verified(key);
                if(witnesses.remove(key).stream().anyMatch(p->signature(lc.getBlockState(p)))) confirmed=true;
                checkedChunks++;
            }
            if(!witnesses.isEmpty()) return false;
            require(confirmed,"missing structure material");
            return true;
        }
        return false;
    }

    private void placeChunk() {
        var slice=clip(current);
        var cp=chunk(current);
        var generator=level.getChunkSource().getGenerator();
        for(var piece:layout.pieces().pieces())
            if(piece.getBoundingBox().intersects(slice)) containers.collect(piece,slice);
        for(var piece:layout.pieces().pieces()) {
            if(!piece.getBoundingBox().intersects(slice)) continue;
            if(piece instanceof NetherFossilPieces.NetherFossilPiece || piece instanceof RuinedPortalPiece) {
                // Their overrides expand the supplied clip. Neither has any DATA marker behavior.
                var template=(TemplateStructurePiece)piece;
                var settings=template.placeSettings().copy().setBoundingBox(slice);
                require(template.template().placeInWorld(view,template.templatePosition(),layout.reference(),settings,random,2),
                    "template rejected");
            } else {
                int oldSentries=sentries, oldWings=wings;
                piece.postProcess(view,level.structureManager(),generator,random,slice,cp,layout.reference());
                if(piece instanceof EndCityPieces.EndCityPiece city) {
                    checkMarkers(city,sentries-oldSentries,wings-oldWings);
                }
            }
        }
        layout.structure().afterPlace(view,level.structureManager(),generator,random,slice,cp,layout.pieces());
        containers.commit();
        tickets.verified(current).setUnsaved(true);
    }

    private void checkMarkers(EndCityPieces.EndCityPiece piece,int spawned,int frames) {
        // postProcess has set this piece's placeSettings bounding box to the current slice.
        for(var marker:piece.template().filterBlocks(piece.templatePosition(),piece.placeSettings(),Blocks.STRUCTURE_BLOCK)) {
            if(marker.nbt()==null || !"DATA".equals(marker.nbt().getString("mode"))) continue;
            var id=marker.nbt().getString("metadata");
            if(id.startsWith("Sentry")) spawned--;
            if(id.startsWith("Elytra")) frames--;
        }
        require(spawned==0 && frames==0 && wings<=1,"end city entity marker mismatch");
    }

    private boolean signature(BlockState s) {
        return switch(plan.site().source.type()) {
            case END_CITY -> s.is(Blocks.PURPUR_BLOCK) || s.is(Blocks.END_STONE_BRICKS);
            case FORTRESS -> s.is(Blocks.NETHER_BRICKS);
            case NETHER_FOSSIL -> s.is(Blocks.BONE_BLOCK);
            case BASTION_REMNANT -> s.is(Blocks.BLACKSTONE) || s.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
                    || s.is(Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS);
            case RUINED_PORTAL_NETHER -> s.is(Blocks.OBSIDIAN) || s.is(Blocks.CRYING_OBSIDIAN);
        };
    }

    private static Point at(BlockPos p) { return Point.block(p.getX(),p.getZ()); }

    private void inside(BlockPos p) {
        var a=plan.write();
        require(p.getX()>=a.x0() && p.getX()<=a.x1() && p.getZ()>=a.z0() && p.getZ()<=a.z1() &&
            p.getY()>=a.y0() && p.getY()<=a.y1(),"write beyond footprint");
    }

    private boolean setBlock(BlockPos pos,BlockState state,int flags,int recursion) {
        inside(pos);
        var location=at(pos);
        if(buffering) {
            require(state.is(Blocks.NETHERRACK)||state.is(Blocks.MAGMA_BLOCK),"unexpected portal decoration");
            spread.computeIfAbsent(location,k->new LinkedHashMap<>()).put(pos.immutable(),state);
            return true;
        }
        if(!current.equals(location)) {
            // StructureTemplate.updateShapeAtEdge may request an update across a chunk seam.
            require(Math.abs(current.x()-location.x())+Math.abs(current.z()-location.z())==1,"cross-chunk write");
            shapes.computeIfAbsent(location,k->new LinkedHashSet<>()).add(pos.immutable());
            return false;
        }
        // Suppress the template's temporary barrier and writes from overlapping
        // pieces. The matching block entity is published once after this slice.
        if(containers.intercept(pos,state)) return true;
        var before=level.getBlockState(pos);
        if(protectedBlock(level,pos,before,ownEntities.contains(pos))) return false;
        boolean changed=level.setBlock(pos,state,flags,recursion);
        if(changed) {
            changes++;
            if(state.hasBlockEntity()) ownEntities.add(pos.immutable());
            if(signature(state)) {
                var samples=witnesses.computeIfAbsent(location,k->new ArrayList<>());
                if(samples.size()<32) samples.add(pos.immutable());
            }
            var fluid=state.getFluidState();
            if(!fluid.isEmpty()) level.scheduleTick(pos,fluid.getType(),fluid.getType().getTickDelay(level));
        }
        return changed;
    }

    private boolean spawn(Entity entity) {
        inside(entity.blockPosition());
        tickets.verified(at(entity.blockPosition()));
        if(entity instanceof Shulker) {
            sentries++;
            entity.addTag("cds_end_city_sentry");
        }
        if(plan.site().source.type()==Kind.BASTION_REMNANT) StructureSpawns.adapt(entity);
        if(entity instanceof ItemFrame frame && frame.getItem().is(Items.ELYTRA)) wings++;
        require(uuids.add(entity.getUUID()) && level.addFreshEntity(entity),"entity insertion rejected");
        return true;
    }

    /** Constrain writes, translate WG heights and handle FULL-chunk postprocessing.
     * All other WorldGenLevel methods use the actual ServerLevel. */
    @Override public Object invoke(Object proxy,Method method,Object[] args) throws Throwable {
        switch(method.getName()) {
            case "getRandom": return random;
            case "setBlock":
                return setBlock((BlockPos)args[0],(BlockState)args[1],(Integer)args[2],args.length>3?(Integer)args[3]:512);
            case "addFreshEntity": return spawn((Entity)args[0]);
            case "addFreshEntityWithPassengers":
                ((Entity)args[0]).getSelfAndPassengers().forEach(this::spawn);
                return null;
            case "getHeight":
                if(args!=null && args.length==3) {
                    if(args[0]==Heightmap.Types.WORLD_SURFACE_WG) args[0]=Heightmap.Types.WORLD_SURFACE;
                    if(args[0]==Heightmap.Types.OCEAN_FLOOR_WG) args[0]=Heightmap.Types.OCEAN_FLOOR;
                }
                break;
            case "getBlockEntity":
                // Templates clear containers before replacing a block. Hide unrelated inventory.
                if(args.length==1 && args[0] instanceof BlockPos p) {
                    if(containers.has(p)) return containers.entity(p);
                    if(!ownEntities.contains(p)) return null;
                }
                break;
            case "getBlockState":
                var visible=containers.visible((BlockPos)args[0]);
                if(visible!=null) return visible;
                if(buffering) {
                    BlockPos pos=(BlockPos)args[0];
                    var staged=spread.getOrDefault(at(pos),Map.of()).get(pos);
                    if(staged!=null) return staged;
                }
                break;
            case "getChunk":
                if(args.length==1 && args[0] instanceof BlockPos p && plan.site().source.type()==Kind.FORTRESS) {
                    require(at(p).equals(current),"fortress postprocessing outside slice");
                    if(facade==null) facade=new ImposterProtoChunk(tickets.verified(current),false) {
                        @Override public void markPosForPostprocessing(BlockPos block) {
                            shapes.computeIfAbsent(at(block),k->new LinkedHashSet<>()).add(block.immutable());
                        }
                    };
                    return facade;
                }
                break;
        }
        try { return method.invoke(level,args); }
        catch(InvocationTargetException e) { throw e.getCause(); }
    }
}
