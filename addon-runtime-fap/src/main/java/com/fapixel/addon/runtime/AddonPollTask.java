package com.fapixel.addon.runtime;

import net.easecation.bridge.core.BridgeLogger;
import net.easecation.bridge.protocol.AddonHttp;
import net.easecation.bridge.protocol.AddonSnapshot;

/**
 * 后台轮询任务：定期向 WDPE 查询 revision，变化时重拉快照。
 */
public class AddonPollTask implements Runnable {

    private final BridgeLogger log;
    private final AddonSnapshotClient client;
    private final AddonRegistrar registrar;
    private final String serverId;
    private final boolean autoReapply;
    private final long pollIntervalMillis;

    private volatile boolean running = true;
    private Thread thread;

    public AddonPollTask(BridgeLogger log,
                         AddonSnapshotClient client,
                         AddonRegistrar registrar,
                         String serverId,
                         boolean autoReapply,
                         long pollIntervalMillis) {
        this.log = log;
        this.client = client;
        this.registrar = registrar;
        this.serverId = serverId;
        this.autoReapply = autoReapply;
        this.pollIntervalMillis = pollIntervalMillis;
    }

    public void start() {
        thread = new Thread(this, "addon-runtime-poll");
        thread.setDaemon(true);
        thread.start();
    }

    public void shutdown() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    @Override
    public void run() {
        while (running) {
            try {
                Thread.sleep(pollIntervalMillis);
            } catch (InterruptedException e) {
                break;
            }
            if (!running) {
                break;
            }
            try {
                pollOnce();
            } catch (Exception e) {
                log.debug("Addon poll error: " + e.getMessage());
            }
        }
    }

    private void pollOnce() {
        AddonHttp.RevisionInfo revisionInfo = client.fetchRevision();
        if (revisionInfo == null) {
            log.warning("[AddonRuntime] WDPE addon-proxy 不可达，等待下次轮询...");
            return;
        }
        if (revisionInfo.schemaVersion() != net.easecation.bridge.protocol.Schema.SCHEMA_VERSION) {
            log.warning("[AddonRuntime] WDPE schema 版本不匹配: proxy=" + revisionInfo.schemaVersion()
                    + ", runtime=" + net.easecation.bridge.protocol.Schema.SCHEMA_VERSION);
            return;
        }
        String remote = revisionInfo.revision();
        if (remote.equals(registrar.appliedRevision())) {
            return;
        }

        log.info("[AddonRuntime] 检测到 addon 快照变化: " + registrar.appliedRevision() + " -> " + remote);
        if (!autoReapply) {
            log.warning("[AddonRuntime] 新快照未自动应用（sync.auto-reapply=false）。"
                    + " 请重启服务器以应用，或执行 /addonruntime reload");
            return;
        }

        AddonSnapshot snapshot = client.fetchSnapshot();
        if (snapshot == null) {
            log.warning("[AddonRuntime] 拉取新快照失败，保留当前注册状态");
            return;
        }
        AddonRegistrar.RegistrationResult result = registrar.apply(snapshot);
        client.postAck(registrar.buildAck(serverId, result));
        if (result.success()) {
            log.info("[AddonRuntime] 快照重新应用完成: " + remote);
        } else {
            log.error("[AddonRuntime] 快照重新应用失败: " + result.message());
        }
    }
}
