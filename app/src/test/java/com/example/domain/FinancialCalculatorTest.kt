package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FinancialCalculatorTest {
    @Test fun sumsCentsExactly() {
        assertEquals(600L, FinancialCalculator.sumCents(listOf(100L, 200L, 300L)))
    }
    @Test fun sumByCentsUsesExactAddition() {
        data class Entry(val amount: Long)
        assertEquals(300L, FinancialCalculator.sumByCents(listOf(Entry(100), Entry(200))) { it.amount })
    }
    @Test fun rejectsPositiveOverflow() {
        assertThrows(ArithmeticException::class.java) { FinancialCalculator.add(Long.MAX_VALUE, 1L) }
        assertThrows(ArithmeticException::class.java) { FinancialCalculator.sumCents(listOf(Long.MAX_VALUE, 1L)) }
    }
    @Test fun rejectsNegativeOverflow() {
        assertThrows(ArithmeticException::class.java) { FinancialCalculator.subtract(Long.MIN_VALUE, 1L) }
    }
    @Test fun rejectsMultiplicationOverflow() {
        assertThrows(ArithmeticException::class.java) { FinancialCalculator.multiply(Long.MAX_VALUE, 2L) }
    }
}
