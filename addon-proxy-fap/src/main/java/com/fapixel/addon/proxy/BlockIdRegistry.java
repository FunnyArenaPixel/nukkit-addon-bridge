package com.fapixel.addon.proxy;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.easecation.bridge.core.BridgeLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 方块 runtime ID 统一分配注册表（WDPE 端权威）。
 *
 * <p>ID 顺序分配并持久化到文件，重启后保持稳定；各 MOT 子服拿到相同
 * identifier -> id 映射，确保 fast transfer 后方块 palette 一致。</p>
 */
public class BlockIdRegistry {

    private static final int DEFAULT_START = 10000;

    private final BridgeLogger log;
    private final Path file;
    private final int startId;
    private final Map<String, Integer> allocations = new ConcurrentHashMap<>();
    private volatile int nextId;

    public BlockIdRegistry(BridgeLogger log, Path file, int startId) {
        this.log = log;
        this.file = file;
        this.startId = Math.max(startId, DEFAULT_START);
        load();
    }

    private void load() {
        if (file == null || !Files.exists(file)) {
            nextId = startId;
            return;
        }
        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.enable(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS);
            Map<String, Integer> loaded = mapper.readValue(
                    Files.readString(file, StandardCharsets.UTF_8),
                    new TypeReference<HashMap<String, Integer>>() {});
            allocations.putAll(loaded);
            int max = loaded.values().stream().mapToInt(Integer::intValue).max().orElse(startId - 1);
            nextId = Math.max(startId, max + 1);
            log.info("[AddonProxy] Loaded " + allocations.size() + " block ID allocation(s), next=" + nextId);
        } catch (IOException e) {
            log.warning("[AddonProxy] Failed to load block IDs from " + file + ": " + e.getMessage());
            nextId = startId;
        }
    }

    /**
     * 为 identifier 分配 ID（已存在则复用）。
     */
    public synchronized int allocate(String identifier) {
        Integer existing = allocations.get(identifier);
        if (existing != null) {
            return existing;
        }
        int id = nextId++;
        allocations.put(identifier, id);
        persist();
        return id;
    }

    /**
     * 预置已存在的分配（reload 时保持稳定）。
     */
    public synchronized void applyAll(Map<String, Integer> existing) {
        boolean changed = false;
        for (Map.Entry<String, Integer> e : existing.entrySet()) {
            if (allocations.putIfAbsent(e.getKey(), e.getValue()) == null) {
                nextId = Math.max(nextId, e.getValue() + 1);
                changed = true;
            }
        }
        if (changed) {
            persist();
        }
    }

    public Integer get(String identifier) {
        return allocations.get(identifier);
    }

    public Map<String, Integer> getAll() {
        return new HashMap<>(allocations);
    }

    private void persist() {
        if (file == null) {
            return;
        }
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            ObjectMapper mapper = new ObjectMapper();
            mapper.enable(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS);
            Path tmp = file.resolveSibling(file.getFileName().toString() + ".tmp");
            Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(new HashMap<>(allocations)), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
        } catch (IOException e) {
            log.warning("[AddonProxy] Failed to persist block IDs: " + e.getMessage());
        }
    }
}
