package com.cmacgm.gbs.rst.api.common.logging;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;

/**
 * The number that ties together the log lines of one request or one scheduled job.
 * It is printed on every log line, sent to rst-forecast, and shown on a system error.
 */
public final class RequestId {

    public static final String HEADER = "X-Request-ID";
    public static final String MDC_KEY = "requestId";

    /** Anything else could forge log lines, so it is replaced. */
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private RequestId() {
    }

    /** @return the number of the running request or job, or null outside both */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    /**
     * @param incoming number set by a proxy or the caller
     * @return it when safe to log, otherwise a new one
     */
    public static String accept(String incoming) {
        return incoming != null && SAFE.matcher(incoming).matches() ? incoming : create();
    }

    public static String create() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    /**
     * Keeps the caller's number on a task that runs on another thread.
     *
     * @param task work to run later
     * @return the task with the caller's log context
     */
    public static Runnable carry(Runnable task) {
        Map<String, String> context = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            restore(context);
            try {
                task.run();
            } finally {
                restore(previous);
            }
        };
    }

    private static void restore(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}
