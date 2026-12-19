package com.xiaofusu.modmind.ai.path;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import org.jspecify.annotations.Nullable;

/** Completed Layered path cache with chunk-version validation. */
final class LayeredResultCache {
    private static final int RESULT_CACHE_TTL_TICKS = 600;
    private final LinkedHashMap<LayeredPathService.CacheKey, CacheEntry> entries =
            new LinkedHashMap<>(64, 0.75F, true);

    synchronized LayeredPathService.@Nullable Outcome lookup(
            ServerLevel level,
            LayeredPathService.CacheKey key,
            long gameTime) {
        CacheEntry entry = this.entries.get(key);
        if (entry == null) {
            return null;
        }

        if (gameTime - entry.createdAtGameTime > RESULT_CACHE_TTL_TICKS
                || !ChunkVersions.matches(level, entry.versions)) {
            this.entries.remove(key);
            return null;
        }

        return new LayeredPathService.Outcome(
                entry.status,
                copyPath(entry.path),
                entry.reached,
                entry.visitedNodes,
                false);
    }

    synchronized void store(
            LayeredPathService.CacheKey key,
            PathService.Status status,
            @Nullable Path path,
            boolean reached,
            int visitedNodes,
            Map<Long, Long> versions,
            long gameTime) {
        if (status != PathService.Status.SUCCESS && status != PathService.Status.UNREACHABLE) {
            return;
        }

        this.entries.put(
                key,
                new CacheEntry(
                        key.dimension(),
                        status,
                        copyPath(path),
                        reached,
                        visitedNodes,
                        Map.copyOf(versions),
                        gameTime));
        int max = MobMindConfig.LAYERED_RESULT_CACHE_SIZE.getAsInt();
        while (this.entries.size() > max) {
            Iterator<LayeredPathService.CacheKey> iterator = this.entries.keySet().iterator();
            if (!iterator.hasNext()) {
                return;
            }

            iterator.next();
            iterator.remove();
        }
    }

    synchronized void invalidateLevel(ResourceKey<Level> dimension) {
        this.entries.entrySet().removeIf(entry -> entry.getValue().dimension.equals(dimension));
    }

    synchronized boolean isEmpty() {
        return this.entries.isEmpty();
    }

    synchronized void clear() {
        this.entries.clear();
    }

    private record CacheEntry(
            ResourceKey<Level> dimension,
            PathService.Status status,
            @Nullable Path path,
            boolean reached,
            int visitedNodes,
            Map<Long, Long> versions,
            long createdAtGameTime) {
    }

    private static @Nullable Path copyPath(@Nullable Path path) {
        if (path == null) {
            return null;
        }

        List<Node> nodes = new ArrayList<>(path.getNodeCount());
        for (int index = 0; index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            Node copy = new Node(node.x, node.y, node.z);
            copy.type = node.type;
            copy.costMalus = node.costMalus;
            copy.walkedDistance = node.walkedDistance;
            nodes.add(copy);
        }

        return new Path(nodes, path.getTarget(), path.canReach());
    }
}
