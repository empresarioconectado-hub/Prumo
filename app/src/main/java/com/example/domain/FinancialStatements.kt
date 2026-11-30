package com.example.domain

/**
 * Immutable financial posting used by the competence statement and cash-flow projection.
 * Amounts are positive integer cents; cashEffectCents is signed (inflow positive, outflow negative).
 * A partial receipt/payment is represented by a separate posting linked through sourceReference.
 */
enum class FinancialPostingKind {
    GROSS_REVENUE,
    SALES_DISCOUNT,
    SALES_TAX,
    SALES_RETURN,
    COST_OF_GOODS_SOLD,
    COMMISSION,
    OPERATING_EXPENSE,
    DEPRECIATION,
    AMORTIZATION,
    FINANCIAL_EXPENSE,
    FINANCIAL_INCOME,
    INCOME_TAX,
    OWNER_DISTRIBUTION,
    LOAN_PRINCIPAL,
    LOAN_PROCEEDS,
    OTHER_CASH_MOVEMENT
}

data class FinancialPosting(
    val id: Long,
    val companyId: Long,
    val kind: FinancialPostingKind,
    val amountCents: Long,
    val competenceDateMillis: Long,
    val cashDateMillis: Long? = null,
    val cashEffectCents: Long? = null,
    val category: String,
    val sourceReference: String
) {
    init {
        require(id > 0L) { "O identificador do lançamento deve ser positivo." }
        require(companyId > 0L) { "O lançamento deve pertencer a uma empresa válida." }
        require(amountCents >= 0L) { "O valor do lançamento não pode ser negativo." }
        require(category.isNotBlank()) { "A categoria do lançamento é obrigatória." }
        require(sourceReference.isNotBlank()) { "A origem do lançamento é obrigatória." }
        require((cashDateMillis == null) == (cashEffectCents == null)) {
            "Data e efeito de caixa devem ser informados juntos."
        }
    }
}

data class FinancialCalculationLine(
    val label: String,
    val amountCents: Long,
    val sourcePostingIds: List<Long>,
    val formula: String
)

data class AccrualIncomeStatement(
    val companyId: Long,
    val startMillis: Long,
    val endMillis: Long,
    val grossRevenueCents: Long,
    val salesDeductionsCents: Long,
    val netRevenueCents: Long,
    val costOfGoodsSoldCents: Long,
    val grossProfitCents: Long,
    val commissionsCents: Long,
    val operatingExpensesCents: Long,
    val ebitdaCents: Long,
    val depreciationCents: Long,
    val amortizationCents: Long,
    val ebitCents: Long,
    val financialIncomeCents: Long,
    val financialExpensesCents: Long,
    val incomeTaxesCents: Long,
    val managerialNetProfitCents: Long,
    val calculationMemory: List<FinancialCalculationLine>
)

data class RealizedCashFlow(
    val companyId: Long,
    val startMillis: Long,
    val endMillis: Long,
    val inflowsCents: Long,
    val outflowsCents: Long,
    val netCashFlowCents: Long,
    val calculationMemory: List<FinancialCalculationLine>
)

/**
 * Pure calculator: DRE uses competence dates; cash flow uses actual cash dates.
 * Loan proceeds, loan principal and owner distributions never become revenue/expense in this DRE.
 */
