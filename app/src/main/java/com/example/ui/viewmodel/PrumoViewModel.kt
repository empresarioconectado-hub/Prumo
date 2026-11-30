package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.PrumoRepository
import com.example.domain.FinancialCalculator
import com.example.model.BusinessSettings
import com.example.model.CashEntry
import com.example.model.CashEntryStatus
import com.example.model.CashEntryType
import com.example.model.DailyCashPoint
import com.example.model.DreSummary
import com.example.model.FixedExpense
import com.example.model.SaleRecord
import com.example.model.SellerProfile
import com.example.model.SellerRankingItem
import com.example.model.StockItem
import com.example.model.StockMovement
import com.example.model.StockMovementType
import com.example.model.StockStatus
import java.util.Calendar
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MonthYearFilter(
    val year: Int,
    val month: Int // 0-based (Calendar.JANUARY .. Calendar.DECEMBER)
) {
    fun shifted(deltaMonths: Int): MonthYearFilter {
        val c = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, deltaMonths)
        }
        return MonthYearFilter(c.get(Calendar.YEAR), c.get(Calendar.MONTH))
    }

    fun matches(millis: Long): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == month
    }

    fun formattedLabel(): String {
        val months = listOf(
            "Jan", "Fev", "Mar", "Abr", "Mai", "Jun",
            "Jul", "Ago", "Set", "Out", "Nov", "Dez"
        )
        return "${months.getOrElse(month) { "Mês" }}/$year"
    }

    companion object {
        fun current(): MonthYearFilter {
            val c = Calendar.getInstance()
            return MonthYearFilter(c.get(Calendar.YEAR), c.get(Calendar.MONTH))
        }
    }
}

data class PrumoDashboardData(
    val settings: BusinessSettings = BusinessSettings(),
    val selectedMonth: MonthYearFilter = MonthYearFilter.current(),
    val allCashEntries: List<CashEntry> = emptyList(),
    val monthCashEntries: List<CashEntry> = emptyList(),
    val stockItems: List<StockItem> = emptyList(),
    val stockMovements: List<StockMovement> = emptyList(),
    val monthSales: List<SaleRecord> = emptyList(),
    val sellers: List<SellerProfile> = emptyList(),
    val monthFixedExpenses: List<FixedExpense> = emptyList(),
    // Executive & Cash metrics
    val realizedBalanceCents: Long = 0L,          // Saldo Atual Realizado (inicial + pagos)
    val monthPredictedEndBalanceCents: Long = 0L, // Saldo Final Previsto do Mês
    val monthInitialBalanceCents: Long = 0L,
    val monthPaidIncomeCents: Long = 0L,
    val monthPaidExpenseCents: Long = 0L,
    val monthPendingIncomeCents: Long = 0L,       // A Receber (Pendente)
    val monthPendingExpenseCents: Long = 0L,      // A Pagar (Pendente)
    val monthPartnerWithdrawalsCents: Long = 0L,  // Retiradas de Sócios (Pró-labore)
    val cashProjection30Days: List<DailyCashPoint> = emptyList(),
    val minProjected30dCents: Long = 0L,
    val isLowCashAlert: Boolean = false,
    // Stock metrics
    val totalStockCostCents: Long = 0L,
    val totalStockPotentialSaleCents: Long = 0L,
    val criticalOrReorderItems: List<StockItem> = emptyList(),
    val estimatedRestockCostCents: Long = 0L,
    // DRE & Ranking
    val dreMonth: DreSummary = DreSummary(),
    val sellerRanking: List<SellerRankingItem> = emptyList(),
    val financialCalculationError: String? = null,
    val invalidCashEntryCount: Int = 0
) {
    val hasAnyData: Boolean
        get() = allCashEntries.isNotEmpty() || stockItems.isNotEmpty() ||
            monthSales.isNotEmpty() || sellers.isNotEmpty() || monthFixedExpenses.isNotEmpty()
}

private data class RawCollections(
    val settings: BusinessSettings,
    val cash: List<CashEntry>,
    val stock: List<StockItem>,
    val movements: List<StockMovement>,
    val sales: List<SaleRecord>,
    val sellers: List<SellerProfile>
)

