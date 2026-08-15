package com.fapixel.addon.runtime;

import net.easecation.bridge.core.BlockDef;
import net.easecation.bridge.core.EntityDef;
import net.easecation.bridge.core.ItemDef;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * AddonRuntime 对外 API 门面。
 * <p>
 * 供 NsGameBase 等游戏插件查询已注册的自定义物品/方块/实体的
 * ID、元信息与名称映射。注册完成前查询返回 null / 空集合；
 * 可通过 {@link #onReady(Consumer)} 等待注册就绪。
 * </p>
 */
public final class AddonRuntimeApi {

    private static AddonRuntimePlugin plugin;
    private static final List<Runnable> READY_HOOKS = new CopyOnWriteArrayList<>();

    private AddonRuntimeApi() {}

    static void setPlugin(AddonRuntimePlugin instance) {
        plugin = instance;
    }

    static void fireReady() {
        for (Runnable hook : READY_HOOKS) {
            try {
                hook.run();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * 注册就绪回调（快照成功应用后触发；已就绪时立即执行）。
     */
    public static void onReady(Runnable callback) {
        if (plugin != null && plugin.getRegistrar() != null && plugin.getRegistrar().isReady()) {
            callback.run();
        } else {
            READY_HOOKS.add(callback);
        }
    }

    /** 注册是否已就绪。 */
    public static boolean isReady() {
        AddonRuntimePlugin p = plugin;
        return p != null && p.getRegistrar() != null && p.getRegistrar().isReady();
    }

    /** 当前已应用的快照 revision（未就绪为空串）。 */
    public static String appliedRevision() {
        AddonRuntimePlugin p = plugin;
        return p != null && p.getRegistrar() != null ? p.getRegistrar().appliedRevision() : "";
    }

    /** WDPE 统一分配的方块 runtime ID。 */
    public static Integer getBlockId(String identifier) {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().blockId(identifier) : null;
    }

    /** 由方块 runtime ID 反查 identifier。 */
    public static String getIdentifierByBlockId(int blockId) {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().identifierByBlockId(blockId) : null;
    }

    /** 物品元信息。 */
    public static ItemDef getItemDefinition(String identifier) {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().item(identifier) : null;
    }

    /** 方块元信息。 */
    public static BlockDef getBlockDefinition(String identifier) {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().block(identifier) : null;
    }

    /** 实体元信息。 */
    public static EntityDef getEntityDefinition(String identifier) {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().entity(identifier) : null;
    }

    /** 名称映射：identifier -> displayName（物品/方块）。 */
    public static String getDisplayName(String identifier) {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().displayName(identifier) : null;
    }

    /** 全部方块 ID 分配表（identifier -> runtime id）。 */
    public static java.util.Map<String, Integer> getBlockIdAllocations() {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().blockIdAllocations() : java.util.Map.of();
    }

    /** 全部已注册物品定义。 */
    public static java.util.Map<String, ItemDef> getItems() {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().items() : java.util.Map.of();
    }

    /** 全部已注册方块定义。 */
    public static java.util.Map<String, BlockDef> getBlocks() {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().blocks() : java.util.Map.of();
    }

    /** 全部已注册实体定义。 */
    public static java.util.Map<String, EntityDef> getEntities() {
        AddonRuntimePlugin p = plugin;
        return p != null ? p.getIndex().entities() : java.util.Map.of();
    }
}
