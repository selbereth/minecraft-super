package dev.mcbridge.path;

/** A place to be: the block the feet are in, and how high the feet are. */
public final class Node {
    public final int x;
    public final int y;
    public final int z;
    /** Absolute height of the feet. */
    public final double floor;
    public final boolean water;

    Node(int x, int y, int z, double floor, boolean water) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.floor = floor;
        this.water = water;
    }
}
