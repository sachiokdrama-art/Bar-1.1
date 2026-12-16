package com.onebar.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.max

class MainActivity : Activity() {

    private lateinit var p: Prefs
    private lateinit var root: LinearLayout
    private lateinit var status: TextView

    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        p = Prefs(this)
        Guard.ensureChannel(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 18.dp(), 18.dp(), 48.dp())
        }
        setContentView(ScrollView(this).apply { addView(root) })
        build()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun a11yOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val me = ComponentName(this, BarService::class.java)
        return s.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun refreshStatus() {
        status.text = if (a11yOn()) "Status: AKTIF. Bar kustom sedang tampil."
        else "Status: BELUM AKTIF. Nyalakan layanan OneBar di Aksesibilitas."
        status.setTextColor(if (a11yOn()) Color.rgb(0x2E, 0xA0, 0x43) else Color.rgb(0xD9, 0x30, 0x25))
    }

    // ------------------------------------------------------------ helper UI

    private fun title(t: String, size: Float = 20f) = TextView(this).apply {
        text = t
        textSize = size
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 22.dp(), 0, 6.dp())
        root.addView(this)
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        textSize = 13f
        alpha = 0.7f
        setPadding(0, 2.dp(), 0, 6.dp())
        root.addView(this)
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
        root.addView(this)
    }

    private fun toggle(label: String, key: String) = Switch(this).apply {
        text = label
        isChecked = p.bool(key)
        setPadding(0, 8.dp(), 0, 8.dp())
        setOnCheckedChangeListener { _, v -> p.setBool(key, v) }
        root.addView(this)
    }

    private fun seek(label: String, key: String, min: Int, max: Int, unit: String, zero: String? = null) {
        val tv = TextView(this).apply { setPadding(0, 10.dp(), 0, 0) }
        val sb = SeekBar(this)
        fun show(v: Int) {
            tv.text = "$label: " + if (v == 0 && zero != null) zero else "$v$unit"
        }
        sb.max = max - min
        sb.progress = (p.int(key) - min).coerceIn(0, max - min)
        show(p.int(key))
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, prog: Int, fromUser: Boolean) {
                val v = prog + min
                show(v)
                if (fromUser) p.setInt(key, v)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(tv)
        root.addView(sb)
    }

    private fun hex(label: String, key: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4.dp(), 0, 4.dp())
        }
        val tv = TextView(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sw = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(28.dp(), 28.dp()).apply { rightMargin = 10.dp() }
        }
        val et = EditText(this).apply {
            setText(p.str(key))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            minEms = 7
        }
        fun paint() {
            sw.setBackgroundColor(parseHex(et.text.toString(), Color.GRAY))
        }
        paint()
        et.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val t = s.toString().trim()
                val n = t.removePrefix("#").length
                if (n == 6 || n == 8) {
                    p.setStr(key, if (t.startsWith("#")) t else "#$t")
                }
                paint()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        row.addView(tv); row.addView(sw); row.addView(et)
        root.addView(row)
    }

    // ------------------------------------------------------------ layar

    private fun build() {
        val dm = resources.displayMetrics
        val sw = (max(dm.widthPixels, dm.heightPixels) / dm.density).toInt()

        title("OneBar", 30f)
        note("Bar status gaya One UI yang menutupi bar status asli.")
        status = TextView(this).apply { textSize = 15f; typeface = Typeface.DEFAULT_BOLD; root.addView(this) }
        button("Buka setelan Aksesibilitas") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        note("Android 13+: kalau OneBar abu-abu / tidak bisa dinyalakan (karena APK dari luar Play Store), " +
            "buka Info Aplikasi, tekan titik tiga di kanan atas, pilih \"Izinkan setelan terbatas\", lalu coba lagi.")
        button("Buka Info Aplikasi OneBar") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        toggle("Tampilkan bar kustom", Keys.ENABLED)

        title("Tema")
        val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        listOf("Otomatis (ikut mode gelap sistem)", "Terang", "Gelap").forEachIndexed { i, t ->
            rg.addView(RadioButton(this).apply { text = t; id = 100 + i })
        }
        rg.check(100 + p.int(Keys.THEME))
        rg.setOnCheckedChangeListener { _, id -> p.setInt(Keys.THEME, id - 100) }
        root.addView(rg)
        note("Warna hex, format #RRGGBB atau #AARRGGBB.")
        hex("Mode terang: latar", Keys.LBG)
        hex("Mode terang: isi (teks/ikon)", Keys.LFG)
        hex("Mode gelap: latar", Keys.DBG)
        hex("Mode gelap: isi (teks/ikon)", Keys.DFG)
        seek("Opasitas latar", Keys.ALPHA, 0, 100, "%")
        seek("Ukuran isi (jam & ikon)", Keys.SCALE, 70, 140, "%")

        title("Posisi dan ukuran")
        note("Latar belakang dan seluruh isinya satu paket. Geser latar, semua ikut. Ubah tinggi/lebar supaya pas menutupi bar asli.")
        seek("Geser horizontal (dari tengah)", Keys.X, -sw, sw, " dp")
        seek("Geser vertikal (dari atas)", Keys.Y, -40, 600, " dp")
        seek("Lebar", Keys.W, 0, sw, " dp", "otomatis (selebar layar)")
        seek("Tinggi", Keys.H, 0, 120, " dp", "otomatis (setinggi bar asli)")
        seek("Radius sudut", Keys.R, 0, 40, " dp")
        seek("Jarak isi dari tepi samping", Keys.PAD, 0, 80, " dp")

        title("Yang ditampilkan")
        for ((k, label) in Keys.ICONS) toggle(label, k)

        title("Baterai")
        toggle("Tampilkan persen baterai", Keys.PCT)
        toggle("Animasi saat mengisi daya", Keys.CHG)

        title("Optimasi dan penjaga")
        toggle("Notifikasi penjaga (supaya tidak dimatikan sistem)", Keys.GUARD)
        note("Notifikasinya diset prioritas minimum, tanpa suara, tanpa ikon di bar, dan tersembunyi di layar kunci. " +
            "Supaya hilang dari panel notifikasi, matikan kanalnya lewat tombol di bawah (layanan tetap jalan).")
        button("Sembunyikan notifikasi penjaga dari panel") {
            val i = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, Guard.CH)
            try { startActivity(i) } catch (e: Exception) { }
        }
        button("Izinkan tanpa batasan baterai") {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        note("Samsung: buka Setelan > Baterai > Batas penggunaan di latar belakang > Aplikasi yang tidak pernah tidur, lalu tambahkan OneBar.")
        button("Izinkan baca kekuatan sinyal seluler") {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 2)
        }
        note("Android 12+ butuh izin ini untuk menampilkan level bar sinyal yang akurat. Setelah diizinkan, matikan lalu nyalakan lagi OneBar di Aksesibilitas.")

        title("Eksperimental")
        toggle("Sembunyikan saat aplikasi fullscreen", Keys.FS)
        note("Deteksi fullscreen bergantung perangkat, bisa tidak akurat di beberapa HP.")

        button("Kembalikan ke pengaturan awal") {
            p.reset()
            recreate()
        }
    }
}
