package com.shettydev.cardfolio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.CreationExtras
import kotlin.reflect.KClass

expect class SavedStateHandle(initialState: Map<String, Any?>) {
    operator fun <T> get(key: String): T?
    operator fun <T> set(key: String, value: T?)
    fun <T> remove(key: String): T?
}

@Composable
internal inline fun <reified T : ViewModel> rememberCardfolioViewModel(
    key: String? = null,
    crossinline create: (AppScope, SavedStateHandle) -> T,
): T {
    val appScope = LocalAppScope.current
    val savedState = rememberPlatformSavedStateHandle()
    return viewModel(key = key, factory = CardfolioViewModelFactory { create(appScope, savedState) })
}

internal class CardfolioViewModelFactory<T : ViewModel>(
    private val create: () -> T,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T = create() as T
}
