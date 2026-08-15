package com.fapixel.addon.proxy;

import net.easecation.bridge.core.BridgeLogger;

/**
 * WDPE log4j2 Logger 到 BridgeLogger 的适配。
 */
public class ProxyLoggerAdapter implements BridgeLogger {
    private final org.apache.logging.log4j.Logger log;

    public ProxyLoggerAdapter(org.apache.logging.log4j.Logger log) {
        this.log = log;
    }

    @Override
    public void info(String message) {
        log.info(message);
    }

    @Override
    public void warning(String message) {
        log.warn(message);
    }

    @Override
    public void error(String message) {
        log.error(message);
    }

    @Override
    public void debug(String message) {
        log.debug(message);
    }

    @Override
    public void trace(String message) {
        log.trace(message);
    }

    @Override
    public void error(String message, Throwable throwable) {
        log.error(message, throwable);
    }
}
