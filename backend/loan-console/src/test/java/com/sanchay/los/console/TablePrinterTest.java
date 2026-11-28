package com.sanchay.los.console;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TablePrinterTest {

    @Test
    void rendersBoxWithRightAlignedAmounts() {
        String out = new TablePrinter(List.of("Name", "Amount"), false, true)
                .row("Aarav", "₹ 1,00,000.00")
                .row("Diya", "₹ 8,884.88")
                .footer("TOTAL", "₹ 1,08,884.88")
                .render();
        assertThat(out).startsWith("┌").contains("│ Aarav │ ₹ 1,00,000.00 │").contains("│ Diya  │    ₹ 8,884.88 │")
                .contains("│ TOTAL │ ₹ 1,08,884.88 │").endsWith("┘\n");
    }

    @Test
    void ansiCodesDoNotBreakAlignment() {
        assertThat(TablePrinter.visible("\u001B[32mPASS\u001B[0m")).isEqualTo(4);
    }
}
