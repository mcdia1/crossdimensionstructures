package dev.crossdimensionstructures;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.EnumSet;

/** Only the three location criteria present in vanilla 1.21.1. */
final class Discovery {
    record Trigger(String id,String criterion) {}
    static Trigger trigger(Kind type) {
        return switch(type) {
            case FORTRESS -> new Trigger("nether/find_fortress","fortress");
            case BASTION_REMNANT -> new Trigger("nether/find_bastion","bastion");
            case END_CITY -> new Trigger("end/find_end_city","in_city");
            case NETHER_FOSSIL,RUINED_PORTAL_NETHER -> null;
        };
    }

    private final EnumSet<Kind> warned=EnumSet.noneOf(Kind.class);

    void check(ServerLevel level,CdsSavedData data,ServerPlayer player) {
        var pos=player.blockPosition();
        var id=player.getUUID();
        for(Site site:data.nearby(Safety.point(player.chunkPosition()))) {
            Kind type=site.source.type();
            if(site.state!=Site.State.COMPLETE || data.alreadyEarned(id,type) ||
                !site.bounds.contains(pos.getX(),pos.getY(),pos.getZ())) continue;
            Trigger rule=trigger(type);
            if(rule==null) continue;
            if(!site.contains(pos.getX(),pos.getY(),pos.getZ())) continue;
            var holder=level.getServer().getAdvancements().get(ResourceLocation.withDefaultNamespace(rule.id()));
            if(holder==null || !holder.value().criteria().keySet().equals(java.util.Set.of(rule.criterion()))) {
                if(warned.add(type)) CdsSavedData.LOG.warn("CDS missing or modified advancement {}",rule.id());
                continue;
            }
            var book=player.getAdvancements();
            if(book.getOrStartProgress(holder).isDone() || book.award(holder,rule.criterion()))
                data.remember(id,type);
        }
    }
}
