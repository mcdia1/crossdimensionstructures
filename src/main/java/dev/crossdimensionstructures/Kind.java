package dev.crossdimensionstructures;

import java.util.Locale;

/** Preserve declaration order for the saved vanilla discovery bitsets. */
public enum Kind {
    FORTRESS, BASTION_REMNANT, NETHER_FOSSIL, RUINED_PORTAL_NETHER, END_CITY;

    public String id() { return name().toLowerCase(Locale.ROOT); }

    static Kind fromSource(String dimension,String registryId) {
        for(Kind k:values()) {
            String origin=k==END_CITY?"minecraft:the_end":"minecraft:the_nether";
            if(origin.equals(dimension) && ("minecraft:"+k.id()).equals(registryId)) return k;
        }
        return null;
    }
}
