package com.xiaofusu.modmind.ai.path;

import java.util.Arrays;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;

/**
 * Immutable main-thread-created region view. Workers may call only the pure
 * getters on this object: no Level, entity or registry access is involved.
 */
public final class PathSnapshot implements BlockGetter {
    private final int sectionMinX;
    private final int sectionMinY;
    private final int sectionMinZ;
    private final int sectionsX;
    private final int sectionsY;
    private final int sectionsZ;
    private final SectionSnapshot[] sections;
    private final int minX;
    private final int maxX;
    private final int minY;
    private final int maxY;
    private final int minZ;
    private final int maxZ;
    private final int worldMinY;
    private final int worldHeight;
    private final int[] skyHeights;
    private final int skyMinX;
    private final int skyMinZ;
    private final int skySizeX;
    private final int skySizeZ;
    private final long[] chunkPositions;
    private final int minChunkX;
    private final int maxChunkX;
    private final int minChunkZ;
    private final int maxChunkZ;
    private final long createdAtGameTime;
    private final double borderMinX;
    private final double borderMaxX;
    private final double borderMinZ;
    private final double borderMaxZ;

    PathSnapshot(
            int sectionMinX,
            int sectionMinY,
            int sectionMinZ,
            int sectionsX,
            int sectionsY,
            int sectionsZ,
            SectionSnapshot[] sections,
            int minX,
            int maxX,
            int minY,
            int maxY,
            int minZ,
            int maxZ,
            int worldMinY,
            int worldHeight,
            int[] skyHeights,
            int skyMinX,
            int skyMinZ,
            int skySizeX,
            int skySizeZ,
            long[] chunkPositions,
            int minChunkX,
            int maxChunkX,
            int minChunkZ,
            int maxChunkZ,
            long createdAtGameTime,
            double borderMinX,
            double borderMaxX,
            double borderMinZ,
            double borderMaxZ) {
        this.sectionMinX = sectionMinX;
        this.sectionMinY = sectionMinY;
        this.sectionMinZ = sectionMinZ;
        this.sectionsX = sectionsX;
        this.sectionsY = sectionsY;
        this.sectionsZ = sectionsZ;
        this.sections = sections;
        this.minX = minX;
        this.maxX = maxX;
        this.minY = minY;
        this.maxY = maxY;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.worldMinY = worldMinY;
        this.worldHeight = worldHeight;
        this.skyHeights = skyHeights;
        this.skyMinX = skyMinX;
        this.skyMinZ = skyMinZ;
        this.skySizeX = skySizeX;
        this.skySizeZ = skySizeZ;
        this.chunkPositions = chunkPositions;
        this.minChunkX = minChunkX;
        this.maxChunkX = maxChunkX;
        this.minChunkZ = minChunkZ;
        this.maxChunkZ = maxChunkZ;
        this.createdAtGameTime = createdAtGameTime;
        this.borderMinX = borderMinX;
        this.borderMaxX = borderMaxX;
        this.borderMinZ = borderMinZ;
        this.borderMaxZ = borderMaxZ;
    }

    public boolean contains(int x, int y, int z) {
        return x >= this.minX && x <= this.maxX
                && y >= this.minY && y <= this.maxY
                && z >= this.minZ && z <= this.maxZ;
    }

    public int minX() {
        return this.minX;
    }

    public int maxX() {
        return this.maxX;
    }

    public int minY() {
        return this.worldMinY;
    }

    @Override
    public int getMinY() {
        return this.worldMinY;
    }

    public int maxY() {
        return this.maxY;
    }

    public int minZ() {
        return this.minZ;
    }

    public int maxZ() {
        return this.maxZ;
    }

    public int regionMinY() {
        return this.minY;
    }

    public int regionMaxY() {
        return this.maxY;
    }

    public int height() {
        return this.worldHeight;
    }

    public int worldMinY() {
        return this.worldMinY;
    }

    public long createdAtGameTime() {
        return this.createdAtGameTime;
    }

    public long[] chunkPositions() {
        return this.chunkPositions.clone();
    }

    long[] chunkPositionsRaw() {
        return this.chunkPositions;
    }

    public int minChunkX() {
        return this.minChunkX;
    }

    public int maxChunkX() {
        return this.maxChunkX;
    }

    public int minChunkZ() {
        return this.minChunkZ;
    }

    public int maxChunkZ() {
        return this.maxChunkZ;
    }

    public boolean borderMatches(double minX, double maxX, double minZ, double maxZ) {
        return this.borderMinX == minX && this.borderMaxX == maxX
                && this.borderMinZ == minZ && this.borderMaxZ == maxZ;
    }

    public boolean canSeeSky(int x, int y, int z) {
        int indexX = x - this.skyMinX;
        int indexZ = z - this.skyMinZ;
        if (indexX < 0 || indexX >= this.skySizeX || indexZ < 0 || indexZ >= this.skySizeZ) {
            return true;
        }

        return y >= this.skyHeights[indexZ * this.skySizeX + indexX];
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return this.getBlockState(pos.getX(), pos.getY(), pos.getZ());
    }

    public BlockState getBlockState(int x, int y, int z) {
        if (!this.contains(x, y, z)) {
            return Blocks.AIR.defaultBlockState();
        }

        int sectionX = (x >> 4) - this.sectionMinX;
        int sectionY = (y >> 4) - this.sectionMinY;
        int sectionZ = (z >> 4) - this.sectionMinZ;
        int index = (sectionZ * this.sectionsY + sectionY) * this.sectionsX + sectionX;
        return this.sections[index].get(x & 15, y & 15, z & 15);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return this.getFluidState(pos.getX(), pos.getY(), pos.getZ());
    }

    public FluidState getFluidState(int x, int y, int z) {
        return this.getBlockState(x, y, z).getFluidState();
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public int getHeight() {
        return this.worldHeight;
    }

    public int sectionsX() {
        return this.sectionsX;
    }

    public int sectionsY() {
        return this.sectionsY;
    }

    public int sectionsZ() {
        return this.sectionsZ;
    }

    public int sectionCount() {
        return this.sections.length;
    }

    @Override
    public String toString() {
        return "PathSnapshot{chunks=" + this.chunkPositions.length
                + ", sections=" + this.sections.length
                + ", x=" + this.minX + ".." + this.maxX
                + ", y=" + this.minY + ".." + this.maxY
                + ", z=" + this.minZ + ".." + this.maxZ + '}';
    }

    static SectionSnapshot emptySection() {
        return SectionSnapshot.AIR;
    }
}
