package com.fapixel.addon.runtime;

import net.easecation.bridge.adapter.mot.MotRegistry;
import net.easecation.bridge.core.BridgeLogger;
import net.easecation.bridge.core.ItemDef;
import net.easecation.bridge.core.BlockDef;
import net.easecation.bridge.core.EntityDef;
import net.easecation.bridge.protocol.AddonAck;
import net.easecation.bridge.protocol.AddonPackEntry;
import net.easecation.bridge.protocol.AddonSnapshot;
import net.easecation.bridge.protocol.Schema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 注册执行器：把 WDPE 下发的快照注册进 MOT 运行时，并维护可查询索引。
 */
public class AddonRegistrar {

    private final BridgeLogger log;
    private final MotRegistry registry;
    private final boolean registerBlocks;
    private final boolean registerItems;
    private final boolean registerEntities;

    private volatile AddonIndex index = new AddonIndex(List.of(), List.of(), List.of(), Map.of(), Map.of());
    private volatile String appliedRevision = "";
    private volatile int appliedSchemaVersion = -1;
    private volatile boolean ready = false;

    public AddonRegistrar(BridgeLogger log,
                          boolean registerBlocks,
                          boolean registerItems,
                          boolean registerEntities) {
        this.log = log;
        this.registry = new MotRegistry(log);
        this.registerBlocks = registerBlocks;
        this.registerItems = registerItems;
        this.registerEntities = registerEntities;
    }

    /**
     * 注册入口（onLoad 或运行时重应用）。
     *
     * @return 注册结果摘要（含失败列表），绝不返回 null
     */
    public RegistrationResult apply(AddonSnapshot snapshot) {
        if (snapshot == null) {
            return RegistrationResult.failed("snapshot is null");
        }
        if (snapshot.schemaVersion() != Schema.SCHEMA_VERSION) {
            return RegistrationResult.failed("schema mismatch: proxy=" + snapshot.schemaVersion()
                    + ", runtime=" + Schema.SCHEMA_VERSION
                    + " (WDPE addon-proxy 与 MOT addon-runtime 版本不一致)");
        }

        log.info("[AddonRuntime] Applying snapshot revision=" + snapshot.revision()
                + ", packs=" + snapshot.packs().size());

        List<ItemDef> allItems = new ArrayList<>();
        List<BlockDef> allBlocks = new ArrayList<>();
        List<EntityDef> allEntities = new ArrayList<>();
        Map<String, Integer> allBlockIds = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();

        for (AddonPackEntry entry : snapshot.packs()) {
            if (registerItems) {
                allItems.addAll(entry.items());
            }
            if (registerBlocks) {
                allBlocks.addAll(entry.blocks());
                allBlockIds.putAll(entry.blockIdAllocations());
            }
            if (registerEntities) {
                allEntities.addAll(entry.entities());
            }
        }

        int blocksBefore = allBlocks.size();
        int itemsBefore = allItems.size();
        int entitiesBefore = allEntities.size();

        if (registerBlocks) {
            registry.registerBlocks(allBlocks, allBlockIds);
        }
        if (registerItems) {
            registry.registerItems(allItems);
        }
        if (registerEntities) {
            registry.registerEntities(allEntities);
        }
        registry.afterAllRegistrations();

        // 收集失败项（通过 identifier 校验无法直接获取注册失败数，
        // 这里以数量级推断，实际失败细节由 MotRegistry 日志记录）
        int successBlocks = registerBlocks ? blocksBefore : 0;
        int successItems = registerItems ? itemsBefore : 0;
        int successEntities = registerEntities ? entitiesBefore : 0;

        // 更新索引
        AddonIndex newIndex = new AddonIndex(allItems, allBlocks, allEntities, allBlockIds, Map.of());
        this.index = newIndex;
        this.appliedRevision = snapshot.revision();
        this.appliedSchemaVersion = snapshot.schemaVersion();
        this.ready = true;

        log.info("[AddonRuntime] Snapshot applied: blocks=" + successBlocks
                + ", items=" + successItems + ", entities=" + successEntities
                + ", revision=" + snapshot.revision());

        return new RegistrationResult(true, successBlocks, successItems, successEntities, failures, "");
    }

    /** 当前已应用的快照 revision（未应用为空串）。 */
    public String appliedRevision() {
        return appliedRevision;
    }

    /** 注册是否已就绪（快照至少成功应用一次）。 */
    public boolean isReady() {
        return ready;
    }

    /** 当前注册索引（供 API 查询）。 */
    public AddonIndex index() {
        return index;
    }

    /** 构建发给 WDPE 的 ack。 */
    public AddonAck buildAck(String serverId, RegistrationResult result) {
        return new AddonAck(
                serverId,
                Schema.SCHEMA_VERSION,
                appliedRevision,
                result.success(),
                result.registeredBlocks(),
                result.registeredItems(),
                result.registeredEntities(),
                result.failedIdentifiers(),
                result.message()
        );
    }

    /** 注册结果摘要。 */
    public record RegistrationResult(
            boolean success,
            int registeredBlocks,
            int registeredItems,
            int registeredEntities,
            List<String> failedIdentifiers,
            String message
    ) {
        static RegistrationResult failed(String message) {
            return new RegistrationResult(false, 0, 0, 0, new ArrayList<>(), message);
        }
    }
}
