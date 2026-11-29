package in.datastraw.roster.validation;

/** How badly a conflict breaks the roster. BLOCKER means "cannot be published". */
public enum Severity {

    BLOCKER(3),
    HIGH(2),
    MEDIUM(1),
    LOW(0);

    private final int rank;

    Severity(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean isBlocker() {
        return this == BLOCKER;
    }
}
