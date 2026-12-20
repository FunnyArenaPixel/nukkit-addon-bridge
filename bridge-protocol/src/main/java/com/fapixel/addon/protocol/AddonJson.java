package com.fapixel.addon.protocol;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import net.easecation.bridge.core.BlockDef;
import net.easecation.bridge.core.EntityDef;
import net.easecation.bridge.core.ItemDef;
import net.easecation.bridge.core.Manifest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 快照 JSON 编解码帮助类。
 *
 * <p>序列化采用紧凑格式；反序列化采用<b>逐条容错</b>策略：
 * items/blocks/entities 数组中单条记录解析失败（DTO 多态推断失败、
 * 未知字段结构等）仅跳过该条并记录原因，不使整个快照失效——
 * 保证某个写法怪异的组件不会阻断其余 addon 的注册。</p>
 */
public final class AddonJson {
    private static final ObjectMapper MAPPER = createMapper();

    private AddonJson() {}

    private static ObjectMapper createMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        // 与 AddonParser 保持一致：网易 addon JSON 带注释头
        mapper.enable(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS);
        return mapper;
    }

    /** 序列化快照为紧凑 JSON。 */
    public static String toJson(AddonSnapshot snapshot) throws JsonProcessingException {
        return MAPPER.writeValueAsString(snapshot);
    }

    /** 序列化任意对象为紧凑 JSON。 */
    public static String toJson(Object value) throws JsonProcessingException {
        return MAPPER.writeValueAsString(value);
    }

    /** 反序列化 RevisionInfo。 */
    public static AddonHttp.RevisionInfo readRevision(String json) throws JsonProcessingException {
        return MAPPER.readValue(json, AddonHttp.RevisionInfo.class);
    }

    /**
     * 容错反序列化快照。
     *
     * @param json 快照 JSON
     * @param log  日志回调（null 时静默）
     * @return 解析后的快照；根本性失败（JSON 结构损坏）返回 null
     */
    public static AddonSnapshot readSnapshot(String json, SnapshotLog log) {
        try {
            JsonNode root = MAPPER.readTree(json);
            ObjectNode snapshotNode = (ObjectNode) root;

            int schemaVersion = snapshotNode.path("schemaVersion").asInt(0);
            String revision = snapshotNode.path("revision").asText("");
            long generatedAt = snapshotNode.path("generatedAt").asLong(0);

            List<AddonPackEntry> packs = new ArrayList<>();
            ArrayNode packsNode = (ArrayNode) snapshotNode.path("packs");
            for (JsonNode packNode : packsNode) {
                AddonPackEntry entry = parsePackEntry((ObjectNode) packNode, log);
                if (entry != null) {
                    packs.add(entry);
                }
            }
            return new AddonSnapshot(schemaVersion, revision, generatedAt, packs);
        } catch (Exception e) {
            if (log != null) {
                log.warn("Failed to parse addon snapshot: " + e.getMessage());
            }
            return null;
        }
    }

    private static AddonPackEntry parsePackEntry(ObjectNode node, SnapshotLog log) {
        String packUuid = node.path("packUuid").asText("");
        String packName = node.path("packName").asText("");
        String packVersion = node.path("packVersion").asText("");
        String packTypeStr = node.path("packType").asText("BEHAVIOR");
        net.easecation.bridge.core.PackType packType;
        try {
            packType = net.easecation.bridge.core.PackType.valueOf(packTypeStr);
        } catch (IllegalArgumentException e) {
            packType = net.easecation.bridge.core.PackType.BEHAVIOR;
        }

        Manifest manifest = readValue(node.get("manifest"), Manifest.class, log, packName + ".manifest");
        List<ItemDef> items = readList(node.get("items"), ItemDef.class, log, packName + ".items");
        List<BlockDef> blocks = readList(node.get("blocks"), BlockDef.class, log, packName + ".blocks");
        List<EntityDef> entities = readList(node.get("entities"), EntityDef.class, log, packName + ".entities");

        Map<String, Integer> blockIdAllocations = null;
        if (node.hasNonNull("blockIdAllocations")) {
            blockIdAllocations = MAPPER.convertValue(
                    node.get("blockIdAllocations"),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() {});
        }

        return new AddonPackEntry(
                packUuid, packName, packVersion, packType, manifest,
                items, blocks, entities,
                blockIdAllocations != null ? blockIdAllocations : Map.of());
    }

    private static <T> List<T> readList(JsonNode array, Class<T> type, SnapshotLog log, String context) {
        List<T> result = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return result;
        }
        for (JsonNode node : array) {
            try {
                result.add(MAPPER.treeToValue(node, type));
            } catch (Exception e) {
                if (log != null) {
                    log.warn("Skipped one entry in " + context + " ("
                            + type.getSimpleName() + "): " + e.getMessage());
                }
            }
        }
        return result;
    }

    private static <T> T readValue(JsonNode node, Class<T> type, SnapshotLog log, String context) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return MAPPER.treeToValue(node, type);
        } catch (Exception e) {
            if (log != null) {
                log.warn("Failed to parse " + context + ": " + e.getMessage());
            }
            return null;
        }
    }

    /**
     * 计算快照内容 SHA-256 的十六进制前缀作为 revision。
     */
    public static String computeRevision(AddonSnapshot snapshot) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(AddonJson.toJson(new AddonSnapshot(snapshot.schemaVersion(), "", 0L, snapshot.packs())).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i] & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return Long.toHexString(snapshot.generatedAt());
        }
    }

    /** 快照容错解析时的日志回调。 */
    public interface SnapshotLog {
        void warn(String message);
    }
}
