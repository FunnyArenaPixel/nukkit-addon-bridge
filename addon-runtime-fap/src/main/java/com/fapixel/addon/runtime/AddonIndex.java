package com.fapixel.addon.runtime;

import net.easecation.bridge.core.BlockDef;
import net.easecation.bridge.core.EntityDef;
import net.easecation.bridge.core.ItemDef;
import net.easecation.bridge.core.dto.block.v1_21_60.Component;
import net.easecation.bridge.core.dto.block.v1_21_60.Geometry;
import net.easecation.bridge.core.dto.block.v1_21_60.MaterialInstancesValue;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 已注册 addon 的查询索引：元信息、名称映射、ID 反查。
 */
public class AddonIndex {

    private final Map<String, ItemDef> itemsById;
    private final Map<String, BlockDef> blocksById;
    private final Map<String, EntityDef> entitiesById;
    private final Map<String, Integer> blockIdsByIdentifier;
    private final Map<Integer, String> identifiersByBlockId;
    private final Map<String, String> displayNames;

    public AddonIndex(List<ItemDef> items,
                      List<BlockDef> blocks,
                      List<EntityDef> entities,
                      Map<String, Integer> blockIds,
                      Map<String, String> displayNames) {
        Map<String, ItemDef> i = new HashMap<>();
        for (ItemDef d : items) {
            i.put(d.id(), d);
        }
        Map<String, BlockDef> b = new HashMap<>();
        for (BlockDef d : blocks) {
            b.put(d.id(), d);
        }
        Map<String, EntityDef> e = new HashMap<>();
        for (EntityDef d : entities) {
            e.put(d.id(), d);
        }
        Map<String, Integer> ids = new HashMap<>(blockIds);
        Map<Integer, String> idsReverse = new HashMap<>();
        ids.forEach((k, v) -> idsReverse.put(v, k));

        Map<String, String> names = new HashMap<>();
        displayNames.forEach(names::put);
        // item display name
        for (ItemDef d : items) {
            String n = extractItemDisplayName(d);
            if (n != null) {
                names.put(d.id(), n);
            }
        }
        // block display name
        for (BlockDef d : blocks) {
            String n = extractBlockDisplayName(d);
            if (n != null) {
                names.put(d.id(), n);
            }
        }

        this.itemsById = Collections.unmodifiableMap(i);
        this.blocksById = Collections.unmodifiableMap(b);
        this.entitiesById = Collections.unmodifiableMap(e);
        this.blockIdsByIdentifier = Collections.unmodifiableMap(ids);
        this.identifiersByBlockId = Collections.unmodifiableMap(idsReverse);
        this.displayNames = Collections.unmodifiableMap(names);
    }

    public ItemDef item(String identifier) {
        return itemsById.get(identifier);
    }

    public BlockDef block(String identifier) {
        return blocksById.get(identifier);
    }

    public EntityDef entity(String identifier) {
        return entitiesById.get(identifier);
    }

    /** WDPE 统一分配的方块 runtime ID（无则 null）。 */
    public Integer blockId(String identifier) {
        return blockIdsByIdentifier.get(identifier);
    }

    public String identifierByBlockId(int id) {
        return identifiersByBlockId.get(id);
    }

    public String displayName(String identifier) {
        return displayNames.get(identifier);
    }

    public Map<String, ItemDef> items() {
        return itemsById;
    }

    public Map<String, BlockDef> blocks() {
        return blocksById;
    }

    public Map<String, EntityDef> entities() {
        return entitiesById;
    }

    public Map<String, Integer> blockIdAllocations() {
        return blockIdsByIdentifier;
    }

    private static String extractItemDisplayName(ItemDef d) {
        if (d.isLegacy()) {
            return null;
        }
        if (d.componentComponents() != null
                && d.componentComponents().minecraft_displayName() != null) {
            return d.componentComponents().minecraft_displayName().value();
        }
        return null;
    }

    private static String extractBlockDisplayName(BlockDef d) {
        Component components = d.components();
        if (components != null && components.minecraft_displayName() != null) {
            return components.minecraft_displayName();
        }
        return null;
    }

    /** 供未来扩展：解析 geometry / 材质引用等（当前未使用）。 */
    @SuppressWarnings("unused")
    private static String extractGeometry(BlockDef d) {
        Component components = d.components();
        if (components != null && components.minecraft_geometry() != null) {
            Geometry g = components.minecraft_geometry();
            if (g instanceof Geometry.Geometry_Variant0 v0) {
                return v0.value();
            } else if (g instanceof Geometry.Geometry_Variant1 v1) {
                return v1.identifier();
            }
        }
        return null;
    }

    /** 供未来扩展。 */
    @SuppressWarnings("unused")
    private static String extractMaterial(BlockDef d) {
        Component components = d.components();
        if (components != null && components.minecraft_materialInstances() != null) {
            MaterialInstancesValue v = components.minecraft_materialInstances().get("*");
            if (v instanceof MaterialInstancesValue.MaterialInstancesValue_Variant0 v0) {
                return v0.value();
            } else if (v instanceof MaterialInstancesValue.MaterialInstancesValue_Variant1 v1) {
                return v1.texture();
            }
        }
        return null;
    }
}
