package com.onebar.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

object Keys {
    const val ENABLED = "enabled"
    const val THEME = "theme"          // 0 otomatis, 1 terang, 2 gelap
    const val LBG = "l_bg"
    const val LFG = "l_fg"
    const val DBG = "d_bg"
    const val DFG = "d_fg"
    const val ALPHA = "alpha"          // opasitas latar 0..100
    const val X = "x"                  // geser horizontal dari tengah (dp)
    const val Y = "y"                  // geser vertikal dari atas (dp)
    const val W = "w"                  // lebar dp, 0 = selebar layar
    const val H = "h"                  // tinggi dp, 0 = setinggi status bar asli
    const val R = "r"                  // radius sudut dp
    const val PAD = "pad"              // padding samping dp
    const val SCALE = "scale"          // skala isi 70..140 %
    const val GUARD = "guard"
    const val CHG = "chg"
    const val FS = "fs"
    const val PCT = "pct"
    const val I_WIFI = "i_wifi"
    const val I_CELL = "i_cell"
    const val I_BT = "i_bt"
    const val I_LOC = "i_loc"
    const val I_DND = "i_dnd"
    const val I_SILENT = "i_silent"
    const val I_ALARM = "i_alarm"
    const val I_VPN = "i_vpn"
    const val I_AIR = "i_air"

    val ICONS = listOf(
        I_WIFI to "Wi-Fi", I_CELL to "Sinyal seluler", I_BT to "Bluetooth",
        I_LOC to "Lokasi", I_DND to "Jangan ganggu", I_SILENT to "Senyap / getar",
        I_ALARM to "Alarm", I_VPN to "VPN", I_AIR to "Mode pesawat"
    )

    val DEF: Map<String, Any> = mapOf(
        ENABLED to true, THEME to 0,
        LBG to "#FFFFFF", LFG to "#000000", DBG to "#000000", DFG to "#FFFFFF",
        ALPHA to 100, X to 0, Y to 0, W to 0, H to 0, R to 0, PAD to 16, SCALE to 100,
        GUARD to true, CHG to true, FS to false, PCT to true,
        I_WIFI to true, I_CELL to true, I_BT to true, I_LOC to true, I_DND to true,
        I_SILENT to true, I_ALARM to true, I_VPN to true, I_AIR to true
    )
}

class Prefs(ctx: Context) {
    val sp: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("onebar", Context.MODE_PRIVATE)

    fun bool(k: String): Boolean = sp.getBoolean(k, Keys.DEF[k] as? Boolean ?: false)
    fun int(k: String): Int = sp.getInt(k, Keys.DEF[k] as? Int ?: 0)
    fun str(k: String): String = sp.getString(k, Keys.DEF[k] as? String) ?: ""

    fun setBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    fun setInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun setStr(k: String, v: String) = sp.edit().putString(k, v).apply()

    fun reset() {
        val e = sp.edit()
        for ((k, v) in Keys.DEF) {
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is String -> e.putString(k, v)
            }
        }
        e.apply()
    }
}

/** Terima "#RRGGBB" atau "#AARRGGBB" (tanda # boleh dihilangkan). */
fun parseHex(s: String, def: Int): Int = try {
    val t = s.trim().let { if (it.startsWith("#")) it else "#$it" }
    if (t.length == 7 || t.length == 9) Color.parseColor(t) else def
} catch (e: Exception) {
    def
}

object Guard {
    const val CH = "guard"
    const val ID = 7

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) {
            val ch = NotificationChannel(CH, "Penjaga OneBar", NotificationManager.IMPORTANCE_MIN)
            ch.description = "Menjaga OneBar tetap hidup di latar belakang. Aman dimatikan dari sini kalau mau disembunyikan."
            ch.setShowBadge(false)
            ch.lockscreenVisibility = Notification.VISIBILITY_SECRET
            nm.createNotificationChannel(ch)
        }
    }
}
