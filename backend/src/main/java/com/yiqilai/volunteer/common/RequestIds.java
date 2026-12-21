package com.yiqilai.volunteer.common;

import org.slf4j.MDC;
import java.util.UUID;

public final class RequestIds {
    public static final String MDC_KEY = "requestId";
    private RequestIds() {}

    public static String current() {
        String id = MDC.get(MDC_KEY);
        return id != null ? id : "internal";
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }
}
