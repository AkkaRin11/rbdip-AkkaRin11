package com.rbdip.bookstore.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PricingCalculatorTest {

    private final PricingCalculator calculator = new PricingCalculator();

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
        "10, 0, regular, NULL, 0.00",
        "10, 1, regular, NULL, 10.00",
        "10, 9, regular, NULL, 90.00",
        "10, 10, regular, NULL, 100.00",
        "10, 11, regular, NULL, 104.50",
        "100, 1, vip, NULL, 90.00",
        "100, 1, wholesale, NULL, 85.00",
        "100, 1, unknown, NULL, 100.00",
        "100, 1, NULL, NULL, 100.00",
        "100, 1, VIP, NULL, 100.00",
        "100, 1, regular, SAVE10, 90.00",
        "100, 1, regular, SAVE20PERCENT, 80.00",
        "100, 1, regular, INVALID, 100.00",
        "100, 1, regular, save10, 100.00",
        "9.99, 1, regular, SAVE10, 0.00",
        "10, 1, regular, SAVE10, 0.00",
        "10.01, 1, regular, SAVE10, 0.01",
        "999.99, 1, regular, NULL, 999.99",
        "1000, 1, regular, NULL, 1000.00",
        "1000.01, 1, regular, NULL, 980.01",
        "1100, 1, vip, NULL, 990.00",
        "1010, 1, regular, SAVE10, 1000.00",
        "1250, 1, regular, SAVE20PERCENT, 1000.00",
        "1250.01, 1, regular, SAVE20PERCENT, 980.01",
        "1400, 1, wholesale, SAVE20PERCENT, 952.00",
        "1500, 1, wholesale, SAVE20PERCENT, 999.60",
        "110, 11, vip, SAVE10, 1004.06",
        "147.05, 11, wholesale, SAVE20PERCENT, 1024.04",
        "1.004, 1, regular, NULL, 1.00",
        "1.005, 1, regular, NULL, 1.01",
        "-5, 1, regular, NULL, 0.00",
        "5, -1, regular, NULL, 0.00"
    })
    void calculatesDiscountsAndBoundaries(String price, int quantity, String customerType,
                                         String coupon, String expected) {
        BigDecimal total = calculator.calculateOrderTotal(List.of(item(price, quantity)), customerType, coupon);
        assertThat(total).isEqualTo(new BigDecimal(expected));
    }

    @Test
    void appliesQuantityDiscountToIndividualLinesBeforeOrderDiscounts() {
        List<PricingCalculator.LineItem> items = List.of(item("10", 11), item("20", 2));
        assertThat(calculator.calculateOrderTotal(items, "wholesale", "SAVE20PERCENT"))
                .isEqualTo(new BigDecimal("98.26"));
    }

    @Test
    void roundsOnlyAfterAddingAllLines() {
        List<PricingCalculator.LineItem> items = List.of(item("0.004", 1), item("0.004", 1));
        assertThat(calculator.calculateOrderTotal(items, "regular", null))
                .isEqualTo(new BigDecimal("0.01"));
    }

    @Test
    void roundsOnlyAfterApplyingCustomerDiscountAndCoupon() {
        assertThat(calculator.calculateOrderTotal(List.of(item("1.005", 1)), "vip", "SAVE20PERCENT"))
                .isEqualTo(new BigDecimal("0.72"));
    }

    @Test
    void subtractsNegativeLinesBeforeApplyingOrderDiscounts() {
        List<PricingCalculator.LineItem> items = List.of(item("100", 1), item("20", -1));
        assertThat(calculator.calculateOrderTotal(items, "regular", "SAVE10"))
                .isEqualTo(new BigDecimal("70.00"));
    }

    @Test
    void emptyOrderRemainsZeroWithCoupon() {
        assertThat(calculator.calculateOrderTotal(List.of(), "vip", "SAVE10"))
                .isEqualTo(new BigDecimal("0.00"));
    }

    private PricingCalculator.LineItem item(String price, int quantity) {
        return new PricingCalculator.LineItem(new BigDecimal(price), quantity);
    }
}
