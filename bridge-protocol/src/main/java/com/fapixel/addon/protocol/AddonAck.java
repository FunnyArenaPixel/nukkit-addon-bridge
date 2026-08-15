package com.fapixel.addon.protocol;

import java.util.List;

/**
 * MOT 子服向 WDPE 上报的注册结果（POST /addon/v1/ack）。
 * WDPE 端据此维护各子服的注册状态（调试端点可查看）。
 *
 * @param serverId            子服标识（addon-runtime 配置的 server-id，用于区分多子服）
 * @param schemaVersion       应用时的 schema 版本
 * @param revision            应用成功的快照 revision
 * @param success             整体是否成功（任一注册失败则为 false）
 * @param registeredBlocks    成功注册的方块数
 * @param registeredItems     成功注册的物品数
 * @param registeredEntities  成功注册的实体数
 * @param failedIdentifiers   注册失败的 identifier 列表（含原因见 message）
 * @param message             人类可读的摘要信息
 */
public record AddonAck(
        String serverId,
        int schemaVersion,
        String revision,
        boolean success,
        int registeredBlocks,
        int registeredItems,
        int registeredEntities,
        List<String> failedIdentifiers,
        String message
) {}
