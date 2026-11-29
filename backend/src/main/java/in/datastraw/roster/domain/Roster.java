package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One generated version of one month's roster.
 *
 * roster_month is CHAR(7) ("2026-03") rather than a date, because a roster is a
 * month-long artefact and a date column invites timezone bugs at month boundaries.
 * The unique key (roster_month, version) is what makes regeneration additive: a new
 * run becomes version 2 instead of overwriting the plan managers already reviewed.
 */
@Entity
@Table(name = "roster")
public class Roster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "roster_month", nullable = false, length = 7, columnDefinition = "char(7)")
    private String rosterMonth;

    @Column(nullable = false)
    private Integer version;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "config_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String configHash;

    @Column(nullable = false)
    private Long seed;

    @Column(name = "scoring_version", nullable = false)
    private Integer scoringVersion;

    private Long score;

    @Column(name = "gap_lower_bound")
    private Integer gapLowerBound;

    /*
     * Read-only projections of columns the database owns. Publishing and optimistic
     * locking are performed with a single UPDATE ... WHERE row_version = ?, so the
     * entity never needs a setter that could be used to skip those checks.
     */
    @Column(name = "generated_at", insertable = false, updatable = false)
    private java.time.LocalDateTime generatedAt;

    @Column(name = "published_at", insertable = false, updatable = false)
    private java.time.LocalDateTime publishedAt;

    @Column(name = "published_by", insertable = false, updatable = false)
    private Long publishedBy;

    @Column(name = "row_version", insertable = false, updatable = false)
    private Integer rowVersion;

    protected Roster() {
    }

    public Roster(String rosterMonth, int version, String configHash, long seed,
            int scoringVersion, long score, int gapLowerBound) {
        this.rosterMonth = rosterMonth;
        this.version = version;
        this.status = "DRAFT";
        this.configHash = configHash;
        this.seed = seed;
        this.scoringVersion = scoringVersion;
        this.score = score;
        this.gapLowerBound = gapLowerBound;
    }

    public Long getId() {
        return id;
    }

    public String getRosterMonth() {
        return rosterMonth;
    }

    public Integer getVersion() {
        return version;
    }

    public String getStatus() {
        return status;
    }

    public String getConfigHash() {
        return configHash;
    }

    public Long getSeed() {
        return seed;
    }

    public Integer getScoringVersion() {
        return scoringVersion;
    }

    public Long getScore() {
        return score;
    }

    public Integer getGapLowerBound() {
        return gapLowerBound;
    }

    public java.time.LocalDateTime getGeneratedAt() {
        return generatedAt;
    }

    public java.time.LocalDateTime getPublishedAt() {
        return publishedAt;
    }

    public Long getPublishedBy() {
        return publishedBy;
    }

    public Integer getRowVersion() {
        return rowVersion;
    }
}
