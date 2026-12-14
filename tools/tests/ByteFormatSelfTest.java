package com.xinyv.median;

/**
 * 字节/速率文案判据（NIGHT-AGENT-20261212）。
 *
 * <p>被判的缺陷：老实现先按"未四舍五入的精确值"选单位、再用 {@code %.1f} 渲染，
 * 于是 1 048 570 B（= 1023.99 KB）打印成 "1024.0 KB"，1 073 741 820 B 打印成 "1024.0 MB"——
 * 用户看到一个下一单位已经覆盖的数字。修法：先在目标精度上取整，再由取整结果决定单位。
 */
public final class ByteFormatSelfTest {
    public static void main(String[] args) {
        // 单位边界
        check("0 B", ByteFormat.humanBytes(0L), "zero");
        check("0 B", ByteFormat.humanBytes(-1L), "negative clamps to zero");
        check("1 B", ByteFormat.humanBytes(1L), "single byte");
        check("1023 B", ByteFormat.humanBytes(1023L), "below one KB keeps bytes");
        check("1.0 KB", ByteFormat.humanBytes(1024L), "exactly one KB");
        check("1023.0 KB", ByteFormat.humanBytes(1024L * 1023L), "last whole KB");
        check("1023.4 KB", ByteFormat.humanBytes(1048000L), "one decimal of a KB");
        // 回归点：修之前这两条是 "1024.0 KB" / "1024.0 MB"
        check("1.0 MB", ByteFormat.humanBytes(1048570L), "rounds up across the KB/MB boundary");
        check("1.0 MB", ByteFormat.humanBytes(1048575L), "one byte below one MB");
        check("1.0 MB", ByteFormat.humanBytes(1024L * 1024L), "exactly one MB");
        check("1023.0 MB", ByteFormat.humanBytes(1024L * 1024L * 1023L), "last whole MB");
        check("1.00 GB", ByteFormat.humanBytes(1073741820L), "rounds up across the MB/GB boundary");
        check("1.00 GB", ByteFormat.humanBytes(1024L * 1024L * 1024L), "exactly one GB");
        check("1.50 GB", ByteFormat.humanBytes(1024L * 1024L * 1536L), "two decimals of a GB");
        // humanSpeed 只是同一函数加 "/s"，别让两边漂移
        check("0 B/s", ByteFormat.humanSpeed(0L), "zero speed");
        check("1.0 KB/s", ByteFormat.humanSpeed(1024L), "speed keeps the unit");
        check("1.5 KB/s", ByteFormat.humanSpeed(1536L), "speed one decimal");
        System.out.println("ByteFormat self-test passed");
    }

    private static void check(String expected, String actual, String label) {
        if (!expected.equals(actual))
            throw new AssertionError(label + ": expected \"" + expected + "\" but was \"" + actual + "\"");
    }
}
