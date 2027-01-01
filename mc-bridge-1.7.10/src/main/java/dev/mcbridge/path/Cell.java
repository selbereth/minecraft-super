package dev.mcbridge.path;

/** What one block means for walking. */
public final class Cell {
    public enum Kind {
        /** Free to move through, nothing to stand on. */
        OPEN,
        /** Full width, top at most half a block (a bottom slab): stood on inside its own block. */
        LOW,
        /** Full width, top between half and a whole block (soul sand). */
        TALL,
        /** Stood on top of; not passable. */
        SOLID,
        WATER,
        /** Not passable and not to be stood on, including everything unknown. */
        BLOCKED,
        /** Hurts: not passable, and paths keep away from it. */
        DANGER,
        /** In a chunk the client does not have. */
        UNLOADED
    }

    public static final Cell OPEN = new Cell(Kind.OPEN, 0);
    public static final Cell SOLID = new Cell(Kind.SOLID, 1);
    public static final Cell WATER = new Cell(Kind.WATER, 0);
    public static final Cell BLOCKED = new Cell(Kind.BLOCKED, 0);
    public static final Cell DANGER = new Cell(Kind.DANGER, 0);
    public static final Cell UNLOADED = new Cell(Kind.UNLOADED, 0);

    public final Kind kind;
    /** Height of the surface above the block's bottom, for LOW, TALL and SOLID. */
    public final double top;

    private Cell(Kind kind, double top) {
        this.kind = kind;
        this.top = top;
    }

    /** A full-width shape from the block's bottom up to this height. */
    public static Cell ofHeight(double top) {
        if (top >= 0.999) return SOLID;
        return new Cell(top <= 0.5001 ? Kind.LOW : Kind.TALL, top);
    }

    /** Whether a body can be in this block. */
    public boolean clear() {
        return kind == Kind.OPEN || kind == Kind.WATER;
    }
}
