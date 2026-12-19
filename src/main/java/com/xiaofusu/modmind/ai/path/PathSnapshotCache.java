package com.xiaofusu.modmind.ai.path;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jspecify.annotations.Nullable;

/**
 * Main-thread immutable section cache. Sections are keyed by chunk section
 * position and dropped on chunk/level unload or block-write invalidation.
 */
public final class PathSnapshotCache {
    private static final Map<ServerLevel, LevelCache> LEVELS = new WeakHashMap<>();
    private static final int SECTION_BLOCKS = 4096;
    private static final long SECTION_TTL_TICKS = 600L;

    private PathSnapshotCache() {
    }

    public static @Nullable PathSnapshot capture(
            ServerLevel level,
            BlockPos center,
            int horizontalRadius,
            int verticalRadius) {
        return capture(level, center, horizontalRadius, verticalRadius, true);
    }

    public static @Nullable PathSnapshot capture(
            ServerLevel level,
            BlockPos center,
            int horizontalRadius,
            int verticalRadius,
            boolean skyVisibility) {
        int minX = center.getX() - horizontalRadius;
        int maxX = center.getX() + horizontalRadius;
        int minZ = center.getZ() - horizontalRadius;
        int maxZ = center.getZ() + horizontalRadius;
        int minY = Math.max(level.getMinY(), center.getY() - verticalRadius);
        int maxY = Math.min(level.getMaxY(), center.getY() + verticalRadius);
        if (minY > maxY) {
            return null;
        }

        int minChunkX = minX >> 4;
        int maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4;
        int maxChunkZ = maxZ >> 4;
        int minSectionY = minY >> 4;
        int maxSectionY = maxY >> 4;
        int sectionsX = maxChunkX - minChunkX + 1;
        int sectionsY = maxSectionY - minSectionY + 1;
        int sectionsZ = maxChunkZ - minChunkZ + 1;
        int totalSections = sectionsX * sectionsY * sectionsZ;
        if (totalSections > MobMindConfig.LAYERED_MAX_SECTIONS_PER_REQUEST.getAsInt()) {
            return null;
        }

        SectionSnapshot[] sections = new SectionSnapshot[totalSections];
        long[] chunkPositions = new long[sectionsX * sectionsZ];
        int chunkIndex = 0;
        long now = level.getGameTime();
        synchronized (LEVELS) {
            LevelCache cache = LEVELS.computeIfAbsent(level, ignored -> new LevelCache());
            for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                    if (chunk == null) {
                        return null;
                    }

                    chunkPositions[chunkIndex++] = ChunkPos.asLong(chunkX, chunkZ);
                    for (int sectionY = minSectionY; sectionY <= maxSectionY; sectionY++) {
                        long key = SectionPos.asLong(chunkX, sectionY, chunkZ);
                        SectionSnapshot snapshot = cache.sections.get(key);
                        if (snapshot == null
                                || snapshot != SectionSnapshot.AIR
                                && now - snapshot.createdAtGameTime() > SECTION_TTL_TICKS) {
                            snapshot = captureSection(chunk, chunkX, sectionY, chunkZ, now);
                            cache.sections.put(key, snapshot);
                            cache.byChunk
                                    .computeIfAbsent(ChunkPos.asLong(chunkX, chunkZ), ignored -> new HashSet<>())
                                    .add(key);
                        }

                        int sectionX = chunkX - minChunkX;
                        int sectionZ = chunkZ - minChunkZ;
                        int index = (sectionZ * sectionsY + (sectionY - minSectionY)) * sectionsX + sectionX;
                        sections[index] = snapshot;
                    }
                }
            }

