package net.easecation.bridge.pack;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.easecation.bridge.core.BridgeLoggerHolder;
import net.easecation.bridge.core.Manifest;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ZipUtil {
    private ZipUtil() {}

    public static void zipFromMap(Map<String, byte[]> files, Path outZip) throws IOException {
        Files.createDirectories(outZip.getParent());
        try (OutputStream fos = Files.newOutputStream(outZip);
             ZipOutputStream zos = new ZipOutputStream(fos)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                String name = normalize(e.getKey());
                ZipEntry entry = new ZipEntry(name);
                zos.putNextEntry(entry);
                if (e.getValue() != null) {
                    zos.write(e.getValue());
                }
                zos.closeEntry();
            }
        }
    }

    /**
     * Streams files from a directory into a ZIP archive without loading them into memory.
     * This method is memory-efficient and suitable for large resource packs.
     *
     * Special handling for manifest.json: validates and fixes missing required fields
     * (name and description in header) to ensure compatibility with Nukkit's ResourcePack loader.
     *
     * @param sourceDir The source directory to zip
     * @param outZip The output ZIP file path
     * @throws IOException If an I/O error occurs
     */
    public static void zipFromDirectory(Path sourceDir, Path outZip) throws IOException {
        zipFromDirectory(sourceDir, outZip, Set.of());
    }

    /**
     * 流式压缩目录为 ZIP，可排除指定的一级子目录。
     * <p>
     * 排除场景：BP 中的 {@code netease_items_beh/}、{@code items/} 目录——
     * 客户端会本地注册其中的自定义物品（isComponentBased=false），
     * 而 MOT 服务端也注册同名物品（isComponentBased=true），
     * 双重注册导致客户端 ItemRegistry 冲突崩溃（"出错了"）。
     * 物品定义完全由服务端下发即可。
     *
     * @param excludedTopDirs 要排除的一级子目录名（如 "netease_items_beh"）
     */
    public static void zipFromDirectory(Path sourceDir, Path outZip, Set<String> excludedTopDirs) throws IOException {
        Files.createDirectories(outZip.getParent());

        // Configure ObjectMapper to exclude null values from serialization
        // This prevents NullPointerException in Nukkit's ZippedResourcePack parser
        // which expects dependencies/metadata/capabilities to be arrays, not null
        ObjectMapper mapper = new ObjectMapper();
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        // 网易 addon 的 manifest.json 带 /* */ 注释头，必须允许注释
        mapper.enable(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS);

        Set<String> excluded = excludedTopDirs != null ? excludedTopDirs : Set.of();

        try (OutputStream fos = Files.newOutputStream(outZip);
             ZipOutputStream zos = new ZipOutputStream(fos)) {

            // Walk through all files in the directory
            Files.walk(sourceDir)
                    .filter(Files::isRegularFile)
                    .filter(filePath -> {
                        // 排除一级子目录（relativePath 的第一段）
                        String rel = normalize(sourceDir.relativize(filePath).toString());
                        int slash = rel.indexOf('/');
                        String top = slash >= 0 ? rel.substring(0, slash) : "";
                        return !excluded.contains(top);
                    })
                    .forEach(filePath -> {
                        try {
                            // Calculate relative path for ZIP entry
                            String relativePath = sourceDir.relativize(filePath).toString();
                            String normalizedPath = normalize(relativePath);

                            // Special handling for manifest.json
                            if (filePath.getFileName().toString().equals("manifest.json")) {
                                handleManifestJson(mapper, sourceDir, filePath, normalizedPath, zos);
                            } else if (isJsonFile(filePath)) {
                                String content = Files.readString(filePath, StandardCharsets.UTF_8);
                                String stripped = stripNeteaseCommentHeader(content);
                                ZipEntry entry = new ZipEntry(normalizedPath);
                                zos.putNextEntry(entry);
                                zos.write(stripped.getBytes(StandardCharsets.UTF_8));
                                zos.closeEntry();
                            } else {
                                // Create ZIP entry for regular files (binary: .mcp/.png 等原样拷贝)
                                ZipEntry entry = new ZipEntry(normalizedPath);
                                zos.putNextEntry(entry);

                                // Stream copy: reads and writes in chunks, no memory buffering
                                Files.copy(filePath, zos);

                                zos.closeEntry();
                            }
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException("Failed to zip file: " + filePath, e);
                        }
                    });
        }
    }

    private static boolean isJsonFile(Path filePath) {
        String name = filePath.getFileName().toString().toLowerCase();
        return name.endsWith(".json") || name.endsWith(".mcpjson") || name.endsWith(".bpjson");
    }

    /**
     * 剥离 JSON 斜杠星号注释头。
     * 只处理文件以斜杠星号开头且存在闭合星号斜杠的情况，其余原样返回。
     */
    public static String stripNeteaseCommentHeader(String content) {
        if (content == null) {
            return "";
        }
        String trimmed = content.trim();
        if (!trimmed.startsWith("/*")) {
            return content;
        }
        int end = trimmed.indexOf("*/");
        if (end < 0) {
            return content;
        }
        return trimmed.substring(end + 2);
    }

    /**
     * Handles manifest.json file: validates and fixes missing required fields.
     * Nukkit's ZippedResourcePack requires header.name and header.description to be present.
     * <p>
     * 关键约束：header 无需修复时<b>必须原样保留原始 JSON</b>——
     * Manifest record 序列化会丢失未建模字段（如微软版依赖的 module_name、
     * metadata.product_type 等），导致客户端依赖解析失败（资源包加载失败）。
     */
    private static void handleManifestJson(ObjectMapper mapper, Path sourceDir, Path filePath,
                                          String normalizedPath, ZipOutputStream zos) throws IOException {
        // 读取原始内容并剥离注释头
        String rawContent = stripNeteaseCommentHeader(Files.readString(filePath, StandardCharsets.UTF_8));

        // Read original manifest
        Manifest manifest = mapper.readValue(rawContent, Manifest.class);

        // Check if header needs fixing
        Manifest.Header header = manifest.header();
        String originalName = header.name();
        String originalDescription = header.description();

        boolean nameNeedsfix = (originalName == null || originalName.isEmpty());
        boolean descNeedsFix = (originalDescription == null);

        String manifestJson;
        if (nameNeedsfix || descNeedsFix) {
            // Determine final values
            String fixedName = nameNeedsfix
                ? sourceDir.getFileName().toString()
                : originalName;

            String fixedDescription = descNeedsFix
                ? "Resource Pack"
                : originalDescription;

            BridgeLoggerHolder.getLogger().info("Fixing manifest.json in " + sourceDir.getFileName());
            BridgeLoggerHolder.getLogger().info("  Original name: " + originalName + " -> Fixed: " + fixedName);
            BridgeLoggerHolder.getLogger().info("  Original description: " + originalDescription + " -> Fixed: " + fixedDescription);

            // Rebuild Header with fixed fields
            Manifest.Header fixedHeader = new Manifest.Header(
                header.uuid(),
                fixedName,
                fixedDescription,
                header.version(),
                header.minEngineVersion()
            );

            // Rebuild complete Manifest
            manifest = new Manifest(
                manifest.formatVersion(),
                fixedHeader,
                manifest.modules(),
                manifest.dependencies(),
                manifest.metadata(),
                manifest.capabilities()
            );

            manifestJson = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(manifest);
        } else {
            // 无需修复：原样保留原始 JSON，避免 record 序列化丢失未建模字段
            manifestJson = rawContent;
            BridgeLoggerHolder.getLogger().debug("manifest.json needs no fix, kept original content");
        }

        BridgeLoggerHolder.getLogger().debug("Serialized manifest.json:");
        BridgeLoggerHolder.getLogger().debug(manifestJson);

        ZipEntry entry = new ZipEntry(normalizedPath);
        zos.putNextEntry(entry);
        zos.write(manifestJson.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String normalize(String path) {
        return path.replace('\\', '/').replaceAll("^/+", "");
    }
}

