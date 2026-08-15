package com.fapixel.addon.protocol;

import java.util.List;

/**
 * addon 注册快照：WDPE 端当前全部 addon 注册数据的完整表达。
 * <p>
 * revision 采用快照内容 SHA-256 截断值（无状态、内容不变则值不变），
 * MOT 端轮询 revision 判断是否需要重拉快照。
 *
 * @param schemaVersion 协议 schema 版本（{@link Schema#SCHEMA_VERSION}）
 * @param revision      快照内容哈希（十六进制截断，作为变更检测标识）
 * @param generatedAt   快照生成时间戳（epoch millis，调试用）
 * @param packs         全部 addon 包注册条目
 */
public record AddonSnapshot(
        int schemaVersion,
        String revision,
        long generatedAt,
        List<AddonPackEntry> packs
) {}
