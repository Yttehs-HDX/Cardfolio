package com.shettydev.cardfolio.wealthfolio

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AccountPage<T>(
    val accounts: List<T>,
    val nextCursor: String?,
    val isComplete: Boolean,
    val originalCount: Int? = null,
)

enum class AccountPageError { REQUEST_FAILED, INVALID_PAGE, REPEATED_CURSOR }

data class AccountPagingState<T>(
    val accounts: List<T> = emptyList(),
    val nextCursor: String? = null,
    val isComplete: Boolean = false,
    val originalCount: Int? = null,
    val started: Boolean = false,
    val loading: Boolean = false,
    val error: AccountPageError? = null,
) {
    val canLoadMore: Boolean
        get() = !loading && error != AccountPageError.INVALID_PAGE && error != AccountPageError.REPEATED_CURSOR && (!started || nextCursor != null)
    val isIncomplete: Boolean get() = started && !isComplete
}

/** Reset invalidates in-flight results; the owner may also cancel the loading coroutine. */
class AccountPager<T, K>(
    private val keyOf: (T) -> K,
    private val fetch: suspend (String?) -> AccountPage<T>,
    initialAccounts: List<T> = emptyList(),
) {
    private val mutex = Mutex()
    private var generation = 0L
    private var cached = initialAccounts.associateByTo(linkedMapOf(), keyOf)
    private var received = linkedMapOf<K, T>()
    private val consumed = mutableSetOf<String>()
    private val mutableState = MutableStateFlow(AccountPagingState(accounts = cached.values.toList()))
    val state = mutableState.asStateFlow()

    suspend fun reset(initialAccounts: List<T> = emptyList()) = mutex.withLock {
        generation++
        cached = initialAccounts.associateByTo(linkedMapOf(), keyOf)
        received = linkedMapOf()
        consumed.clear()
        mutableState.value = AccountPagingState(accounts = cached.values.toList())
    }

    suspend fun loadNext(): AccountPage<T>? {
        val request = mutex.withLock {
            val before = mutableState.value
            if (!before.canLoadMore) return null
            mutableState.value = before.copy(loading = true, error = null)
            generation to before.nextCursor
        }
        try {
            val page = fetch(request.second)
            currentCoroutineContext().ensureActive()
            mutex.withLock {
                if (generation != request.first) return null
                val before = mutableState.value
                val nextReceived = LinkedHashMap(received).apply { page.accounts.forEach { put(keyOf(it), it) } }
                val count = page.originalCount ?: before.originalCount
                val countChanged = page.originalCount != null && before.originalCount != null && page.originalCount != before.originalCount
                if (count?.let { it < 0 || nextReceived.size > it || (page.isComplete && nextReceived.size != it) } == true || countChanged || page.nextCursor?.isBlank() == true || (page.isComplete && page.nextCursor != null)) {
                    mutableState.value = before.copy(loading = false, error = AccountPageError.INVALID_PAGE)
                    return null
                }
                received = nextReceived
                request.second?.let(consumed::add)
                val repeated = page.nextCursor != null && page.nextCursor in consumed
                val visible = if (page.isComplete) received.values.toList() else LinkedHashMap(cached).apply { putAll(received) }.values.toList()
                mutableState.value = AccountPagingState(
                    accounts = visible,
                    nextCursor = if (repeated) null else page.nextCursor,
                    isComplete = page.isComplete && !repeated,
                    originalCount = count,
                    started = true,
                    error = if (repeated) AccountPageError.REPEATED_CURSOR else null,
                )
            }
            return page
        } catch (e: CancellationException) {
            withContext(NonCancellable) { mutex.withLock { if (generation == request.first) mutableState.value = mutableState.value.copy(loading = false) } }
            throw e
        } catch (_: Exception) {
            mutex.withLock { if (generation == request.first) mutableState.value = mutableState.value.copy(loading = false, error = AccountPageError.REQUEST_FAILED) }
            return null
        }
    }
}
