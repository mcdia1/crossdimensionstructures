package dev.crossdimensionstructures;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Exactly one source structure. The same generator must validate it again before writing. */
record MirrorTask(long id,SourceStart source) {
    MirrorTask {
        if(id<1 || source==null) throw new IllegalArgumentException("Missing source or task id");
    }

    CompoundTag save() {
        var t=new CompoundTag();
        t.putLong("id",id);
        t.putLong("seed",source.seed());
        t.putLong("start",source.start().key());
        t.putString("type",source.type().name());
        return t;
    }

    static MirrorTask load(CompoundTag t,int schema) {
        String key=schema==3?"anchor":"start";
        String type=schema==3?"forced":"type";
        if(!t.contains("seed",Tag.TAG_LONG) || !t.contains(key,Tag.TAG_LONG) || !t.contains(type,Tag.TAG_STRING)
                || schema==3 && !t.getBoolean("mirror"))
            throw new IllegalArgumentException("Invalid mirror record");
        return new MirrorTask(t.getLong("id"),new SourceStart(Point.from(t.getLong(key)),
            Kind.valueOf(t.getString(type)),t.getLong("seed")));
    }
}
