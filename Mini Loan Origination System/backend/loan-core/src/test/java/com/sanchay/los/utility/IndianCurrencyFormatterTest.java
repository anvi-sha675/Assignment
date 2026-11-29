package com.sanchay.los.utility;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class IndianCurrencyFormatterTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "0|0.00",
            "0.5|0.50",
            "999.99|999.99",
            "1000|1,000.00",
            "99999.99|99,999.99",
            "100000|1,00,000.00",
            "1234567.89|12,34,567.89",
            "8884.88|8,884.88",
            "123456789|12,34,56,789.00",
            "1000000000|1,00,00,00,000.00",
            "-100000|-1,00,000.00",
            "-999.99|-999.99",
            "0.005|0.01",
            "1234.565|1,234.57"
    })
    void formatsWithIndianGrouping(String input, String expected) {
        assertThat(IndianCurrencyFormatter.format(new BigDecimal(input))).isEqualTo(expected);
    }

    @Test
    void rupeeAndInrPrefixes() {
        assertThat(IndianCurrencyFormatter.rupees(new BigDecimal("100000"))).isEqualTo("₹ 1,00,000.00");
        assertThat(IndianCurrencyFormatter.inr(new BigDecimal("8884.88"))).isEqualTo("INR 8,884.88");
        assertThat(IndianCurrencyFormatter.format(null)).isEmpty();
    }

    @Test
    void percentAtTwoDecimals() {
        assertThat(IndianCurrencyFormatter.percent(new BigDecimal("46.2829333"))).isEqualTo("46.28%");
        assertThat(IndianCurrencyFormatter.percent(new BigDecimal("50.0000"))).isEqualTo("50.00%");
    }
}
