package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Opening days for a brand-process.
 *
 * weekday_mask is a bit set: bit 0 = Monday ... bit 6 = Sunday. It is declared as a
 * TINYINT UNSIGNED in MySQL, so the column definition is pinned here to keep
 * ddl-auto=validate honest about the unsigned range.
 */
@Entity
@Table(name = "operating_calendar")
public class OperatingCalendar {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 24)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "weekday_mask", nullable = false, columnDefinition = "tinyint unsigned")
    private Integer weekdayMask;

    @Column(name = "works_on_public_holiday", nullable = false)
    private Boolean worksOnPublicHoliday;

    protected OperatingCalendar() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public Integer getWeekdayMask() {
        return weekdayMask;
    }

    public Boolean getWorksOnPublicHoliday() {
        return worksOnPublicHoliday;
    }
}
