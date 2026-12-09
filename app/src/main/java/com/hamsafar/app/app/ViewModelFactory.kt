package com.hamsafar.app.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class ViewModelFactory<VM : ViewModel>(
    private val creator: () -> VM
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val viewModel = creator()
        require(modelClass.isInstance(viewModel)) {
            "Factory created ${viewModel::class.java.name} for ${modelClass.name}"
        }
        @Suppress("UNCHECKED_CAST")
        return viewModel as T
    }
}
