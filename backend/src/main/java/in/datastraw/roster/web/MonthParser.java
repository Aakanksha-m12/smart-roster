package in.datastraw.roster.web;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import org.springframework.http.HttpStatus;

/** Parses a path or query month with a 400 instead of a 500 when it is malformed. */
public final class MonthParser {

    private MonthParser() {
    }

    public static YearMonth parse(String value) {
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Month must use the YYYY-MM format, for example 2026-03");
        }
    }
}