class PrumoViewModel(
    private val repository: PrumoRepository
) : ViewModel() {

    private val _selectedMonth = MutableStateFlow(MonthYearFilter.current())
    val selectedMonth: StateFlow<MonthYearFilter> = _selectedMonth.asStateFlow()

    private val _feedbackEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val feedbackEvents: SharedFlow<String> = _feedbackEvents.asSharedFlow()

    private val _saleSavedEvents = MutableSharedFlow<SaleRecord>(extraBufferCapacity = 1)
    val saleSavedEvents: SharedFlow<SaleRecord> = _saleSavedEvents.asSharedFlow()

    private val rawCollectionsBaseFlow = combine(
        repository.settingsFlow,
        repository.cashEntriesFlow,
        repository.stockItemsFlow,
        repository.salesFlow,
        repository.sellersFlow
    ) { settings, cash, stock, sales, sellers ->
        RawCollections(settings, cash, stock, emptyList(), sales, sellers)
    }

    private val rawCollectionsFlow = combine(
        rawCollectionsBaseFlow,
        repository.stockMovementsFlow
    ) { raw, movements ->
        raw.copy(movements = movements)
    }

    val dashboardState: StateFlow<PrumoDashboardData> = combine(
        rawCollectionsFlow,
        repository.fixedExpensesFlow,
        _selectedMonth
    ) { raw, fixedExpenses, monthFilter ->
        try {
            buildDashboardData(raw, fixedExpenses, monthFilter)
        } catch (_: ArithmeticException) {
            PrumoDashboardData(financialCalculationError = "Não foi possível calcular os indicadores: os valores acumulados excedem o limite suportado. Revise os lançamentos.")
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = PrumoDashboardData()
    )

    fun shiftMonth(delta: Int) {
        _selectedMonth.value = _selectedMonth.value.shifted(delta)
    }

    private fun buildDashboardData(
        raw: RawCollections,
        fixedExpenses: List<FixedExpense>,
        monthFilter: MonthYearFilter
    ): PrumoDashboardData {
        val settings = raw.settings
        val allCash = raw.cash
        val monthCash = allCash.filter { monthFilter.matches(it.dateMillis) }
        val monthStart = Calendar.getInstance().apply {
            set(Calendar.YEAR, monthFilter.year)
            set(Calendar.MONTH, monthFilter.month)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val paidBeforeMonth = allCash.filter {
            it.dateMillis < monthStart && it.entryStatus == CashEntryStatus.PAID
        }
        val monthInitialBalance = FinancialCalculator.add(
            settings.initialBalanceCents,
            FinancialCalculator.subtract(
                FinancialCalculator.sumByCents(paidBeforeMonth.filter { it.entryType == CashEntryType.INCOME }) { it.amountCents },
                FinancialCalculator.sumByCents(paidBeforeMonth.filter { it.entryType == CashEntryType.EXPENSE }) { it.amountCents }
            )
        )

        val allPaidIncome = allCash.filter { it.entryType == CashEntryType.INCOME && it.entryStatus == CashEntryStatus.PAID }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val allPaidExpense = allCash.filter { it.entryType == CashEntryType.EXPENSE && it.entryStatus == CashEntryStatus.PAID }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val realizedBalance = FinancialCalculator.add(settings.initialBalanceCents, FinancialCalculator.subtract(allPaidIncome, allPaidExpense))

        val monthPaidIncome = monthCash.filter { it.entryType == CashEntryType.INCOME && it.entryStatus == CashEntryStatus.PAID }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val monthPaidExpense = monthCash.filter { it.entryType == CashEntryType.EXPENSE && it.entryStatus == CashEntryStatus.PAID }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val monthPendingIncome = monthCash.filter { it.entryType == CashEntryType.INCOME && it.entryStatus == CashEntryStatus.PENDING }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val monthPendingExpense = monthCash.filter { it.entryType == CashEntryType.EXPENSE && it.entryStatus == CashEntryStatus.PENDING }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val monthPartnerWithdrawals = monthCash.filter { it.isPartnerWithdrawal }
            .let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }

        val monthPredictedEndBalance = FinancialCalculator.subtract(
            FinancialCalculator.add(FinancialCalculator.add(monthInitialBalance, monthPaidIncome), monthPendingIncome),
            FinancialCalculator.add(monthPaidExpense, monthPendingExpense)
        )

        // 30-day day-by-day simulator/projection from today
        val dayMs = 24L * 60L * 60L * 1000L
        val todayStart = startOfDayMillis(System.currentTimeMillis())
        val pendingAll = allCash.filter { it.entryStatus == CashEntryStatus.PENDING }

        var runningBalance = realizedBalance
        val projection30 = (0..29).map { offset ->
            val dayStart = todayStart + offset * dayMs
            val dayEnd = dayStart + dayMs - 1L
            val dayItems = pendingAll.filter { it.dateMillis in dayStart..dayEnd }
            val dayIn = dayItems.filter { it.entryType == CashEntryType.INCOME }.let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
            val dayOut = dayItems.filter { it.entryType == CashEntryType.EXPENSE }.let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
            // Include overdue pending items on day 0
            val overdueDelta = if (offset == 0) {
                val overdue = pendingAll.filter { it.dateMillis < todayStart }
                val overdueIn = overdue.filter { it.entryType == CashEntryType.INCOME }.let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
                val overdueOut = overdue.filter { it.entryType == CashEntryType.EXPENSE }.let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
                FinancialCalculator.subtract(overdueIn, overdueOut)
            } else 0L

            runningBalance = FinancialCalculator.add(runningBalance, FinancialCalculator.add(FinancialCalculator.subtract(dayIn, dayOut), overdueDelta))
            DailyCashPoint(
                dayOffset = offset,
                dateMillis = dayStart,
                expectedInflowCents = dayIn,
                expectedOutflowCents = dayOut,
                projectedBalanceCents = runningBalance,
                isLowCash = runningBalance < settings.minCashAlertCents
            )
        }

        val minProj = projection30.minOfOrNull { it.projectedBalanceCents } ?: realizedBalance
        val isLowCashAlert = realizedBalance < settings.minCashAlertCents || minProj < settings.minCashAlertCents

        // Stock calculations (critical first: OUT_OF_STOCK -> REORDER -> NORMAL)
        val sortedStock = raw.stock.sortedWith(
            compareBy<StockItem> {
                when (it.status) {
                    StockStatus.OUT_OF_STOCK -> 0
                    StockStatus.REORDER -> 1
                    StockStatus.NORMAL -> 2
                }
            }.thenBy { it.name.lowercase() }
        )
        val criticalOrReorder = sortedStock.filter { it.status != StockStatus.NORMAL }
        val totalStockCost = FinancialCalculator.sumByCents(sortedStock) { it.stockCostValueCents }
        val totalStockPotentialSale = FinancialCalculator.sumByCents(sortedStock) { it.potentialSaleValueCents }
        val restockCost = FinancialCalculator.sumByCents(criticalOrReorder) { it.estimatedPurchaseCostCents }

        // Sales, Fixed Expenses & DRE for selected month
        val monthSales = raw.sales.filter { monthFilter.matches(it.saleDateMillis) }
        val monthFixed = fixedExpenses.filter { monthFilter.matches(it.dateMillis) }

        val grossRevenue = FinancialCalculator.sumByCents(monthSales) { it.grossAmountCents }
        val salesTaxes = FinancialCalculator.sumByCents(monthSales) { it.taxCents }
        val netRevenue = FinancialCalculator.subtract(grossRevenue, salesTaxes)
        val cmv = FinancialCalculator.sumByCents(monthSales) { it.costAmountCents }
        val commissions = FinancialCalculator.sumByCents(monthSales) { it.commissionCents }
        val contributionMargin = FinancialCalculator.subtract(FinancialCalculator.subtract(netRevenue, cmv), commissions)

        val fixedTotal = monthFixed.let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } }
        val fixedByCategory = monthFixed.groupBy { it.category }.mapValues { (_, list) -> list.let { FinancialCalculator.sumByCents(it) { entry -> entry.amountCents } } }
        val ebitda = FinancialCalculator.subtract(contributionMargin, fixedTotal)

        val dreMonth = DreSummary(
            grossRevenueCents = grossRevenue,
            salesTaxesCents = salesTaxes,
            netRevenueCents = netRevenue,
            costOfGoodsCents = cmv,
            commissionsCents = commissions,
            contributionMarginCents = contributionMargin,
            fixedExpensesCents = fixedTotal,
            fixedExpensesByCategory = fixedByCategory,
            operatingProfitEbitdaCents = ebitda,
            netProfitCents = ebitda
        )

        // Seller ranking
        val salesBySeller = monthSales.groupBy { it.sellerName.trim() }
        val allSellerNames = (raw.sellers.map { it.name.trim() } + salesBySeller.keys)
            .distinct()
            .filter { it.isNotBlank() }

        val ranking = allSellerNames.map { sellerName ->
            val profile = raw.sellers.firstOrNull { it.name.equals(sellerName, ignoreCase = true) }
            val sellerSales = salesBySeller[sellerName].orEmpty()
            val totalSold = FinancialCalculator.sumByCents(sellerSales) { it.grossAmountCents }
            val goal = profile?.monthlyGoalCents ?: 1_000_000L
            val commRate = profile?.commissionPercent ?: sellerSales.firstOrNull()?.commissionPercent ?: 5.0
            val estCommission = if (profile != null) {
                BigDecimal.valueOf(totalSold).multiply(BigDecimal.valueOf(profile.commissionPercent))
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValueExact()
            } else {
                FinancialCalculator.sumByCents(sellerSales) { it.commissionCents }
            }
            SellerRankingItem(
                sellerId = profile?.id,
                sellerName = sellerName,
                totalSalesCents = totalSold,
                goalCents = goal,
                commissionPercent = commRate,
                estimatedCommissionCents = estCommission,
                salesCount = sellerSales.size
            )
        }.sortedByDescending { it.totalSalesCents }

        return PrumoDashboardData(
            settings = settings,
            selectedMonth = monthFilter,
            allCashEntries = allCash,
            monthCashEntries = monthCash,
            stockItems = sortedStock,
            stockMovements = raw.movements,
            monthSales = monthSales,
            sellers = raw.sellers,
            monthFixedExpenses = monthFixed,
            realizedBalanceCents = realizedBalance,
            monthPredictedEndBalanceCents = monthPredictedEndBalance,
            monthInitialBalanceCents = monthInitialBalance,
            monthPaidIncomeCents = monthPaidIncome,
            monthPaidExpenseCents = monthPaidExpense,
            monthPendingIncomeCents = monthPendingIncome,
            monthPendingExpenseCents = monthPendingExpense,
            monthPartnerWithdrawalsCents = monthPartnerWithdrawals,
            cashProjection30Days = projection30,
            minProjected30dCents = minProj,
            isLowCashAlert = isLowCashAlert,
            totalStockCostCents = totalStockCost,
            totalStockPotentialSaleCents = totalStockPotentialSale,
            criticalOrReorderItems = criticalOrReorder,
            estimatedRestockCostCents = restockCost,
            dreMonth = dreMonth,
            sellerRanking = ranking,
            invalidCashEntryCount = allCash.count { it.entryType == CashEntryType.UNKNOWN || it.entryStatus == CashEntryStatus.UNKNOWN }
        )
    }

    private fun startOfDayMillis(millis: Long): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return c.timeInMillis
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                repository.setAppLockEnabled(enabled)
                _feedbackEvents.tryEmit(if (enabled) "Bloqueio do Prumo ativado." else "Bloqueio do Prumo desativado.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível alterar o bloqueio.")
            }
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            try {
                repository.setThemeMode(mode)
                _feedbackEvents.tryEmit("Aparência atualizada.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível alterar a aparência.")
            }
        }
    }

    fun saveSettings(businessName: String, initialBalanceCents: Long, minCashAlertCents: Long, taxRatePercent: Double) {
        viewModelScope.launch {
            try {
                repository.updateSettings(businessName, initialBalanceCents, minCashAlertCents, taxRatePercent)
                _feedbackEvents.tryEmit("Parâmetros atualizados.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível atualizar os parâmetros.")
            }
        }
    }

    fun saveCashEntry(entry: CashEntry) {
        viewModelScope.launch {
            try {
                val saved = repository.saveCashEntry(entry)
                _feedbackEvents.tryEmit(
                    if (!saved) "Este lançamento pertence a uma venda. Edite a venda para manter os dados consistentes."
                    else if (entry.id == 0L) "Lançamento salvo no caixa." else "Lançamento atualizado."
                )
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível salvar o lançamento.")
            }
        }
    }

    fun markAsPaid(entry: CashEntry) {
        viewModelScope.launch {
            try {
                val next = if (entry.entryStatus == CashEntryStatus.PENDING) CashEntryStatus.PAID else CashEntryStatus.PENDING
                repository.markCashEntryStatus(entry.id, next)
                _feedbackEvents.tryEmit("Status alterado para ${next.label}.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível alterar o status do lançamento.")
            }
        }
    }

    fun deleteCashEntry(id: Long) {
        viewModelScope.launch {
            try {
                val deleted = repository.deleteCashEntry(id)
                _feedbackEvents.tryEmit(
                    if (deleted) "Lançamento removido."
                    else "Este lançamento pertence a uma venda. Exclua a venda para remover o recebimento vinculado."
                )
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível remover o lançamento.")
            }
        }
    }

    fun saveStockItem(item: StockItem) {
        viewModelScope.launch {
            try {
                repository.saveStockItem(item)
                _feedbackEvents.tryEmit(if (item.id == 0L) "Produto cadastrado no estoque." else "Produto atualizado.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível salvar o produto.")
            }
        }
    }

    fun applyStockMovement(item: StockItem, movementType: StockMovementType, units: Long) {
        viewModelScope.launch {
            try {
                val ok = repository.applyStockMovement(item, movementType, units)
                if (ok) {
                    _feedbackEvents.tryEmit("Estoque atualizado: ${item.sku}.")
                } else {
                    _feedbackEvents.tryEmit("Produto não encontrado no estoque.")
                }
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível movimentar o estoque.")
            }
        }
    }

    fun deleteStockItem(id: Long) {
        viewModelScope.launch {
            try {
                val deleted = repository.deleteStockItem(id)
                _feedbackEvents.tryEmit(
                    if (deleted) "Produto removido."
                    else "Não é possível excluir este produto: existem vendas vinculadas ao seu histórico."
                )
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível remover o produto.")
            }
        }
    }

    fun saveSale(sale: SaleRecord) {
        viewModelScope.launch {
            try {
                val savedSale = repository.saveSale(sale)
                _feedbackEvents.tryEmit(if (sale.id == 0L) "Venda registrada no caixa, estoque e DRE." else "Venda atualizada.")
                if (sale.id == 0L) _saleSavedEvents.tryEmit(savedSale)
            } catch (error: IllegalArgumentException) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível registrar a venda.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit("Falha ao registrar venda: ${error.message}")
            }
        }
    }

    fun deleteSale(id: Long) {
        viewModelScope.launch {
            try {
                repository.deleteSale(id)
                _feedbackEvents.tryEmit("Venda removida.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível excluir a venda.")
            }
        }
    }

    fun saveSeller(seller: SellerProfile) {
        viewModelScope.launch {
            try {
                repository.saveSeller(seller)
                _feedbackEvents.tryEmit(if (seller.id == 0L) "Vendedor cadastrado." else "Meta atualizada.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível salvar o vendedor.")
            }
        }
    }

    fun deleteSeller(id: Long) {
        viewModelScope.launch {
            try {
                repository.deleteSeller(id)
                _feedbackEvents.tryEmit("Vendedor removido.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível remover o vendedor.")
            }
        }
    }

    fun saveFixedExpense(expense: FixedExpense) {
        viewModelScope.launch {
            try {
                repository.saveFixedExpense(expense)
                _feedbackEvents.tryEmit(if (expense.id == 0L) "Despesa fixa registrada." else "Despesa fixa atualizada.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível salvar a despesa.")
            }
        }
    }

    fun deleteFixedExpense(id: Long) {
        viewModelScope.launch {
            try {
                repository.deleteFixedExpense(id)
                _feedbackEvents.tryEmit("Despesa fixa removida.")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível remover a despesa.")
            }
        }
    }

    fun loadSampleData() {
        viewModelScope.launch {
            try {
                repository.loadSampleData()
                _feedbackEvents.tryEmit("Dados de exemplo carregados!")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "Não foi possível carregar os dados de exemplo.")
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            try {
                repository.clearAllData()
                _feedbackEvents.tryEmit("Dados limpos. Pronto para começar do zero!")
            } catch (error: Exception) {
                _feedbackEvents.tryEmit(error.message ?: "A limpeza não foi concluída.")
            }
        }
    }
}
