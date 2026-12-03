package com.qccore.core.plan;

/**
 * A road cell's stair setting (T43, review #83 pick 3), packed in one int as {@link QcPlan#roadStairs()}
 * keeps it; 0 = all automatic, which is what a cell without an entry gets.
 *
 * <ul>
 *   <li>{@link #NEVER}: no stair in this cell (the pair of streets may still get one elsewhere);</li>
 *   <li>side ({@link #side}): {@link #SIDE_HIGH} = the flight takes lanes 5-7 (right of the climb),
 *       {@link #SIDE_LOW} = lanes 1-3, 0 = whichever is free (5-7 first);</li>
 *   <li>kind ({@link #kind}): {@link #STRAIGHT} = only the straight stair cell, {@link #SWITCHBACK} = only the
 *       switchback under a stacked street, 0 = whichever the streets call for.</li>
 * </ul>
 *
 * <p>Registry-free.
 */
public final class RoadStair {

    public static final int NEVER = 1;
    public static final int SIDE_HIGH = 1;
    public static final int SIDE_LOW = 2;
    public static final int STRAIGHT = 1;
    public static final int SWITCHBACK = 2;

    private RoadStair() {
    }

    public static boolean never(int v) {
        return (v & NEVER) != 0;
    }

    public static int side(int v) {
        return v >> 1 & 3;
    }

    public static int kind(int v) {
        return v >> 3 & 3;
    }

    public static int of(boolean never, int side, int kind) {
        return (never ? NEVER : 0) | (side & 3) << 1 | (kind & 3) << 3;
    }

    /** The setting seen in a mirror: the flight's side swaps (left of the climb becomes right). */
    public static int mirrored(int v) {
        int side = side(v);
        int swapped = side == SIDE_HIGH ? SIDE_LOW : side == SIDE_LOW ? SIDE_HIGH : 0;
        return of(never(v), swapped, kind(v));
    }

    /** Short words for screens and notes: "never", "lanes 5-7 · straight", "auto". */
    public static String describe(int v) {
        if (never(v)) {
            return "never";
        }
        StringBuilder out = new StringBuilder();
        if (side(v) != 0) {
            out.append(side(v) == SIDE_HIGH ? "lanes 5-7" : "lanes 1-3");
        }
        if (kind(v) != 0) {
            out.append(out.length() > 0 ? " · " : "").append(kind(v) == STRAIGHT ? "straight" : "switchback");
        }
        return out.length() == 0 ? "auto" : out.toString();
    }
}
