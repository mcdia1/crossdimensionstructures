package dev.crossdimensionstructures;

/** Shared by the current placement group for one server tick. */
final class Budget {
    int requests,scans,placements;
    Budget(Rules rules) {
        requests=rules.requests();
        scans=rules.requests();
        placements=rules.placements();
    }
}
