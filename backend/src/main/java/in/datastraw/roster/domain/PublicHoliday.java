package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * A public holiday, either company-wide (brand_id NULL) or scoped to one brand.
 *
 * A brand-scoped holiday only closes that brand's processes. The seed has Aurelia
 * founder day on 2026-03-19, which must not close Nordic's processes on the same day.
 */
@Entity
@Table(name = "public_holiday")
public class PublicHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "brand_id")
    private Long brandId;

    protected PublicHoliday() {
    }

    public Long getId() {
        return id;
    }

    public LocalDate getDay() {
        return day;
    }

    public String getName() {
        return name;
    }

    public Long getBrandId() {
        return brandId;
    }

    public boolean isCompanyWide() {
        return brandId == null;
    }
}
