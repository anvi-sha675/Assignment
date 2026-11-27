package com.sanchay.los.console;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsoleIOTest {

    @Test
    void backspaceRemovesThePreviousCharacter() {
        assertThat(ConsoleIO.clean("2006-10-09\u007f5")).isEqualTo("2006-10-05");
        assertThat(ConsoleIO.clean("98765432100\b")).isEqualTo("9876543210");
        assertThat(ConsoleIO.clean("cded\b\b\b\b345678901238")).isEqualTo("345678901238");
        assertThat(ConsoleIO.clean("\b\babc")).isEqualTo("abc");
    }

    @Test
    void arrowKeysAndControlCharactersAreDropped() {
        assertThat(ConsoleIO.clean("PERS\u001b[DONAL")).isEqualTo("PERSONAL");
        assertThat(ConsoleIO.clean("BR001\u001b[3~")).isEqualTo("BR001");
        assertThat(ConsoleIO.clean("abc\u0000\u0007")).isEqualTo("abc");
        assertThat(ConsoleIO.clean(null)).isNull();
    }

    @Test
    void pastedTextIsNormalised() {
        assertThat(ConsoleIO.clean("﻿9876​543210")).isEqualTo("9876543210");
        assertThat(ConsoleIO.clean("10 MG Road")).isEqualTo("10 MG Road");
        assertThat(ConsoleIO.clean("９８７６")).isEqualTo("9876");
        assertThat(ConsoleIO.clean("D’Souza")).isEqualTo("D'Souza");
        assertThat(ConsoleIO.clean("2006–10–05")).isEqualTo("2006-10-05");
        assertThat(ConsoleIO.clean("₹ 1,00,000")).isEqualTo("₹ 1,00,000");
    }

    @Test
    void datesWithOrWithoutLeadingZeros() {
        assertThat(ConsoleIO.parseDate("2006-10-05")).isEqualTo(LocalDate.of(2006, 10, 5));
        assertThat(ConsoleIO.parseDate("2006-10-5")).isEqualTo(LocalDate.of(2006, 10, 5));
        assertThat(ConsoleIO.parseDate("2006-1-05")).isEqualTo(LocalDate.of(2006, 1, 5));
        assertThat(ConsoleIO.parseDate(" 2006/10/05 ")).isEqualTo(LocalDate.of(2006, 10, 5));
        assertThat(ConsoleIO.parseDate("05-10-2006")).isEqualTo(LocalDate.of(2006, 10, 5));
    }

    @Test
    void impossibleDatesGetAClearMessage() {
        assertThatThrownBy(() -> ConsoleIO.parseDate("2006-10-0")).hasMessageContaining("day must be 1 to 31");
        assertThatThrownBy(() -> ConsoleIO.parseDate("2006-13-01")).hasMessageContaining("month must be 1 to 12");
        assertThatThrownBy(() -> ConsoleIO.parseDate("2005-02-29")).hasMessageContaining("day must be 1 to 28");
        assertThatThrownBy(() -> ConsoleIO.parseDate("06-10-05")).hasMessageContaining("4 digits");
        assertThatThrownBy(() -> ConsoleIO.parseDate("abc")).hasMessageContaining("yyyy-MM-dd");
    }
}
