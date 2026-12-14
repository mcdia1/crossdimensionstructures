package dev.crossdimensionstructures;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Persist the four individual entities. Replacing a destroyed crystal starts a new ritual. */
final class IslandState {
    enum Stage { OFF, TERRAIN, SPIKES, PODIUM, FIGHT, KILLED, OPEN, CHARGING, RESTORING, SUMMONING }
    Stage stage=Stage.OFF;
    int y, cursor, ticks, kills, rewardedKills;
    boolean eggIssued;
    List<UUID> ritual=List.of();

    static int height(int surface,int min,int max) {
        return Math.clamp(Math.max(60,surface+32),min+48,max-96);
    }
    void begin(int y) {
        if(stage!=Stage.OFF) throw new IllegalStateException("Island already started");
        this.y=y;
        step(Stage.TERRAIN);
    }
    boolean respawning() {
        return stage==Stage.CHARGING || stage==Stage.RESTORING || stage==Stage.SUMMONING;
    }
    void startRitual(List<UUID> ids) {
        if(stage!=Stage.OPEN || ids.size()!=4 || new HashSet<>(ids).size()!=4)
            throw new IllegalStateException("Four distinct crystals required");
        ritual=List.copyOf(ids);
        transition(Stage.CHARGING);
    }
    void abortRitual() {
        if(!respawning()) throw new IllegalStateException("No ritual");
        transition(Stage.OPEN);
    }
    private void transition(Stage next) {
        stage=next;
        cursor=ticks=0;
        if(!respawning()) ritual=List.of();
    }
    void step(Stage next) {
        Stage expected=switch(stage) {
            case OFF -> Stage.TERRAIN;
            case TERRAIN -> Stage.SPIKES;
            case SPIKES -> Stage.PODIUM;
            case PODIUM, SUMMONING -> Stage.FIGHT;
            case FIGHT -> Stage.KILLED;
            case KILLED -> Stage.OPEN;
            case OPEN -> null;
            case CHARGING -> Stage.RESTORING;
            case RESTORING -> Stage.SUMMONING;
        };
        if(next==null || next!=expected || next==Stage.OPEN && (rewardedKills!=kills || !eggIssued))
            throw new IllegalStateException("Invalid island transition");
        if(next==Stage.KILLED) kills=Math.incrementExact(kills);
        transition(next);
    }
    CompoundTag save() {
        var t=new CompoundTag();
        t.putString("stage",stage.name());
        t.putInt("y",y);
        t.putInt("cursor",cursor);
        t.putInt("ticks",ticks);
        t.putInt("kills",kills);
        t.putInt("rewarded",rewardedKills);
        t.putBoolean("eggIssued",eggIssued);
        for(int i=0;i<ritual.size();i++) t.putUUID("crystal"+i,ritual.get(i));
        return t;
    }
    static IslandState load(CompoundTag tag) {
        var state=new IslandState();
        state.stage=Stage.valueOf(tag.getString("stage"));
        state.y=tag.getInt("y");
        state.cursor=tag.getInt("cursor");
        state.ticks=tag.getInt("ticks");
        if(tag.contains("kills")) {
            if(!tag.contains("kills",3) || !tag.contains("rewarded",3) || !tag.contains("eggIssued",1))
                throw new IllegalArgumentException("Incomplete reward flags");
            state.kills=tag.getInt("kills");
            state.rewardedKills=tag.getInt("rewarded");
            state.eggIssued=tag.getBoolean("eggIssued");
        } else if(state.stage==Stage.OPEN || state.stage==Stage.KILLED) {
            // Earlier versions never granted an egg. Grant it on the next completed win.
            state.kills=1;
            if(state.stage==Stage.OPEN) state.rewardedKills=1;
        }
        if(state.respawning()) {
            List<UUID> crystals=new ArrayList<>();
            for(int i=0;i<4;i++) crystals.add(tag.getUUID("crystal"+i));
            if(new HashSet<>(crystals).size()!=4) throw new IllegalArgumentException("Duplicate crystal");
            state.ritual=List.copyOf(crystals);
        }
        int maximum=switch(state.stage) {
            case TERRAIN -> 192*192-1;
            case SPIKES, RESTORING -> 10*1024-1;
            default -> 0;
        };
        if(!tag.contains("y",3) || !tag.contains("cursor",3) || state.cursor<0 || state.cursor>maximum ||
            state.ticks<0 || state.kills<0 || state.rewardedKills<0 || state.rewardedKills>state.kills ||
            state.kills-state.rewardedKills>(state.stage==Stage.KILLED?1:0) ||
            (state.respawning() || state.stage==Stage.OPEN || state.stage==Stage.KILLED) && state.kills<1)
            throw new IllegalArgumentException("Invalid island state");
        return state;
    }
}
