package com.pelico.screenofftimer

import android.app.admin.DeviceAdminReceiver

/**
 * 设备管理器接收器。
 * 在 res/xml/device_admin.xml 中声明 force-lock 策略，
 * 激活后即可通过 DevicePolicyManager.lockNow() 熄屏。
 */
class ScreenOffAdmin : DeviceAdminReceiver()
