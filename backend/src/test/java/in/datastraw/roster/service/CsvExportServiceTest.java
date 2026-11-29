package in.datastraw.roster.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CsvExportServiceTest {

    @Test
    void formulaPrefixesAreNeutralised() {
        assertThat(CsvExportService.escape("=SUM(A1:A2)")).isEqualTo("'=SUM(A1:A2)");
        assertThat(CsvExportService.escape("+1+2")).isEqualTo("'+1+2");
        assertThat(CsvExportService.escape("-1-2")).isEqualTo("'-1-2");
        assertThat(CsvExportService.escape("@cmd")).isEqualTo("'@cmd");
        assertThat(CsvExportService.escape("\t=cmd")).isEqualTo("'\t=cmd");
    }

    @Test
    void commasQuotesAndNewlinesAreQuoted() {
        assertThat(CsvExportService.escape("Nair, Rhea")).isEqualTo("\"Nair, Rhea\"");
        assertThat(CsvExportService.escape("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(CsvExportService.escape("line1\nline2")).isEqualTo("\"line1\nline2\"");
    }

    @Test
    void ordinaryValuesAreUnchanged() {
        assertThat(CsvExportService.escape("Rhea Nair")).isEqualTo("Rhea Nair");
        assertThat(CsvExportService.escape("")).isEmpty();
        assertThat(CsvExportService.escape(null)).isEmpty();
    }
}
