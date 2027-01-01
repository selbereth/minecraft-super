package dev.mcbridge;

import com.google.gson.JsonObject;
import dev.mcbridge.path.Node;
import dev.mcbridge.path.Pathfinder;
import dev.mcbridge.path.WorldTerrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.MathHelper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * control_player go_to: finds a path over loaded blocks and walks it. The pathfinder is in
 * dev.mcbridge.path.
 */
final class GoTo {
    private GoTo() {}

    /**
     * Checks the arguments and makes the action. Called on the game thread by {@link ActionRunner#run}; must
     * change nothing.
     *
     * @param goTo the go_to object: x, y, z (required; the block the player's feet should be in), range
     *     (0-64 blocks from it that counts as arrived, default 0) and sprint (default false)
     *
     * <p>The action: needsWorld; limit 6000; holds keys through {@link HeldKeys}; searches a bounded amount
     * per tick and never blocks. It ends "arrived", "no path", "unloaded", "stuck" (with limit reached the
     * runner says "time limit"), or "a screen opened". start refuses if a screen is open (the runner has
     * already closed the pause menu). It never digs or places.
     *
     * <p>progress() returns: target {x,y,z}, x, y (feet), z, distance (to the target), state ("searching" or
     * "walking"), and when useful path_left (nodes), replans, and detail (why it failed, in words). It must
     * work with no world (omit the position).
     */
    static Action create(JsonObject goTo) {
        int x = coordinate(goTo, "x");
        int y = (int) Math.floor(Args.number(goTo, "y"));
        if (y < 0 || y > 255) throw new IllegalArgumentException("y must be from 0 to 255");
        int z = coordinate(goTo, "z");
        double range = Args.number(goTo, "range", 0);
        if (range < 0 || range > 64) throw new IllegalArgumentException("range must be from 0 to 64");
        return new Walk(x, y, z, range, Args.bool(goTo, "sprint", false));
    }

    private static int coordinate(JsonObject o, String name) {
        double d = Math.floor(Args.number(o, name));
        if (Math.abs(d) > 30_000_000) throw new IllegalArgumentException(name + " is outside the world");
        return (int) d;
    }

    private static final class Walk implements Action {
        private static final int NODE_CAP = 20_000;
        private static final int NODES_PER_TICK = 500;
        private static final long NANOS_PER_TICK = 5_000_000;
        private static final int STUCK_TICKS = 40;
        private static final int MAX_STUCK = 3;
        private static final int MAX_REPLANS = 100;

        private final int goalX;
        private final int goalY;
        private final int goalZ;
        private final double range;
        private final boolean sprint;
        private final HeldKeys keys = new HeldKeys();
        private final Set<Long> avoid = new HashSet<>();

        private Pathfinder search;
        private List<Node> path;
        private boolean partial;
        private int next;
        private double nextBest;
        private int still;
        private int waiting;
        private int age;
        private int stuck;
        private int replans;
        private int planned;
        private double closest = Double.MAX_VALUE;
        private String detail;

        Walk(int x, int y, int z, double range, boolean sprint) {
            this.goalX = x;
            this.goalY = y;
            this.goalZ = z;
            this.range = range;
            this.sprint = sprint;
        }

        @Override
        public String name() {
            return "go_to";
        }

        @Override
        public int limit() {
            return 6000;
        }

        @Override
        public void start() {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen != null) {
                throw new IllegalArgumentException("a screen is open; close it before go_to");
            }
            if (mc.thePlayer.isRiding()) throw new IllegalArgumentException("the player is riding; dismount first");
            if (mc.thePlayer.capabilities.isFlying) {
                throw new IllegalArgumentException("the player is flying; go_to only walks and swims");
            }
        }

        @Override
        public String tick() {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen != null) return "a screen opened";
            EntityClientPlayerMP player = mc.thePlayer;
            if (player.isRiding() || player.capabilities.isFlying) {
                return fail("stuck", "the player started riding or flying");
            }
            keys.reassert();

            double feet = player.boundingBox.minY;
            int px = MathHelper.floor_double(player.posX);
            int py = Pathfinder.feetCell(feet);
            int pz = MathHelper.floor_double(player.posZ);
            boolean water = player.isInWater();
            boolean settled = player.onGround || water;

