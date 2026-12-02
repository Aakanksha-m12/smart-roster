package in.datastraw.roster.service;

import in.datastraw.roster.engine.EngineInput;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/**
 * A stable fingerprint of everything that can change a roster.
 *
 * Two runs with the same hash and the same seed must produce the same plan. Storing
 * the hash on the roster row makes that checkable months later, when the employee
 * table has moved on and the original input is no longer obvious.
 */
public final class ConfigHasher {

    private ConfigHasher() {
    }

    public static String hash(EngineInput input) {
        return digest(input, true);
    }

    /**
     * The same fingerprint without the seed. Generation derives its default seed from
     * this, so the seed cannot depend on itself while still being stable for a month and
     * configuration.
     */
    public static String fingerprint(EngineInput input) {
        return digest(input, false);
    }

    /** A stable 64-bit seed for a fingerprint. Tests can still pass their own seed. */
    public static long seedFor(String fingerprint) {
        return Long.parseUnsignedLong(fingerprint.substring(0, 16), 16);
    }

    private static String digest(EngineInput input, boolean includeSeed) {
        StringBuilder canonical = new StringBuilder(4096);
        canonical.append(input.month());
        if (includeSeed) {
            canonical.append('|').append(input.seed());
        }
        canonical.append('\n');

        input.brandProcesses().forEach(bp -> canonical
                .append("bp:").append(bp.id())
                .append(':').append(bp.brandId())
                .append(':').append(bp.processId())
                .append(':').append(bp.weekdayMask())
                .append(':').append(bp.worksOnPublicHoliday())
                .append(':').append(bp.minHeadcount())
                .append(':').append(bp.priority())
                .append('\n'));

        input.employees().forEach(e -> canonical
                .append("emp:").append(e.id())
                .append(':').append(e.name())
                .append(':').append(e.podId())
                .append(':').append(e.rule())
                .append(':').append(e.offsPerWeek())
                .append(':').append(e.preferredOffDays())
                .append(':').append(e.preference())
                .append('\n'));

        input.assignments().forEach(a -> canonical
                .append("asg:").append(a.employeeId())
                .append(':').append(a.brandProcessId())
                .append(':').append(a.allocationPct())
                .append(':').append(a.primary())
                .append(':').append(a.effectiveFrom())
                .append(':').append(a.effectiveTo())
                .append('\n'));

        input.leaves().forEach(l -> canonical
                .append("leave:").append(l.employeeId())
                .append(':').append(l.from())
                .append(':').append(l.to())
                .append('\n'));

        input.holidays().forEach(h -> canonical
                .append("hol:").append(h.day())
                .append(':').append(h.brandId())
                .append('\n'));

        input.overrides().forEach(o -> canonical
                .append("ovr:").append(o.brandProcessId())
                .append(':').append(o.day())
                .append(':').append(o.requiredHeadcount())
                .append('\n'));

        input.blocks().forEach(b -> canonical
                .append("blk:").append(b.employeeId())
                .append(':').append(b.from())
                .append(':').append(b.to())
                .append('\n'));

        input.eligibility().forEach(e -> canonical
                .append("elig:").append(e.employeeId())
                .append(':').append(e.processId())
                .append(':').append(e.level())
                .append('\n'));

        canonical.append("caps:").append(input.offCaps().companyShare())
                .append(':').append(input.offCaps().podShare()).append('\n');

        input.boundaryRestCredits().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> canonical
                        .append("boundary:").append(entry.getKey())
                        .append(':').append(entry.getValue())
                        .append('\n'));

        // The carried run changes the plan, so it must change the fingerprint. Sorted by
        // employee id so the hash never depends on map iteration order.
        input.trailingWorkingRun().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> canonical
                        .append("carry:").append(entry.getKey())
                        .append(':').append(entry.getValue())
                        .append('\n'));

        EngineInput.ScoringWeights w = input.weights();
        canonical.append("w:").append(w.uncovered())
                .append(':').append(w.underMin())
                .append(':').append(w.consecutive())
                .append(':').append(w.restGap())
                .append(':').append(w.preferenceMiss())
                .append(':').append(w.weekendImbalance())
                .append(':').append(w.offSpread())
                .append(':').append(w.offConcentration());

        return sha256(canonical.toString());
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM", e);
        }
    }
}
