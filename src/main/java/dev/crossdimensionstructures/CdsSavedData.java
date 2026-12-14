package dev.crossdimensionstructures;

import com.mojang.logging.LogUtils;
import java.util.concurrent.CompletableFuture;
import net.neoforged.neoforge.common.IOUtilities;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

final class CdsSavedData extends SavedData {
    static final Logger LOG=LogUtils.getLogger();
    static final String NAME="crossdimensionstructures";
    final LongLinkedOpenHashSet probes=new LongLinkedOpenHashSet();
    final Deque<MirrorTask> copies=new ArrayDeque<>();
    record Source(Point chunk,Kind kind) {}
    private final Set<Source> pending=new HashSet<>();
    IslandState island=new IslandState();
    final Map<UUID,EnumSet<Kind>> earned=new HashMap<>();
    final Set<Site> sites=new LinkedHashSet<>();
    final Deque<Site> rejected=new ArrayDeque<>();
    final Deque<String> history=new ArrayDeque<>();
    private final Map<Long,Set<Site>> grid=new HashMap<>();
    long nextId=1;
    boolean paused;
    String lastFailure="";

    static Path file(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("data").resolve(NAME+".dat");
    }

    private static final Factory<CdsSavedData> FACTORY=new Factory<>(CdsSavedData::new,CdsSavedData::load,null);
    static CdsSavedData existing(ServerLevel level) {
        return level.getDataStorage().get(FACTORY,NAME);
    }
    static CdsSavedData open(ServerLevel level) {
        var storage = level.getDataStorage();
        CdsSavedData data=existing(level);
        if (data==null) {
            // DimensionDataStorage can catch a decoder exception and return null.
            if (!Files.notExists(file(level))) throw new IllegalStateException("Cannot read "+file(level));
            data=new CdsSavedData();
            storage.set(NAME,data);
        }
        return data;
    }

    static long bucket(int x,int z) { return new Point(x>>4,z>>4).key(); }
    private Set<Long> buckets(Site site) {
        Set<Long> keys=new HashSet<>();
        keys.add(bucket(site.source.start().x(),site.source.start().z()));
        for (Point p:site.reserved.chunks()) keys.add(bucket(p.x(),p.z()));
        return keys;
    }
    void reserve(Site s) {
        sites.add(s);
        for(long key:buckets(s)) grid.computeIfAbsent(key,k->new HashSet<>()).add(s);
        setDirty();
    }
    void discard(Site s) {
        sites.remove(s);
        for(long key:buckets(s)) {
            Set<Site> set=grid.get(key);
            if (set!=null && set.remove(s) && set.isEmpty()) grid.remove(key);
        }
        rejected.addLast(s);
        if (rejected.size()>128) rejected.removeFirst();
        setDirty();
    }
    boolean known(SourceStart source) {
        return nearby(source.start()).stream().anyMatch(s->s.mirrored &&
            s.source.type()==source.type() && s.source.start().equals(source.start()));
    }

    boolean copy(SourceStart source) {
        if(known(source) || !pending.add(new Source(source.start(),source.type()))) return false;
        copies.addLast(new MirrorTask(nextId++,source));
        setDirty();
        return true;
    }

    void finish(MirrorTask task) {
        if(!task.equals(copies.getFirst())) throw new IllegalStateException("Unexpected mirror queue head");
        copies.removeFirst();
        pending.remove(new Source(task.source().start(),task.source().type()));
        setDirty();
    }

    void cancelPending() {
        pending.clear();
        copies.clear();
        probes.clear();
        setDirty();
    }

    boolean alreadyEarned(UUID player,Kind kind) {
        var kinds=earned.get(player);
        return kinds!=null && kinds.contains(kind);
    }
    void remember(UUID player,Kind kind) {
        if(earned.computeIfAbsent(player,k->EnumSet.noneOf(Kind.class)).add(kind)) setDirty();
    }
    Set<Site> nearby(Point p) {
        return grid.getOrDefault(bucket(p.x(),p.z()),Set.of());
    }
    @Override public CompoundTag save(CompoundTag t,HolderLookup.Provider registries) {
        t.putInt("schemaVersion",5);
        t.put("island",island.save());
        t.putLongArray("probes",probes.toLongArray());
        t.putLong("nextId",nextId);
        t.putBoolean("paused",paused);
        t.putString("lastFailure",lastFailure);
        CompoundTag players=new CompoundTag();
        earned.forEach((id,kinds)->players.putIntArray(id.toString(),kinds.stream().mapToInt(Enum::ordinal).toArray()));
        t.put("earned",players);
        ListTag batches=new ListTag(), entries=new ListTag(), recent=new ListTag(), results=new ListTag();
        copies.forEach(b->batches.add(b.save()));
        sites.forEach(s->entries.add(s.save()));
        rejected.forEach(s->recent.add(s.save()));
        history.forEach(s->results.add(StringTag.valueOf(s)));
        t.put("queue",batches);
        t.put("sites",entries);
        t.put("rejected",recent);
        t.put("history",results);
        return t;
    }

