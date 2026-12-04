package io.github.winddrift.fuckpangguai.ui.theme

import android.os.Build
import java.util.Locale

enum class UiStyle { Default, HyperOS3, HyperOS4 }

fun UiStyle.resolve(isHyperOs4: Boolean = isHyperOs4Device): UiStyle = when (this) {
    UiStyle.Default -> if (isHyperOs4) UiStyle.HyperOS4 else UiStyle.HyperOS3
    UiStyle.HyperOS3 -> UiStyle.HyperOS3
    UiStyle.HyperOS4 -> UiStyle.HyperOS4
}

// HyperOS 的 ro.mi.os.version.name 为 OS1.0~OS4.0；MIUI 及以下没有该属性，非小米设备一律按 HyperOS 3。
private val isHyperOs4Device: Boolean by lazy {
    val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
    val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
    val isXiaomi = manufacturer == "xiaomi" || brand == "xiaomi" || brand == "redmi" || brand == "poco"
    isXiaomi && systemProperty("ro.mi.os.version.name").orEmpty().startsWith("OS4")
}

private fun systemProperty(key: String): String? = runCatching {
    val clazz = Class.forName("android.os.SystemProperties")
    clazz.getMethod("get", String::class.java).invoke(null, key) as? String
}.getOrNull()