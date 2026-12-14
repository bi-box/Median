// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/** Shared allocation-light byte/rate formatting for browser and download surfaces. */
final class ByteFormat {
    private ByteFormat() {}

    static String humanBytes(long bytes) {
        if (bytes <= 0L) return "0 B";
        if (bytes < 1024L) return bytes + " B";
        // Round *first*, then pick the unit: testing the exact value and rounding afterwards
        // printed "1024.0 KB" for 1 048 570 B and "1024.0 MB" just under one GiB.
        long kilobytes = Math.round(bytes / 1024d * 10d);
        if (kilobytes < 10240L) return decimal(kilobytes, 1) + " KB";
        long megabytes = Math.round(bytes / (1024d * 1024d) * 10d);
        if (megabytes < 10240L) return decimal(megabytes, 1) + " MB";
        long gigabytes = Math.round(bytes / (1024d * 1024d * 1024d) * 100d);
        return decimal(gigabytes, 2) + " GB";
    }

    /** {@code value / 10^scale} with exactly {@code scale} decimals, ASCII digits only. */
    private static String decimal(long value, int scale) {
        long unit = 1L;
        for (int i = 0; i < scale; i++) unit *= 10L;
        long fraction = value % unit;
        StringBuilder out = new StringBuilder(8);
        out.append(value / unit).append('.');
        for (long rest = unit / 10L; rest > 0L; rest /= 10L) {
            out.append((char) ('0' + (fraction / rest) % 10L));
        }
        return out.toString();
    }

    static String humanSpeed(long bytesPerSecond) { return humanBytes(bytesPerSecond) + "/s"; }
}
