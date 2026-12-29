package com.pelico.screenofftimer.core

import android.content.Context
import android.view.View

/**
 * 功能插件：一个插件对应标签栏里的一页，自行负责构建视图与生命周期。
 * 后续新功能（短信转发、防丢、未接转发）只需实现本接口并注册。
 */
interface Plugin {
    val id: String
    val title: String

    /** 底部标签用的短名，默认与 title 一致。 */
    val tabTitle: String get() = title

    /** 底部标签的符号图标（纯字符，零资源），默认空。 */
    val tabIcon: String get() = ""

    /** 构建该插件的页面视图，context 为 Activity。 */
    fun createView(context: Context): View

    fun onResume() {}
    fun onPause() {}

    /** 宿主 Activity 的运行时权限结果转发；默认忽略。 */
    fun onPermissionsResult(requestCode: Int, grantResults: IntArray) {}
}