            double distance = distance(player.posX, feet, player.posZ);
            if (distance < closest - 1) {
                closest = distance;
                stuck = 0;
            }
            if (settled && isArrived(player, px, py, pz)) return "arrived";

            if (path == null) return plan(mc, player, px, feet, pz, water, settled);
            return follow(mc, player, feet, water);
        }

        private boolean isArrived(EntityClientPlayerMP player, int px, int py, int pz) {
            double dx = px - goalX, dy = py - goalY, dz = pz - goalZ;
            if (dx * dx + dy * dy + dz * dz > range * range + 1e-9) return false;
            if (range > 0) return true;
            double ox = player.posX - (goalX + 0.5), oz = player.posZ - (goalZ + 0.5);
            return ox * ox + oz * oz < 0.35 * 0.35;
        }

        private String plan(Minecraft mc, EntityClientPlayerMP player, int px, double feet, int pz,
                boolean water, boolean settled) {
            releaseMovement(player);
            if (water) keys.hold(mc.gameSettings.keyBindJump); // stay afloat while thinking
            if (search == null) {
                // A path starts from the ground.
                if (!settled && ++waiting < 100) return null;
                waiting = 0;
                search = new Pathfinder(new WorldTerrain(mc.theWorld, player), px, feet, pz,
                        goalX, goalY, goalZ, range, NODE_CAP, avoid);
                boolean loaded = !mc.theWorld.getChunkFromBlockCoords(goalX, goalZ).isEmpty();
                if (range == 0 && loaded && !search.standable(goalX, goalY, goalZ)) {
                    return fail("no path", "the target block cannot be stood in: it needs floor under it, two "
                            + "free blocks, and no unknown or harmful block; try another y or a range");
                }
            }
            Pathfinder.State state = search.search(NODES_PER_TICK, NANOS_PER_TICK);
            if (state == Pathfinder.State.SEARCHING) return null;
            Pathfinder done = search;
            search = null;
            if (state == Pathfinder.State.FOUND) {
                path = done.path();
                partial = false;
            } else if ((done.sawUnloaded() || done.capped()) && done.gain() >= 4) {
                // Go as near as the known blocks allow, then look again.
                path = done.partialPath();
                partial = true;
            } else if (done.sawUnloaded()) {
                return fail("unloaded", "the way leads into chunks that are not loaded");
            } else {
                return fail("no path", done.capped()
                        ? "the search gave up after " + NODE_CAP + " places; try a nearer point"
                        : "no way without digging, placing, opening doors or falling more than 3 blocks; "
                                + "unknown modded blocks count as obstacles");
            }
            planned++;
            next = path.size() > 1 ? 1 : 0;
            resetProgress();
            return null;
        }

        private String follow(Minecraft mc, EntityClientPlayerMP player, double feet, boolean water) {
            Node to = path.get(next);
            Node from = path.get(Math.max(0, next - 1));
            double dx = to.x + 0.5 - player.posX;
            double dz = to.z + 0.5 - player.posZ;
            double flat = Math.sqrt(dx * dx + dz * dz);

            boolean last = next == path.size() - 1;
            boolean straight = !last && path.get(next + 1).x - to.x == to.x - from.x
                    && path.get(next + 1).z - to.z == to.z - from.z;
            double near = last ? 0.3 : straight ? 0.45 : 0.25;
            boolean level = water ? Math.abs(feet - to.floor) < 0.9 : Math.abs(feet - to.floor) < 0.4;
            if (flat < near && level && (player.onGround || water)) {
                // A swimmer bobs between two blocks, so being over the spot is enough.
                if (last && water && !partial) return "arrived";
                if (last) {
                    // The end of a partial path, or of a path whose goal test did not pass yet.
                    return replan(partial ? null : "the end of the path was not the target");
                }
                next++;
                resetProgress();
                return null;
            }

            if (offSegment(player.posX, player.posZ, from, to) > 1.5
                    || feet < Math.min(from.floor, to.floor) - 1.2) {
                return replan(null);
            }

            // Progress towards the next node, counting height for climbs and swimming.
            double left = flat + Math.abs(feet - to.floor);
            if (left < nextBest - 0.1) {
                nextBest = left;
                still = 0;
            } else if (++still >= STUCK_TICKS) {
                avoid.add(Pathfinder.key(to.x, to.y, to.z));
                if (++stuck >= MAX_STUCK) {
                    return fail("stuck", "no progress at " + to.x + " " + to.y + " " + to.z);
                }
                return replan(null);
            }

            // The world may have changed since the search.
            if (++age % 10 == 0 && !new Pathfinder(new WorldTerrain(mc.theWorld, player), to.x, to.floor, to.z,
                    goalX, goalY, goalZ, range, 1, avoid).standable(to.x, to.y, to.z)) {
                return replan(null);
            }

            if (flat > 0.08) {
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                player.rotationYaw += MathHelper.wrapAngleTo180_float(yaw - player.rotationYaw);
            }
            // Over the spot but still falling or sinking: do not walk past it.
            boolean forward = flat > (level ? 0.08 : 0.25);
            set(mc.gameSettings.keyBindForward, forward);

            double rise = to.floor - feet;
            boolean jump;
            if (water) {
                jump = rise > -0.3 || player.isCollidedHorizontally;
            } else {
                jump = player.onGround && rise > 0.6 && flat < 1.4;
                jump |= player.onGround && rise > 0.05 && player.isCollidedHorizontally;
            }
            set(mc.gameSettings.keyBindJump, jump);

            // Sprint only along a flat, straight stretch, so that drops and corners are not overshot.
            boolean fast = sprint && forward && !water && straight && Math.abs(rise) < 0.1
                    && Math.abs(path.get(next + 1).floor - to.floor) < 0.1 && !path.get(next + 1).water;
            set(mc.gameSettings.keyBindSprint, fast);
            if (!fast && player.isSprinting()) player.setSprinting(false);
            return null;
        }

        private String replan(String why) {
            path = null;
            if (++replans > MAX_REPLANS) return fail("stuck", why != null ? why : "had to replan too often");
            return null;
        }

        private void resetProgress() {
            nextBest = Double.MAX_VALUE;
            still = 0;
        }

        private static double offSegment(double x, double z, Node from, Node to) {
            double ax = from.x + 0.5, az = from.z + 0.5;
            double bx = to.x - from.x, bz = to.z - from.z;
            double length = bx * bx + bz * bz;
            double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * bx + (z - az) * bz) / length));
            double dx = x - (ax + t * bx), dz = z - (az + t * bz);
            return Math.sqrt(dx * dx + dz * dz);
        }

        private void set(KeyBinding key, boolean down) {
            if (down) keys.hold(key);
            else keys.release(key);
        }

        private void releaseMovement(EntityClientPlayerMP player) {
            keys.releaseAll();
            if (player.isSprinting()) player.setSprinting(false);
        }

        private String fail(String ended, String why) {
            detail = why;
            return ended;
        }

        private double distance(double x, double feet, double z) {
            double dx = x - (goalX + 0.5), dy = feet - goalY, dz = z - (goalZ + 0.5);
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        @Override
        public void reassert() {
            keys.reassert();
        }

        @Override
        public void stop(String reason) {
            keys.releaseAll();
            EntityClientPlayerMP player = Minecraft.getMinecraft().thePlayer;
            if (player != null && player.isSprinting()) player.setSprinting(false);
            search = null;
        }

        @Override
        public JsonObject progress() {
            JsonObject o = new JsonObject();
            JsonObject target = new JsonObject();
            target.addProperty("x", goalX);
            target.addProperty("y", goalY);
            target.addProperty("z", goalZ);
            o.add("target", target);
            EntityClientPlayerMP player = Minecraft.getMinecraft().thePlayer;
            if (player != null && Minecraft.getMinecraft().theWorld != null) {
                double feet = player.boundingBox.minY;
                o.addProperty("x", round(player.posX));
                o.addProperty("y", round(feet));
                o.addProperty("z", round(player.posZ));
                o.addProperty("distance", round(distance(player.posX, feet, player.posZ)));
            }
            o.addProperty("state", path == null ? "searching" : "walking");
            if (path != null) o.addProperty("path_left", path.size() - next);
            if (planned > 1 || replans > 0) o.addProperty("replans", replans);
            if (detail != null) o.addProperty("detail", detail);
            return o;
        }

        private static double round(double d) {
            return Math.round(d * 100) / 100.0;
        }
    }
}
