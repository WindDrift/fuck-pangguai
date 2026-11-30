package io.github.winddrift.fuckpangguai.nfc

enum class NfcTakeoverMode(
    val stored: String,
    val label: String,
    val description: String,
) {
    Notify(
        stored = "notify",
        label = "仅通知",
        description = "碰一下先发待确认通知，点按后进入 App；超级岛样式由系统决定",
    ),
    Direct(
        stored = "direct",
        label = "直达设备页",
        description = "碰一下直接打开 App 设备页",
    ),
    Off(
        stored = "off",
        label = "关闭",
        description = "不接管，碰一下交给支付宝",
    ),
    ;

    companion object {
        fun fromStored(value: String?): NfcTakeoverMode =
            entries.firstOrNull { it.stored == value } ?: Notify
    }
}
