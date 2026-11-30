package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class FinancialStatementsCalculatorTest {
    private fun posting(
        id: Long,
        company: Long = 1L,
        kind: FinancialPostingKind,
        amount: Long,
        competence: Long = 10L,
        cashDate: Long? = null,
        cashEffect: Long? = null
    ) = FinancialPosting(
        id = id, companyId = company, kind = kind, amountCents = amount,
        competenceDateMillis = competence, cashDateMillis = cashDate,
        cashEffectCents = cashEffect, category = kind.name, sourceReference = "test:$id"
    )

    @Test fun accrualDreDoesNotDependOnReceiptDate() {
        val entries = listOf(
            posting(1, kind = FinancialPostingKind.GROSS_REVENUE, amount = 100_000L),
            posting(2, kind = FinancialPostingKind.COST_OF_GOODS_SOLD, amount = 40_000L),
            posting(3, kind = FinancialPostingKind.OPERATING_EXPENSE, amount = 10_000L),
            posting(4, kind = FinancialPostingKind.GROSS_REVENUE, amount = 50_000L, competence = 20L, cashDate = 30L, cashEffect = 50_000L)
        )
        val dre = FinancialStatementsCalculator.incomeStatement(1L, 0L, 15L, entries)
        assertEquals(100_000L, dre.grossRevenueCents)
        assertEquals(50_000L, dre.netRevenueCents - 50_000L)
        assertEquals(50_000L, dre.ebitdaCents)
        val cash = FinancialStatementsCalculator.cashFlow(1L, 0L, 15L, entries)
        assertEquals(0L, cash.inflowsCents)
    }

    @Test fun ebitdaExcludesDepreciationInterestAndOwnerDistribution() {
        val entries = listOf(
            posting(1, kind = FinancialPostingKind.GROSS_REVENUE, amount = 100_000L),
            posting(2, kind = FinancialPostingKind.DEPRECIATION, amount = 5_000L),
            posting(3, kind = FinancialPostingKind.AMORTIZATION, amount = 2_000L),
            posting(4, kind = FinancialPostingKind.FINANCIAL_EXPENSE, amount = 3_000L),
            posting(5, kind = FinancialPostingKind.OWNER_DISTRIBUTION, amount = 9_000L)
        )
        val dre = FinancialStatementsCalculator.incomeStatement(1L, 0L, 20L, entries)
        assertEquals(100_000L, dre.ebitdaCents)
        assertEquals(93_000L, dre.managerialNetProfitCents)
    }

    @Test fun cashFlowUsesActualCashDateAndSignedNetAmounts() {
        val entries = listOf(
            posting(1, kind = FinancialPostingKind.GROSS_REVENUE, amount = 100_000L, competence = 1L, cashDate = 25L, cashEffect = 60_000L),
            posting(2, kind = FinancialPostingKind.OPERATING_EXPENSE, amount = 20_000L, competence = 1L, cashDate = 12L, cashEffect = -20_000L),
            posting(3, kind = FinancialPostingKind.FINANCIAL_EXPENSE, amount = 2_000L, competence = 1L, cashDate = 25L, cashEffect = -2_000L)
        )
        val cash = FinancialStatementsCalculator.cashFlow(1L, 20L, 30L, entries)
        assertEquals(60_000L, cash.inflowsCents)
        assertEquals(2_000L, cash.outflowsCents)
        assertEquals(58_000L, cash.netCashFlowCents)
    }

    @Test fun calculationsAreIsolatedByCompany() {
        val entries = listOf(
            posting(1, company = 1L, kind = FinancialPostingKind.GROSS_REVENUE, amount = 10_000L),
            posting(2, company = 2L, kind = FinancialPostingKind.GROSS_REVENUE, amount = 90_000L)
        )
        assertEquals(10_000L, FinancialStatementsCalculator.incomeStatement(1L, 0L, 20L, entries).grossRevenueCents)
    }

    @Test fun calculationMemoryContainsSourceIdsAndFormula() {
        val entries = listOf(posting(77, kind = FinancialPostingKind.GROSS_REVENUE, amount = 1_000L))
        val line = FinancialStatementsCalculator.incomeStatement(1L, 0L, 20L, entries)
            .calculationMemory.first { it.label == "Receita bruta" }
        assertEquals(listOf(77L), line.sourcePostingIds)
        assertFalse(line.formula.isBlank())
    }

    @Test fun rejectsInvalidPeriodsAndCashMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            FinancialStatementsCalculator.incomeStatement(1L, 20L, 10L, emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            FinancialPosting(1L, 1L, FinancialPostingKind.GROSS_REVENUE, 10L, 1L, cashDateMillis = 2L, category = "Venda", sourceReference = "venda:1")
        }
    }
}
