package dev.crossdimensionstructures;

import java.util.function.Supplier;

/** Context for the synchronous layout call only. Never contains any world reference. */
public final class LayoutScope {
    private static final ThreadLocal<LayoutScope> LOCAL = new ThreadLocal<>();
    public boolean ship;

    public static LayoutScope current() { return LOCAL.get(); }

    static <T> T isolated(Supplier<T> work) {
        if (current()!=null) throw new IllegalStateException("Nested CDS layout");
        LOCAL.set(new LayoutScope());
        try { return work.get(); }
        finally { LOCAL.remove(); }
    }
}
