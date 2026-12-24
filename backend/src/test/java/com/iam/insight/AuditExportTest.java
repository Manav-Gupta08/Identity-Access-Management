package com.iam.insight;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuditExportTest {

    @ParameterizedTest
    @ValueSource(strings = {"=1+1", "+1", "-1", "@SUM(A1)", "\tx"})
    void neutralisesFormulas(String value) {
        assertThat(AuditExport.cell(value)).startsWith("\"'");
    }

    @Test
    void quotesAndEscapes() {
        assertThat(AuditExport.cell("say \"hi\", twice")).isEqualTo("\"say \"\"hi\"\", twice\"");
        assertThat(AuditExport.cell(null)).isEmpty();
    }
}
