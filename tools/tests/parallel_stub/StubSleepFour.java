package com.xinyv.median;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 并行自证桩（r9/W9-S；r10/W10-S 增 STUB-TMP 与执行区间），见 StubSleepOne.java 的说明。
 *
 * <p>它是「失败聚合」那条腿的载体：设了 STATIC_CHECKS_SELFTEST_STUB_FAIL=1 就在打印 STUB-RAN 之后退出 1，
 * 于是自证脚本能断言「整体非 0，但另外 3 个桩照样跑完、失败行逐条可见」。
 */
public final class StubSleepFour {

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
        report("StubSleepFour", startMs);
        if ("1".equals(System.getenv("STATIC_CHECKS_SELFTEST_STUB_FAIL"))) {
            System.out.println("STUB-FAIL StubSleepFour（注入失败：验证失败逐条聚合）");
            System.exit(1);
        }
    }
}
