package com.fapixel.addon.proxy;

import dev.waterdog.waterdogpe.event.defaults.ProxyStartEvent;
import dev.waterdog.waterdogpe.event.defaults.ResourcePacksRebuildEvent;
import dev.waterdog.waterdogpe.plugin.Plugin;
import net.easecation.bridge.core.BridgeLoggerHolder;

import java.io.File;
import java.nio.file.Path;

/**
 * WDPE 侧 addon 仓库与数据面插件。
 *
 * <p>职责（两段式架构的“解析中心 + 包持有者”）：</p>
 * <ol>
 *   <li>addon 文件唯一持有者：扫描/解析/重打包（复用 addon-bridge-core）；</li>
 *   <li>统一分配方块 runtime ID 并持久化；</li>
 *   <li>HTTP 数据面：向 MOT addon-runtime 提供 revision/快照并接收 ack；</li>
 *   <li>把 addon 包注册进 WDPE PackManager，客户端握手时下载。</li>
 * </ol>
 */
public final class AddonProxyPlugin extends Plugin {

    private AddonRepository repository;
    private BlockIdRegistry blockIdRegistry;
    private HttpDataServer httpServer;
    private PackManagerBridge packManagerBridge;
    private String httpHost;
    private int httpPort;

    @Override
    public void onEnable() {
        loadConfig();
        BridgeLoggerHolder.setLogger(new ProxyLoggerAdapter(getLogger()));

        try {
            String addonsDir = getConfig().getString("addons.directory", "addons");
            boolean autoScan = getConfig().getBoolean("addons.auto-scan", true);

            httpHost = getConfig().getString("http.host", "0.0.0.0");
            httpPort = getConfig().getInt("http.port", 24241);
            String token = getConfig().getString("http.token", "");

            boolean pushAddonPacks = getConfig().getBoolean("packs.push-addon-packs", true);
            String blockIdFile = getConfig().getString("ids.block-id-file", "block-ids.json");
            int blockIdStart = getConfig().getInt("ids.block-id-start", 10000);

            Path dataFolder = getDataFolder().toPath();
            File addonsRoot = new File(getDataFolder(), addonsDir);

            this.blockIdRegistry = new BlockIdRegistry(
                    BridgeLoggerHolder.getLogger(), dataFolder.resolve(blockIdFile), blockIdStart);
            this.repository = new AddonRepository(
                    BridgeLoggerHolder.getLogger(), blockIdRegistry, addonsRoot, dataFolder);
            this.packManagerBridge = new PackManagerBridge(
                    BridgeLoggerHolder.getLogger(), getProxy().getPackManager(),
                    repository, pushAddonPacks);

            if (autoScan) {
                repository.scan();
            }

            this.httpServer = new HttpDataServer(
                    BridgeLoggerHolder.getLogger(), repository, httpHost, httpPort, token);
            httpServer.start();

            getProxy().getCommandMap().registerCommand(new AddonProxyCommand(this));

            // 包注册延后到 PackManager 构建完成后（主线程执行）
            getProxy().getEventManager().subscribe(ProxyStartEvent.class, this::onProxyStart);
            getProxy().getEventManager().subscribe(ResourcePacksRebuildEvent.class, this::onPacksRebuild);

            int packCount = repository.snapshot() != null ? repository.snapshot().packs().size() : 0;
            getLogger().info("AddonProxy enabled! packs=" + packCount
                    + ", http=" + httpHost + ":" + httpPort);

        } catch (Throwable t) {
            getLogger().error("AddonProxy failed to enable: " + t.getMessage(), t);
        }
    }

    private void onProxyStart(ProxyStartEvent event) {
        // @AsyncEvent 在异步线程派发，PackManager.packs 非线程安全，必须串行化到主线程
        getProxy().getScheduler().scheduleDelayed(() -> {
            try {
                packManagerBridge.registerAll();
            } catch (Throwable t) {
                getLogger().error("AddonProxy: failed to register packs", t);
            }
        }, 0);
    }

    private void onPacksRebuild(ResourcePacksRebuildEvent event) {
        getProxy().getScheduler().scheduleDelayed(() -> {
            try {
                packManagerBridge.registerAll();
            } catch (Throwable t) {
                getLogger().error("AddonProxy: failed to re-register packs", t);
            }
        }, 0);
    }

    @Override
    public void onDisable() {
        if (httpServer != null) {
            httpServer.stop();
        }
        getLogger().info("AddonProxy disabled");
    }

    /**
     * 重新扫描 addons 目录并刷新数据面快照与 PackManager 注册。
     */
    public void reload() {
        getLogger().info("AddonProxy: reloading addons...");
        boolean ok = repository.scan();
        if (!ok) {
            getLogger().error("AddonProxy: addons scan failed, keeping previous snapshot");
            return;
        }
        getProxy().getScheduler().scheduleDelayed(() -> {
            try {
                packManagerBridge.replaceAll();
            } catch (Throwable t) {
                getLogger().error("AddonProxy: failed to re-register packs on reload", t);
            }
        }, 0);
        getLogger().info("AddonProxy: reload complete, revision=" + repository.snapshot().revision());
    }

    public AddonRepository getRepository() {
        return repository;
    }

    public BlockIdRegistry getBlockIdRegistry() {
        return blockIdRegistry;
    }

    public String getHttpHost() {
        return httpHost;
    }

    public int getHttpPort() {
        return httpPort;
    }
}
