// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Trust rules for Median's local homepage documents, keyed by document generation.
 *
 * <p>Each render or return to a current cached home gets a new monotonic generation. A probe
 * can only change trust for the generation it was issued for. A generation alone grants no
 * trust, and generation {@code 0} (no known local render) never authorizes a probe result.
 */
final class HomeTrustPolicy {
    private HomeTrustPolicy() {}

    /** Generation 0 is "no generation", never a legal generation. */
    static boolean validGeneration(long gen) {
        return gen > 0L;
    }

    /**
     * Whether a probe callback may revoke the view's current trust. Only the document that is
     * still current may revoke itself; an older generation (or a missing one) is stale.
     */
    static boolean canRevoke(long probeGen, long currentGen) {
        return validGeneration(probeGen) && probeGen == currentGen;
    }

    /**
     * Whether a probe callback may grant (or restore) trust. Same rule as canRevoke(): a
     * stale {@code true} must not resurrect homepage capabilities onto a newer document.
     */
    static boolean canGrant(long probeGen, long currentGen) {
        return validGeneration(probeGen) && probeGen == currentGen;
    }

    /**
     * Whether a {@code median://} command from the built-in homepage may be executed. Every existing
     * condition ships unchanged; only the generation check is new.
     */
    static boolean allowCommand(boolean trusted, boolean customHome, boolean isHomeUrl, boolean sameGen) {
        return trusted && !customHome && isHomeUrl && sameGen;
    }
}
