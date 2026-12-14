package dev.crossdimensionstructures;

/** Only throughput can be configured. These values do not affect structure eligibility. */
record Rules(int requests,int placements) {
    Rules {
        if(requests<1 || requests>8 || placements<1 || placements>4)
            throw new IllegalArgumentException("Invalid CDS tick budget");
    }
}
