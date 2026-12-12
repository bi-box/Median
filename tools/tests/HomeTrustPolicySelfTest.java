package com.xinyv.median;

/**
 * 主页信任代次规则的纯函数契约：探针回调只对它发起时那一代文档有发言权。
 * 场景名即断言名，便于 gate（gate-r10.sh T2）与报告逐字对照。
 */
public final class HomeTrustPolicySelfTest {
    public static void main(String[] args) {
        checkGenerationValidity();
        checkStaleProbeNoRevoke();
        checkSameGenRevoke();
        checkStaleProbeNoGrant();
        checkNullGenerationHasNoAuthority();
        checkCommandChannelRequiresSameGen();
        System.out.println("HomeTrustPolicySelfTest passed（6 个具名场景）");
    }

    /** 代次 0 = 没有代次（恢复文档 / showHome 之前），不是合法代次。 */
    private static void checkGenerationValidity() {
        String scenario = "HOME_TRUST_GENERATION_VALIDITY";
        require(!HomeTrustPolicy.validGeneration(0L), scenario + "：0 是「没有代次」，不能当合法代次");
        require(!HomeTrustPolicy.validGeneration(-1L), scenario + "：负代次不可能合法");
        require(HomeTrustPolicy.validGeneration(1L), scenario + "：1 必须是合法代次");
        require(HomeTrustPolicy.validGeneration(Long.MAX_VALUE), scenario + "：单调递增的最大值仍合法");
        System.out.println(scenario + " ok（0 / -1 非法，1 / Long.MAX_VALUE 合法）");
    }

    /** HOME_TRUST_STALE_PROBE_NO_REVOKE：旧代次的 false 不得撤销新代次文档的信任。 */
    private static void checkStaleProbeNoRevoke() {
        String scenario = "HOME_TRUST_STALE_PROBE_NO_REVOKE";
        require(!HomeTrustPolicy.canRevoke(1L, 2L), scenario + "：旧代(1) 撤销 当前代(2) 必须被拒");
        require(!HomeTrustPolicy.canRevoke(2L, 3L), scenario + "：手滑写成 <= 就会在这里变 true");
        require(!HomeTrustPolicy.canRevoke(1L, Long.MAX_VALUE),
                scenario + "：落后很多代的探针同样没有发言权");
        System.out.println(scenario + " ok（probeGen=1 / currentGen=2 → 丢弃）");
    }

    /** HOME_TRUST_SAME_GEN_REVOKE：同代探针仍能撤销自己，安全性没有放宽。 */
    private static void checkSameGenRevoke() {
        String scenario = "HOME_TRUST_SAME_GEN_REVOKE";
        require(HomeTrustPolicy.canRevoke(2L, 2L), scenario + "：同代探针必须仍能撤销信任（token 不符）");
        require(HomeTrustPolicy.canRevoke(1L, 1L), scenario + "：第一代文档也要能撤销自己");
        System.out.println(scenario + " ok（probeGen=currentGen=2 → 允许撤销）");
    }

    /** HOME_TRUST_STALE_PROBE_NO_GRANT：旧代次的 true 不得把信任复活到新文档上。 */
    private static void checkStaleProbeNoGrant() {
        String scenario = "HOME_TRUST_STALE_PROBE_NO_GRANT";
        require(!HomeTrustPolicy.canGrant(1L, 2L), scenario + "：旧代探针不能给新文档授予信任");
        require(HomeTrustPolicy.canGrant(2L, 2L), scenario + "：同代探针仍必须能授予信任");
        require(!HomeTrustPolicy.canGrant(2L, 1L), scenario + "：当前代比探针还旧（代次回退）也不许授予");
        System.out.println(scenario + " ok（probeGen=1 / currentGen=2 → 不授予；同代 → 授予）");
    }

    /**
     * HOME_TRUST_NULL_GENERATION_NO_AUTHORITY：恢复文档没有代次（0），
     * 它既不能撤销也不能授予 —— 「null 当同代」会把 r9 的竞态原样放回来。
     */
    private static void checkNullGenerationHasNoAuthority() {
        String scenario = "HOME_TRUST_NULL_GENERATION_NO_AUTHORITY";
        require(!HomeTrustPolicy.canRevoke(0L, 3L), scenario + "：无代次探针撤销有代次文档的信任必须被拒");
        require(!HomeTrustPolicy.canGrant(0L, 3L), scenario + "：无代次探针不得给有代次文档授予信任");
        require(!HomeTrustPolicy.canRevoke(3L, 0L), scenario + "：当前文档代次已被清掉（0）时不许撤销");
        require(!HomeTrustPolicy.canGrant(3L, 0L), scenario + "：当前文档代次已被清掉（0）时不许授予");
        require(!HomeTrustPolicy.canRevoke(0L, 0L), scenario + "：两边都无代次不是「同代」，没有发言权");
        require(!HomeTrustPolicy.canGrant(0L, 0L), scenario + "：两边都无代次不是「同代」，不许授予");
        System.out.println(scenario + " ok（0 对任何代次都无发言权，含 0 对 0）");
    }

    /** 命令通道：信任位 / 非自定义主页 / 主页文档 / 同代，四条缺一即拒。 */
    private static void checkCommandChannelRequiresSameGen() {
        String scenario = "HOME_TRUST_COMMAND_REQUIRES_SAME_GEN";
        require(HomeTrustPolicy.allowCommand(true, false, true, true),
                scenario + "：四个条件都成立时必须放行（否则主页快捷项全废）");
        require(!HomeTrustPolicy.allowCommand(false, false, true, true), scenario + "：没有信任位必须拒");
        require(!HomeTrustPolicy.allowCommand(true, true, true, true), scenario + "：自定义主页必须拒");
        require(!HomeTrustPolicy.allowCommand(true, false, false, true), scenario + "：非主页文档必须拒");
        require(!HomeTrustPolicy.allowCommand(true, false, true, false), scenario + "：旧代次文档的命令必须拒");
        require(!HomeTrustPolicy.allowCommand(false, true, false, false),
                scenario + "：四个条件全不成立时必须拒（不能让 && 写成 ||）");
        System.out.println(scenario + " ok（同代+信任+内置主页+主页文档 → 放行；任一不成立 → 拒）");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
