package com.xinyv.median;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 并行自证桩（r9/W9-S；r10/W10-S 增 STUB-TMP 与执行区间），见 StubSleepOne.java 的说明。 */
public final class StubSleepThree {

    static void report(String name, long startMs) {
        String tmp = System.getenv("TMP");
        String base = (tmp == null || tmp.isEmpty()) ? "" : tmp.substring(tmp.lastIndexOf('/') + 1);
        long endMs = System.currentTimeMillis();
        StringBuilder line = new StringBuilder("STUB-RAN ").append(name);
        if (!base.isEmpty()) line.append(" STUB-TMP ").append(base);
        line.append(" STUB-SPAN ").append(startMs).append(':').append(endMs);
        System.out.println(line);
        appendSpan(name, startMs, endMs);
    }

    static void appendSpan(String name, long startMs, long endMs) {
        String spanLog = System.getenv("STATIC_CHECKS_STUB_SPAN_LOG");
        if (spanLog == null || spanLog.isEmpty()) return;
        try {
            Files.writeString(Path.of(spanLog), name + " " + startMs + " " + endMs + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // no-op
        }
    }

    public static void main(String[] args) throws Exception {
        long startMs = System.currentTimeMillis();
        Thread.sleep(1000L);
        report("StubSleepThree", startMs);
    }
}
