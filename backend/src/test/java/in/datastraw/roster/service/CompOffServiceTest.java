package in.datastraw.roster.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The ledger must not invent a weekly-off credit at a month boundary or for a week that
 * already has the employee's full entitlement of rest days.
 */
class CompOffServiceTest {

    @Test
    void aFullWeekCreditsWeekendWorkOnlyWhenTheWeeklyOffIsMissing() {
        assertThat(CompOffService.canCreditWeeklyOffWork(false, false, true, 0, 1))
                .isTrue();
        assertThat(CompOffService.canCreditWeeklyOffWork(false, false, true, 1, 1))
                .isFalse();
        assertThat(CompOffService.canCreditWeeklyOffWork(false, false, false, 1, 2))
                .isTrue();
    }

    @Test
    void aPartialFirstWeekWithoutThePreviousRosterCannotBeVerified() {
        assertThat(CompOffService.canCreditWeeklyOffWork(true, true, false, 0, 1))
                .isFalse();
    }

    @Test
    void aPartialFirstWeekUsesTheRestDaysCarriedFromThePreviousRoster() {
        // The previous roster already supplied the week's off.
        assertThat(CompOffService.canCreditWeeklyOffWork(true, true, true, 1, 1))
                .isFalse();
        // The previous roster exists but the week still has no rest day.
        assertThat(CompOffService.canCreditWeeklyOffWork(true, true, true, 0, 1))
                .isTrue();
    }

    @Test
    void aWeekThatStartsWithMondayIsNotABoundaryWeek() {
        assertThat(CompOffService.canCreditWeeklyOffWork(true, false, false, 0, 1))
                .isTrue();
    }
}
