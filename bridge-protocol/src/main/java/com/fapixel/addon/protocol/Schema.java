package com.fapixel.addon.protocol;

/**
 * 协议 schema 版本常量。
 * WDPE(addon-proxy) 与 MOT(addon-runtime) 两端必须使用兼容的 schema，
 * 快照中携带本版本号，接收方不匹配时拒绝应用并打印明确错误。
 */
public final class Schema {
    private Schema() {}

    /**
     * 当前协议 schema 版本。两端任何字段变更都必须递增此值。
     */
    public static final int SCHEMA_VERSION = 1;

    /**
     * HTTP 数据面基础路径。
     */
    public static final String HTTP_BASE_PATH = "/addon/v1";
}
