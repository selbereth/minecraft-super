package dev.mcbridge.path;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDeadBush;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockFlower;
import net.minecraft.block.BlockSapling;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.BlockTallGrass;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * The client's loaded blocks. Only shapes known to be safe count: a full cube or a full-width slab can be
 * stood on, whoever added it; only vanilla blocks and plants without collision can be walked through.
 * Everything else is an obstacle. Game thread only.
 */
public final class WorldTerrain implements Terrain {
    private final World world;
    private final Entity player;
    private final List<AxisAlignedBB> boxes = new ArrayList<>();

    public WorldTerrain(World world, Entity player) {
        this.world = world;
        this.player = player;
    }

    @Override
    public Cell cell(int x, int y, int z) {
        if (y < 0) return Cell.BLOCKED;
        if (y > 255) return Cell.OPEN;
        // On the client blockExists is always true; a missing chunk is an empty stand-in.
        if (world.getChunkFromBlockCoords(x, z).isEmpty()) return Cell.UNLOADED;
        try {
            return classify(world.getBlock(x, y, z), x, y, z);
        } catch (RuntimeException e) {
            return Cell.BLOCKED; // a mod's block that fails outside its usual callers
        }
    }

    private Cell classify(Block block, int x, int y, int z) {
        if (block == Blocks.air) return Cell.OPEN;
        Material material = block.getMaterial();
        if (material == Material.lava || material == Material.fire || material == Material.cactus) {
            return Cell.DANGER;
        }
        if (block == Blocks.water || block == Blocks.flowing_water) return Cell.WATER;
        if (material == Material.web || block == Blocks.portal || block == Blocks.end_portal) return Cell.BLOCKED;

        boxes.clear();
        addBoxes(block, x, y, z);
        double top = 0;
        for (AxisAlignedBB box : boxes) top = Math.max(top, box.maxY - y);
        if (top < 0.13) {
            // Nothing to bump into (also carpet and one snow layer).
            boolean known = String.valueOf(Block.blockRegistry.getNameForObject(block)).startsWith("minecraft:")
                    || block instanceof BlockFlower || block instanceof BlockTallGrass
                    || block instanceof BlockDeadBush || block instanceof BlockDoublePlant
                    || block instanceof BlockSapling;
            return known && !material.isLiquid() ? Cell.OPEN : Cell.BLOCKED;
        }
        if (block instanceof BlockStairs) return Cell.SOLID;
        if (boxes.size() != 1) return Cell.BLOCKED;
        AxisAlignedBB b = boxes.get(0);
        boolean fullWidth = b.minX - x < 0.001 && b.minZ - z < 0.001 && b.maxX - x > 0.999 && b.maxZ - z > 0.999;
        if (!fullWidth || top > 1.001) return Cell.BLOCKED;
        if (b.minY - y < 0.001) return Cell.ofHeight(top);
        return top > 0.999 ? Cell.SOLID : Cell.BLOCKED; // a top slab
    }

    @SuppressWarnings("unchecked")
    private void addBoxes(Block block, int x, int y, int z) {
        AxisAlignedBB around = AxisAlignedBB.getBoundingBox(x - 1, y - 1, z - 1, x + 2, y + 2, z + 2);
        block.addCollisionBoxesToList(world, x, y, z, around, boxes, player);
    }
}
