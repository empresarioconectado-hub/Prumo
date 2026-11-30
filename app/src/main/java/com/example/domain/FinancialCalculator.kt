package com.example.domain

/**
 * Exact arithmetic for all monetary values stored as integer cents.
 * Overflow is intentionally propagated as ArithmeticException.
 */
internal object FinancialCalculator {
    fun add(left: Long, right: Long): Long = Math.addExact(left, right)
    fun subtract(left: Long, right: Long): Long = Math.subtractExact(left, right)
    fun multiply(left: Long, right: Long): Long = Math.multiplyExact(left, right)
    fun sumCents(values: Iterable<Long>): Long = values.fold(0L) { total, value -> add(total, value) }
    fun <T> sumByCents(values: Iterable<T>, amount: (T) -> Long): Long =
        values.fold(0L) { total, item -> add(total, amount(item)) }
}
