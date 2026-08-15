package com.fapixel.addon.proxy;

import dev.waterdog.waterdogpe.event.defaults.ProxyStartEvent;
import dev.waterdog.waterdogpe.event.defaults.ResourcePacksRebuildEvent;
import dev.waterdog.waterdogpe.packs.PackManager;
import dev.waterdog.waterdogpe.packs.types.ResourcePack;
import dev.waterdog.waterdogpe.packs.types.ZipResourcePack;
import net.easecation.bridge.core.BridgeLogger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把 addon 包注册进 WDPE 全局 PackManager，使客户端在握手时可下载。
 *
 * <p>时序约束（与 RPBridge 同源）：onEnable 阶段注册会被随后
 * {@code PackManager.buildPacks()} 的全新 HashMap 清空，因此注册推迟到
 * {@link ProxyStartEvent}（并在 {@link ResourcePacksRebuildEvent} 时重注册）。
 * PackManager.packs 非线程安全，所有注册必须在主 tick 线程执行。</p>
 */
public class PackManagerBridge {

    private final BridgeLogger log;
    private final PackManager packManager;
    private final AddonRepository repository;
    private final boolean pushAddonPacks;

    // packUuid -> 已注册的 ResourcePack（用于 unregister）
    private final Map<String, ResourcePack> registered = new LinkedHashMap<>();

    public PackManagerBridge(BridgeLogger log, PackManager packManager,
                             AddonRepository repository, boolean pushAddonPacks) {
        this.log = log;
        this.packManager = packManager;
        this.repository = repository;
        this.pushAddonPacks = pushAddonPacks;
    }

    /**
     * 幂等注册全部 addon 包到 PackManager。
     * <p>
     * <b>必须在主 tick 线程调用</b>（事件回调中用 scheduleDelayed 转发）。
     * <p>
     * 幂等关键：<b>绝不先 unregister</b>。PackManager.registerPack 对已存在的包
     * 返回 false 且不会触发 rebuildPackets，因此 rebuild 事件 -> registerAll ->
     * 全部已存在 -> 无事发生，循环自然终止；若先 unregister，每次注册都会
     * 触发 rebuild 事件 -> 再次 registerAll -> 无限循环刷屏（已踩坑）。
     */
    public void registerAll() {
        if (!pushAddonPacks) {
            log.info("[AddonProxy] Pack pushing disabled, skipping PackManager registration");
            return;
        }
        for (Map.Entry<String, Path> e : repository.packFiles().entrySet()) {
            registerOne(e.getKey(), e.getValue());
        }
        log.debug("[AddonProxy] PackManager registration done, packs=" + registered.size());
    }

    /**
     * 全量替换（reload 场景）：先注销旧包再幂等注册新包。
     * 同样必须在主线程调用。注销会触发一次 rebuild 事件，随后的幂等注册不会死循环。
     */
    public void replaceAll() {
        if (!pushAddonPacks) {
            return;
        }
        unregisterAll();
        registerAll();
        log.info("[AddonProxy] PackManager replace done, packs=" + registered.size());
    }

    private void registerOne(String packUuid, Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                log.warning("[AddonProxy] Pack file missing: " + file);
                return;
            }
            ZipResourcePack pack = new ZipResourcePack(file);
            if (!pack.loadManifest() || !pack.getPackManifest().validate()) {
                log.warning("[AddonProxy] Invalid manifest for pack: " + file);
                try {
                    pack.close();
                } catch (IOException ignored) {}
                return;
            }
            pack.setContentKey("");

            long cacheSizeMb = dev.waterdog.waterdogpe.ProxyServer.getInstance()
                    .getConfiguration().getPackCacheSize();
            if (cacheSizeMb >= pack.getPackSize() / (1024L * 1024L)) {
                pack.saveToCache();
            }

            if (packManager.registerPack(pack)) {
                registered.put(packUuid, pack);
                log.info("[AddonProxy] Registered pack to PackManager: "
                        + pack.getPackName() + " (" + packUuid + ", type=" + pack.getType() + ")");
            } else {
                // 已存在（全局包或重复注册），用 PackManager 中已有的实例
                try {
                    pack.close();
                } catch (IOException ignored) {}
                ResourcePack existing = packManager.getPacks().get(pack.getPackId());
                if (existing != null) {
                    registered.put(packUuid, existing);
                }
                log.debug("[AddonProxy] Pack already registered: " + packUuid);
            }
        } catch (Exception ex) {
            log.error("[AddonProxy] Failed to register pack " + packUuid + ": " + ex.getMessage());
        }
    }

    private void unregisterAll() {
        for (Map.Entry<String, ResourcePack> e : registered.entrySet()) {
            try {
                if (packManager.unregisterPack(e.getValue().getPackId())) {
                    log.debug("[AddonProxy] Unregistered pack: " + e.getKey());
                }
            } catch (Exception ex) {
                log.debug("[AddonProxy] Failed to unregister pack " + e.getKey() + ": " + ex.getMessage());
            }
        }
        registered.clear();
    }
}
