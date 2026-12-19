package com.xiaofusu.modmind.ai.path;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Main-thread chunk write counter used by Layered path snapshots and result
 * caches. The narrow LevelChunk.setBlockState hook only increments a counter;
 * it never changes the write result. See docs/architecture/mob-ai.md §7.3.
 */
public final class ChunkVersions {
    private static final Map<ServerLevel, LevelState> LEVELS = new WeakHashMap<>();

    private ChunkVersions() {
    }

    public static long version(ServerLevel level, int chunkX, int chunkZ) {
        synchronized (LEVELS) {
            return state(level).versions.getOrDefault(ChunkPos.asLong(chunkX, chunkZ), 0L);
        }
    }

    public static void onBlockChanged(Level level, ChunkPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        if (!MobMindConfig.ENABLE_LAYERED_PATHFINDING.getAsBoolean()
                && !PathSnapshotCache.hasSections(serverLevel)
                && !LayeredPathService.hasCachedResults()) {
            return;
        }

        long key = pos.toLong();
        synchronized (LEVELS) {
            LevelState state = state(serverLevel);
            state.versions.put(key, state.versions.getOrDefault(key, 0L) + 1L);
        }

        PathSnapshotCache.onChunkChanged(serverLevel, pos);
    }

    public static void onChunkUnload(ServerLevel level, ChunkPos pos) {
        long key = pos.toLong();
        synchronized (LEVELS) {
            LevelState state = state(level);
            // Keep the version entry as a tombstone so a reloaded chunk cannot
            // validate an old in-flight completion by restarting at zero.
            state.versions.put(key, state.versions.getOrDefault(key, 0L) + 1L);
        }

        PathSnapshotCache.onChunkChanged(level, pos);
    }

    public static Map<Long, Long> capture(
            ServerLevel level,
            int minChunkX,
            int maxChunkX,
            int minChunkZ,
            int maxChunkZ) {
        Map<Long, Long> captured = new HashMap<>();
        synchronized (LEVELS) {
            LevelState state = state(level);
            for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    long key = ChunkPos.asLong(chunkX, chunkZ);
                    captured.put(key, state.versions.getOrDefault(key, 0L));
                }
            }
        }

        return Map.copyOf(captured);
    }

    public static boolean matches(ServerLevel level, Map<Long, Long> captured) {
        synchronized (LEVELS) {
            LevelState state = state(level);
            for (Map.Entry<Long, Long> entry : captured.entrySet()) {
                if (state.versions.getOrDefault(entry.getKey(), 0L) != entry.getValue()) {
                    return false;
                }
            }
        }

        return true;
    }

    public static void onLevelUnload(ServerLevel level) {
        synchronized (LEVELS) {
            LEVELS.remove(level);
        }

        PathSnapshotCache.onLevelUnload(level);
        LayeredPathService.onLevelUnload(level);
    }

    public static void onServerStopping() {
        synchronized (LEVELS) {
            LEVELS.clear();
        }
    }

    private static LevelState state(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new LevelState());
    }

    private static final class LevelState {
        private final Map<Long, Long> versions = new HashMap<>();
    }
}
