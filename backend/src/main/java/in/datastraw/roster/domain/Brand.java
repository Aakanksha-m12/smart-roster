package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A client brand. Demand is never keyed on a brand directly, only on brand-process. */
@Entity
@Table(name = "brand")
public class Brand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 12)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "owning_pod_id")
    private Long owningPodId;

    @Column(nullable = false, length = 40)
    private String timezone;

    @Column(nullable = false, length = 20)
    private String status;

    protected Brand() {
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

    public Long getOwningPodId() {
        return owningPodId;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getStatus() {
        return status;
    }
}
