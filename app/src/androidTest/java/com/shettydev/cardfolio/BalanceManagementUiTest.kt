package com.shettydev.cardfolio

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import com.shettydev.cardfolio.wealthfolio.RemoteAccountEntity
import com.shettydev.cardfolio.wealthfolio.RemoteBindingEntity
import com.shettydev.cardfolio.wealthfolio.RemoteConnectionEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.minus
import java.util.UUID

class BalanceManagementUiTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: WalletDatabase
    private lateinit var appScope: AppScope
    private lateinit var profileId: String
    private lateinit var card: DisplayCard
    private val now: Instant = Clock.System.now()

    @Before fun setup() = runBlocking {
        app = ApplicationProvider.getApplicationContext()
        check(app.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        profileId = "balance-${UUID.randomUUID()}"
        db = Room.inMemoryDatabaseBuilder(app, WalletDatabase::class.java).build()
        appScope = testAppScope(app, db, AppStorage.settings(app))
        val faceId = "face-$profileId"
        val entryId = "card-$profileId"
        db.walletDao().insertProfile(Profile(profileId, "Balance test").toEntity())
        db.walletDao().save(
            FaceEntity(faceId, "", "Crop", 1.586f, 20),
            EntryEntity(
                id = entryId,
                faceId = faceId,
                name = "Balance card",
                description = "",
                category = "",
            ),
            isNew = true,
            profileId = profileId,
        )
        card = DisplayCard(
            WalletEntry(entryId, faceId, "Balance card", "", ""),
            CardFace(faceId, ""),
        )
    }

    @After fun cleanup() {
        db.close()
    }

    private fun walletVm(profileId: String, isRemote: Boolean = false) =
        WalletViewModel(appScope, profileId, isRemote, db)

    @Test fun menuOpensPageAndBackReturnsToDetail() {
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val (snapshotId, balance) = runBlocking {
            val account = accounts.createAccount(profileId, "Checking", AccountCategory.BANK, AccountKind.ASSET, "USD")
            bindings.bind(profileId, card.entry.id, account.id)
            val snapshot = events.addSnapshot(profileId, account.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("100.00", "USD"))
            events.addTransaction(profileId, account.id, now.minus(30, DateTimeUnit.SECOND), Money.parse("5.00", "USD"), TransactionKind.EXPENSE)
            snapshot.id to events.balance(profileId, account.id, now)
        }

        val vm = BalanceManagementViewModel(appScope, profileId, SavedStateHandle(), db)
        val wallet = walletVm(profileId)
        var page by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                if (page) {
                    BalanceManagementScreen(
                        card = card,
                        profileId = profileId,
                        hideBalances = false,
                        onBack = { page = false },
                        onRequestBind = {},
                        walletVm = wallet,
                        vm = vm,
                    )
                } else {
                    CardDetailScreen(
                        card = card,
                        balance = null,
                        onBack = {},
                        onBind = {},
                        onManageBalance = { page = true },
                        onEdit = {},
                        onRemove = {},
                        cardCurrency = "USD",
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("更多操作").performClick()
        compose.onNodeWithTag("detail-menu-balance").assertExists().performClick()
        compose.waitUntil(15000) { vm.state.value.accounts.isNotEmpty() }
        compose.onNodeWithTag("balance-management-page").assertExists()
        compose.onNodeWithText("手动账户余额").assertExists()
        compose.onNodeWithText(balance.format()).assertExists()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-entry-$snapshotId"))
        compose.onNodeWithTag("balance-entry-$snapshotId").assertExists()

        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-mode-transaction"))
        compose.onNodeWithTag("balance-mode-transaction").performClick()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasText("交易记录"))
        compose.onNodeWithText("交易记录").assertExists()
        compose.onNodeWithTag("balance-entry-$snapshotId").assertDoesNotExist()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-mode-snapshot"))
        compose.onNodeWithTag("balance-mode-snapshot").performClick()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasText("快照记录"))
        compose.onNodeWithText("快照记录").assertExists()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-entry-$snapshotId"))
        compose.onNodeWithTag("balance-entry-$snapshotId").assertExists()

        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-add-snapshot"))
        compose.onNodeWithTag("balance-add-snapshot").performClick()
        compose.onNodeWithTag("balance-draft-page").assertExists()
        compose.onNodeWithContentDescription("返回余额管理").performClick()
        compose.onNodeWithTag("balance-management-page").assertExists()

        compose.onNodeWithTag("balance-management-back").performClick()
        compose.onNodeWithText("卡片详情").assertExists()
    }

    @Test fun emptyCardCreatesAccountThenSavesSnapshot() {
        val vm = BalanceManagementViewModel(appScope, profileId, SavedStateHandle(), db)
        val wallet = walletVm(profileId)
        compose.setContent {
            MaterialTheme {
                BalanceManagementScreen(
                    card = card,
                    profileId = profileId,
                    hideBalances = false,
                    onBack = {},
                    onRequestBind = {},
                    walletVm = wallet,
                    vm = vm,
                )
            }
        }
        compose.waitUntil(15000) { !vm.state.value.loading && vm.state.value.manualProfile }
        compose.onNodeWithText("尚未绑定账户").assertExists()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-empty-create-account"))
        compose.onNodeWithTag("balance-empty-create-account").performClick()
        compose.onNodeWithTag("balance-account-name").performTextInput("Wallet")
        compose.onNodeWithTag("balance-account-currency").performTextClearance()
        compose.onNodeWithTag("balance-account-currency").performTextInput("USD")
        compose.onNodeWithTag("balance-account-save").performClick()
        compose.waitUntil(15000) {
            vm.state.value.accounts.size == 1 &&
                vm.state.value.accounts.single().writable &&
                vm.state.value.selectedKey != null
        }

        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-add-snapshot"))
        compose.onNodeWithTag("balance-add-snapshot").performClick()
        compose.onNodeWithTag("balance-draft-amount").performScrollTo().performTextInput("88.88")
        compose.onNodeWithTag("balance-draft-save").performClick()
        compose.waitUntil(15000) { vm.state.value.accounts.single().balance == Money.parse("88.88", "USD") }
        assertEquals("已保存，余额已更新", vm.state.value.success)
        assertEquals("Wallet", vm.state.value.accounts.single().name)
        assertEquals("USD", vm.state.value.accounts.single().currencyCode)
    }

    @Test fun wealthfolioCardWithoutRemoteBindingCreatesLocalLedger() {
        val remoteProfile = "remote-$profileId"
        val remoteFace = "face-$remoteProfile"
        val remoteEntry = "card-$remoteProfile"
        runBlocking {
            db.walletDao().insertProfile(Profile(remoteProfile, "Remote balance test", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            db.walletDao().save(
                FaceEntity(remoteFace, "", "Crop", 1.586f, 20),
                EntryEntity(
                    id = remoteEntry,
                    faceId = remoteFace,
                    name = "Unbound remote card",
                    description = "",
                    category = "",
                ),
                isNew = true,
                profileId = remoteProfile,
            )
        }
        val remoteCard = DisplayCard(
            WalletEntry(remoteEntry, remoteFace, "Unbound remote card", "", ""),
            CardFace(remoteFace, ""),
        )
        val vm = BalanceManagementViewModel(appScope, remoteProfile, SavedStateHandle(), db)
        val wallet = walletVm(remoteProfile, isRemote = true)
        compose.setContent {
            MaterialTheme {
                BalanceManagementScreen(
                    card = remoteCard,
                    profileId = remoteProfile,
                    hideBalances = false,
                    onBack = {},
                    onRequestBind = {},
                    walletVm = wallet,
                    vm = vm,
                )
            }
        }
        compose.waitUntil(15000) {
            !vm.state.value.loading && vm.state.value.localLedgerAllowed && !vm.state.value.remoteBound
        }
        compose.onNodeWithText("本地账本 · 仅保存在本机").assertExists()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-empty-create-account"))
        compose.onNodeWithTag("balance-empty-create-account").performClick()
        compose.onNodeWithTag("balance-account-name").performTextInput("Offline wallet")
        compose.onNodeWithTag("balance-account-currency").performTextClearance()
        compose.onNodeWithTag("balance-account-currency").performTextInput("USD")
        compose.onNodeWithTag("balance-account-save").performClick()
        compose.waitUntil(15000) {
            vm.state.value.accounts.size == 1 &&
                vm.state.value.accounts.single().writable &&
                vm.state.value.selectedKey != null
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-add-snapshot"))
        compose.onNodeWithTag("balance-add-snapshot").performClick()
        compose.onNodeWithTag("balance-draft-amount").performScrollTo().performTextInput("66.66")
        compose.onNodeWithTag("balance-draft-save").performClick()
        compose.waitUntil(15000) { vm.state.value.accounts.single().balance == Money.parse("66.66", "USD") }
        assertEquals("Offline wallet", vm.state.value.accounts.single().name)
    }

    @Test fun wealthfolioProfileDeletesLocalAccountWithLedgerAndBinding() {
        val remoteProfile = "delete-$profileId"
        val remoteFace = "face-$remoteProfile"
        val remoteEntry = "card-$remoteProfile"
        runBlocking {
            db.walletDao().insertProfile(Profile(remoteProfile, "Delete balance test", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            db.walletDao().save(
                FaceEntity(remoteFace, "", "Crop", 1.586f, 20),
                EntryEntity(
                    id = remoteEntry,
                    faceId = remoteFace,
                    name = "Local ledger card",
                    description = "",
                    category = "",
                ),
                isNew = true,
                profileId = remoteProfile,
            )
        }
        val remoteCard = DisplayCard(
            WalletEntry(remoteEntry, remoteFace, "Local ledger card", "", ""),
            CardFace(remoteFace, ""),
        )
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val account = runBlocking {
            accounts.createAccountAndBind(
                remoteProfile,
                remoteEntry,
                "Local ledger",
                AccountCategory.BANK,
                AccountKind.ASSET,
                "USD",
            ).also { created ->
                events.addSnapshot(remoteProfile, created.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("10.00", "USD"))
            }
        }
        val vm = BalanceManagementViewModel(appScope, remoteProfile, SavedStateHandle(), db)
        val wallet = walletVm(remoteProfile, isRemote = true)
        compose.setContent {
            MaterialTheme {
                BalanceManagementScreen(
                    card = remoteCard,
                    profileId = remoteProfile,
                    hideBalances = false,
                    onBack = {},
                    onRequestBind = {},
                    walletVm = wallet,
                    vm = vm,
                )
            }
        }
        compose.waitUntil(15000) { vm.state.value.accounts.singleOrNull()?.writable == true }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-delete-account"))
        compose.onNodeWithTag("balance-delete-account").performClick()
        compose.onNodeWithTag("balance-delete-confirm").performClick()
        compose.waitUntil(15000) { vm.state.value.accounts.isEmpty() && !vm.state.value.saving }
        assertEquals("账户已删除", vm.state.value.success)
        assertTrue(runBlocking { accounts.account(remoteProfile, account.id) == null })
        assertTrue(runBlocking { db.financeDao().bindingsForAccount(remoteProfile, account.id).isEmpty() })
        assertTrue(runBlocking { db.financeDao().snapshots(account.id).isEmpty() })
    }

    @Test fun perAccountSwitchesToggleIndependentlyAndShareAcrossCards() {
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val secondEntry = "card2-$profileId"
        val secondFace = "face2-$profileId"
        val (first, second) = runBlocking {
            db.walletDao().save(
                FaceEntity(secondFace, "", "Crop", 1.586f, 20),
                EntryEntity(id = secondEntry, faceId = secondFace, name = "Second card", description = "", category = ""),
                isNew = true,
                profileId = profileId,
            )
            val first = accounts.createAccount(profileId, "Checking", AccountCategory.BANK, AccountKind.ASSET, "USD").also {
                events.addSnapshot(profileId, it.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("100.00", "USD"))
            }
            val second = accounts.createAccount(profileId, "Savings", AccountCategory.BANK, AccountKind.ASSET, "USD").also {
                events.addSnapshot(profileId, it.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("25.00", "USD"))
            }
            bindings.setBindings(profileId, card.entry.id, setOf(first.id, second.id), null)
            bindings.bind(profileId, secondEntry, first.id, setOf(manualAccountIdentity(profileId, first.id)))
            first to second
        }
        val secondCard = DisplayCard(
            WalletEntry(secondEntry, secondFace, "Second card", "", ""),
            CardFace(secondFace, ""),
        )
        val walletVm = walletVm(profileId)
        val firstVm = BalanceManagementViewModel(appScope, profileId, SavedStateHandle(), db)
        val secondVm = BalanceManagementViewModel(appScope, profileId, SavedStateHandle(), db)
        var shownCard by mutableStateOf(card)
        compose.setContent {
            MaterialTheme {
                BalanceManagementScreen(
                    card = shownCard,
                    profileId = profileId,
                    hideBalances = false,
                    onBack = {},
                    onRequestBind = {},
                    walletVm = walletVm,
                    vm = if (shownCard === card) firstVm else secondVm,
                )
            }
        }
        val firstIdentity = manualAccountIdentity(profileId, first.id)
        val secondIdentity = manualAccountIdentity(profileId, second.id)
        val firstSwitch = accountTotalSwitchTag(firstIdentity)
        val secondSwitch = accountTotalSwitchTag(secondIdentity)
        val firstChip = "balance-account-manual:${first.id}"
        val secondChip = "balance-account-manual:${second.id}"
        compose.waitUntil(15000) {
            firstVm.state.value.accounts.size == 2 &&
                compose.onAllNodes(hasTestTag(firstSwitch)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(firstSwitch))
        compose.onNodeWithTag(firstSwitch).assertIsOn().performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag(firstSwitch) and isOff()).fetchSemanticsNodes().isNotEmpty() &&
                firstIdentity in walletVm.excludedAccounts.value
        }
        assertTrue(compose.onAllNodes(hasTestTag(secondSwitch)).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(secondChip))
        compose.onNodeWithTag(secondChip).performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag(secondSwitch)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(compose.onAllNodes(hasTestTag(firstSwitch)).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(secondSwitch))
        compose.onNodeWithTag(secondSwitch).assertIsOn()
        shownCard = secondCard
        compose.waitUntil(15000) {
            secondVm.state.value.accounts.size == 1 &&
                compose.onAllNodes(hasTestTag(firstSwitch) and isOff()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(firstSwitch))
        compose.onNodeWithTag(firstSwitch).performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag(firstSwitch) and isOn()).fetchSemanticsNodes().isNotEmpty() &&
                firstIdentity !in walletVm.excludedAccounts.value
        }
        assertEquals(setOf(first.id, second.id), firstVm.state.value.accounts.map { it.accountId }.toSet())
    }

    @Test fun wealthfolioRemoteAccountsCanBeExcludedPerAccount() {
        val remoteProfile = "remote-toggle-$profileId"
        val remoteFace = "face-$remoteProfile"
        val remoteEntry = "card-$remoteProfile"
        val connectionId = "connection-$remoteProfile"
        runBlocking {
            db.walletDao().insertProfile(Profile(remoteProfile, "Remote switch test", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            db.walletDao().save(
                FaceEntity(remoteFace, "", "Crop", 1.586f, 20),
                EntryEntity(id = remoteEntry, faceId = remoteFace, name = "Remote card", description = "", category = ""),
                isNew = true,
                profileId = remoteProfile,
            )
            val connection = RemoteConnectionEntity(connectionId, remoteProfile, "", "remote", false, null, false)
            db.remoteDao().insertConnection(connection)
            db.remoteDao().replaceCache(connection, listOf(
                RemoteAccountEntity(connectionId, "cash", "Remote cash", "USD", "CASH", "42.50", "现金余额", null),
                RemoteAccountEntity(connectionId, "broker", "Remote broker", "EUR", "CASH", "7.00", "现金余额", null),
            ), 1000, false)
            db.remoteDao().putBindings(listOf(
                RemoteBindingEntity(remoteProfile, remoteEntry, connectionId, "cash"),
                RemoteBindingEntity(remoteProfile, remoteEntry, connectionId, "broker"),
            ))
        }
        val remoteCard = DisplayCard(
            WalletEntry(remoteEntry, remoteFace, "Remote card", "", ""),
            CardFace(remoteFace, ""),
        )
        val walletVm = walletVm(remoteProfile, isRemote = true)
        val balanceVm = BalanceManagementViewModel(appScope, remoteProfile, SavedStateHandle(), db)
        compose.setContent {
            MaterialTheme {
                BalanceManagementScreen(
                    card = remoteCard,
                    profileId = remoteProfile,
                    hideBalances = false,
                    onBack = {},
                    onRequestBind = {},
                    walletVm = walletVm,
                    vm = balanceVm,
                )
            }
        }
        val cashIdentity = remoteAccountIdentity(remoteProfile, connectionId, "cash")
        val brokerIdentity = remoteAccountIdentity(remoteProfile, connectionId, "broker")
        val cashSwitch = accountTotalSwitchTag(cashIdentity)
        val brokerSwitch = accountTotalSwitchTag(brokerIdentity)
        val cashChip = "balance-account-remote:$connectionId:cash"
        val brokerChip = "balance-account-remote:$connectionId:broker"
        compose.waitUntil(15000) {
            balanceVm.state.value.accounts.size == 2 &&
                compose.onAllNodes(hasTestTag(cashChip)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(cashChip))
        compose.onNodeWithTag(cashChip).performClick()
        compose.waitUntil(15000) { compose.onAllNodes(hasTestTag(cashSwitch)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(cashSwitch))
        compose.onNodeWithTag(cashSwitch).assertIsOn().performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag(cashSwitch) and isOff()).fetchSemanticsNodes().isNotEmpty() &&
                cashIdentity in walletVm.excludedAccounts.value
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(brokerChip))
        compose.onNodeWithTag(brokerChip).performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag(brokerSwitch)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasTestTag(cashSwitch)).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(brokerSwitch))
        compose.onNodeWithTag(brokerSwitch).assertIsOn().performClick()
        compose.waitUntil(15000) { brokerIdentity in walletVm.excludedAccounts.value }
        compose.onNodeWithTag(brokerSwitch).assertIsOff()
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(cashChip))
        compose.onNodeWithTag(cashChip).performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag(cashSwitch) and isOff()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(cashSwitch))
        compose.onNodeWithTag(cashSwitch).performClick()
        compose.waitUntil(15000) { cashIdentity !in walletVm.excludedAccounts.value }
    }
}
