package dev.crossdimensionstructures;

import java.util.Objects;

/** The structure kind uniquely identifies its source dimension in vanilla 1.21.1. */
record SourceStart(Point start, Kind type, long seed) {
    SourceStart {
        Objects.requireNonNull(type);
        if(!start.inWorld()) throw new IllegalArgumentException("Start outside world");
    }
}
