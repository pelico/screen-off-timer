package com.pelico.screenofftimer.plugin

import android.content.Context
import android.view.View
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui

/** 预留功能页：只留一句说明，不铺架构讲义。 */
class PlaceholderPlugin(
    override val id: String,
    override val title: String,
    override val tabTitle: String,
    private val summary: String
) : Plugin {
    override fun createView(context: Context): View {
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, title))
        box.addView(Ui.hint(context, "尚未启用"))
        val card = Ui.card(context)
        card.addView(Ui.body(context, summary))
        box.addView(card)
        return scroll
    }
}