object FinancialStatementsCalculator {
    fun incomeStatement(
        companyId: Long,
        startMillis: Long,
        endMillis: Long,
        postings: List<FinancialPosting>
    ): AccrualIncomeStatement {
        require(companyId > 0L) { "Empresa inválida." }
        require(startMillis <= endMillis) { "Período financeiro inválido." }
        val period = postings.filter {
            it.companyId == companyId && it.competenceDateMillis in startMillis..endMillis
        }
        fun total(kind: FinancialPostingKind): Long =
            period.filter { it.kind == kind }.fold(0L) { sum, item -> Math.addExact(sum, item.amountCents) }
        fun ids(vararg kinds: FinancialPostingKind): List<Long> =
            period.filter { it.kind in kinds }.map { it.id }

        val gross = total(FinancialPostingKind.GROSS_REVENUE)
        val deductions = sum(
            total(FinancialPostingKind.SALES_DISCOUNT),
            total(FinancialPostingKind.SALES_TAX),
            total(FinancialPostingKind.SALES_RETURN)
        )
        val netRevenue = Math.subtractExact(gross, deductions)
        val cmv = total(FinancialPostingKind.COST_OF_GOODS_SOLD)
        val grossProfit = Math.subtractExact(netRevenue, cmv)
        val commissions = total(FinancialPostingKind.COMMISSION)
        val operatingExpenses = total(FinancialPostingKind.OPERATING_EXPENSE)
        val ebitda = Math.subtractExact(Math.subtractExact(grossProfit, commissions), operatingExpenses)
        val depreciation = total(FinancialPostingKind.DEPRECIATION)
        val amortization = total(FinancialPostingKind.AMORTIZATION)
        val ebit = Math.subtractExact(Math.subtractExact(ebitda, depreciation), amortization)
        val financialIncome = total(FinancialPostingKind.FINANCIAL_INCOME)
        val financialExpenses = total(FinancialPostingKind.FINANCIAL_EXPENSE)
        val incomeTaxes = total(FinancialPostingKind.INCOME_TAX)
        val netProfit = Math.subtractExact(
            Math.addExact(Math.subtractExact(ebit, financialExpenses), financialIncome),
            incomeTaxes
        )

        val memory = listOf(
            FinancialCalculationLine("Receita bruta", gross, ids(FinancialPostingKind.GROSS_REVENUE), "Soma das vendas por competência"),
            FinancialCalculationLine("Deduções da receita", deductions, ids(FinancialPostingKind.SALES_DISCOUNT, FinancialPostingKind.SALES_TAX, FinancialPostingKind.SALES_RETURN), "Descontos + tributos sobre vendas + devoluções"),
            FinancialCalculationLine("Receita líquida", netRevenue, ids(FinancialPostingKind.GROSS_REVENUE, FinancialPostingKind.SALES_DISCOUNT, FinancialPostingKind.SALES_TAX, FinancialPostingKind.SALES_RETURN), "Receita bruta - deduções"),
            FinancialCalculationLine("CMV", cmv, ids(FinancialPostingKind.COST_OF_GOODS_SOLD), "Custo médio vigente × quantidade vendida"),
            FinancialCalculationLine("Lucro bruto", grossProfit, ids(FinancialPostingKind.GROSS_REVENUE, FinancialPostingKind.SALES_DISCOUNT, FinancialPostingKind.SALES_TAX, FinancialPostingKind.SALES_RETURN, FinancialPostingKind.COST_OF_GOODS_SOLD), "Receita líquida - CMV"),
            FinancialCalculationLine("Comissões", commissions, ids(FinancialPostingKind.COMMISSION), "Percentual configurado × base bruta da venda"),
            FinancialCalculationLine("Despesas operacionais", operatingExpenses, ids(FinancialPostingKind.OPERATING_EXPENSE), "Soma das despesas operacionais por competência"),
            FinancialCalculationLine("EBITDA", ebitda, ids(FinancialPostingKind.GROSS_REVENUE, FinancialPostingKind.SALES_DISCOUNT, FinancialPostingKind.SALES_TAX, FinancialPostingKind.SALES_RETURN, FinancialPostingKind.COST_OF_GOODS_SOLD, FinancialPostingKind.COMMISSION, FinancialPostingKind.OPERATING_EXPENSE), "Lucro bruto - comissões - despesas operacionais"),
            FinancialCalculationLine("Depreciação e amortização", Math.addExact(depreciation, amortization), ids(FinancialPostingKind.DEPRECIATION, FinancialPostingKind.AMORTIZATION), "Depreciação + amortização"),
            FinancialCalculationLine("Resultado financeiro", Math.subtractExact(financialIncome, financialExpenses), ids(FinancialPostingKind.FINANCIAL_INCOME, FinancialPostingKind.FINANCIAL_EXPENSE), "Receitas financeiras - despesas financeiras"),
            FinancialCalculationLine("Impostos sobre o lucro", incomeTaxes, ids(FinancialPostingKind.INCOME_TAX), "Tributos incidentes sobre o lucro, quando aplicáveis"),
            FinancialCalculationLine("Lucro líquido gerencial", netProfit, ids(FinancialPostingKind.GROSS_REVENUE, FinancialPostingKind.SALES_DISCOUNT, FinancialPostingKind.SALES_TAX, FinancialPostingKind.SALES_RETURN, FinancialPostingKind.COST_OF_GOODS_SOLD, FinancialPostingKind.COMMISSION, FinancialPostingKind.OPERATING_EXPENSE, FinancialPostingKind.DEPRECIATION, FinancialPostingKind.AMORTIZATION, FinancialPostingKind.FINANCIAL_INCOME, FinancialPostingKind.FINANCIAL_EXPENSE, FinancialPostingKind.INCOME_TAX), "EBITDA - depreciação - amortização - despesas financeiras + receitas financeiras - impostos sobre o lucro")
        )
        return AccrualIncomeStatement(
            companyId, startMillis, endMillis, gross, deductions, netRevenue, cmv,
            grossProfit, commissions, operatingExpenses, ebitda, depreciation,
            amortization, ebit, financialIncome, financialExpenses, incomeTaxes,
            netProfit, memory
        )
    }

    fun cashFlow(
        companyId: Long,
        startMillis: Long,
        endMillis: Long,
        postings: List<FinancialPosting>
    ): RealizedCashFlow {
        require(companyId > 0L) { "Empresa inválida." }
        require(startMillis <= endMillis) { "Período financeiro inválido." }
        val realized = postings.filter {
            it.companyId == companyId &&
                it.cashDateMillis?.let { date -> date in startMillis..endMillis } == true
        }
        val inflows = realized.filter { (it.cashEffectCents ?: 0L) > 0L }
            .fold(0L) { sum, item -> Math.addExact(sum, item.cashEffectCents!!) }
        val outflows = realized.filter { (it.cashEffectCents ?: 0L) < 0L }
            .fold(0L) { sum, item -> Math.addExact(sum, Math.negateExact(item.cashEffectCents!!)) }
        return RealizedCashFlow(
            companyId, startMillis, endMillis, inflows, outflows,
            Math.subtractExact(inflows, outflows),
            listOf(
                FinancialCalculationLine("Entradas realizadas", inflows, realized.filter { (it.cashEffectCents ?: 0L) > 0L }.map { it.id }, "Soma dos efeitos de caixa positivos"),
                FinancialCalculationLine("Saídas realizadas", outflows, realized.filter { (it.cashEffectCents ?: 0L) < 0L }.map { it.id }, "Módulo dos efeitos de caixa negativos"),
                FinancialCalculationLine("Fluxo líquido realizado", Math.subtractExact(inflows, outflows), realized.map { it.id }, "Entradas realizadas - saídas realizadas")
            )
        )
    }

    private fun sum(a: Long, b: Long, c: Long): Long =
        Math.addExact(Math.addExact(a, b), c)
}
