package com.fapixel.addon.protocol;

/**
 * HTTP 数据面端点契约（WDPE addon-proxy 提供服务，MOT addon-runtime 消费）。
 */
public final class AddonHttp {
    private AddonHttp() {}

    /** 获取当前 schema 版本 + revision（轮询变更检测，轻量）。 */
    public static final String PATH_REVISION = Schema.HTTP_BASE_PATH + "/revision";

    /** 获取完整注册快照（MOT 启动拉取 / revision 变更后重拉）。 */
    public static final String PATH_SNAPSHOT = Schema.HTTP_BASE_PATH + "/snapshot";

    /** MOT 上报注册结果。 */
    public static final String PATH_ACK = Schema.HTTP_BASE_PATH + "/ack";

    /** 简化包列表（调试）。 */
    public static final String PATH_PACKS = Schema.HTTP_BASE_PATH + "/packs";

    /** 可选鉴权请求头（config http-token 非空时启用）。 */
    public static final String HEADER_TOKEN = "X-Addon-Token";

    /** revision 端点响应模型。 */
    public record RevisionInfo(int schemaVersion, String revision) {}
}
