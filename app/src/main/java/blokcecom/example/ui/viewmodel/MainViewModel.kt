package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.AdminVerificationResult
import com.example.auth.UserSessionManager
import com.example.dana.DanaLiveBridge
import com.example.dana.DanaWebhookDispatcher
import com.example.data.local.DanaLiveEventEntity
import com.example.data.model.ActivityLog
import com.example.data.model.AdminInvite
import com.example.data.model.AdminRecord
import com.example.data.model.Announcement
import com.example.data.model.BudgetPlan
import com.example.data.model.DanaWebhookConfig
import com.example.data.model.DanaWebhookEvent
import com.example.data.model.DuesStatus
import com.example.data.model.FinanceEntry
import com.example.data.model.GlobalKasSummary
import com.example.data.model.KasSyncAuditReport
import com.example.data.model.KasSyncIntegrityState
import com.example.data.model.MANUAL_UID_PREFIX
import com.example.data.model.ManagedAccount
import com.example.data.model.MonthlySummary
import com.example.data.model.Payment
import com.example.data.model.PaymentPackage
import com.example.data.model.PushEventType
import com.example.data.model.PushNotificationDispatch
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.UserPresence
import com.example.data.model.computeMonthSummary
import com.example.data.model.currentBillingPeriodCode
import com.example.data.model.formatRupiah
import com.example.data.model.monthLabel
import com.example.data.model.resolveTariffForMonth
import com.example.data.repository.AuthDiagnosticLogEntry
import com.example.data.repository.AuthLoggingService
import com.example.data.repository.BlokCeRepository
import com.example.data.repository.SubmissionOutcome
import com.example.notification.BlokCePushManager
import java.util.Collections
import com.example.ui.components.ScannedQrisInfo
import com.example.ui.screens.ScannedReceiptResult
import com.example.worker.BillingWorkerStatus
import com.example.worker.DuesDeadlineNotificationScheduler
import com.example.worker.FirestoreSyncScheduler
import com.example.worker.MonthlyBillingScheduler
import com.example.worker.PendingNotifierStatus
import com.example.worker.PendingPaymentNotificationScheduler
import com.example.worker.SyncWorkerStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MainTab {
    HOME,
    PAY,
    FINANCE,
    INFO,
    ADMIN_WARGA,
    ACCOUNT
}

enum class AdminFilter {
    ALL,
    UNPAID,
    PENDING,
    PAID
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class MainUiState(
    val isLoading: Boolean = true,
    val isOnline: Boolean = true,
    val selectedMonth: String = currentBillingPeriodCode(),
    val activeTab: MainTab = MainTab.HOME,
    val selectedPayPackage: PaymentPackage = PaymentPackage.IURAN,
    val adminFilter: AdminFilter = AdminFilter.ALL,
    val adminSearchQuery: String = "",
    val settings: SystemSettings = SystemSettings(),
    val currentResident: Resident? = null,
    val allResidents: List<Resident> = emptyList(),
    val userPayments: List<Payment> = emptyList(),
    val allPayments: List<Payment> = emptyList(),
    val adminInvites: List<AdminInvite> = emptyList(),
    val delegatedAdmins: List<AdminRecord> = emptyList(),
    val billingWorkerStatus: BillingWorkerStatus = BillingWorkerStatus(),
    val pendingNotifierStatus: PendingNotifierStatus = PendingNotifierStatus(),
    val syncWorkerStatus: SyncWorkerStatus = SyncWorkerStatus(),
    val danaLiveEvents: List<DanaLiveEventEntity> = emptyList(),
    val danaListenerEnabled: Boolean = false,
    val danaAutoVerifyEnabled: Boolean = true,
    val danaWebhookConfig: DanaWebhookConfig = DanaWebhookConfig(),
    val danaWebhookEvents: List<DanaWebhookEvent> = emptyList(),
    val financeEntries: List<FinanceEntry> = emptyList(),
    val budgetPlans: List<BudgetPlan> = emptyList(),
    val globalKasSummary: GlobalKasSummary = GlobalKasSummary(),
    val onlinePresence: List<UserPresence> = emptyList(),
    val activityLogs: List<ActivityLog> = emptyList(),
    val pendingOfflineCount: Int = 0,
    val announcements: List<Announcement> = emptyList(),
    val monthlySummary: MonthlySummary? = null,
    val showQrisZoom: Boolean = false,
    val showQrisScanner: Boolean = false,
    val scannedQris: ScannedQrisInfo? = null,
    val showReceiptScanner: Boolean = false,
    val scannedReceipt: ScannedReceiptResult? = null,
    val showReminderDialog: Boolean = false,
    val showAdminAccessDeniedDialog: Boolean = false,
    val isMutating: Boolean = false,
    val errorBanner: String? = null,
    val isManualSession: Boolean = false,
    val currentManagedAccount: ManagedAccount? = null,
    val managedAccounts: List<ManagedAccount> = emptyList(),
    val pushNotifications: List<PushNotificationDispatch> = emptyList(),
    val fcmTokenSynced: Boolean = false,
    val adminVerification: AdminVerificationResult? = null,
    val authDiagnosticLogs: List<AuthDiagnosticLogEntry> = emptyList(),
    val selectedResidentPaymentsForAdmin: List<Payment> = emptyList(),
    val isLoadingResidentPayments: Boolean = false,
    val isRefreshingKas: Boolean = false,
    val kasSyncAudit: KasSyncAuditReport = KasSyncAuditReport()
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: BlokCeRepository,
    private val currentUserId: String,
    private val requestedAdminPortal: Boolean = false,
    private val pendingAdminInviteCode: String = "",
    private val appContext: Context? = null,
    private val authLoggingService: AuthLoggingService = AuthLoggingService.shared,
    private val userSessionManager: UserSessionManager = UserSessionManager(
        firebaseAuth = Firebase.auth,
        firestore = repository.firestoreInstance,
        loggingService = authLoggingService,
        ensurePrimaryAdminRecord = { repository.ensurePrimaryAdminDocument() }
    )
) : ViewModel() {

    private companion object {
        const val TAG = "MainVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }

    private val isManualOnlySession = currentUserId.startsWith(MANUAL_UID_PREFIX)
    private val manualAccountId: String? = if (isManualOnlySession) {
        currentUserId.removePrefix(MANUAL_UID_PREFIX).takeIf { it.isNotBlank() }
    } else {
        null
    }

    private val _selectedMonth = MutableStateFlow(currentBillingPeriodCode())
    private val _activeTab = MutableStateFlow(MainTab.HOME)
    private val _selectedPayPackage = MutableStateFlow(PaymentPackage.IURAN)
    private val _adminFilter = MutableStateFlow(AdminFilter.ALL)
    private val _adminSearchQuery = MutableStateFlow("")
    private val _billingWorkerStatus = MutableStateFlow(
        appContext?.let { MonthlyBillingScheduler.getStatus(it) } ?: BillingWorkerStatus()
    )
    private val _pendingNotifierStatus = MutableStateFlow(
        appContext?.let { PendingPaymentNotificationScheduler.getStatus(it) } ?: PendingNotifierStatus()
    )
    private val _syncWorkerStatus = MutableStateFlow(
        appContext?.let { FirestoreSyncScheduler.readStatus(it) } ?: SyncWorkerStatus()
    )
    private val _danaListenerEnabled = MutableStateFlow(
        appContext?.let { DanaLiveBridge.isNotificationListenerEnabled(it) } ?: false
    )
    private val _danaAutoVerifyEnabled = MutableStateFlow(
        appContext?.let { DanaLiveBridge.isAutoVerifyEnabled(it) } ?: true
    )
    private val _showQrisZoom = MutableStateFlow(false)
    private val _showQrisScanner = MutableStateFlow(false)
    private val _scannedQris = MutableStateFlow<ScannedQrisInfo?>(null)
    private val _showReceiptScanner = MutableStateFlow(false)
    private val _scannedReceipt = MutableStateFlow<ScannedReceiptResult?>(null)
    private val _showReminderDialog = MutableStateFlow(false)
    private val _showAdminAccessDeniedDialog = MutableStateFlow(false)
    private val _isMutating = MutableStateFlow(false)
    private val _errorBanner = MutableStateFlow<String?>(null)
    private val _bootstrapped = MutableStateFlow(false)
    private val _selectedResidentPaymentsForAdmin = MutableStateFlow<List<Payment>>(emptyList())
    private val _isLoadingResidentPayments = MutableStateFlow(false)
    private val _isRefreshingKas = MutableStateFlow(false)
    private val _kasSyncAudit = MutableStateFlow(
        if (isManualOnlySession) {
            KasSyncAuditReport(
                integrityState = KasSyncIntegrityState.MANUAL_LOCAL,
                statusMessage = "Mode Login Manual Offline — aktivasi Google Email untuk sinkronisasi live."
            )
        } else {
            KasSyncAuditReport()
        }
    )

    private val _toastEvent = MutableStateFlow<String?>(null)
    val toastEvent: StateFlow<String?> = _toastEvent

    private val _latestWebhookConfig = MutableStateFlow(DanaWebhookConfig())
    private val processedWebhookIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val syncedAdminYears = Collections.synchronizedSet(mutableSetOf<Int>())

    private var dismissedReminderThisSession = false
    private var lastHandledPushBlastId = 0L

    private fun <T> Flow<T>.wrapFirestoreErrors(fallbackFlow: Flow<T>, label: String): Flow<T> = channelFlow {
        val fallbackJob = launch {
            fallbackFlow.collect { send(it) }
        }
        var hasCloudEmission = false
        this@wrapFirestoreErrors
            .retryWhen { error, attempt ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) {
                    return@retryWhen false
                }
                val rootError = firestoreError ?: error
                Log.w(TAG, "Stream warning ($label, attempt=$attempt): ${rootError.message}", rootError)
                if (!hasCloudEmission) {
                    _errorBanner.value = rootError.localizedMessage ?: "Menggunakan cache lokal SQLite"
                }
                val backoffMs = minOf(30_000L, 2_500L * (attempt + 1))
                delay(backoffMs)
                true
            }
            .collect { cloudValue ->
                if (!hasCloudEmission) {
                    hasCloudEmission = true
                    fallbackJob.cancel()
                }
                send(cloudValue)
            }
    }

    private val isOnlineFlow: StateFlow<Boolean> = repository.observeOnlineStatus()
        .onEach { online ->
            if (online) {
                viewModelScope.launch {
                    val user = Firebase.auth.currentUser
                    if (user != null && user.uid == currentUserId && uiState.value.currentResident == null) {
                        repository.ensureSessionBootstrapped(user)
                    }
                    val synced = repository.flushOfflinePayments().getOrDefault(0)
                    if (synced > 0) {
                        _toastEvent.value = "$synced transaksi antrean offline berhasil disinkronkan!"
                    }
                    val activeResident = uiState.value.currentResident
                    if (activeResident?.adminRole == true) {
                        repository.recomputeAndPublishGlobalKasSummary(activeResident.name)
                    }
                    if (appContext != null && synced > 0) {
                        FirestoreSyncScheduler.enqueueImmediateSync(
                            context = appContext,
                            targetMonth = _selectedMonth.value,
                            reason = "reconnect"
                        )
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), true)

    private val settingsFlow: Flow<SystemSettings> = (if (isManualOnlySession) {
        repository.observeCachedSettings()
    } else {
        repository.observeSystemSettings()
            .wrapFirestoreErrors(repository.observeCachedSettings(), "settings")
    }).onEach { cfg ->
        appContext?.let { ctx ->
            if (DuesDeadlineNotificationScheduler.getDueDayOfMonth(ctx) != cfg.deadlineReminderDay.coerceIn(1, 28)) {
                DuesDeadlineNotificationScheduler.setDueDayOfMonth(ctx, cfg.deadlineReminderDay)
            }
            if (DuesDeadlineNotificationScheduler.isServiceEnabled(ctx) != cfg.deadlineReminderEnabled) {
                DuesDeadlineNotificationScheduler.setServiceEnabled(ctx, cfg.deadlineReminderEnabled)
            }
        }
    }

    private val currentManagedAccountFlow: Flow<ManagedAccount?> = if (manualAccountId != null) {
        repository.observeCachedManagedAccount(manualAccountId)
    } else {
        repository.observeCachedManagedAccountByBoundUid(currentUserId)
    }

    private val currentResidentFlow: Flow<Resident?> = if (manualAccountId != null) {
        currentManagedAccountFlow.map { it?.toResident(currentUserId) }
    } else {
        repository.observeCurrentResident(currentUserId)
            .wrapFirestoreErrors(repository.observeCachedResident(currentUserId), "resident")
    }

    private val adminVerificationFlow: StateFlow<AdminVerificationResult> = userSessionManager.verificationState

    private val isAdminFlow: Flow<Boolean> = combine(
        currentResidentFlow,
        adminVerificationFlow
    ) { resident, verification ->
        !isManualOnlySession &&
            resident?.adminRole == true &&
            verification is AdminVerificationResult.Authorized
    }.distinctUntilChanged()

    private val isPrimaryAdminFlow: Flow<Boolean> = combine(
        currentResidentFlow,
        adminVerificationFlow
    ) { resident, verification ->
        !isManualOnlySession &&
            resident?.primaryAdmin == true &&
            verification is AdminVerificationResult.Authorized &&
            verification.isPrimaryAdmin
    }.distinctUntilChanged()

    private val managedAccountsFlow: Flow<List<ManagedAccount>> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeManagedAccounts()
                .wrapFirestoreErrors(repository.observeCachedManagedAccounts(), "managedAccounts")
        } else {
            flowOf(emptyList())
        }
    }

    private val allResidentsFlow: Flow<List<Resident>> = isAdminFlow.flatMapLatest { isAdmin ->
        if (isAdmin) {
            repository.observeAllResidents()
                .wrapFirestoreErrors(repository.observeCachedAllResidents(), "allResidents")
        } else {
            flowOf(emptyList())
        }
    }

    private val userPaymentsFlow: Flow<List<Payment>> = if (isManualOnlySession) {
        combine(
            repository.observeCachedUserPayments(currentUserId),
            repository.observePendingOfflinePayments(currentUserId)
        ) { cached, offlineQueued ->
            val cachedIds = cached.map { it.id }.toSet()
            val pendingOnly = offlineQueued.filter { it.id !in cachedIds }
            pendingOnly + cached
        }
    } else {
        combine(
            repository.observeUserPayments(currentUserId)
                .wrapFirestoreErrors(repository.observeCachedUserPayments(currentUserId), "userPayments"),
            repository.observePendingOfflinePayments(currentUserId)
        ) { cloudOrCached, offlineQueued ->
            val cloudIds = cloudOrCached.map { it.id }.toSet()
            val pendingOnly = offlineQueued.filter { it.id !in cloudIds }
            pendingOnly + cloudOrCached
        }
    }

    private val adminScopedMonthSyncFlow: Flow<Unit> = combine(isAdminFlow, _selectedMonth) { isAdmin, month ->
        isAdmin to month
    }.flatMapLatest { (isAdmin, month) ->
        if (!isAdmin) {
            flowOf(Unit)
        } else {
            val year = month.substringBefore("-").toIntOrNull()
            if (year != null && syncedAdminYears.add(year)) {
                viewModelScope.launch {
                    repository.syncPaymentsForYearPaginated(year)
                    repository.recomputeAndPublishGlobalKasSummary(
                        uiState.value.currentResident?.name.orEmpty()
                    )
                }
            }
            combine(
                repository.observeMonthPayments(month).catch { emit(emptyList()) },
                repository.observePendingPaymentsQueue().catch { emit(emptyList()) }
            ) { _, _ -> Unit }
        }
    }

    private val allPaymentsFlow: Flow<List<Payment>> = isAdminFlow.flatMapLatest { isAdmin ->
        if (isAdmin) {
            combine(
                repository.observeCachedAllPayments(),
                adminScopedMonthSyncFlow
            ) { cachedPayments, _ -> cachedPayments }
                .wrapFirestoreErrors(repository.observeCachedAllPayments(), "allPayments")
        } else {
            flowOf(emptyList())
        }
    }

    private val adminInvitesFlow: Flow<List<AdminInvite>> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeAdminInvites()
                .catch { error ->
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flowOf(emptyList())
        }
    }

