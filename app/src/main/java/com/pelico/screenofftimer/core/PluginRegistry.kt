package com.pelico.screenofftimer.core

/** 插件注册表：静态内置，后续新增功能只需在这里加一行。 */
object PluginRegistry {
    private val plugins = mutableListOf<Plugin>()

    fun register(plugin: Plugin) {
        if (plugins.none { it.id == plugin.id }) plugins.add(plugin)
    }

    fun all(): List<Plugin> = plugins.toList()

    fun get(id: String): Plugin? = plugins.firstOrNull { it.id == id }
}
