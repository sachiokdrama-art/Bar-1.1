package com.onebar.app

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BarService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private lateinit var cm: ConnectivityManager
    private val st = BarState()
    private var bar: BarView? = null
    private var probe: View? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var telCb: Any? = null
    private var cellLevel = 4
    private var hasSim = false
    private var ready = false

    private val prefL = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null) onPref(key)
    }

    private val rcv = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> readBattery(i)
                Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> updateTime()
                "android.net.wifi.RSSI_CHANGED" -> refreshNet()
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                    st.bt = s == BluetoothAdapter.STATE_ON || s == BluetoothAdapter.STATE_TURNING_ON
                }
                Intent.ACTION_SCREEN_OFF -> {
                    bar?.setPaused(true); return
                }
                Intent.ACTION_SCREEN_ON -> {
                    refreshAll(); bar?.setPaused(false); return
                }
                else -> readMisc()
            }
            push()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (ready) return
        ready = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        cm = getSystemService(ConnectivityManager::class.java)
        prefs = Prefs(this)

        applyGuard()
        registerSystemListeners()
        refreshAll()
        prefs.sp.registerOnSharedPreferenceChangeListener(prefL)
        attach()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* tidak dipakai */ }
    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bar?.let {
            try { wm.updateViewLayout(it, params()) } catch (e: Exception) { }
            it.invalidate()
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- overlay

    private fun screenWidth(): Int =
        if (Build.VERSION.SDK_INT >= 30) {
            wm.maximumWindowMetrics.bounds.width()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels
        }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else (24 * resources.displayMetrics.density).toInt()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun params(): WindowManager.LayoutParams {
        val w = if (prefs.int(Keys.W) == 0) screenWidth() else dp(prefs.int(Keys.W))
        val h = if (prefs.int(Keys.H) == 0) statusBarHeight() else dp(prefs.int(Keys.H))
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.x = dp(prefs.int(Keys.X))
        lp.y = dp(prefs.int(Keys.Y))
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        lp.title = "OneBar"
        return lp
    }

    private fun attach() {
        if (!prefs.bool(Keys.ENABLED)) {
            detach(); return
        }
        val b = bar
        if (b == null) {
            val v = BarView(this, prefs, st)
            v.reload()
            try {
                wm.addView(v, params())
                bar = v
            } catch (e: Exception) { }
        } else {
            b.reload()
            try { wm.updateViewLayout(b, params()) } catch (e: Exception) { }
        }
        applyProbe()
    }

    private fun detach() {
        bar?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bar = null
        applyProbe()
    }

    /** Eksperimental: jendela "pengintai" yang tahu kapan status bar asli disembunyikan (fullscreen). */
    private fun applyProbe() {
        val want = prefs.bool(Keys.FS) && prefs.bool(Keys.ENABLED)
        if (!want) {
            probe?.let { try { wm.removeView(it) } catch (e: Exception) { } }
            probe = null
            bar?.setHidden(false)
            return
        }
        if (probe != null) return
        val v = object : View(this) {
            override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
                val hidden = if (Build.VERSION.SDK_INT >= 30) {
                    !insets.isVisible(WindowInsets.Type.statusBars())
                } else {
                    @Suppress("DEPRECATION") insets.systemWindowInsetTop == 0
                }
                bar?.setHidden(hidden)
                return super.onApplyWindowInsets(insets)
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.title = "OneBarProbe"
        try {
            wm.addView(v, lp)
            probe = v
        } catch (e: Exception) { }
    }

    private fun onPref(k: String) {
        when (k) {
            Keys.ENABLED -> attach()
            Keys.GUARD -> applyGuard()
            Keys.FS -> applyProbe()
            else -> bar?.let {
                it.reload()
                try { wm.updateViewLayout(it, params()) } catch (e: Exception) { }
            }
        }
    }

    // ------------------------------------------------------ notifikasi penjaga

    private fun applyGuard() {
        if (!prefs.bool(Keys.GUARD)) {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            return
        }
        Guard.ensureChannel(this)
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, Guard.CH)
            .setSmallIcon(R.drawable.ic_guard)
            .setContentTitle("OneBar aktif")
            .setContentText("Menjaga bar status tetap hidup")
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentIntent(pi)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Guard.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(Guard.ID, n)
            }
        } catch (e: Exception) { }
    }

    // ------------------------------------------------------- state sistem

    private fun push() {
        bar?.onStateChanged()
    }

    private fun registerSystemListeners() {
        val f = IntentFilter()
        listOf(
            Intent.ACTION_BATTERY_CHANGED, Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF,
            Intent.ACTION_AIRPLANE_MODE_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION,
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED, LocationManager.MODE_CHANGED_ACTION,
            BluetoothAdapter.ACTION_STATE_CHANGED, AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, "android.net.wifi.RSSI_CHANGED",
            "android.intent.action.SIM_STATE_CHANGED"
        ).forEach { f.addAction(it) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rcv, f, Context.RECEIVER_EXPORTED)
        else registerReceiver(rcv, f)

        try {
            val req = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                private fun upd() = handler.post { refreshNet(); push() }
                override fun onAvailable(network: Network) = upd().let { }
                override fun onLost(network: Network) = upd().let { }
                override fun onCapabilitiesChanged(network: Network, nc: NetworkCapabilities) = upd().let { }
            }
            cm.registerNetworkCallback(req, cb)
            netCb = cb
        } catch (e: Exception) { }

        registerSignal()
    }

    @Suppress("DEPRECATION")
    private fun registerSignal() {
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                    val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                            cellLevel = signalStrength.level
                            readMisc(); push()
                        }
                    }
                    tm.registerTelephonyCallback(mainExecutor, cb)
                    telCb = cb
                }
            } else {
                val l = object : PhoneStateListener() {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        cellLevel = signalStrength.level
                        readMisc(); push()
                    }
                }
                tm.listen(l, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
                telCb = l
            }
        } catch (e: Exception) { }
    }

    private fun refreshAll() {
        updateTime()
        readMisc()
        refreshNet()
        try {
            st.bt = BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        } catch (e: Exception) { }
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { readBattery(it) }
        push()
    }

    private fun updateTime() {
        val f = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm"
        st.time = SimpleDateFormat(f, Locale.getDefault()).format(Date())
    }

    private fun readBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        st.pct = (level * 100 / scale).coerceIn(0, 100)
        st.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
        st.full = status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0
    }

    @Suppress("DEPRECATION")
    private fun readMisc() {
        try {
            st.air = Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            val am = getSystemService(AudioManager::class.java)
            st.ringer = when (am.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> 2
                AudioManager.RINGER_MODE_VIBRATE -> 1
                else -> 0
            }
            val f = getSystemService(NotificationManager::class.java).currentInterruptionFilter
            st.dnd = f > NotificationManager.INTERRUPTION_FILTER_ALL
            st.loc = if (Build.VERSION.SDK_INT >= 28) {
                getSystemService(LocationManager::class.java).isLocationEnabled
            } else {
                Settings.Secure.getInt(contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0
            }
            st.alarm = getSystemService(AlarmManager::class.java).nextAlarmClock != null
            st.powerSave = getSystemService(PowerManager::class.java).isPowerSaveMode
            val tm = getSystemService(TelephonyManager::class.java)
            hasSim = tm?.simState == TelephonyManager.SIM_STATE_READY
            st.cell = if (st.air || !hasSim) -1 else cellLevel
        } catch (e: Exception) { }
    }

    @Suppress("DEPRECATION")
    private fun refreshNet() {
        var wifi = false
        var vpn = false
        try {
            for (n in cm.allNetworks) {
                val c = cm.getNetworkCapabilities(n) ?: continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) vpn = true
                else if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                ) wifi = true
            }
        } catch (e: Exception) { }
        st.vpn = vpn
        st.wifi = if (wifi) wifiLevel() else -1
    }

    @Suppress("DEPRECATION")
    private fun wifiLevel(): Int = try {
        val w = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val r = w.connectionInfo?.rssi ?: -100
        when {
            r > -55 -> 3
            r > -67 -> 2
            r > -80 -> 1
            else -> 0
        }
    } catch (e: Exception) {
        2
    }

    // --------------------------------------------------------------- bersih-bersih

    @Suppress("DEPRECATION")
    private fun cleanup() {
        if (!ready) return
        ready = false
        try { prefs.sp.unregisterOnSharedPreferenceChangeListener(prefL) } catch (e: Exception) { }
        try { unregisterReceiver(rcv) } catch (e: Exception) { }
        try { netCb?.let { cm.unregisterNetworkCallback(it) } } catch (e: Exception) { }
        netCb = null
        try {
            val tm = getSystemService(TelephonyManager::class.java)
            val cb = telCb
            if (cb is PhoneStateListener) tm.listen(cb, PhoneStateListener.LISTEN_NONE)
            else if (Build.VERSION.SDK_INT >= 31 && cb is TelephonyCallback) tm.unregisterTelephonyCallback(cb)
        } catch (e: Exception) { }
        telCb = null
        probe?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        probe = null
        bar?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bar = null
        try { stopForeground(Service.STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
    }
}