    private val delegatedAdminsFlow: Flow<List<AdminRecord>> = isAdminFlow.flatMapLatest { isAdmin ->
        if (isAdmin) {
            repository.observeDelegatedAdmins()
                .catch { error ->
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flowOf(emptyList())
        }
    }

    private val danaLiveEventsFlow: Flow<List<DanaLiveEventEntity>> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeDanaLiveEvents()
        } else {
            flowOf(emptyList())
        }
    }

    private val danaWebhookConfigFlow: Flow<DanaWebhookConfig> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeDanaWebhookConfig()
                .catch { error ->
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(DanaWebhookConfig())
                }
                .onEach { cfg ->
                    _latestWebhookConfig.value = cfg
                    appContext?.let { ctx ->
                        DanaLiveBridge.saveWebhookLocalPrefs(
                            context = ctx,
                            webhookUrl = cfg.webhookUrl,
                            webhookSecret = cfg.webhookSecret,
                            relayEnabled = cfg.relayFromAndroidEnabled
                        )
                    }
                }
        } else {
            flowOf(DanaWebhookConfig())
        }
    }

    private val danaWebhookEventsFlow: Flow<List<DanaWebhookEvent>> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeDanaWebhookEvents()
                .catch { error ->
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
                .onEach { events ->
                    if (_danaAutoVerifyEnabled.value && _latestWebhookConfig.value.autoVerifyWebhookEvents) {
                        val incomingReceived = events.filter {
                            it.status == "RECEIVED" && it.id.isNotBlank() && processedWebhookIds.add(it.id)
                        }
                        if (incomingReceived.isNotEmpty()) {
                            viewModelScope.launch {
                                incomingReceived.forEach { ev ->
                                    val claimRes = repository.claimAndVerifyWebhookEvent(ev)
                                    claimRes.onSuccess { msg ->
                                        if (msg.startsWith("LUNAS WEBHOOK")) {
                                            syncSummaryAfterMutation()
                                            _toastEvent.value = msg
                                        }
                                    }.onFailure {
                                        processedWebhookIds.remove(ev.id)
                                    }
                                }
                            }
                        }
                    }
                }
        } else {
            flowOf(emptyList())
        }
    }

    private val financeEntriesFlow: Flow<List<FinanceEntry>> = if (isManualOnlySession) {
        repository.observeCachedFinanceEntries()
    } else {
        repository.observeFinanceEntries()
            .wrapFirestoreErrors(repository.observeCachedFinanceEntries(), "financeEntries")
    }

    private val budgetPlansFlow: Flow<List<BudgetPlan>> = if (isManualOnlySession) {
        repository.observeCachedBudgetPlans()
    } else {
        repository.observeBudgetPlans()
            .wrapFirestoreErrors(repository.observeCachedBudgetPlans(), "budgetPlans")
    }

    private val globalKasSummaryFlow: Flow<GlobalKasSummary> = if (isManualOnlySession) {
        repository.observeCachedGlobalKasSummary()
    } else {
        repository.observeGlobalKasSummary()
            .wrapFirestoreErrors(repository.observeCachedGlobalKasSummary(), "globalKasSummary")
    }

    private val onlinePresenceFlow: Flow<List<UserPresence>> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeOnlinePresence()
                .catch { error ->
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flowOf(emptyList())
        }
    }

    private val activityLogsFlow: Flow<List<ActivityLog>> = isPrimaryAdminFlow.flatMapLatest { isPrimary ->
        if (isPrimary) {
            repository.observeActivityLogs()
                .catch { error ->
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flowOf(emptyList())
        }
    }

    private val _fcmTokenSynced = MutableStateFlow(false)

    private val pushNotificationsFlow: Flow<List<PushNotificationDispatch>> = if (isManualOnlySession) {
        flowOf(emptyList())
    } else {
        repository.observePushNotifications()
            .catch { error ->
                val firestoreError = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
    }

    private val announcementsFlow: Flow<List<Announcement>> = if (isManualOnlySession) {
        repository.observeCachedAnnouncements()
    } else {
        repository.observeAnnouncements()
            .wrapFirestoreErrors(repository.observeCachedAnnouncements(), "announcements")
    }

    private val monthlySummaryFlow: Flow<MonthlySummary?> = _selectedMonth.flatMapLatest { month ->
        if (isManualOnlySession) {
            repository.observeCachedMonthlySummary(month)
        } else {
            repository.observeMonthlySummary(month)
                .wrapFirestoreErrors(repository.observeCachedMonthlySummary(month), "monthlySummary")
        }
    }

    private val pendingOfflineCountFlow: Flow<Int> =
        repository.observePendingOfflinePayments(currentUserId).map { it.size }

    private val coreDataFlow = combine(
        settingsFlow,
        currentResidentFlow,
        allResidentsFlow,
        userPaymentsFlow,
        allPaymentsFlow
    ) { settings, currentResident, allResidents, userPayments, allPayments ->
        CoreDataBundle(settings, currentResident, allResidents, userPayments, allPayments)
    }

    private val secondaryDataFlow = combine(
        announcementsFlow,
        monthlySummaryFlow,
        pendingOfflineCountFlow,
        isOnlineFlow,
        _bootstrapped
    ) { announcements, monthlySummary, pendingCount, isOnline, bootstrapped ->
        SecondaryDataBundle(announcements, monthlySummary, pendingCount, isOnline, bootstrapped)
    }

    private val uiControlFlow = combine(
        _selectedMonth,
        _activeTab,
        _selectedPayPackage,
        _adminFilter,
        _adminSearchQuery
    ) { month, tab, pkg, filter, search ->
        UiControlBundle(month, tab, pkg, filter, search)
    }

    private val danaWebhookPairFlow = combine(
        danaWebhookConfigFlow,
        danaWebhookEventsFlow
    ) { cfg, events -> cfg to events }

    private val adminManagementFlow = combine(
        adminInvitesFlow,
        delegatedAdminsFlow,
        _billingWorkerStatus,
        danaLiveEventsFlow,
        combine(_danaListenerEnabled, _danaAutoVerifyEnabled) { enabled, auto -> enabled to auto },
        danaWebhookPairFlow
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val invites = args[0] as List<AdminInvite>
        @Suppress("UNCHECKED_CAST")
        val admins = args[1] as List<AdminRecord>
        val workerStatus = args[2] as BillingWorkerStatus
        @Suppress("UNCHECKED_CAST")
        val danaEvents = args[3] as List<DanaLiveEventEntity>
        @Suppress("UNCHECKED_CAST")
        val danaFlags = args[4] as Pair<Boolean, Boolean>
        @Suppress("UNCHECKED_CAST")
        val webhookPair = args[5] as Pair<DanaWebhookConfig, List<DanaWebhookEvent>>
        AdminManagementBundle(
            invites = invites,
            delegatedAdmins = admins,
            workerStatus = workerStatus,
            danaEvents = danaEvents,
            danaListenerEnabled = danaFlags.first,
            danaAutoVerifyEnabled = danaFlags.second,
            danaWebhookConfig = webhookPair.first,
            danaWebhookEvents = webhookPair.second
        )
    }

    private val financeAndMonitorFlow = combine(
        financeEntriesFlow,
        budgetPlansFlow,
        globalKasSummaryFlow,
        onlinePresenceFlow,
        activityLogsFlow,
        _pendingNotifierStatus,
        _syncWorkerStatus,
        _fcmTokenSynced
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        FinanceAndMonitorBundle(
            financeEntries = args[0] as List<FinanceEntry>,
            budgetPlans = args[1] as List<BudgetPlan>,
            globalKasSummary = args[2] as GlobalKasSummary,
            onlinePresence = args[3] as List<UserPresence>,
            activityLogs = args[4] as List<ActivityLog>,
            pendingNotifierStatus = args[5] as PendingNotifierStatus,
            syncWorkerStatus = args[6] as SyncWorkerStatus,
            fcmTokenSynced = args[7] as Boolean
        )
    }

    private val adminPaymentCorrectionPairFlow = combine(
        _selectedResidentPaymentsForAdmin,
        _isLoadingResidentPayments
    ) { payments, loading -> payments to loading }

    private val kasAuditPairFlow = combine(
        _isRefreshingKas,
        _kasSyncAudit
    ) { refreshing, audit -> refreshing to audit }

    private val adminAndFinanceFlow = combine(
        adminManagementFlow,
        financeAndMonitorFlow,
        managedAccountsFlow,
        currentManagedAccountFlow,
        pushNotificationsFlow,
        adminVerificationFlow,
        authLoggingService.logs,
        combine(adminPaymentCorrectionPairFlow, kasAuditPairFlow) { payPair, auditPair -> payPair to auditPair }
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val combinedTail = args[7] as Pair<Pair<List<Payment>, Boolean>, Pair<Boolean, KasSyncAuditReport>>
        val payCorrectionPair = combinedTail.first
        val kasAuditPair = combinedTail.second
        @Suppress("UNCHECKED_CAST")
        ExtendedAccountBundle(
            adminMgmt = args[0] as AdminManagementBundle,
            finMon = args[1] as FinanceAndMonitorBundle,
            managedList = args[2] as List<ManagedAccount>,
            currentManaged = args[3] as ManagedAccount?,
            pushNotifications = args[4] as List<PushNotificationDispatch>,
            adminVerification = args[5] as AdminVerificationResult,
            authDiagnosticLogs = args[6] as List<AuthDiagnosticLogEntry>,
            selectedResidentPayments = payCorrectionPair.first,
            isLoadingResidentPayments = payCorrectionPair.second,
            isRefreshingKas = kasAuditPair.first,
            kasSyncAudit = kasAuditPair.second
        )
    }

    private val dialogStateFlow = combine(
        _showQrisZoom,
        _showQrisScanner,
        _scannedQris,
        _showReceiptScanner,
        _scannedReceipt,
        _showReminderDialog,
        _showAdminAccessDeniedDialog,
        _isMutating,
        _errorBanner
    ) { args ->
        DialogStateBundle(
            showQrisZoom = args[0] as Boolean,
            showQrisScanner = args[1] as Boolean,
            scannedQris = args[2] as ScannedQrisInfo?,
            showReceiptScanner = args[3] as Boolean,
            scannedReceipt = args[4] as ScannedReceiptResult?,
            showReminderDialog = args[5] as Boolean,
            showAdminAccessDeniedDialog = args[6] as Boolean,
            isMutating = args[7] as Boolean,
            errorBanner = args[8] as String?
        )
    }

    val uiState: StateFlow<MainUiState> = combine(
        coreDataFlow,
        secondaryDataFlow,
        uiControlFlow,
        dialogStateFlow,
        adminAndFinanceFlow
    ) { core, sec, ctrl, dlg, ext ->
        val adminMgmt = ext.adminMgmt
        val finMon = ext.finMon
        val isAuthorizedAdmin = core.currentResident?.adminRole == true &&
            ext.adminVerification is AdminVerificationResult.Authorized
        val effectiveTab = if (ctrl.activeTab == MainTab.ADMIN_WARGA && !isAuthorizedAdmin) {
            MainTab.HOME
        } else {
            ctrl.activeTab
        }
        MainUiState(
            isLoading = !sec.bootstrapped && core.currentResident == null,
            isOnline = sec.isOnline,
            selectedMonth = ctrl.selectedMonth,
            activeTab = effectiveTab,
            selectedPayPackage = ctrl.selectedPayPackage,
            adminFilter = ctrl.adminFilter,
            adminSearchQuery = ctrl.adminSearchQuery,
            settings = core.settings,
            currentResident = core.currentResident,
            allResidents = core.allResidents,
            userPayments = core.userPayments,
            allPayments = core.allPayments,
            adminInvites = adminMgmt.invites,
            delegatedAdmins = adminMgmt.delegatedAdmins,
            billingWorkerStatus = adminMgmt.workerStatus,
            pendingNotifierStatus = finMon.pendingNotifierStatus,
            syncWorkerStatus = finMon.syncWorkerStatus,
            danaLiveEvents = adminMgmt.danaEvents,
            danaListenerEnabled = adminMgmt.danaListenerEnabled,
            danaAutoVerifyEnabled = adminMgmt.danaAutoVerifyEnabled,
            danaWebhookConfig = adminMgmt.danaWebhookConfig,
            danaWebhookEvents = adminMgmt.danaWebhookEvents,
            financeEntries = finMon.financeEntries,
            budgetPlans = finMon.budgetPlans,
            globalKasSummary = finMon.globalKasSummary,
            onlinePresence = finMon.onlinePresence,
            activityLogs = finMon.activityLogs,
            pendingOfflineCount = sec.pendingCount,
            announcements = sec.announcements,
            monthlySummary = sec.monthlySummary,
            showQrisZoom = dlg.showQrisZoom,
            showQrisScanner = dlg.showQrisScanner,
            scannedQris = dlg.scannedQris,
            showReceiptScanner = dlg.showReceiptScanner,
            scannedReceipt = dlg.scannedReceipt,
            showReminderDialog = dlg.showReminderDialog,
            showAdminAccessDeniedDialog = dlg.showAdminAccessDeniedDialog,
            isMutating = dlg.isMutating,
            errorBanner = dlg.errorBanner,
            isManualSession = isManualOnlySession,
            currentManagedAccount = ext.currentManaged,
            managedAccounts = ext.managedList,
            pushNotifications = ext.pushNotifications,
            fcmTokenSynced = finMon.fcmTokenSynced,
            adminVerification = ext.adminVerification,
            authDiagnosticLogs = ext.authDiagnosticLogs,
            selectedResidentPaymentsForAdmin = ext.selectedResidentPayments,
            isLoadingResidentPayments = ext.isLoadingResidentPayments,
            isRefreshingKas = ext.isRefreshingKas,
            kasSyncAudit = ext.kasSyncAudit
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = MainUiState(isManualSession = isManualOnlySession)
    )

    init {
        viewModelScope.launch {
            combine(coreDataFlow, _selectedMonth) { core, month ->
                QuadReminderEval(core.settings, core.currentResident, core.userPayments, month)
            }.distinctUntilChanged().collect { (settings, resident, payments, month) ->
                evaluateReminderPopup(settings, resident, payments, month)
            }
        }
        viewModelScope.launch {
            if (isManualOnlySession) {
                userSessionManager.verifyAdminAccess(isManualSession = true)
                if (requestedAdminPortal) {
                    _showAdminAccessDeniedDialog.value = true
                }
                if (appContext != null) {
                    viewModelScope.launch {
                        FirestoreSyncScheduler.observeStatus(appContext).collect { status ->
                            _syncWorkerStatus.value = status
                        }
                    }
                }
                _bootstrapped.value = true
                return@launch
            }
            val user = Firebase.auth.currentUser
            if (user != null && user.uid == currentUserId) {
                var residentRes = repository.ensureSessionBootstrapped(
                    user = user,
                    allowInviteBootstrap = pendingAdminInviteCode.isNotBlank()
                )
                if (residentRes.isFailure) {
                    _errorBanner.value = residentRes.exceptionOrNull()?.localizedMessage
                }
                if (pendingAdminInviteCode.isNotBlank() && residentRes.getOrNull()?.adminRole != true) {
                    val redeemRes = repository.redeemAdminInvite(pendingAdminInviteCode)
                    redeemRes.onSuccess { roleLabel ->
                        _toastEvent.value = "Akses Admin aktif ($roleLabel)!"
                        residentRes = repository.ensureSessionBootstrapped(user, allowInviteBootstrap = true)
                    }.onFailure { err ->
                        _toastEvent.value = err.localizedMessage ?: "Kode undangan admin tidak valid."
                    }
                }
                val verification = userSessionManager.verifyAdminAccess(isManualSession = false)
                val resident = residentRes.getOrNull()
                if (requestedAdminPortal && (resident?.adminRole != true || verification !is AdminVerificationResult.Authorized)) {
                    _showAdminAccessDeniedDialog.value = true
                }
                if (appContext != null) {
                    MonthlyBillingScheduler.ensureMonthlyBillingScheduled(appContext)
                    _billingWorkerStatus.value = MonthlyBillingScheduler.getStatus(appContext)
                    PendingPaymentNotificationScheduler.ensureScheduled(appContext)
                    _pendingNotifierStatus.value = PendingPaymentNotificationScheduler.getStatus(appContext)
                    FirestoreSyncScheduler.ensurePeriodicSyncScheduled(appContext)
                    viewModelScope.launch {
                        FirestoreSyncScheduler.observeStatus(appContext).collect { status ->
                            _syncWorkerStatus.value = status
                        }
                    }
                }
                if (resident != null) {
                    repository.flushOfflinePayments()
                    if (resident.adminRole) {
                        repository.recomputeAndPublishGlobalKasSummary(resident.name)
                    }
                    repository.upsertUserPresence(resident, tabLabel(_activeTab.value), online = true)
                    repository.logActivity(
                        resident = resident,
                        actionType = "LOGIN",
                        screen = tabLabel(_activeTab.value),
                        detail = "Membuka aplikasi (${resident.roleLabel})"
                    )
                    syncFcmTokenAndTopics(isAdminOverride = resident.adminRole)
                    verifyKasSyncParityInternal(resident.adminRole)
                }
            }
            _bootstrapped.value = true
        }
    }

    fun syncFcmTokenAndTopics(isAdminOverride: Boolean? = null) {
        val ctx = appContext ?: return
        val isAdmin = isAdminOverride ?: (uiState.value.currentResident?.adminRole == true)
        viewModelScope.launch {
            runCatching {
                BlokCePushManager.syncTopicsSafely(ctx, isAdmin)
                val token = BlokCePushManager.fetchCurrentTokenSafe(ctx)
                val prefs = BlokCePushManager.getPreferences(ctx)
                if (token.isNotBlank() && !isManualOnlySession) {
                    val res = repository.upsertFcmDeviceToken(
                        token = token,
                        isAdmin = isAdmin,
                        announcementsEnabled = prefs.announcementsEnabled,
                        paymentRemindersEnabled = prefs.paymentRemindersEnabled,
                        systemUpdatesEnabled = prefs.systemUpdatesEnabled
                    )
                    _fcmTokenSynced.value = res.isSuccess
                } else {
                    _fcmTokenSynced.value = prefs.cachedToken.isNotBlank()
                }
            }
        }
    }

    private fun evaluateReminderPopup(
        settings: SystemSettings,
        resident: Resident?,
        payments: List<Payment>,
        month: String
    ) {
        if (resident == null || resident.adminRole) return
        val summary = computeMonthSummary(resident, payments, month)
        if (summary.overall == DuesStatus.PAID) return

        val blastId = settings.pushBlastId
        val target = settings.pushTargetUserId.ifBlank { "all_unpaid" }
        val hasPendingThisMonth = summary.overall == DuesStatus.PENDING ||
            payments.any { it.month == month && it.status == "pending" }
        val matchesTarget = when (target) {
            "all_unpaid" -> true
            "all_pending" -> hasPendingThisMonth
            else -> target == resident.id
        }
        val isNewBlast = blastId > lastHandledPushBlastId && matchesTarget

        if (isNewBlast) {
            lastHandledPushBlastId = blastId
            dismissedReminderThisSession = false
            _showReminderDialog.value = true
        } else if (settings.reminderEnabled && !dismissedReminderThisSession && matchesTarget) {
            _showReminderDialog.value = true
        }
    }

    private fun tabLabel(tab: MainTab): String = when (tab) {
        MainTab.HOME -> "Beranda"
        MainTab.PAY -> "Bayar"
        MainTab.FINANCE -> "Keuangan"
        MainTab.INFO -> "Info"
        MainTab.ADMIN_WARGA -> "Admin"
        MainTab.ACCOUNT -> "Akun"
    }

    private fun requireAdminAccess(): Boolean {
        val state = uiState.value
        val verification = state.adminVerification
        if (state.currentResident?.adminRole == true && verification is AdminVerificationResult.Authorized) {
            return true
        }
        val unauthorizedMsg = (verification as? AdminVerificationResult.Unauthorized)?.feedbackMessage
            ?: "Akses ditolak: akun harus terverifikasi di koleksi Firestore 'admins'."
        _toastEvent.value = unauthorizedMsg
        _showAdminAccessDeniedDialog.value = true
        return false
    }

    private fun requirePrimaryAdminAccess(): Boolean {
        val state = uiState.value
        val verification = state.adminVerification
        if (state.currentResident?.primaryAdmin == true &&
            verification is AdminVerificationResult.Authorized &&
            verification.isPrimaryAdmin
        ) {
            return true
        }
        val unauthorizedMsg = (verification as? AdminVerificationResult.Unauthorized)?.feedbackMessage
            ?: "Akses khusus Admin Utama (${BlokCeRepository.BOOTSTRAPPED_ADMIN_EMAIL}) yang terverifikasi di koleksi 'admins'."
        _toastEvent.value = unauthorizedMsg
        _showAdminAccessDeniedDialog.value = true
        return false
    }

    fun setPresenceOnline(online: Boolean) {
        val state = uiState.value
        val resident = state.currentResident ?: return
        viewModelScope.launch {
            repository.upsertUserPresence(resident, tabLabel(state.activeTab), online)
        }
    }

    fun verifyAndOpenAdminAccounts(onAuthorized: () -> Unit) {
        viewModelScope.launch {
            val verification = userSessionManager.verifyAdminAccess(isManualSession = isManualOnlySession)
            val resident = uiState.value.currentResident
            if (verification is AdminVerificationResult.Authorized &&
                verification.isPrimaryAdmin &&
                resident?.primaryAdmin == true
            ) {
                onAuthorized()
            } else {
                val msg = when (verification) {
                    is AdminVerificationResult.Unauthorized -> verification.feedbackMessage
                    is AdminVerificationResult.Authorized ->
                        "Manajemen Akun & Pembuatan Kredensial Warga hanya dapat dibuka oleh Admin Utama."
                    AdminVerificationResult.Checking ->
                        "Sedang memverifikasi keanggotaan admin di Firestore..."
                }
                _showAdminAccessDeniedDialog.value = true
                _toastEvent.value = msg
            }
        }
    }

    fun retryAdminVerification(onAuthorized: () -> Unit = {}) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = userSessionManager.verifyAdminAccess(isManualSession = isManualOnlySession)
            _isMutating.value = false
            when (result) {
                is AdminVerificationResult.Authorized -> {
                    _showAdminAccessDeniedDialog.value = false
                    _toastEvent.value = "Verifikasi koleksi 'admins' berhasil (${result.roleLabel})."
                    onAuthorized()
                }
                is AdminVerificationResult.Unauthorized -> {
                    _showAdminAccessDeniedDialog.value = true
                    _toastEvent.value = result.feedbackMessage
                }
                AdminVerificationResult.Checking -> Unit
            }
        }
    }

    fun clearAuthDiagnosticLogs() {
        authLoggingService.clear()
    }

    fun formatAuthDiagnosticReport(): String = authLoggingService.formatReport()

    fun selectTab(tab: MainTab) {
        val state = uiState.value
        if (tab == MainTab.ADMIN_WARGA) {
            if (state.currentResident?.adminRole != true || isManualOnlySession) {
                viewModelScope.launch {
                    val verification = userSessionManager.verifyAdminAccess(isManualSession = isManualOnlySession)
                    val msg = (verification as? AdminVerificationResult.Unauthorized)?.feedbackMessage
                        ?: "Akses Admin Warga khusus akun dengan dokumen terverifikasi di koleksi Firestore 'admins'."
                    _showAdminAccessDeniedDialog.value = true
                    _toastEvent.value = msg
                }
                return
            }
            val currentVerif = state.adminVerification
            if (currentVerif !is AdminVerificationResult.Authorized) {
                viewModelScope.launch {
                    val verified = userSessionManager.verifyAdminAccess(isManualSession = false)
                    if (verified is AdminVerificationResult.Authorized && uiState.value.currentResident?.adminRole == true) {
                        activateTabWithLogging(MainTab.ADMIN_WARGA)
                    } else {
                        val msg = (verified as? AdminVerificationResult.Unauthorized)?.feedbackMessage
                            ?: "Akun belum terdaftar di koleksi Firestore 'admins'."
                        _showAdminAccessDeniedDialog.value = true
                        _toastEvent.value = msg
                    }
                }
                return
            }
            activateTabWithLogging(tab)
            // Re-verify silently against Firestore 'admins' collection so revoked admins are blocked immediately
            viewModelScope.launch {
                val refreshed = userSessionManager.verifyAdminAccess(isManualSession = false)
                if (refreshed is AdminVerificationResult.Unauthorized && _activeTab.value == MainTab.ADMIN_WARGA) {
                    _activeTab.value = MainTab.HOME
                    _showAdminAccessDeniedDialog.value = true
                    _toastEvent.value = refreshed.feedbackMessage
                }
            }
            return
        }
        activateTabWithLogging(tab)
        if (tab == MainTab.FINANCE) {
            verifyKasSyncParity()
        }
    }

    fun verifyKasSyncParity() {
        val isAdmin = uiState.value.currentResident?.adminRole == true
        viewModelScope.launch {
            verifyKasSyncParityInternal(isAdmin)
        }
    }

    private suspend fun verifyKasSyncParityInternal(isAdmin: Boolean) {
        if (isManualOnlySession) {
            _kasSyncAudit.value = KasSyncAuditReport(
                integrityState = KasSyncIntegrityState.MANUAL_LOCAL,
                lastSuccessfulSyncAtMillis = _kasSyncAudit.value.lastSuccessfulSyncAtMillis,
                lastAuditCheckedAtMillis = System.currentTimeMillis(),
                kasPolicyTitle = uiState.value.settings.kasSystemTitle,
                kasPolicyUpdatedLabel = uiState.value.settings.kasSystemUpdatedLabel,
                statusMessage = "Mode Login Manual Offline — aktivasi Email Google di Profil untuk sync server live."
            )
            return
        }
        val lastSuccess = maxOf(
            _kasSyncAudit.value.lastSuccessfulSyncAtMillis,
            _syncWorkerStatus.value.lastSyncedAtMillis
        )
        val res = repository.checkServerKasSyncParity(
            selectedMonth = _selectedMonth.value,
            isAdmin = isAdmin,
            lastSuccessfulSyncAtMillis = lastSuccess
        )
        res.onSuccess { report ->
            _kasSyncAudit.value = report
        }
    }

    fun refreshKasDashboardFromServer() {
        if (isManualOnlySession) {
            _toastEvent.value = "Aktivasi Email Google di Profil terlebih dahulu untuk refresh server Firestore."
            return
        }
        if (_isRefreshingKas.value) return
        val resident = uiState.value.currentResident
        val isAdmin = resident?.adminRole == true
        val actorName = resident?.name.orEmpty()
        viewModelScope.launch {
            _isRefreshingKas.value = true
            _kasSyncAudit.value = _kasSyncAudit.value.copy(
                integrityState = KasSyncIntegrityState.SYNCING,
                statusMessage = "Mengambil data terbaru dari Server Firestore & memperbarui cache Room..."
            )
            val res = repository.forceRefreshKasDashboardAndAudit(
                selectedMonth = _selectedMonth.value,
                isAdmin = isAdmin,
                actorName = actorName
            )
            _isRefreshingKas.value = false
            res.onSuccess { report ->
                _kasSyncAudit.value = report
                if (report.integrityState == KasSyncIntegrityState.OFFLINE) {
                    _toastEvent.value = "Perangkat sedang offline — menampilkan cache lokal Room."
                } else {
                    if (appContext != null) {
                        FirestoreSyncScheduler.recordSyncState(
                            context = appContext,
                            state = "SUCCESS",
                            message = "Kas Blok disinkronkan paksa (${report.items.size} koleksi)",
                            syncedAtMillis = report.lastSuccessfulSyncAtMillis
                        )
                    }
                    _toastEvent.value = "Kas Blok & cache Room berhasil disinkronkan dari Server!"
                }
            }.onFailure { err ->
                _kasSyncAudit.value = _kasSyncAudit.value.copy(
                    integrityState = KasSyncIntegrityState.STALE,
                    lastAuditCheckedAtMillis = System.currentTimeMillis(),
                    statusMessage = err.localizedMessage ?: "Gagal menyinkronkan data dari server Firestore."
                )
                _toastEvent.value = err.localizedMessage ?: "Gagal menyegarkan Kas dari server."
            }
        }
    }

    private fun activateTabWithLogging(tab: MainTab) {
        val previous = _activeTab.value
        _activeTab.value = tab
        if (previous != tab) {
            val label = tabLabel(tab)
            val resident = uiState.value.currentResident
            if (resident != null) {
                viewModelScope.launch {
                    repository.upsertUserPresence(resident, label, online = true)
                    repository.logActivity(
                        resident = resident,
                        actionType = "NAVIGATE",
                        screen = label,
                        detail = "Membuka tab $label"
                    )
                }
            }
        }
    }

    fun selectMonth(month: String) {
        _selectedMonth.value = month
    }

    fun selectPayPackage(pkg: PaymentPackage) {
        _selectedPayPackage.value = pkg
    }

    fun setAdminFilter(filter: AdminFilter) {
        _adminFilter.value = filter
    }

    fun setAdminSearch(query: String) {
        _adminSearchQuery.value = query
    }

    fun openQrisZoom() {
        _showQrisZoom.value = true
    }

    fun closeQrisZoom() {
        _showQrisZoom.value = false
    }

    fun openQrisScanner() {
        _showQrisZoom.value = false
        _showQrisScanner.value = true
    }

    fun closeQrisScanner() {
        _showQrisScanner.value = false
    }

    fun onQrisScanned(info: ScannedQrisInfo) {
        _scannedQris.value = info
        _showQrisScanner.value = false
        _activeTab.value = MainTab.PAY
        _toastEvent.value = "QRIS terdeteksi: ${info.merchantName}"
    }

    fun clearScannedQris() {
        _scannedQris.value = null
    }

    fun openReceiptScanner() {
        _showReceiptScanner.value = true
    }

    fun closeReceiptScanner() {
        _showReceiptScanner.value = false
    }

    fun onReceiptScanned(result: ScannedReceiptResult) {
        _scannedReceipt.value = result
        _showReceiptScanner.value = false
        _toastEvent.value = "Struk pembayaran siap dilampirkan!"
        val resident = uiState.value.currentResident
        if (resident != null) {
            viewModelScope.launch {
                repository.logActivity(
                    resident = resident,
                    actionType = "RECEIPT_SCAN",
                    screen = "Bayar",
                    detail = result.parsed.summaryText.ifBlank { "Memindai struk pembayaran" }
                )
            }
        }
    }

    fun clearScannedReceipt() {
        _scannedReceipt.value = null
    }

    fun dismissReminderDialog() {
        dismissedReminderThisSession = true
        _showReminderDialog.value = false
    }

    fun dismissAdminAccessDeniedDialog() {
        _showAdminAccessDeniedDialog.value = false
    }

    fun redeemAdminInvite(code: String) {
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.redeemAdminInvite(code)
            res.onSuccess { label ->
                Firebase.auth.currentUser?.let { repository.ensureSessionBootstrapped(it) }
                userSessionManager.verifyAdminAccess(isManualSession = false)
                _showAdminAccessDeniedDialog.value = false
                _toastEvent.value = "Akses Admin berhasil diaktifkan ($label)!"
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal mengaktifkan kode admin."
            }
            _isMutating.value = false
        }
    }

    fun adminCreateInvite(label: String, targetEmail: String, expiresInDays: Int = 0) {
        val actor = uiState.value.currentResident
        if (actor?.primaryAdmin != true) {
            _toastEvent.value = "Pembuatan kode undangan khusus Admin Utama."
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.createAdminInvite(label, targetEmail, expiresInDays)
            _isMutating.value = false
            res.onSuccess { invite ->
                val expiryDesc = if (expiresInDays > 0) " (${expiresInDays}h)" else " (tanpa batas)"
                _toastEvent.value = "Kode admin dibuat: ${invite.code}"
                repository.logActivity(
                    actor,
                    "ADMIN_ACTION",
                    "Akun",
                    "Membuat kode undangan admin ${invite.code}$expiryDesc"
                )
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal membuat kode undangan."
            }
        }
    }

    fun adminDeleteInvite(code: String) {
        val actor = uiState.value.currentResident
        if (actor?.primaryAdmin != true) {
            _toastEvent.value = "Akses khusus Admin Utama."
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.deleteAdminInvite(code)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Kode undangan dihapus."
                repository.logActivity(actor, "ADMIN_ACTION", "Akun", "Menghapus kode undangan admin $code")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus kode."
            }
        }
    }

    fun adminRevokeDelegatedAdmin(targetUid: String) {
        adminSetResidentRole(targetUid, makeAdmin = false, roleLabel = "Warga / Member")
    }

    fun adminSetResidentRole(
        targetUid: String,
        makeAdmin: Boolean,
        roleLabel: String = "Admin / Pengurus Blok"
    ) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.setResidentRole(targetUid, makeAdmin, roleLabel)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = if (makeAdmin) "Role warga berhasil dinaikkan menjadi Admin!" else "Role admin diturunkan menjadi Warga."
                repository.logActivity(
                    actor,
                    "ADMIN_ACTION",
                    "Admin",
                    if (makeAdmin) "Mengangkat $targetUid menjadi $roleLabel" else "Mencabut akses admin $targetUid"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengubah role admin."
            }
        }
    }

    fun adminEditResidentProfile(
        targetUid: String,
        username: String,
        name: String,
        house: String,
        phone: String,
        hidmatEnabled: Boolean,
        makeAdmin: Boolean,
        roleLabel: String,
        newPasswordOrNull: String? = null,
        active: Boolean? = null
    ) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.adminEditResidentProfile(
                targetUid = targetUid,
                username = username,
                name = name,
                house = house,
                phone = phone,
                hidmatEnabled = hidmatEnabled,
                makeAdmin = makeAdmin,
                roleLabel = roleLabel,
                newPasswordOrNull = newPasswordOrNull,
                active = active
            )
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Profil warga otomatis disimpan ke sistem!"
                repository.logActivity(
                    actor,
                    "ADMIN_ACTION",
                    "Admin",
                    "Memperbarui profil @$username ($name • $house)"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui profil warga."
            }
        }
    }

    fun adminLoadResidentPayments(targetUid: String) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            _isLoadingResidentPayments.value = true
            val res = repository.adminFetchPaymentsForResident(targetUid)
            _isLoadingResidentPayments.value = false
            res.onSuccess { list ->
                _selectedResidentPaymentsForAdmin.value = list
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal memuat riwayat iuran warga."
            }
        }
    }

    fun adminSaveResidentPaymentCorrection(
        targetUid: String,
        existingPaymentId: String?,
        month: String,
        type: String,
        amount: Long,
        status: String,
        method: String,
        dateLabel: String,
        note: String
    ) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.adminUpdateOrCreatePayment(
                targetUid = targetUid,
                existingPaymentId = existingPaymentId,
                month = month,
                type = type,
                amount = amount,
                status = status,
                method = method,
                dateLabel = dateLabel,
                note = note,
                actorName = actor?.name ?: "Admin Utama"
            )
            if (res.isSuccess) {
                val refreshed = repository.adminFetchPaymentsForResident(targetUid)
                refreshed.onSuccess { _selectedResidentPaymentsForAdmin.value = it }
                syncSummaryAfterMutation()
                _toastEvent.value = "Perubahan iuran warga disimpan ke sistem!"
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengubah data iuran warga."
            }
            _isMutating.value = false
        }
    }

    fun adminDeleteResidentPayment(paymentId: String, targetUid: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.adminDeletePaymentRecord(
                paymentId = paymentId,
                actorName = actor?.name ?: "Admin Utama"
            )
            if (res.isSuccess) {
                _selectedResidentPaymentsForAdmin.value = _selectedResidentPaymentsForAdmin.value.filterNot { it.id == paymentId }
                syncSummaryAfterMutation()
                _toastEvent.value = "Catatan iuran / uang masuk dihapus & Kas Blok diperbarui!"
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus catatan iuran."
            }
            _isMutating.value = false
        }
    }

    fun adminSaveKasSystemNote(title: String, note: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.saveGlobalKasNote(
                title = title,
                note = note,
                actorName = actor?.name ?: "Admin Utama"
            )
            _isMutating.value = false
            if (res.isSuccess) {
                verifyKasSyncParity()
                _toastEvent.value = "Sistem Kas Global diperbarui & tampil live ke seluruh peran!"
                repository.logActivity(
                    actor,
                    "SYSTEM_UPDATE",
                    "Keuangan",
                    "Memperbarui Sistem Kas Global: ${title.take(50)}"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan Sistem Kas Global."
            }
        }
    }

    fun adminSaveGlobalDeadlinePolicy(enabled: Boolean, dueDay: Int) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.saveGlobalDeadlinePolicy(enabled = enabled, dueDay = dueDay)
            _isMutating.value = false
            if (res.isSuccess) {
                appContext?.let { ctx ->
                    DuesDeadlineNotificationScheduler.setDueDayOfMonth(ctx, dueDay)
                    DuesDeadlineNotificationScheduler.setServiceEnabled(ctx, enabled)
                }
                _toastEvent.value = "Jadwal jatuh tempo (Tgl ${dueDay.coerceIn(1, 28)}) disinkronkan ke seluruh perangkat!"
                repository.logActivity(
                    actor,
                    "SYSTEM_UPDATE",
                    "Admin",
                    "Kebijakan Jatuh Tempo Global: ${if (enabled) "ON Tgl $dueDay" else "OFF"}"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan jadwal jatuh tempo global."
            }
        }
    }

    fun refreshDanaListenerStatus() {
        appContext?.let {
            _danaListenerEnabled.value = DanaLiveBridge.isNotificationListenerEnabled(it)
            _danaAutoVerifyEnabled.value = DanaLiveBridge.isAutoVerifyEnabled(it)
        }
    }

    fun setDanaAutoVerifyEnabled(enabled: Boolean) {
        if (!requirePrimaryAdminAccess()) return
        appContext?.let {
            DanaLiveBridge.setAutoVerifyEnabled(it, enabled)
            _danaAutoVerifyEnabled.value = enabled
            _toastEvent.value = if (enabled) {
                "Verifikasi DANA Live otomatis diaktifkan."
            } else {
                "Verifikasi DANA Live otomatis dijeda (mode pantau)."
            }
        }
    }

    fun adminVerifyLiveDanaManual(eventId: Long, paymentId: String, senderHint: String) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.verifyLiveDanaForPayment(eventId, paymentId, senderHint)
            if (res.isSuccess) {
                syncSummaryAfterMutation()
                _toastEvent.value = "Tagihan dicocokkan & diverifikasi LUNAS dari mutasi DANA!"
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mencocokkan mutasi DANA."
            }
            _isMutating.value = false
        }
    }

    fun adminClearDanaLiveEvents() {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            repository.clearDanaLiveEvents()
            _toastEvent.value = "Log mutasi notifikasi DANA dibersihkan."
        }
    }

    fun adminSaveWebhookConfig(
        webhookUrl: String,
        webhookSecret: String,
        relayEnabled: Boolean,
        autoVerifyEnabled: Boolean
    ) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            _isMutating.value = true
            val cfg = DanaWebhookConfig(
                webhookUrl = webhookUrl.trim().take(500),
                webhookSecret = webhookSecret.trim().take(200),
                relayFromAndroidEnabled = relayEnabled,
                autoVerifyWebhookEvents = autoVerifyEnabled
            )
            val res = repository.saveDanaWebhookConfig(cfg)
            _isMutating.value = false
            res.onSuccess {
                _latestWebhookConfig.value = cfg
                appContext?.let { ctx ->
                    DanaLiveBridge.saveWebhookLocalPrefs(ctx, cfg.webhookUrl, cfg.webhookSecret, cfg.relayFromAndroidEnabled)
                }
                _toastEvent.value = "Konfigurasi Webhook DANA berhasil disimpan!"
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal menyimpan konfigurasi webhook."
            }
        }
    }

    fun adminTestWebhookPing(webhookUrl: String, webhookSecret: String) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            _isMutating.value = true
            val res = DanaWebhookDispatcher.sendPing(webhookUrl, webhookSecret)
            _isMutating.value = false
            res.onSuccess { dispatch ->
                _toastEvent.value = "Webhook aktif (HTTP ${dispatch.statusCode})!"
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal menghubungi endpoint webhook."
            }
        }
    }

    fun adminVerifyWebhookEventManual(eventId: String, paymentId: String, senderName: String) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.verifyWebhookEventForPayment(eventId, paymentId, senderName)
            if (res.isSuccess) {
                syncSummaryAfterMutation()
                _toastEvent.value = "Tagihan diverifikasi LUNAS dari event webhook!"
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal memverifikasi event webhook."
            }
            _isMutating.value = false
        }
    }

    fun adminDeleteWebhookEvent(eventId: String) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            val res = repository.deleteDanaWebhookEvent(eventId)
            _toastEvent.value = if (res.isSuccess) {
                "Event webhook dihapus."
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus event webhook."
            }
        }
    }

    fun adminGenerateMonthlyBills(targetMonth: String = uiState.value.selectedMonth) {
        if (!requireAdminAccess()) return
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.generateMonthlyUnpaidPayments(targetMonth)
            _isMutating.value = false
            res.onSuccess { createdCount ->
                if (appContext != null) {
                    MonthlyBillingScheduler.recordRunResult(appContext, targetMonth, createdCount)
                    _billingWorkerStatus.value = MonthlyBillingScheduler.getStatus(appContext)
                }
                val periodText = monthLabel(targetMonth)
                _toastEvent.value = if (createdCount > 0) {
                    "$createdCount tagihan unpaid dibuat untuk $periodText."
                } else {
                    "Seluruh tagihan periode $periodText sudah lengkap."
                }
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal membuat tagihan otomatis."
            }
        }
    }

    fun consumeToast() {
        _toastEvent.value = null
    }

    fun clearErrorBanner() {
        _errorBanner.value = null
    }

    fun submitPayment(method: String, note: String) {
        val state = uiState.value
        val resident = state.currentResident ?: return
        val sum = computeMonthSummary(resident, state.userPayments, state.selectedMonth)
        val (monthIuranAmount, monthHidmatAmount) = resolveTariffForMonth(state.selectedMonth, state.settings)
        val items = mutableListOf<Pair<String, Long>>()

        if ((state.selectedPayPackage == PaymentPackage.IURAN || state.selectedPayPackage == PaymentPackage.BOTH) &&
            sum.iuranStatus == DuesStatus.UNPAID
        ) {
            items.add("iuran" to monthIuranAmount)
        }
        if ((state.selectedPayPackage == PaymentPackage.HIDMAT || state.selectedPayPackage == PaymentPackage.BOTH) &&
            resident.hidmatEnabled && sum.hidmatStatus == DuesStatus.UNPAID
        ) {
            items.add("hidmat" to monthHidmatAmount)
        }
        if (items.isEmpty()) {
            _toastEvent.value = "Tagihan sudah lunas atau sedang menunggu verifikasi."
            return
        }

        val receiptImg = _scannedReceipt.value?.receiptImageUrl.orEmpty()
        val receiptOcr = _scannedReceipt.value?.parsed?.summaryText.orEmpty()

        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.submitPayment(
                month = state.selectedMonth,
                types = items,
                method = method,
                note = note,
                receiptImageUrl = receiptImg,
                receiptOcrText = receiptOcr,
                manualUserId = if (isManualOnlySession) currentUserId else null
            )
            _isMutating.value = false
            result.onSuccess { outcome ->
                _scannedQris.value = null
                _scannedReceipt.value = null
                if (outcome == SubmissionOutcome.QUEUED_OFFLINE && !isManualOnlySession && appContext != null) {
                    FirestoreSyncScheduler.enqueueImmediateSync(
                        context = appContext,
                        targetMonth = state.selectedMonth,
                        reason = "queued_payment"
                    )
                }
                _toastEvent.value = when {
                    isManualOnlySession -> "Pembayaran disimpan lokal. Wajib aktivasi Email Google di menu Profil agar tersinkron ke Cloud."
                    outcome == SubmissionOutcome.SENT_CLOUD -> "Konfirmasi terkirim! Menunggu verifikasi Admin."
                    else -> "Offline: disimpan ke SQLite lokal, WorkManager otomatis mengirim saat online."
                }
                if (!isManualOnlySession) {
                    repository.logActivity(
                        resident = resident,
                        actionType = "PAYMENT_SUBMIT",
                        screen = "Bayar",
                        detail = "${items.joinToString("+") { it.first.uppercase() }} ${monthLabel(state.selectedMonth)} ($method)"
                    )
                }
            }.onFailure { err ->
                _toastEvent.value = err.localizedMessage ?: "Gagal mengirim konfirmasi."
            }
        }
    }

    fun flushOfflineNow() {
        if (isManualOnlySession) {
            _toastEvent.value = "Aktivasi Email Google di menu Profil terlebih dahulu agar antrean lokal tersinkron ke Cloud."
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            val count = repository.flushOfflinePayments().getOrDefault(0)
            _isMutating.value = false
            _toastEvent.value = if (count > 0) {
                "$count transaksi offline berhasil disinkronkan!"
            } else {
                "Tidak ada antrean offline yang tertunda."
            }
        }
    }

    fun triggerManualSync() {
        if (isManualOnlySession) {
            _toastEvent.value = "Silakan daftarkan & aktivasi Email Google di Profil untuk sinkronisasi Cloud seamless."
            return
        }
        val ctx = appContext
        val month = _selectedMonth.value
        viewModelScope.launch {
            if (ctx != null) {
                FirestoreSyncScheduler.enqueueImmediateSync(
                    context = ctx,
                    targetMonth = month,
                    reason = "manual_user"
                )
                _toastEvent.value = if (uiState.value.isOnline) {
                    "Sinkronisasi Room & Cloud Firestore dijadwalkan sekarang..."
                } else {
                    "Perangkat offline — WorkManager akan menyinkronkan otomatis saat online."
                }
            } else {
                val user = Firebase.auth.currentUser ?: return@launch
                _isMutating.value = true
                val res = repository.synchronizeRoomAndFirestore(user, month)
                _isMutating.value = false
                res.onSuccess { summary ->
                    _toastEvent.value = "Sinkronisasi selesai (${summary.downloadedRecordsCount} data diperbarui)."
                }.onFailure { err ->
                    _toastEvent.value = err.localizedMessage ?: "Sinkronisasi gagal."
                }
            }
        }
    }

    fun retrySessionBootstrap() {
        if (isManualOnlySession) return
        val user = Firebase.auth.currentUser ?: return
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.ensureSessionBootstrapped(
                user = user,
                allowInviteBootstrap = pendingAdminInviteCode.isNotBlank()
            )
            userSessionManager.verifyAdminAccess(isManualSession = false)
            _isMutating.value = false
            res.onSuccess {
                _errorBanner.value = null
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Gagal memuat ulang profil akun."
                _errorBanner.value = msg
                _toastEvent.value = msg
            }
        }
    }

    fun updateOwnProfile(
        username: String,
        newPasswordOrNull: String? = null,
        name: String,
        house: String,
        phone: String
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val targetAccountId = manualAccountId ?: uiState.value.currentManagedAccount?.effectiveId
            val res: Result<Unit> = if (targetAccountId != null) {
                repository.updateManagedAccountCredentialsAndProfile(
                    accountId = targetAccountId,
                    rawUsername = username,
                    newPasswordOrNull = newPasswordOrNull,
                    name = name,
                    house = house,
                    phone = phone
                ).map { Unit }
            } else {
                repository.updateOwnProfile(username, name, house, phone)
            }
            _isMutating.value = false
            _toastEvent.value = if (res.isSuccess) {
                when {
                    isManualOnlySession -> "Username, password & profil diperbarui! Aktivasi Email Google agar tersimpan ke Cloud."
                    !newPasswordOrNull.isNullOrBlank() && targetAccountId != null -> "Profil, username & password baru disimpan ke Cloud!"
                    else -> "Profil & username berhasil disimpan ke Cloud!"
                }
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan profil."
            }
        }
    }

    suspend fun adminCreateManagedAccountAwait(
        username: String,
        initialPassword: String,
        name: String,
        house: String,
        phone: String,
        registeredEmail: String,
        hidmatEnabled: Boolean,
        activateImmediately: Boolean
    ): Result<ManagedAccount> {
        if (!requirePrimaryAdminAccess()) {
            return Result.failure(IllegalStateException("Hanya Admin Utama yang dapat membuat akun warga."))
        }
        val actor = uiState.value.currentResident
        _isMutating.value = true
        val res = repository.adminCreateManagedAccount(
            rawUsername = username,
            initialPassword = initialPassword,
            name = name,
            house = house,
            phone = phone,
            registeredEmail = registeredEmail,
            hidmatEnabled = hidmatEnabled,
            activateImmediately = activateImmediately
        )
        _isMutating.value = false
        res.onSuccess { acc ->
            val statusTxt = if (acc.active) "AKTIF" else "MENUNGGU AKTIVASI"
            _toastEvent.value = "Akun @${acc.username} dibuat ($statusTxt)."
            repository.logActivity(
                actor,
                "ADMIN_ACTION",
                "Admin",
                "Membuat akun warga @${acc.username} ($statusTxt)"
            )
        }.onFailure { err ->
            _toastEvent.value = err.localizedMessage ?: "Gagal membuat akun warga."
        }
        return res
    }

    fun adminCreateManagedAccount(
        username: String,
        initialPassword: String,
        name: String,
        house: String,
        phone: String,
        registeredEmail: String,
        hidmatEnabled: Boolean,
        activateImmediately: Boolean
    ) {
        if (!requirePrimaryAdminAccess()) return
        viewModelScope.launch {
            adminCreateManagedAccountAwait(
                username = username,
                initialPassword = initialPassword,
                name = name,
                house = house,
                phone = phone,
                registeredEmail = registeredEmail,
                hidmatEnabled = hidmatEnabled,
                activateImmediately = activateImmediately
            )
        }
    }

    fun adminToggleManagedAccountActive(accountId: String, active: Boolean) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.adminSetManagedAccountActive(accountId, active)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = if (active) {
                    "Akun diaktifkan & siap digunakan untuk masuk."
                } else {
                    "Akun dinonaktifkan sementara."
                }
                repository.logActivity(
                    actor,
                    "ADMIN_ACTION",
                    "Admin",
                    "Status akun $accountId -> ${if (active) "AKTIF" else "NONAKTIF"}"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengubah status aktivasi akun."
            }
        }
    }

    fun adminResetManagedAccountPassword(accountId: String, newPassword: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.adminResetManagedAccountPassword(accountId, newPassword)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Password akun diperbarui & disimpan ke Cloud!"
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Reset password akun $accountId")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mereset password akun."
            }
        }
    }

    fun adminDeleteManagedAccount(accountId: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.adminDeleteManagedAccount(accountId)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Akun terkelola dihapus dari Cloud & lokal."
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Menghapus akun terkelola $accountId")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus akun terkelola."
            }
        }
    }

    fun adminVerifyPayment(paymentId: String) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.verifyPayment(paymentId)
            if (res.isSuccess) {
                syncSummaryAfterMutation()
                _toastEvent.value = "Pembayaran diverifikasi LUNAS."
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Verifikasi LUNAS transaksi $paymentId")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal memverifikasi."
            }
            _isMutating.value = false
        }
    }

    fun adminRejectPayment(paymentId: String) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.rejectPayment(paymentId)
            if (res.isSuccess) {
                syncSummaryAfterMutation()
                _toastEvent.value = "Konfirmasi ditolak & direset."
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Menolak konfirmasi $paymentId")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menolak pembayaran."
            }
            _isMutating.value = false
        }
    }

    fun adminMarkPaid(targetUid: String, type: String) {
        if (!requireAdminAccess()) return
        val state = uiState.value
        val actor = state.currentResident
        val (monthIuranAmount, monthHidmatAmount) = resolveTariffForMonth(state.selectedMonth, state.settings)
        val amount = if (type == "hidmat") monthHidmatAmount else monthIuranAmount
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.markPaymentPaid(targetUid, state.selectedMonth, type, amount)
            if (res.isSuccess) {
                syncSummaryAfterMutation()
                _toastEvent.value = "${type.uppercase()} ditandai LUNAS."
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Menandai LUNAS ${type.uppercase()} (${state.selectedMonth})")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mencatat pembayaran."
            }
            _isMutating.value = false
        }
    }

    fun adminToggleHidmat(targetUid: String, enabled: Boolean) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.toggleResidentHidmat(targetUid, enabled)
            if (res.isSuccess) {
                _toastEvent.value = "Hidmat ${if (enabled) "diaktifkan" else "dinonaktifkan"}."
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Hidmat ${if (enabled) "ON" else "OFF"} untuk $targetUid")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengubah status Hidmat."
            }
            _isMutating.value = false
        }
    }

    fun adminDeleteResident(targetUid: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.deleteResident(targetUid)
            if (res.isSuccess) {
                syncSummaryAfterMutation()
                _toastEvent.value = "Akun berhasil dihapus oleh Admin Utama."
                repository.logActivity(actor, "ADMIN_ACTION", "Admin", "Menghapus akun $targetUid")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus akun."
            }
            _isMutating.value = false
        }
    }

    fun adminSaveAnnouncement(
        existingId: String?,
        title: String,
        category: String,
        imageUrl: String,
        content: String,
        urgent: Boolean
    ) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        val authorName = actor?.name ?: "Admin"
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.saveAnnouncement(existingId, title, category, imageUrl, content, urgent, authorName)
            _isMutating.value = false
            if (res.isSuccess) {
                if (existingId == null) {
                    repository.dispatchPushNotificationEvent(
                        title = if (urgent) "Penting: ${title.trim()}" else "Pengumuman Baru: ${title.trim()}",
                        message = content.trim().take(240),
                        eventType = PushEventType.ANNOUNCEMENT,
                        targetScope = "all",
                        authorName = authorName,
                        targetTab = "INFO"
                    )
                }
                _toastEvent.value = "Informasi dipublikasikan!"
                repository.logActivity(actor, "INFO_POST", "Info", "Publikasi info: ${title.take(60)}")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan informasi."
            }
        }
    }

    fun adminDeleteAnnouncement(id: String) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.deleteAnnouncement(id)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Informasi dihapus."
                repository.logActivity(actor, "ADMIN_ACTION", "Info", "Menghapus pengumuman $id")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus informasi."
            }
        }
    }

    fun adminSaveSettings(updated: SystemSettings) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.saveGeneralSystemSettings(updated)
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Pengaturan blok disimpan!"
                val effNote = if (updated.tariffEffectiveMonth.isNotBlank()) {
                    " (Tarif efektif ${monthLabel(updated.tariffEffectiveMonth)})"
                } else ""
                repository.logActivity(actor, "SYSTEM_UPDATE", "Admin", "Memperbarui Sistem Admin Blok$effNote")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan pengaturan."
            }
        }
    }

    fun adminSendPushBlast(targetUserId: String = "all_unpaid") {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.dispatchReminderPushBlast(targetUserId)
            _isMutating.value = false
            val updated = res.getOrNull()
            if (updated != null) {
                val reminderTitle = updated.reminderTitle.ifBlank {
                    "Pengingat Iuran ${monthLabel(uiState.value.selectedMonth)}"
                }
                val reminderMsg = updated.reminderMessage.ifBlank {
                    "Mohon segera melakukan pembayaran iuran bulanan Blok CE PSA."
                }
                repository.dispatchPushNotificationEvent(
                    title = reminderTitle,
                    message = reminderMsg,
                    eventType = PushEventType.PAYMENT_REMINDER,
                    targetScope = if (targetUserId == "all_pending") "pending" else "unpaid",
                    authorName = actor?.name ?: "Admin Utama",
                    targetTab = "PAY"
                )
                _toastEvent.value = "Push notif himbauan dikirim ke seluruh warga!"
                repository.logActivity(actor, "SYSTEM_UPDATE", "Admin", "Mengirim Push Blast Himbauan")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengirim himbauan."
            }
        }
    }

    fun adminSendCustomPushNotification(
        title: String,
        message: String,
        eventType: PushEventType,
        targetScope: String
    ) {
        if (!requireAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.dispatchPushNotificationEvent(
                title = title,
                message = message,
                eventType = eventType,
                targetScope = targetScope,
                authorName = actor?.name ?: "Admin Blok CE",
                targetTab = eventType.defaultTargetTab
            )
            _isMutating.value = false
            if (res.isSuccess) {
                _toastEvent.value = "Push notifikasi (${eventType.label}) dikirim ke perangkat warga!"
                repository.logActivity(
                    actor,
                    "SYSTEM_UPDATE",
                    "Admin",
                    "Push FCM [${eventType.label}]: ${title.take(48)}"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengirim push notifikasi."
            }
        }
    }

    fun adminToggleReminder(enabled: Boolean) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            val res = repository.saveReminderEnabled(enabled)
            if (res.isSuccess) {
                _toastEvent.value = "Himbauan otomatis ${if (enabled) "dinyalakan" else "dimatikan"}."
                repository.logActivity(actor, "SYSTEM_UPDATE", "Admin", "Himbauan otomatis ${if (enabled) "ON" else "OFF"}")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengubah himbauan."
            }
        }
    }

    fun adminTogglePendingNotifierService(enabled: Boolean) {
        if (!requirePrimaryAdminAccess()) return
        val ctx = appContext ?: return
        PendingPaymentNotificationScheduler.setServiceEnabled(ctx, enabled)
        _pendingNotifierStatus.value = PendingPaymentNotificationScheduler.getStatus(ctx)
        _toastEvent.value = if (enabled) {
            "Layanan notifikasi otomatis status pending diaktifkan (cek tiap 12 jam)."
        } else {
            "Layanan notifikasi otomatis status pending dijeda."
        }
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            repository.logActivity(
                actor,
                "SYSTEM_UPDATE",
                "Admin",
                "Notif Pending Otomatis ${if (enabled) "ON" else "OFF"}"
            )
        }
    }

    fun adminTriggerPendingPushNotificationNow() {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.dispatchReminderPushBlast("all_pending")
            _isMutating.value = false
            if (res.isSuccess) {
                appContext?.let { ctx ->
                    PendingPaymentNotificationScheduler.setServiceEnabled(ctx, true)
                    PendingPaymentNotificationScheduler.enqueueImmediateCheck(ctx, forceNotify = true)
                    _pendingNotifierStatus.value = PendingPaymentNotificationScheduler.getStatus(ctx)
                }
                _toastEvent.value = "Push notif pengingat dikirim ke seluruh warga berstatus pending bulan ini!"
                repository.logActivity(
                    actor,
                    "SYSTEM_UPDATE",
                    "Admin",
                    "Mengirim Notifikasi Otomatis Pending Bulan Ini"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal memicu notifikasi pending."
            }
        }
    }

    fun logFinanceExport(formatLabel: String) {
        val actor = uiState.value.currentResident ?: return
        if (!actor.primaryAdmin) return
        viewModelScope.launch {
            repository.logActivity(
                actor,
                "FINANCE_UPDATE",
                "Keuangan",
                "Ekspor Ringkasan Keuangan ($formatLabel • ${monthLabel(uiState.value.selectedMonth)})"
            )
        }
    }

    fun logReceiptPdfExport(paymentId: String, period: String) {
        val actor = uiState.value.currentResident ?: return
        if (isManualOnlySession) return
        viewModelScope.launch {
            repository.logActivity(
                actor,
                "RECEIPT_EXPORT",
                "Bayar",
                "Mengunduh kuitansi PDF lunas $paymentId (${monthLabel(period)})"
            )
        }
    }

    fun logBackupExport(formatLabel: String) {
        val actor = uiState.value.currentResident ?: return
        if (!actor.primaryAdmin || isManualOnlySession) return
        viewModelScope.launch {
            repository.logActivity(
                actor,
                "SYSTEM_UPDATE",
                "Akun",
                "Ekspor Backup Data Portal ($formatLabel)"
            )
        }
    }

    fun adminSaveFinanceEntry(
        existingId: String?,
        kind: String,
        title: String,
        category: String,
        amount: Long,
        month: String,
        note: String
    ) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.saveFinanceEntry(
                existingId = existingId,
                kind = kind,
                title = title,
                category = category,
                amount = amount,
                month = month,
                note = note,
                actorName = actor?.name ?: "Admin Utama"
            )
            _isMutating.value = false
            if (res.isSuccess) {
                verifyKasSyncParity()
                _toastEvent.value = "Catatan keuangan disimpan!"
                repository.logActivity(
                    actor,
                    "FINANCE_UPDATE",
                    "Keuangan",
                    "${kind.uppercase()} ${formatRupiah(amount)} • ${title.take(40)}"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan catatan keuangan."
            }
        }
    }

    fun adminDeleteFinanceEntry(entryId: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.deleteFinanceEntry(entryId)
            _isMutating.value = false
            if (res.isSuccess) {
                verifyKasSyncParity()
                _toastEvent.value = "Catatan keuangan dihapus."
                repository.logActivity(actor, "FINANCE_UPDATE", "Keuangan", "Menghapus entri $entryId")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus catatan."
            }
        }
    }

    fun adminSaveBudgetPlan(
        existingId: String?,
        title: String,
        category: String,
        month: String,
        plannedAmount: Long,
        realizedAmount: Long,
        status: String,
        note: String
    ) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.saveBudgetPlan(
                existingId = existingId,
                title = title,
                category = category,
                month = month,
                plannedAmount = plannedAmount,
                realizedAmount = realizedAmount,
                status = status,
                note = note,
                actorName = actor?.name ?: "Admin Utama"
            )
            _isMutating.value = false
            if (res.isSuccess) {
                verifyKasSyncParity()
                _toastEvent.value = "Rencana anggaran disimpan!"
                repository.logActivity(
                    actor,
                    "FINANCE_UPDATE",
                    "Keuangan",
                    "RAB: ${title.take(40)} (${formatRupiah(plannedAmount)})"
                )
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan rencana anggaran."
            }
        }
    }

    fun adminDeleteBudgetPlan(planId: String) {
        if (!requirePrimaryAdminAccess()) return
        val actor = uiState.value.currentResident
        viewModelScope.launch {
            _isMutating.value = true
            val res = repository.deleteBudgetPlan(planId)
            _isMutating.value = false
            if (res.isSuccess) {
                verifyKasSyncParity()
                _toastEvent.value = "Rencana anggaran dihapus."
                repository.logActivity(actor, "FINANCE_UPDATE", "Keuangan", "Menghapus RAB $planId")
            } else {
                _toastEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus anggaran."
            }
        }
    }

    private suspend fun syncSummaryAfterMutation() {
        val state = uiState.value
        if (state.currentResident?.adminRole == true) {
            repository.syncMonthlySummary(state.selectedMonth, state.allResidents, state.allPayments)
            verifyKasSyncParityInternal(isAdmin = true)
        }
    }

    fun buildMonthlyCsv(): String {
        val state = uiState.value
        return repository.buildMonthlyCsv(state.selectedMonth, state.allResidents, state.allPayments)
    }

    fun buildFundRecapCsv(): String {
        val state = uiState.value
        return repository.buildFundRecapCsv(
            month = state.selectedMonth,
            residents = state.allResidents,
            payments = state.allPayments,
            settings = state.settings
        )
    }

    suspend fun clearCachesBeforeSignOut() {
        val resident = uiState.value.currentResident
        withContext(NonCancellable) {
            runCatching {
                repository.upsertUserPresence(resident, "Keluar", online = false)
            }
            repository.clearSensitiveLocalCaches()
        }
    }
}

