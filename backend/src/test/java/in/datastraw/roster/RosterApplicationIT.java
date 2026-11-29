package in.datastraw.roster;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * End-to-end wiring check: real MySQL from Testcontainers, Flyway migrations applied,
 * JPA validated against the schema. Runs under failsafe (mvn verify), not surefire,
 * so the unit-test loop stays Docker-free.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RosterApplicationIT {

@Test
void contextLoads() {
}

}
