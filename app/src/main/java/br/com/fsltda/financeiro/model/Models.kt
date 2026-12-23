package br.com.fsltda.financeiro.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

object FlexibleStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            if (element is JsonNull) return ""
            if (element is JsonPrimitive) return element.content
        }
        return decoder.decodeString()
    }

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }
}

object FlexibleNullableStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleNullableString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String? {
        if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            if (element is JsonNull) return null
            if (element is JsonPrimitive) {
                val content = element.content
                return if (content.isBlank() || content == "null") null else content
            }
        }
        return runCatching { decoder.decodeString() }.getOrNull()
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) {
            encoder.encodeNull()
        } else {
            encoder.encodeString(value)
        }
    }
}

object FlexibleDoubleSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleDouble", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double {
        if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            if (element is JsonNull) return 0.0
            if (element is JsonPrimitive) {
                return element.doubleOrNull
                    ?: element.content.replace(",", ".").toDoubleOrNull()
                    ?: 0.0
            }
        }
        return runCatching { decoder.decodeDouble() }.getOrDefault(0.0)
    }

    override fun serialize(encoder: Encoder, value: Double) {
        encoder.encodeDouble(if (value.isFinite()) value else 0.0)
    }
}

@Serializable
data class BankAccount(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String,
    val name: String,
    val icon: String = "ri-bank-line",
    @Serializable(with = FlexibleDoubleSerializer::class)
    val balance: Double = 0.0
)

@Serializable
data class UserMetadata(
    @SerialName("full_name")
    val fullName: String? = null,
    @SerialName("monthly_accounts")
    val monthlyAccounts: List<BankAccount>? = null
)

@Serializable
data class AppUser(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String,
    val email: String = "",
    @SerialName("user_metadata")
    val userMetadata: UserMetadata? = null
) {
    val displayName: String
        get() = userMetadata?.fullName?.takeIf { it.isNotBlank() }
            ?: email.substringBefore("@").replaceFirstChar { it.uppercase() }.ifBlank { "Usuário" }
}

@Serializable
data class AuthSession(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("refresh_token")
    val refreshToken: String = "",
    @SerialName("expires_at")
    val expiresAt: Long? = null,
    val user: AppUser
)

