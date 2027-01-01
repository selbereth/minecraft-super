package dev.mcbridge.path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * One A* search, run in slices: walking (also diagonally, without cutting corners), steps, one-block jumps,
 * drops of at most three blocks and swimming. It never digs or places. No game classes.
 */
public final class Pathfinder {
    public enum State { SEARCHING, FOUND, NO_PATH }

    private static final double STEP = 0.6;
    private static final double JUMP = 1.25;
    private static final double MAX_DROP = 3.0;
    private static final double HEIGHT = 1.8;
    private static final double DIAGONAL = Math.sqrt(2);
    private static final int[][] DIRECTIONS = {
        {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private static final class Entry implements Comparable<Entry> {
        final Node node;
        final Entry parent;
        final double cost;
        final double estimate;
        boolean closed;

        Entry(Node node, Entry parent, double cost, double estimate) {
            this.node = node;
            this.parent = parent;
            this.cost = cost;
            this.estimate = estimate;
        }

        @Override
        public int compareTo(Entry o) {
            int c = Double.compare(cost + estimate, o.cost + o.estimate);
            return c != 0 ? c : Double.compare(estimate, o.estimate);
        }
    }

    private final Terrain terrain;
    private final int goalX;
    private final int goalY;
    private final int goalZ;
    private final double range;
    private final int cap;
    private final Set<Long> avoid;
    private final Map<Long, Cell> cells = new HashMap<>();
    private final Map<Long, Entry> entries = new HashMap<>();
    private final PriorityQueue<Entry> open = new PriorityQueue<>();
    private Entry nearest;
    private State state = State.SEARCHING;
    private Entry found;
    private int expanded;
    private boolean sawUnloaded;
    private boolean capped;

    /**
     * @param feetY the height of the player's feet at the start
     * @param cap the most nodes to expand
     * @param avoid keys ({@link #key}) of places that got the player stuck; allowed but costly
     */
    public Pathfinder(Terrain terrain, int x, double feetY, int z, int goalX, int goalY, int goalZ, double range,
            int cap, Set<Long> avoid) {
        this.terrain = terrain;
        this.goalX = goalX;
        this.goalY = goalY;
        this.goalZ = goalZ;
        this.range = range;
        this.cap = cap;
        this.avoid = avoid;
        int y = feetCell(feetY);
        Node start = new Node(x, y, z, feetY, cell(x, y, z).kind == Cell.Kind.WATER);
        nearest = new Entry(start, null, 0, estimate(start));
        entries.put(key(x, y, z), nearest);
        open.add(nearest);
    }

    /** The block the feet count as being in: the slab itself on a slab, the block above soul sand. */
    public static int feetCell(double feetY) {
        return (int) Math.floor(feetY + 0.499);
    }

    public static long key(int x, int y, int z) {
        return ((x & 0x3FFFFFFL) << 38) | ((z & 0x3FFFFFFL) << 12) | (y & 0xFFFL);
    }

    public boolean isGoal(int x, int y, int z) {
        double dx = x - goalX, dy = y - goalY, dz = z - goalZ;
        return dx * dx + dy * dy + dz * dz <= range * range + 1e-9;
    }

    /** Expands up to this many nodes, stopping early after about maxNanos. */
    public State search(int nodes, long maxNanos) {
        long start = System.nanoTime();
        for (int i = 0; i < nodes && state == State.SEARCHING; i++) {
            if ((i & 15) == 15 && System.nanoTime() - start > maxNanos) break;
            Entry e = open.poll();
            while (e != null && e.closed) e = open.poll();
            if (e == null) {
                state = State.NO_PATH;
            } else if (isGoal(e.node.x, e.node.y, e.node.z)) {
                found = e;
                state = State.FOUND;
            } else if (expanded >= cap) {
                capped = true;
                state = State.NO_PATH;
            } else {
                e.closed = true;
                expanded++;
                if (e.estimate < nearest.estimate) nearest = e;
                expand(e);
            }
        }
        return state;
    }

    /** The path from the start to the goal, once FOUND. */
    public List<Node> path() {
        return trace(found);
    }

    /** The path to the expanded node nearest the goal. */
    public List<Node> partialPath() {
        return trace(nearest);
    }

    /** How much nearer to the goal the partial path gets. */
    public double gain() {
        Entry e = nearest;
        while (e.parent != null) e = e.parent;
        return e.estimate - nearest.estimate;
    }

    public boolean sawUnloaded() {
        return sawUnloaded;
    }

    public boolean capped() {
        return capped;
    }

    /** Whether the feet could be in this block. */
    public boolean standable(int x, int y, int z) {
        return node(x, y, z) != null;
    }

    private static List<Node> trace(Entry e) {
        List<Node> path = new ArrayList<>();
        for (; e != null; e = e.parent) path.add(e.node);
        Collections.reverse(path);
        return path;
    }

    private double estimate(Node n) {
        double dx = Math.abs(n.x - goalX), dz = Math.abs(n.z - goalZ);
        double flat = Math.max(dx, dz) + (DIAGONAL - 1) * Math.min(dx, dz);
        return flat + 0.5 * Math.abs(n.y - goalY);
    }

    private Cell cell(int x, int y, int z) {
        long key = key(x, y, z);
        Cell c = cells.get(key);
        if (c == null) {
            c = y < 0 ? Cell.BLOCKED : y > 255 ? Cell.OPEN : terrain.cell(x, y, z);
            cells.put(key, c);
        }
        if (c.kind == Cell.Kind.UNLOADED) sawUnloaded = true;
        return c;
    }

    private Node node(int x, int y, int z) {
        Cell here = cell(x, y, z);
        double floor;
        boolean water = false;
        if (here.kind == Cell.Kind.LOW) {
            floor = y + here.top;
        } else if (here.kind == Cell.Kind.WATER) {
            floor = y;
            water = true;
        } else if (here.kind == Cell.Kind.OPEN) {
            Cell below = cell(x, y - 1, z);
            if (below.kind == Cell.Kind.SOLID) floor = y;
            else if (below.kind == Cell.Kind.TALL) floor = y - 1 + below.top;
            else return null;
        } else {
            return null;
        }
        // Room for the head; a LOW block is itself the lowest block of the body.
        if (!clear(x, z, y + 1, floor + HEIGHT)) return null;
        return new Node(x, y, z, floor, water);
    }

    /** Whether the blocks from fromY up to a body reaching top are free. */
    private boolean clear(int x, int z, int fromY, double top) {
        for (int y = fromY; y < top - 1e-6; y++) {
            if (!cell(x, y, z).clear()) return false;
        }
        return true;
    }

    private void expand(Entry from) {
        Node a = from.node;
        for (int[] d : DIRECTIONS) {
            boolean diagonal = d[0] != 0 && d[1] != 0;
            int x = a.x + d[0], z = a.z + d[1];
            // From the highest a jump reaches downwards; the first place to stand is where one would land.
            for (int y = a.y + 1; y >= a.y - 4; y--) {
                Node b = node(x, y, z);
                if (b == null) continue;
                double rise = b.floor - a.floor;
                if (rise > JUMP + 1e-6) continue;
                if (rise < -MAX_DROP - 1e-6) break;
                // Out of water only from the surface, and no higher than the bank.
                if (a.water && !b.water && rise > STEP && cell(a.x, a.y + 1, a.z).kind == Cell.Kind.WATER) continue;
                if (diagonal && (Math.abs(rise) > STEP)) continue;
                double top = Math.max(a.floor, b.floor) + HEIGHT;
                int bodyFrom = cell(x, y, z).kind == Cell.Kind.LOW ? y + 1 : y;
                if (!clear(a.x, a.z, a.y + 1, top) || !clear(x, z, bodyFrom, top)) continue;
                if (diagonal && (!side(a.x + d[0], a.z, a, top) || !side(a.x, a.z + d[1], a, top))) continue;
                double cost = diagonal ? DIAGONAL : 1;
                if (rise > STEP) cost += 0.6;
                else if (rise < -STEP) cost += 0.3 * -rise;
                add(from, b, cost);
                break;
            }
        }
        if (a.water) {
            for (int dy = -1; dy <= 1; dy += 2) {
                Node b = node(a.x, a.y + dy, a.z);
                if (b != null && b.water) add(from, b, 1.5);
            }
        }
    }

    /** A block beside a diagonal step must be free and have nothing harmful under it. */
    private boolean side(int x, int z, Node a, double top) {
        Cell feet = cell(x, a.y, z);
        if (!(feet.clear() || feet.kind == Cell.Kind.LOW) || !clear(x, z, a.y + 1, top)) return false;
        Cell below = cell(x, a.y - 1, z);
        return below.kind != Cell.Kind.DANGER && cell(x, a.y - 2, z).kind != Cell.Kind.DANGER;
    }

    private void add(Entry from, Node b, double cost) {
        long key = key(b.x, b.y, b.z);
        Entry old = entries.get(key);
        if (old != null && old.closed) return;
        if (b.water) {
            cost += 1;
            if (cell(b.x, b.y + 1, b.z).kind == Cell.Kind.WATER) cost += 3; // under water: air runs out
        }
        if (nearDanger(b)) cost += 8;
        if (avoid.contains(key)) cost += 20;
        double total = from.cost + cost;
        if (old != null) {
            if (old.cost <= total) return;
            old.closed = true; // superseded; skipped when polled
        }
        Entry e = new Entry(b, from, total, estimate(b));
        entries.put(key, e);
        open.add(e);
    }

    private boolean nearDanger(Node n) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (cell(n.x + dx, n.y, n.z + dz).kind == Cell.Kind.DANGER
                        || cell(n.x + dx, n.y - 1, n.z + dz).kind == Cell.Kind.DANGER) return true;
            }
        }
        return false;
    }
}
