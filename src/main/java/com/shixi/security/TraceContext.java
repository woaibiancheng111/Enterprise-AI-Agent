package com.shixi.security;

import java.util.Optional;

/**
 * 当前请求的治理链路标识，用于让工具层审计也能串进同一个 trace。
 *
 * 放在 security 包下和 {@link CurrentUserContext} 同一层，避免 business 包为了拿 traceId
 * 反向依赖 gateway 包。设置方必须用 try/finally 保证 {@link #clear()}，
 * 否则线程池复用时会把上一次请求的 traceId 串给下一次。
 */
public final class TraceContext {

    private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();

    private TraceContext() {
    }

    public static void set(String traceId) {
        TRACE_ID.set(traceId);
    }

    public static Optional<String> get() {
        return Optional.ofNullable(TRACE_ID.get());
    }

    public static void clear() {
        TRACE_ID.remove();
    }
}
