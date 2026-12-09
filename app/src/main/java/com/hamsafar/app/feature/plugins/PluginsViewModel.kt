package com.hamsafar.app.feature.plugins

import androidx.lifecycle.ViewModel

class PluginsViewModel(repository: PluginsCatalogRepository) : ViewModel() {
    val items: List<PluginCatalogItem> = repository.getCatalog()
}