    static CdsSavedData load(CompoundTag t,HolderLookup.Provider registries) {
        int version=t.getInt("schemaVersion");
        if((version<1 || version>5) || t.getLong("nextId")<1 ||
            version==1 && !t.contains("anchors",Tag.TAG_COMPOUND) ||
            version>=2 && !t.contains("earned",Tag.TAG_COMPOUND))
            throw new IllegalStateException("Unknown or corrupt CDS data");
        CdsSavedData data=new CdsSavedData();
        data.nextId=t.getLong("nextId");
        data.paused=t.getBoolean("paused");
        data.lastFailure=t.getString("lastFailure");
        if(version<5) data.setDirty();
        if(version>=3) {
            if(!t.contains("island",Tag.TAG_COMPOUND)) throw new IllegalArgumentException("Missing island state");
            if(version>=5 && !t.getCompound("island").contains("kills",3)) throw new IllegalArgumentException("Missing kill count");
            data.island=IslandState.load(t.getCompound("island"));
            if(!t.contains("probes",Tag.TAG_LONG_ARRAY)) throw new IllegalArgumentException("Missing scan queue");
            for(long key:t.getLongArray("probes")) {
                if(!Point.from(key).inWorld()) throw new IllegalArgumentException("Invalid source coordinates");
                data.probes.add(key);
            }
        }
        if(version==1) {
            var old=t.getCompound("anchors");
            for(String id:old.getAllKeys()) {
                UUID.fromString(id);
                if(!old.contains(id,Tag.TAG_LONG)) throw new IllegalArgumentException("Invalid anchor "+id);

            }
            data.setDirty();
        } else {
            var players=t.getCompound("earned");
            for(String id:players.getAllKeys()) {
                if(!players.contains(id,Tag.TAG_INT_ARRAY)) throw new IllegalArgumentException("Invalid advancement flags");
                for(int k:players.getIntArray(id)) data.remember(UUID.fromString(id),Kind.values()[k]);
            }
        }
        for(String key:List.of("queue","sites","rejected","history")) {
            if(!(t.get(key) instanceof ListTag list) ||
                (!list.isEmpty() && list.getElementType()!=(key.equals("history")?Tag.TAG_STRING:Tag.TAG_COMPOUND)))
                throw new IllegalArgumentException("Invalid CDS list "+key);
        }

        for(Tag s:t.getList("rejected",Tag.TAG_COMPOUND)) data.rejected.add(Site.load((CompoundTag)s));
        for(Tag h:t.getList("history",Tag.TAG_STRING)) data.history.add(h.getAsString());
        for(Tag e:t.getList("sites",Tag.TAG_COMPOUND)) {
            Site s=Site.load((CompoundTag)e);

            switch(s.state) {
                case PLACING -> {
                    s.state=Site.State.PARTIAL;
                    s.reason=data.lastFailure="Interrupted placement of "+s.source.type();
                    LOG.error("CDS {}",s.reason);
                    data.reserve(s);
                }
                case PLANNED,VALIDATED -> {
                    s.state=Site.State.CANCELLED;
                    s.reason="Interrupted before placement";
                    data.discard(s);
                }
                case COMPLETE,PARTIAL -> data.reserve(s);
                default -> throw new IllegalArgumentException("Unexpected site status "+s.state);
            }
        }
        // Read sites first. A checkpoint may still include the task for a PARTIAL or COMPLETE site.
        Set<Long> ids=new HashSet<>();
        int obsolete=0;
        for(Tag tag:t.getList("queue",Tag.TAG_COMPOUND)) {
            var record=(CompoundTag)tag;
            if(version<3 || version==3 && !record.getBoolean("mirror")) {
                obsolete++;
                continue;
            }
            var task=MirrorTask.load(record,version);
            var source=task.source();
            if(task.id()>=data.nextId || !ids.add(task.id())) throw new IllegalArgumentException("Invalid CDS task id");
            if(data.known(source)) {
                data.setDirty();
                continue;
            }
            if(!data.pending.add(new Source(source.start(),source.type())))
                throw new IllegalArgumentException("Duplicate source start");
            data.copies.addLast(task);
        }
        if(obsolete>0) LOG.info("CDS Seed Only cancelled {} old random batches",obsolete);
        return data;
    }

    // A checked write before the first world mutation. Never resume a PLACING record.
    CompletableFuture<Void> checkpoint(ServerLevel level) {
        Path path=file(level);
        CompoundTag root=new CompoundTag();
        root.put("data",save(new CompoundTag(),level.registryAccess()));
        NbtUtils.addCurrentDataVersion(root);
        CompletableFuture<Void> written=new CompletableFuture<>();
        // Same FIFO as NeoForge SavedData saves. No old async save can overwrite this checkpoint.
        IOUtilities.withIOWorker(()->{
            try {
                Files.createDirectories(path.getParent());
                IOUtilities.writeNbtCompressed(root,path);
                written.complete(null);
            } catch(Exception failure) {
                written.completeExceptionally(failure);
            }
        });
        return written;
    }
}