@Serializable
data class Transaction(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val userId: String? = null,
    val description: String = "",
    @Serializable(with = FlexibleDoubleSerializer::class)
    val amount: Double = 0.0,
    val type: String = "expense", // "income" | "expense"
    val category: String = "Outros",
    val date: String = "", // YYYY-MM-DD
    @SerialName("due_date")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val dueDate: String? = null,
    @SerialName("paid_status")
    val paidStatus: String = "pending", // "paid" | "pending"
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val recurrence: String? = null, // null | "daily" | "weekly" | "monthly" | "yearly"
    @SerialName("recurrence_end")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val recurrenceEnd: String? = null,
    @SerialName("parent_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val parentId: String? = null,
    @SerialName("created_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdAt: String? = null
)

data class TransactionInput(
    val description: String,
    val amount: Double,
    val type: String,
    val category: String,
    val date: String,
    val dueDate: String?,
    val paidStatus: String,
    val recurrence: String?,
    val recurrenceEnd: String?,
    val parentId: String? = null
)

@Serializable
data class Note(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val userId: String? = null,
    val content: String = "",
    @SerialName("created_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdAt: String? = null
)

@Serializable
data class Budget(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val userId: String? = null,
    val category: String = "",
    @Serializable(with = FlexibleDoubleSerializer::class)
    val amount: Double = 0.0,
    val month: String = "" // YYYY-MM
)

@Serializable
data class Goal(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val userId: String? = null,
    val name: String = "",
    @SerialName("target_amount")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val targetAmount: Double = 0.0,
    @SerialName("current_amount")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentAmount: Double = 0.0,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val deadline: String? = null,
    @SerialName("created_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdAt: String? = null
)

@Serializable
data class GoalContribution(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val userId: String? = null,
    @SerialName("goal_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val goalId: String = "",
    @Serializable(with = FlexibleDoubleSerializer::class)
    val amount: Double = 0.0,
    val date: String = ""
)

@Serializable
data class DemoStoreData(
    val transactions: List<Transaction> = emptyList(),
    val notes: List<Note> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    val goals: List<Goal> = emptyList(),
    @SerialName("goal_contributions")
    val goalContributions: List<GoalContribution> = emptyList(),
    val accounts: List<BankAccount> = emptyList()
)

// ==========================================
// Domain & Analytics Models
// ==========================================

enum class InsightSeverity { SUCCESS, WARNING, INFO }

data class InsightItem(
    val severity: InsightSeverity,
    val title: String,
    val message: String
)

enum class VariationDirection { UP, DOWN, SAME }

data class VariationItem(
    val key: String,
    val description: String,
    val category: String,
    val prevAmount: Double,
    val curAmount: Double,
    val diff: Double,
    val pct: Double,
    val direction: VariationDirection
)

data class VariationReport(
    val prevLabel: String,
    val curLabel: String,
    val items: List<VariationItem>,
    val increasesCount: Int,
    val decreasesCount: Int,
    val sameCount: Int,
    val prevTotalComparable: Double,
    val curTotalComparable: Double,
    val netDiff: Double,
    val netPct: Double
)

enum class BudgetHealth { OK, WARNING, DANGER }

data class BudgetStatus(
    val budget: Budget,
    val spent: Double,
    val percentage: Double,
    val health: BudgetHealth
)

data class CashFlowProjection(
    val labels: List<String>,
    val values: List<Double>,
    val avgIncome: Double,
    val avgExpense: Double,
    val usedRealAccounts: Boolean
)

data class MonthlyBarPoint(
    val label: String,
    val income: Double,
    val expense: Double
)

data class CategorySlice(
    val category: String,
    val amount: Double,
    val percentage: Double
)

data class WeeklySlice(
    val index: Int,
    val label: String,
    val rangeLabel: String,
    val days: Int,
    val amount: Double
)

enum class PaydayMode(val storageValue: String) {
    ACCOUNTS("accounts"),
    AFTER_PENDING("after-pending");

    companion object {
        fun fromStorage(raw: String?): PaydayMode =
            if (raw == AFTER_PENDING.storageValue) AFTER_PENDING else ACCOUNTS
    }
}

data class PaydayAllowanceInfo(
    val payday: Int,
    val nextPaydayShort: String,
    val nextPaydayFull: String,
    val prevPaydayShort: String,
    val daysUntilPayday: Int,
    val cycleTotalDays: Int,
    val cycleElapsedPct: Int,
    val baseAmount: Double,
    val safeBase: Double,
    val isDeficit: Boolean,
    val dailyAllowance: Double,
    val weeklyAllowance: Double,
    val weeksRemaining: Double,
    val weeklySlices: List<WeeklySlice>
)

data class AccountLiquidityShare(
    val account: BankAccount,
    val sharePercent: Int
)

data class ControlPendingBill(
    val transaction: Transaction,
    val dueDateIso: String,
    val dueDateShort: String,
    val isOverdue: Boolean,
    val isBeforeNextPayday: Boolean
)

data class MonthlyControlHealth(
    val totalBankBalance: Double,
    val pendingExpensesTotal: Double,
    val pendingBeforePaydayTotal: Double,
    val freeBalance: Double,
    val commitmentPercent: Int,
    val avgMonthlyEssentialExpense: Double,
    val runwayMonths: Double?,
    val usedEssentialCategoriesOnly: Boolean,
    val accountShares: List<AccountLiquidityShare>,
    val pendingBills: List<ControlPendingBill>
)

enum class DashboardTab(val label: String) {
    OVERVIEW("Visão Geral"),
    TRANSACTIONS("Lançamentos"),
    MONTHLY("Controle"),
    NOTES("Anotações")
}

enum class SortField(val label: String) {
    DUE_DATE("Vencimento"),
    DATE("Data"),
    AMOUNT("Valor"),
    DESCRIPTION("Descrição")
}

@Serializable
data class NotificationPrefs(
    val notifyDayBefore: Boolean = true,
    val notifyOnDueDate: Boolean = true,
    val notifyOverdue: Boolean = true,
    val reminderHour: Int = 8,
    val reminderMinute: Int = 30
)

data class SharedTransactionDraft(
    val description: String = "",
    val amount: Double? = null,
    val type: String = "expense",
    val date: String = "",
    val receiptImagePath: String? = null
)

@Serializable
data class WidgetDueItem(
    val dateLabel: String = "",
    val description: String = "",
    val amount: Double = 0.0,
    val isOverdue: Boolean = false,
    val isUrgent: Boolean = false
)

@Serializable
data class WidgetSnapshot(
    val monthBalance: Double = 0.0,
    val monthIncome: Double = 0.0,
    val monthExpense: Double = 0.0,
    val bankTotal: Double = 0.0,
    val freeBalance: Double = 0.0,
    val pendingMonthTotal: Double = 0.0,
    val pendingMonthCount: Int = 0,
    val commitmentPercent: Int = 0,
    val daysUntilPayday: Int = 1,
    val dailyAllowance: Double = 0.0,
    val nextDueText: String = "Próximos vencimentos em dia",
    val nextDuePrefix: String = "",
    val nextDueAmount: Double? = null,
    val hasAlert: Boolean = false,
    val privacyMode: Boolean = false,
    val sparklinePoints: List<Double> = emptyList(),
    val upcomingDueItems: List<WidgetDueItem> = emptyList()
)

enum class DueAlertUrgency {
    OVERDUE,
    TODAY,
    TOMORROW,
    UPCOMING
}

data class DueAlertItem(
    val transaction: Transaction,
    val dueDateIso: String,
    val urgency: DueAlertUrgency,
    val badgeLabel: String
)


