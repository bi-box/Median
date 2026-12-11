package com.xinyv.median;

/**
 * 并行自证桩（r9/W9-S）。
 *
 * <p>只给 tools/tests/static_checks_parallel_selftest.sh 用：它把 STATIC_CHECKS_SELECT_DIR 指到本目录，
 * 于是 tools/static_checks.sh 的「自动发现集合」被换成这几个桩，走的仍是生产那条并行路径。
 *
 * <p>为什么文件名不带 SelfTest 后缀：`selftests()` 的自动发现口径是 `tools/tests/*SelfTest.java`，
 * 桩不许出现在默认覆盖面里（改名会静默扩大 61→65 的自测集合）。
 */
public final class StubSleepOne {
    public static void main(String[] args) throws Exception {
        Thread.sleep(1000L);
        System.out.println("STUB-RAN StubSleepOne");
    }
}
