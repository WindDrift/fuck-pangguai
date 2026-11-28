package io.github.winddrift.fuckpangguai.nfc

enum class NfcTakeoverMode(
    val stored: String,
    val label: String,
    val description: String,
) {
    Notify(
        stored = "notify",
        label = "仅通知",
        description = "碰一下只弹通知/超级岛，点按通知再进入 App 确认取水",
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