private data class CoreDataBundle(
    val settings: SystemSettings,
    val currentResident: Resident?,
    val allResidents: List<Resident>,
    val userPayments: List<Payment>,
    val allPayments: List<Payment>
)

private data class SecondaryDataBundle(
    val announcements: List<Announcement>,
    val monthlySummary: MonthlySummary?,
    val pendingCount: Int,
    val isOnline: Boolean,
    val bootstrapped: Boolean
)

private data class UiControlBundle(
    val selectedMonth: String,
    val activeTab: MainTab,
    val selectedPayPackage: PaymentPackage,
    val adminFilter: AdminFilter,
    val adminSearchQuery: String
)

private data class AdminManagementBundle(
    val invites: List<AdminInvite>,
    val delegatedAdmins: List<AdminRecord>,
    val workerStatus: BillingWorkerStatus,
    val danaEvents: List<DanaLiveEventEntity>,
    val danaListenerEnabled: Boolean,
    val danaAutoVerifyEnabled: Boolean,
    val danaWebhookConfig: DanaWebhookConfig,
    val danaWebhookEvents: List<DanaWebhookEvent>
)

private data class FinanceAndMonitorBundle(
    val financeEntries: List<FinanceEntry>,
    val budgetPlans: List<BudgetPlan>,
    val globalKasSummary: GlobalKasSummary,
    val onlinePresence: List<UserPresence>,
    val activityLogs: List<ActivityLog>,
    val pendingNotifierStatus: PendingNotifierStatus,
    val syncWorkerStatus: SyncWorkerStatus,
    val fcmTokenSynced: Boolean
)

private data class ExtendedAccountBundle(
    val adminMgmt: AdminManagementBundle,
    val finMon: FinanceAndMonitorBundle,
    val managedList: List<ManagedAccount>,
    val currentManaged: ManagedAccount?,
    val pushNotifications: List<PushNotificationDispatch>,
    val adminVerification: AdminVerificationResult,
    val authDiagnosticLogs: List<AuthDiagnosticLogEntry>,
    val selectedResidentPayments: List<Payment>,
    val isLoadingResidentPayments: Boolean,
    val isRefreshingKas: Boolean,
    val kasSyncAudit: KasSyncAuditReport
)

private data class DialogStateBundle(
    val showQrisZoom: Boolean,
    val showQrisScanner: Boolean,
    val scannedQris: ScannedQrisInfo?,
    val showReceiptScanner: Boolean,
    val scannedReceipt: ScannedReceiptResult?,
    val showReminderDialog: Boolean,
    val showAdminAccessDeniedDialog: Boolean,
    val isMutating: Boolean,
    val errorBanner: String?
)

private data class QuadReminderEval(
    val settings: SystemSettings,
    val resident: Resident?,
    val payments: List<Payment>,
    val month: String
)
