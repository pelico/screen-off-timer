package com.pelico.screenofftimer.plugin

import android.content.Context
import android.view.View
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui

/** 预留功能页占位：后续短信转发/定位上报/未接转发在此替换为真实实现。 */
class PlaceholderPlugin(
    override val id: String,
    override val title: String,
    private val description: String
) : Plugin {
    override fun createView(context: Context): View {
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, title))
        box.addView(Ui.subtitle(context, "规划中的功能"))
        val card = Ui.card(context)
        card.addView(Ui.body(context, description))
        card.addView(Ui.body(context, "\n该模块尚未启用。框架已就绪，接入时只需实现 Plugin 接口并注册，无需改动主界面结构。"))
        box.addView(card)
        return scroll
    }
}