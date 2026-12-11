package com.xinyv.median;

/**
 * 并行自证桩（r9/W9-S），见 StubSleepOne.java 的说明。
 *
 * <p>它是「失败聚合」那条腿的载体：设了 STATIC_CHECKS_SELFTEST_STUB_FAIL=1 就在打印 STUB-RAN 之后退出 1，
 * 于是自证脚本能断言「整体非 0，但另外 3 个桩照样跑完、失败行逐条可见」。
 */
public final class StubSleepFour {
    public static void main(String[] args) throws Exception {
        Thread.sleep(1000L);
        System.out.println("STUB-RAN StubSleepFour");
        if ("1".equals(System.getenv("STATIC_CHECKS_SELFTEST_STUB_FAIL"))) {
            System.out.println("STUB-FAIL StubSleepFour（注入失败：验证失败逐条聚合）");
            System.exit(1);
        }
    }
}
