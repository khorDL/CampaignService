package com.example.campaign.shared;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.MDC;

public final class LogContext implements AutoCloseable {

    private final List<String> keys = new ArrayList<>();

    private LogContext() {
    }

    public static LogContext with(Object... keyValuePairs) {
        if (keyValuePairs.length % 2 != 0) {
            throw new IllegalArgumentException("with(...) needs key/value pairs");
        }
        LogContext ctx = new LogContext();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            Object value = keyValuePairs[i + 1];
            if (value != null) {
                String key = keyValuePairs[i].toString();
                MDC.put(key, value.toString());
                ctx.keys.add(key);
            }
        }
        return ctx;
    }

    @Override
    public void close() {
        keys.forEach(MDC::remove);
    }
}
