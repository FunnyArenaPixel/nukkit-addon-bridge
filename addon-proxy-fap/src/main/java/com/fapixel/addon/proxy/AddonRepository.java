package com.fapixel.addon.proxy;

import net.easecation.bridge.core.AddonPack;
import net.easecation.bridge.core.AddonParser;
import net.easecation.bridge.core.BlockDef;
import net.easecation.bridge.core.BridgeLogger;
import net.easecation.bridge.pack.ZipUtil;
import net.easecation.bridge.protocol.AddonJson;
import net.easecation.bridge.protocol.AddonPackEntry;
import net.easecation.bridge.protocol.AddonSnapshot;
import net.easecation.bridge.protocol.Schema;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * addon 仓库：WDPE 端对 addon 文件的唯一持有者。
 *
 * <p>职责：扫描 addons 目录 -> 解析（复用 addon-bridge-core）-> 目录包重打包 ->
 * 统一分配方块 ID -> 构建注册快照。快照经 HTTP 数据面供各 MOT 子服拉取。</p>
 */
public class AddonRepository {

    private final BridgeLogger log;
    private final AddonParser parser;
    private final BlockIdRegistry blockIdRegistry;
    private final File addonsRoot;
    private final Path packedDir;
    private final Path dataFolder;

    // packUuid -> 包文件（已打包/原 zip）
    private final Map<String, Path> packFiles = new LinkedHashMap<>();
    private volatile AddonSnapshot snapshot = null;

    public AddonRepository(BridgeLogger log, BlockIdRegistry blockIdRegistry,
                           File addonsRoot, Path dataFolder) {
        this.log = log;
        this.parser = new AddonParser();
        this.blockIdRegistry = blockIdRegistry;
        this.addonsRoot = addonsRoot;
        this.dataFolder = dataFolder;
        this.packedDir = dataFolder.resolve("packed");
    }

    /**
     * 扫描并解析 addons 目录（幂等：重复调用会重建内部状态）。
     *
     * @return 是否成功（目录不存在视为空仓库，返回 true）
     */
    public synchronized boolean scan() {
        packFiles.clear();
        try {
            Files.createDirectories(packedDir);
        } catch (IOException e) {
            log.warning("[AddonProxy] Cannot create packed dir: " + e.getMessage());
        }

        List<AddonPack> packs;
        try {
            packs = parser.scanAndParse(addonsRoot);
        } catch (Exception e) {
            log.error("[AddonProxy] Failed to scan addons directory: " + e.getMessage(), e);
            return false;
        }

        List<AddonPackEntry> entries = new ArrayList<>();
        Map<String, Integer> allBlockIds = new LinkedHashMap<>();

        for (AddonPack pack : packs) {
            try {
                Path filePath = ensurePackFile(pack);
                if (filePath != null) {
                    packFiles.put(pack.manifest().getUuid(), filePath);
                }

                Map<String, Integer> packBlockIds = new LinkedHashMap<>();
                for (BlockDef block : pack.blocks()) {
                    int id = blockIdRegistry.allocate(block.id());
                    packBlockIds.put(block.id(), id);
                    allBlockIds.put(block.id(), id);
                }

                AddonPackEntry entry = new AddonPackEntry(
                        pack.manifest().getUuid(),
                        pack.packName(),
                        pack.manifest().getVersion(),
                        pack.manifest().getPackType(),
                        pack.manifest(),
                        pack.items(),
                        pack.blocks(),
                        pack.entities(),
                        packBlockIds
                );
                entries.add(entry);
                log.info("[AddonProxy] Parsed pack: " + pack.packName()
                        + " (items=" + pack.items().size()
                        + ", blocks=" + pack.blocks().size()
                        + ", entities=" + pack.entities().size() + ")");
            } catch (Exception e) {
                log.error("[AddonProxy] Failed to process pack " + pack.packName() + ": " + e.getMessage());
            }
        }

        this.snapshot = new AddonSnapshot(
                Schema.SCHEMA_VERSION,
                "", // revision 稍后计算
                System.currentTimeMillis(),
                entries
        );
        // revision 基于内容哈希，无状态且可复现
        this.snapshot = new AddonSnapshot(
                snapshot.schemaVersion(),
                AddonJson.computeRevision(snapshot),
                snapshot.generatedAt(),
                snapshot.packs()
        );

        log.info("[AddonProxy] Snapshot ready: packs=" + entries.size()
                + ", blocks=" + allBlockIds.size() + ", revision=" + snapshot.revision());
        return true;
    }

    /**
     * 确保包以 zip 文件形式存在（目录包重打包到 packed/）。
     * <p>
     * 行为包打包时排除 {@code netease_items_beh/} 与 {@code items/} 目录：
     * 客户端会本地注册其中的自定义物品，与 MOT 服务端注册的
     * component-based 物品双重注册冲突，导致客户端 ItemRegistry 崩溃。
     */
    private Path ensurePackFile(AddonPack pack) throws IOException {
        if (!pack.needsPackaging()) {
            // 原 zip/mcpack 文件可直接使用
            return pack.originalPath();
        }
        // 目录包：重打包，修正 manifest（补 header.name/description，避免客户端/Nukkit 解析失败）
        String version = pack.manifest().getVersion();
        String fileName = sanitize(pack.packName()) + "-" + version + ".zip";
        Path outZip = packedDir.resolve(fileName);
        if (Files.exists(outZip)) {
            log.debug("[AddonProxy] Reusing packaged file: " + fileName);
            return outZip;
        }
        log.info("[AddonProxy] Packaging directory pack: " + pack.packName());
        if (pack.manifest().isBehaviorPack()) {
            ZipUtil.zipFromDirectory(pack.originalPath(), outZip, Set.of("netease_items_beh", "items"));
        } else {
            ZipUtil.zipFromDirectory(pack.originalPath(), outZip);
        }
        return outZip;
    }

    private static String sanitize(String s) {
        return s.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    /** 当前快照（未扫描或失败时可能为 null）。 */
    public AddonSnapshot snapshot() {
        return snapshot;
    }

    /** 包文件路径（packUuid -> zip/mcpack 文件）。 */
    public Map<String, Path> packFiles() {
        return new LinkedHashMap<>(packFiles);
    }

    public File addonsRoot() {
        return addonsRoot;
    }
}
