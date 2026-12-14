package com.xinyv.median;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 并行自证桩（r9/W9-S；r10/W10-S 增 STUB-TMP 与执行区间）。
 *
 * <p>只给 tools/tests/static_checks_parallel_selftest.sh 用：它把 STATIC_CHECKS_SELECT_DIR 指到本目录，
 * 于是 tools/static_checks.sh 的「自动发现集合」被换成这几个桩，走的仍是生产那条并行路径。
 *
 * <p>为什么文件名不带 SelfTest 后缀：`selftests()` 的自动发现口径是 `tools/tests/*SelfTest.java`，
 * 桩不许出现在默认覆盖面里（改名会静默扩大 61→65 的自测集合）。
 *
 * <p>两个自证信号都往同一行打（自动发现路径只回显 java 输出的最后一行且截到 100 字符）：
 * <ul>
 *   <li>STUB-TMP = 调度器给本作业注入的独立临时目录名（自证「每条作业各自一个目录」）；</li>
 *   <li>STUB-SPAN = 本进程 [开始毫秒, 结束毫秒]（自证「执行区间相交」——结构证据，不看墙钟）。</li>
 * </ul>
 */
public final class StubSleepOne {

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

    /** $STATIC_CHECKS_STUB_SPAN_LOG 由自证脚本提供；写不进去就静默（桩不该把自证变成 I/O 断言）。 */
    static void appendSpan(String name, long startMs, long endMs) {
        String log = System.getenv("STATIC_CHECKS_STUB_SPAN_LOG");
        if (log == null || log.isEmpty()) return;
        try {
            Files.writeString(Path.of(log), name + " " + startMs + " " + endMs + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // no-op
        }
    }

    public static void main(String[] args) throws Exception {
        long startMs = System.currentTimeMillis();
        Thread.sleep(1000L);
        report("StubSleepOne", startMs);
    }
}
