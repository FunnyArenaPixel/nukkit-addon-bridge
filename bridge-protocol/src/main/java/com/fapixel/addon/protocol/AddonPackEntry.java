package com.fapixel.addon.protocol;

import net.easecation.bridge.core.BlockDef;
import net.easecation.bridge.core.EntityDef;
import net.easecation.bridge.core.ItemDef;
import net.easecation.bridge.core.Manifest;
import net.easecation.bridge.core.PackType;

import java.util.List;
import java.util.Map;

/**
 * 单个 addon 包的注册快照条目。
 * <p>
 * 由 WDPE 端(addon-proxy)在解析完行为包后生成，经 HTTP 数据面下发；
 * MOT 端(addon-runtime)反序列化后直接喂给注册器。
 * <p>
 * 复用 addon-bridge-core 的 {@link ItemDef}/{@link BlockDef}/{@link EntityDef}
 * 作为注册数据载体（它们内部引用的 DTO 已带 Jackson 注解，可跨进程传输）。
 *
 * @param packUuid             manifest header.uuid
 * @param packName             包名（来自文件/目录名）
 * @param packVersion          语义化版本字符串
 * @param packType             包类型（RESOURCE/BEHAVIOR）
 * @param manifest             manifest 模型（元信息）
 * @param items                自定义物品定义
 * @param blocks               自定义方块定义
 * @param entities             自定义实体定义
 * @param blockIdAllocations   WDPE 统一分配的方块 ID 表（identifier -> runtime id >= 10000）
 */
public record AddonPackEntry(
        String packUuid,
        String packName,
        String packVersion,
        PackType packType,
        Manifest manifest,
        List<ItemDef> items,
        List<BlockDef> blocks,
        List<EntityDef> entities,
        Map<String, Integer> blockIdAllocations
) {}
