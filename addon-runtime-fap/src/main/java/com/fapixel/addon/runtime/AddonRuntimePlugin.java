package com.fapixel.addon.runtime;

import cn.nukkit.plugin.PluginBase;
import net.easecation.bridge.core.BridgeLoggerHolder;
import net.easecation.bridge.protocol.AddonSnapshot;

/**
 * MOT 侧 addon 注册运行时。
 *
 * <p>职责（与 WDPE addon-proxy 协作，两段式架构的“注册执行器”）：</p>
 * <ol>
 *   <li>onLoad 阶段同步从 WDPE 拉取 addon 注册快照并注册
 *       （MOT 在 enablePlugins(STARTUP) 后会 closeRegistry，注册必须赶在 onLoad 内完成）；</li>
 *   <li>后台轮询 revision，变化时按配置自动重应用或提示重启；</li>
 *   <li>提供 {@link AddonRuntimeApi} 供其他插件查询已注册内容。</li>
 * </ol>
 *
 * <p>部署约束：WDPE addon-proxy 必须先于本插件所在子服启动。</p>
 */
public final class AddonRuntimePlugin extends PluginBase {

    private AddonSnapshotClient client;
    private AddonRegistrar registrar;
    private AddonPollTask pollTask;
    private String serverId;

    @Override
    public void onLoad() {
        AddonRuntimeApi.setPlugin(this);
        BridgeLoggerHolder.setLogger(new NukkitLoggerAdapter(getLogger()));

        try {
            saveDefaultConfig();

            String baseUrl = getConfig().getString("proxy.base-url", "http://127.0.0.1:24241");
            String token = getConfig().getString("proxy.token", "");
            this.serverId = getConfig().getString("proxy.server-id", "mot-1");
            int startupTimeoutMs = getConfig().getInt("sync.startup-timeout-ms", 20000);
            boolean autoReapply = getConfig().getBoolean("sync.auto-reapply", false);
            boolean registerBlocks = getConfig().getBoolean("registration.register-blocks", true);
            boolean registerItems = getConfig().getBoolean("registration.register-items", true);
            // 网易 BP 实体由客户端本地注册，服务端注册会触发 side-by-side 校验崩溃，默认关闭
            boolean registerEntities = getConfig().getBoolean("registration.register-entities", false);

            this.client = new AddonSnapshotClient(BridgeLoggerHolder.getLogger(), baseUrl, token);
            this.registrar = new AddonRegistrar(
                    BridgeLoggerHolder.getLogger(), registerBlocks, registerItems, registerEntities);

            getLogger().info("AddonRuntime: pulling snapshot from " + baseUrl
                    + " (timeout " + startupTimeoutMs + "ms)...");

            AddonSnapshot snapshot = fetchWithRetry(startupTimeoutMs);
            if (snapshot == null) {
                getLogger().error("[AddonRuntime] 无法从 WDPE addon-proxy 拉取初始快照。"
                        + " 请确认 addon-proxy 已启动且 base-url 正确，然后重启本服务器。");
                getLogger().error("[AddonRuntime] 本服务器将不注册任何 addon 内容。");
                return;
            }

            AddonRegistrar.RegistrationResult result = registrar.apply(snapshot);
            if (result.success()) {
                client.postAck(registrar.buildAck(serverId, result));
                getLogger().info("[AddonRuntime] 初始注册完成, revision=" + registrar.appliedRevision());
                AddonRuntimeApi.fireReady();
            } else {
                client.postAck(registrar.buildAck(serverId, result));
                getLogger().error("[AddonRuntime] 初始注册失败: " + result.message());
            }

            // 轮询始终运行：用于检测变化并（按配置）重应用
            long pollIntervalSeconds = getConfig().getInt("sync.poll-interval-seconds", 10);
            this.pollTask = new AddonPollTask(
                    BridgeLoggerHolder.getLogger(), client, registrar, serverId,
                    autoReapply, pollIntervalSeconds * 1000L);

        } catch (Throwable t) {
            getLogger().error("[AddonRuntime] 初始化失败: " + t.getMessage(), t);
        }
    }

    @Override
    public void onEnable() {
        if (pollTask != null) {
            pollTask.start();
            getLogger().info("[AddonRuntime] 轮询已启动（间隔 "
                    + getConfig().getInt("sync.poll-interval-seconds", 10) + "s）");
        }
        getServer().getCommandMap().register("addonruntime", new AddonRuntimeCommand(this));
    }

    @Override
    public void onDisable() {
        if (pollTask != null) {
            pollTask.shutdown();
        }
    }

    /**
     * 同步拉取初始快照（指数退避重试直到成功或超时）。
     */
    private AddonSnapshot fetchWithRetry(int timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        int attempt = 0;
        long backoff = 500;
        while (System.currentTimeMillis() < deadline) {
            attempt++;
            var revisionInfo = client.fetchRevision();
            if (revisionInfo != null && revisionInfo.schemaVersion() == net.easecation.bridge.protocol.Schema.SCHEMA_VERSION) {
                AddonSnapshot snapshot = client.fetchSnapshot();
                if (snapshot != null) {
                    getLogger().info("[AddonRuntime] 拉取成功（第 " + attempt + " 次尝试），"
                            + "packs=" + snapshot.packs().size() + ", revision=" + snapshot.revision());
                    return snapshot;
                }
            }
            long remain = deadline - System.currentTimeMillis();
            String cause = client.lastError();
            getLogger().warning("[AddonRuntime] 拉取失败（第 " + attempt + " 次尝试，剩余 "
                    + Math.max(0, remain) + "ms）"
                    + (cause.isEmpty() ? "" : "，原因: " + cause));
            long wait = Math.min(backoff, 3000);
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            backoff *= 2;
        }
        getLogger().warning("[AddonRuntime] 拉取初始快照超时（" + timeoutMs + "ms）"
                + (client.lastError().isEmpty() ? "" : "，最后原因: " + client.lastError()));
        return null;
    }

    /**
     * 手动重新拉取并应用快照（命令触发）。
     */
    public void reload() {
        getLogger().info("[AddonRuntime] 手动重载快照...");
        AddonSnapshot snapshot = client.fetchSnapshot();
        if (snapshot == null) {
            getLogger().error("[AddonRuntime] 快照拉取失败");
            return;
        }
        AddonRegistrar.RegistrationResult result = registrar.apply(snapshot);
        client.postAck(registrar.buildAck(serverId, result));
        if (result.success()) {
            AddonRuntimeApi.fireReady();
        }
        getLogger().info("[AddonRuntime] 重载完成, success=" + result.success()
                + ", blocks=" + result.registeredBlocks()
                + ", items=" + result.registeredItems()
                + ", entities=" + result.registeredEntities());
    }

    public AddonRegistrar getRegistrar() {
        return registrar;
    }

    public AddonIndex getIndex() {
        return registrar != null ? registrar.index() : new AddonIndex(
                java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.Map.of(), java.util.Map.of());
    }
}
