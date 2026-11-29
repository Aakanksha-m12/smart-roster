package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Required versus covered headcount per brand-process per day.
 *
 * This table is the audit trail for the coverage claim: summing
 * (required_headcount - covered) over a roster must equal the engine's uncovered
 * score. If the two ever disagree, either the roster or the report is lying, and the
 * integration test fails instead of the discrepancy reaching a manager.
 */
@Entity
@Table(name = "roster_coverage")
@IdClass(RosterCoverage.Key.class)
public class RosterCoverage {

    @Id
    @Column(name = "roster_id")
    private Long rosterId;

    @Id
    @Column(name = "brand_process_id")
    private Long brandProcessId;

    @Id
    @Column(name = "day")
    private LocalDate day;

    @Column(name = "required_headcount", nullable = false)
    private Integer requiredHeadcount;

    @Column(nullable = false)
    private Integer covered;

    protected RosterCoverage() {
    }

    public RosterCoverage(Long rosterId, Long brandProcessId, LocalDate day,
            int requiredHeadcount, int covered) {
        this.rosterId = rosterId;
        this.brandProcessId = brandProcessId;
        this.day = day;
        this.requiredHeadcount = requiredHeadcount;
        this.covered = covered;
    }

    public Long getRosterId() {
        return rosterId;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public LocalDate getDay() {
        return day;
    }

    public Integer getRequiredHeadcount() {
        return requiredHeadcount;
    }

    public Integer getCovered() {
        return covered;
    }

    public int deficit() {
        return Math.max(0, requiredHeadcount - covered);
    }

    /** Composite key. Hibernate needs a no-arg constructor and stable equals/hashCode. */
    public static class Key implements Serializable {

        private Long rosterId;
        private Long brandProcessId;
        private LocalDate day;

        public Key() {
        }

        public Key(Long rosterId, Long brandProcessId, LocalDate day) {
            this.rosterId = rosterId;
            this.brandProcessId = brandProcessId;
            this.day = day;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(rosterId, key.rosterId)
                    && Objects.equals(brandProcessId, key.brandProcessId)
                    && Objects.equals(day, key.day);
        }

        @Override
        public int hashCode() {
            return Objects.hash(rosterId, brandProcessId, day);
        }
    }
}
