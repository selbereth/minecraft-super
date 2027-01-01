package dev.mcbridge.path;

/** The blocks a path is searched over. */
public interface Terrain {
    Cell cell(int x, int y, int z);
}