            trim(cache);
            trimGlobal();
        }

        int skySizeX = skyVisibility ? maxX - minX + 1 : 0;
        int skySizeZ = skyVisibility ? maxZ - minZ + 1 : 0;
        int[] skyHeights = new int[skySizeX * skySizeZ];
        if (skyVisibility) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    skyHeights[(z - minZ) * skySizeX + (x - minX)] = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                }
            }
        }

        var border = level.getWorldBorder();
        return new PathSnapshot(
                minChunkX,
                minSectionY,
                minChunkZ,
                sectionsX,
                sectionsY,
                sectionsZ,
                sections,
                minX,
                maxX,
                minY,
                maxY,
                minZ,
                maxZ,
                level.getMinY(),
                level.getHeight(),
                skyHeights,
                minX,
                minZ,
                skySizeX,
                skySizeZ,
                chunkPositions,
                minChunkX,
                maxChunkX,
                minChunkZ,
                maxChunkZ,
                level.getGameTime(),
                border.getMinX(),
                border.getMaxX(),
                border.getMinZ(),
                border.getMaxZ());
    }

    private static SectionSnapshot captureSection(
            ChunkAccess chunk,
            int chunkX,
            int sectionY,
            int chunkZ,
            long now) {
        int index = chunk.getSectionIndexFromSectionY(sectionY);
        if (index < 0 || index >= chunk.getSections().length) {
            return SectionSnapshot.AIR;
        }

        LevelChunkSection section = chunk.getSection(index);
        if (section == null || section.hasOnlyAir()) {
            return SectionSnapshot.AIR;
        }

        BlockState[] states = new BlockState[SECTION_BLOCKS];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    states[(y << 8) | (z << 4) | x] = section.getBlockState(x, y, z);
                }
            }
        }

        return new SectionSnapshot(states, now);
    }

    public static void onChunkChanged(ServerLevel level, ChunkPos pos) {
        synchronized (LEVELS) {
            LevelCache cache = LEVELS.get(level);
            if (cache == null) {
                return;
            }

            Set<Long> sectionKeys = cache.byChunk.remove(pos.toLong());
            if (sectionKeys != null) {
                for (long sectionKey : sectionKeys) {
                    cache.sections.remove(sectionKey);
                }
            }
        }
    }

    public static boolean hasSections(ServerLevel level) {
        synchronized (LEVELS) {
            LevelCache cache = LEVELS.get(level);
            return cache != null && !cache.sections.isEmpty();
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        synchronized (LEVELS) {
            LEVELS.remove(level);
        }
    }

    public static boolean chunksLoaded(ServerLevel level, PathSnapshot snapshot) {
        for (long key : snapshot.chunkPositionsRaw()) {
            int chunkX = ChunkPos.getX(key);
            int chunkZ = ChunkPos.getZ(key);
            if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) {
                return false;
            }
        }

        return true;
    }

    private static void trim(LevelCache cache) {
        int max = MobMindConfig.LAYERED_MAX_SNAPSHOT_SECTIONS.getAsInt();
        while (cache.sections.size() > max) {
            Iterator<Long> iterator = cache.sections.keySet().iterator();
            if (!iterator.hasNext()) {
                return;
            }

            removeSection(cache, iterator.next());
        }
    }

    private static void trimGlobal() {
        int max = MobMindConfig.LAYERED_MAX_SNAPSHOT_SECTIONS.getAsInt();
        int total = 0;
        for (LevelCache cache : LEVELS.values()) {
            total += cache.sections.size();
        }

        while (total > max) {
            LevelCache victim = null;
            long oldestTime = Long.MAX_VALUE;
            long victimKey = 0L;
            for (LevelCache cache : LEVELS.values()) {
                if (cache.sections.isEmpty()) {
                    continue;
                }

                Map.Entry<Long, SectionSnapshot> oldest = cache.sections.entrySet().iterator().next();
                long createdAt = oldest.getValue().createdAtGameTime();
                if (victim == null || createdAt < oldestTime) {
                    victim = cache;
                    victimKey = oldest.getKey();
                    oldestTime = createdAt;
                }
            }

            if (victim == null) {
                return;
            }

            removeSection(victim, victimKey);
            total--;
        }
    }

    private static void removeSection(LevelCache cache, long sectionKey) {
        cache.sections.remove(sectionKey);
        long chunkKey = ChunkPos.asLong(SectionPos.x(sectionKey), SectionPos.z(sectionKey));
        Set<Long> sectionKeys = cache.byChunk.get(chunkKey);
        if (sectionKeys == null) {
            return;
        }

        sectionKeys.remove(sectionKey);
        if (sectionKeys.isEmpty()) {
            cache.byChunk.remove(chunkKey);
        }
    }

    private static final class LevelCache {
        private final LinkedHashMap<Long, SectionSnapshot> sections = new LinkedHashMap<>(64, 0.75F, true);
        private final Map<Long, Set<Long>> byChunk = new HashMap<>();
    }
}
