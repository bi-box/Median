package com.xinyv.median;

/**
 * 陈旧 start/resume 判据（NIGHT-AGENT-20261212 第二轮）。
 *
 * <p>被判的缺陷：{@code AdaptiveDownloadService.onStartCommand} 对 {@code ACTION_DOWNLOAD} /
 * {@code ACTION_RESUME} 只挡 null 与 cancelled，于是通知栏里过期的「继续」按钮能把一条**已完成**
 * 记录重新拉进前台：先 startForegroundCompat 弹 72xx「准备下载」，runTask 的 completed 守卫再
 * 立刻返回（用户看到一次闪烁，Android 15 的 dataSync 额度白花，startForeground 被拒时更会把
 * 完成记录改写成 failed）。
 *
 * <p>本表同时钉住「failed 不能被顺手一起挡掉」：失败横幅上的「继续」是真正的重试。
 */
public final class DownloadStartPolicySelfTest {
    public static void main(String[] args) {
        // 回归点：修之前 completed 会被当成「有活干」而进入前台
        check(DownloadStartPolicy.SKIP, DownloadStartPolicy.decide("completed"), "已完成记录不重启 worker");
        check(DownloadStartPolicy.SKIP, DownloadStartPolicy.decide("cancelled"), "取消记录同样无活可干");

        // 真正要干活的那些状态，一条都不能被误挡（尤其 failed 的重试）
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide("failed"), "失败横幅上的继续=真重试");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide("paused"), "暂停记录继续下载");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide("pending"), "排队记录");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide("waiting"), "等网络记录");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide("downloading"), "重复 start 由 CONTROLS 去重，不是本表的活");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide(null), "记录消失时由调用方 stop，本表不吞掉请求");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide(""), "空状态按未知处理");
        check(DownloadStartPolicy.START, DownloadStartPolicy.decide("archived"), "未知状态保持历史行为");

        // 状态字面量必须与 DownloadStore.STATUS_* 逐字相同。这里**故意不引用** DownloadStore：
        // 它依赖 Android，引用它会把本自测拖到需要 android.jar 的第三层（本机常常没有）。
        // 字面量漂移由 DownloadStartPolicy 的 "completed"/"cancelled" 两行同步改时人工核对。
        System.out.println("DownloadStartPolicy self-test passed");
    }

    private static void check(int expected, int actual, String label) {
        if (expected != actual)
            throw new AssertionError(label + ": expected " + expected + " but was " + actual);
    }
}
