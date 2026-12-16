package com.onebar.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

class BarState {
    var time = ""
    var pct = 100
    var charging = false
    var full = false
    var powerSave = false
    var wifi = -1      // -1 tidak terhubung, 0..3 kekuatan
    var cell = -1      // -1 tidak ada, 0..4 kekuatan
    var bt = false
    var loc = false
    var dnd = false
    var ringer = 0     // 0 normal, 1 getar, 2 senyap
    var alarm = false
    var vpn = false
    var air = false
}

/**
 * Satu View = satu paket: latar belakang + jam + semua ikon.
 * Window-nya yang digeser/diubah ukurannya, jadi semua isi ikut bergerak bareng latarnya.
 */
class BarView(ctx: Context, private val prefs: Prefs, private val st: BarState) : View(ctx) {

    companion object {
        const val CELL = 0
        const val AIR = 1
        const val WIFI = 2
        const val VPN = 3
        const val LOC = 4
        const val BT = 5
        const val RINGER = 6
        const val ALARM = 7
        const val DND = 8
        private const val N = 9
        private val KEYS = arrayOf(
            Keys.I_CELL, Keys.I_AIR, Keys.I_WIFI, Keys.I_VPN, Keys.I_LOC,
            Keys.I_BT, Keys.I_SILENT, Keys.I_ALARM, Keys.I_DND
        )
        private val GREEN = Color.rgb(0x34, 0xC7, 0x59)
        private val RED = Color.rgb(0xFF, 0x3B, 0x30)
        private val YELLOW = Color.rgb(0xFF, 0xCC, 0x00)
    }

    private val d = resources.displayMetrics.density

    // konfigurasi
    private var theme = 0
    private var lbg = Color.WHITE
    private var lfg = Color.BLACK
    private var dbg = Color.BLACK
    private var dfg = Color.WHITE
    private var alphaPct = 100
    private var radius = 0f
    private var padPx = 0f
    private var scale = 1f
    private var showPct = true
    private var chgAnim = true
    private val enabledIcon = BooleanArray(N)

    // state animasi
    private val target = FloatArray(N)
    private val cur = FloatArray(N)
    private var bgCur = 0
    private var fgCur = 0
    private var fillCur = 0
    private var colorInit = false
    private var pctCur = 100f
    private var inited = false
    private var last = 0L
    private var paused = false
    private var popStart = 0L
    private var wasCharging = false

    // objek yang dipakai ulang (tanpa alokasi di onDraw)
    private val bgP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.RIGHT
    }
    private val outP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val inner = RectF()
    private val tipR = RectF()
    private val tmpR = RectF()
    private val clip = Path()
    private val bolt = Path()
    private val tmpPath = Path()
    private val mat = Matrix()
    private val shim = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP
    )

    fun reload() {
        theme = prefs.int(Keys.THEME)
        lbg = parseHex(prefs.str(Keys.LBG), Color.WHITE)
        lfg = parseHex(prefs.str(Keys.LFG), Color.BLACK)
        dbg = parseHex(prefs.str(Keys.DBG), Color.BLACK)
        dfg = parseHex(prefs.str(Keys.DFG), Color.WHITE)
        alphaPct = prefs.int(Keys.ALPHA)
        radius = prefs.int(Keys.R) * d
        padPx = prefs.int(Keys.PAD) * d
        scale = prefs.int(Keys.SCALE) / 100f
        showPct = prefs.bool(Keys.PCT)
        chgAnim = prefs.bool(Keys.CHG)
        for (i in 0 until N) enabledIcon[i] = prefs.bool(KEYS[i])
        onStateChanged()
    }

    fun setPaused(p: Boolean) {
        paused = p
        if (!p) {
            last = 0L
            invalidate()
        }
    }

    fun setHidden(h: Boolean) {
        animate().alpha(if (h) 0f else 1f).setDuration(180).start()
    }

    fun onStateChanged() {
        target[CELL] = if (enabledIcon[CELL] && !st.air && st.cell >= 0) 1f else 0f
        target[AIR] = if (enabledIcon[AIR] && st.air) 1f else 0f
        target[WIFI] = if (enabledIcon[WIFI] && st.wifi >= 0) 1f else 0f
        target[VPN] = if (enabledIcon[VPN] && st.vpn) 1f else 0f
        target[LOC] = if (enabledIcon[LOC] && st.loc) 1f else 0f
        target[BT] = if (enabledIcon[BT] && st.bt) 1f else 0f
        target[RINGER] = if (enabledIcon[RINGER] && st.ringer != 0) 1f else 0f
        target[ALARM] = if (enabledIcon[ALARM] && st.alarm) 1f else 0f
        target[DND] = if (enabledIcon[DND] && st.dnd) 1f else 0f
        if (!inited) {
            for (i in 0 until N) cur[i] = target[i]
            pctCur = st.pct.toFloat()
            inited = true
        }
        if (st.charging && !wasCharging) popStart = SystemClock.uptimeMillis()
        wasCharging = st.charging
        invalidate()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        invalidate()
    }

    private fun withA(col: Int, a: Float): Int =
        Color.argb(
            (Color.alpha(col) * a).roundToInt().coerceIn(0, 255),
            Color.red(col), Color.green(col), Color.blue(col)
        )

    private fun lerpC(a: Int, b: Int, k: Float): Int {
        if (a == b) return a
        val m = max(
            max(abs(Color.alpha(a) - Color.alpha(b)), abs(Color.red(a) - Color.red(b))),
            max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
        )
        if (m <= 3) return b
        fun ch(x: Int, y: Int) = (x + (y - x) * k).roundToInt().coerceIn(0, 255)
        return Color.argb(
            ch(Color.alpha(a), Color.alpha(b)), ch(Color.red(a), Color.red(b)),
            ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b))
        )
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.016f else (now - last).coerceIn(1L, 64L) / 1000f
        last = now
        var busy = false

        val dark = when (theme) {
            1 -> false
            2 -> true
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val tbg = if (dark) dbg else lbg
        val tfg = if (dark) dfg else lfg
        if (!colorInit) {
            bgCur = tbg; fgCur = tfg; fillCur = tfg; colorInit = true
        }
        val kc = 1f - exp(-dt * 9f)
        bgCur = lerpC(bgCur, tbg, kc)
        fgCur = lerpC(fgCur, tfg, kc)
        if (bgCur != tbg || fgCur != tfg) busy = true

        val charging = st.charging
        val fillT = when {
            charging || st.full -> GREEN
            st.pct <= 15 -> RED
            st.powerSave -> YELLOW
            else -> fgCur
        }
        fillCur = lerpC(fillCur, fillT, kc)
        if (fillCur != fillT) busy = true

        pctCur += (st.pct - pctCur) * (1f - exp(-dt * 6f))
        if (abs(st.pct - pctCur) < 0.2f) pctCur = st.pct.toFloat() else busy = true

        val k2 = 1f - exp(-dt * 12f)
        for (i in 0 until N) {
            cur[i] += (target[i] - cur[i]) * k2
            if (abs(target[i] - cur[i]) < 0.01f) cur[i] = target[i] else busy = true
        }

        val w = width.toFloat()
        val h = height.toFloat()

        // ---- latar belakang ----
        bgP.color = withA(bgCur, alphaPct / 100f)
        c.drawRoundRect(0f, 0f, w, h, radius, radius, bgP)

        val u = d * scale
        val cy = h / 2f

        // ---- jam (kiri) ----
        tp.textSize = 14.5f * u
        tp.color = fgCur
        c.drawText(st.time, padPx, cy - (tp.ascent() + tp.descent()) / 2f, tp)

        // ---- baterai (kanan) ----
        var x = w - padPx
        val bw = 22f * u
        val bh = 11f * u
        val tipW = 1.6f * u
        val br = x - tipW - 0.8f * u
        val bl = br - bw
        val cxB = (bl + br) / 2f

        val popT = if (popStart == 0L || !chgAnim) 1f else ((now - popStart) / 900f).coerceIn(0f, 1f)
        val ps = 1f + 0.22f * sin(PI.toFloat() * popT)

        c.save()
        c.scale(ps, ps, cxB, cy)

        rect.set(bl, cy - bh / 2f, br, cy + bh / 2f)
        val rr = 3.4f * u

        if (charging && chgAnim) {
            val g = 0.20f + 0.16f * sin((now % 1800L) / 1800f * 2f * PI.toFloat())
            glowP.strokeWidth = 2.2f * u
            glowP.color = withA(GREEN, g)
            tmpR.set(rect); tmpR.inset(-1.6f * u, -1.6f * u)
            c.drawRoundRect(tmpR, rr + 1.4f * u, rr + 1.4f * u, glowP)
        }
        if (popT < 1f && chgAnim) {
            glowP.strokeWidth = 1.4f * u
            glowP.color = withA(GREEN, (1f - popT) * 0.7f)
            tmpR.set(rect); tmpR.inset(-popT * 6f * u, -popT * 6f * u)
            c.drawRoundRect(tmpR, rr + popT * 6f * u, rr + popT * 6f * u, glowP)
        }

        outP.strokeWidth = 1.1f * u
        outP.color = withA(fgCur, 0.55f)
        c.drawRoundRect(rect, rr, rr, outP)
        fillP.color = withA(fgCur, 0.55f)
        tipR.set(br + 0.8f * u, cy - 2.2f * u, br + 0.8f * u + tipW, cy + 2.2f * u)
        c.drawRoundRect(tipR, 0.8f * u, 0.8f * u, fillP)

        val ins = 2f * u
        inner.set(bl + ins, rect.top + ins, br - ins, rect.bottom - ins)
        val ri = max(rr - ins, 1f * u)
        clip.reset()
        clip.addRoundRect(inner, ri, ri, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        val fr = inner.left + inner.width() * (pctCur.coerceIn(2f, 100f) / 100f)
        fillP.color = fillCur
        c.drawRect(inner.left, inner.top, fr, inner.bottom, fillP)
        if (charging && chgAnim) {
            val ph = (now % 1600L) / 1600f
            val band = inner.width() * 0.6f
            val bx = inner.left - band + (inner.width() + band) * ph
            mat.setScale(band, 1f)
            mat.postTranslate(bx, 0f)
            shim.setLocalMatrix(mat)
            shimP.shader = shim
            c.save()
            c.clipRect(inner.left, inner.top, fr, inner.bottom)
            c.drawRect(inner.left, inner.top, inner.right, inner.bottom, shimP)
            c.restore()
        }
        c.restore()

        if (charging) {
            val pulse = if (chgAnim) 0.72f + 0.28f * sin((now % 1200L) / 1200f * 2f * PI.toFloat()) else 1f
            val s = bh * 0.92f
            bolt.reset()
            bolt.moveTo(cxB + 0.12f * s, cy - 0.5f * s)
            bolt.lineTo(cxB - 0.22f * s, cy + 0.06f * s)
            bolt.lineTo(cxB - 0.02f * s, cy + 0.06f * s)
            bolt.lineTo(cxB - 0.12f * s, cy + 0.5f * s)
            bolt.lineTo(cxB + 0.22f * s, cy - 0.08f * s)
            bolt.lineTo(cxB + 0.02f * s, cy - 0.08f * s)
            bolt.close()
            val bc = if (pctCur >= 55f) Color.rgb(Color.red(bgCur), Color.green(bgCur), Color.blue(bgCur)) else fgCur
            fillP.color = withA(bc, pulse)
            c.drawPath(bolt, fillP)
        }
        c.restore()

        // persen baterai
        var left = bl - 8f * u
        if (showPct) {
            pt.textSize = 12.5f * u
            pt.color = fgCur
            val txt = st.pct.toString()
            c.drawText(txt, bl - 4f * u, cy - (pt.ascent() + pt.descent()) / 2f, pt)
            left = bl - 4f * u - pt.measureText(txt) - 8f * u
        }
        x = left

        // ---- ikon status (animasi muncul/hilang, geser halus) ----
        val isz = 14f * u
        val gap = 6f * u
        for (idx in intArrayOf(CELL, AIR, WIFI, VPN, LOC, BT, RINGER, ALARM, DND)) {
            val a = cur[idx]
            if (a < 0.01f) continue
            val slot = isz * a
            val icx = x - slot / 2f
            c.save()
            c.translate(icx, cy)
            val sc = isz * (0.6f + 0.4f * a)
            c.scale(sc, sc)
            drawIcon(c, idx, a)
            c.restore()
            x -= slot + gap * a
        }

        if (!paused && (busy || (charging && chgAnim) || popT < 1f)) postInvalidateOnAnimation()
    }

    /** Gambar ikon di kotak -0.5..0.5 (kanvas sudah di-scale). */
    private fun drawIcon(c: Canvas, id: Int, a: Float) {
        val col = withA(fgCur, a)
        val dim = withA(fgCur, a * 0.32f)
        fp.color = col
        sp.color = col
        when (id) {
            WIFI -> {
                sp.strokeWidth = 0.12f
                for (i in 0..2) {
                    val r = 0.30f + i * 0.26f
                    sp.color = if (i < st.wifi) col else dim
                    tmpR.set(-r, 0.38f - r, r, 0.38f + r)
                    c.drawArc(tmpR, 225f, 90f, false, sp)
                }
                c.drawCircle(0f, 0.38f, 0.085f, fp)
            }
            CELL -> {
                val bwid = 0.15f
                for (i in 0..3) {
                    val hh = 0.25f + i * 0.2f
                    val bx = -0.405f + i * (bwid + 0.07f)
                    fp.color = if (i < st.cell) col else dim
                    tmpR.set(bx, 0.42f - hh, bx + bwid, 0.42f)
                    c.drawRoundRect(tmpR, 0.04f, 0.04f, fp)
                }
            }
            AIR -> {
                tmpPath.reset()
                tmpPath.moveTo(0f, -0.5f)
                tmpPath.lineTo(0.07f, -0.2f)
                tmpPath.lineTo(0.5f, 0.1f)
                tmpPath.lineTo(0.5f, 0.22f)
                tmpPath.lineTo(0.07f, 0.1f)
                tmpPath.lineTo(0.05f, 0.32f)
                tmpPath.lineTo(0.2f, 0.42f)
                tmpPath.lineTo(0.2f, 0.5f)
                tmpPath.lineTo(0f, 0.45f)
                tmpPath.lineTo(-0.2f, 0.5f)
                tmpPath.lineTo(-0.2f, 0.42f)
                tmpPath.lineTo(-0.05f, 0.32f)
                tmpPath.lineTo(-0.07f, 0.1f)
                tmpPath.lineTo(-0.5f, 0.22f)
                tmpPath.lineTo(-0.5f, 0.1f)
                tmpPath.lineTo(-0.07f, -0.2f)
                tmpPath.close()
                c.drawPath(tmpPath, fp)
            }
            BT -> {
                sp.strokeWidth = 0.1f
                tmpPath.reset()
                tmpPath.moveTo(-0.25f, -0.22f)
                tmpPath.lineTo(0.25f, 0.22f)
                tmpPath.lineTo(0f, 0.5f)
                tmpPath.lineTo(0f, -0.5f)
                tmpPath.lineTo(0.25f, -0.22f)
                tmpPath.lineTo(-0.25f, 0.22f)
                c.drawPath(tmpPath, sp)
            }
            LOC -> {
                c.drawCircle(0f, -0.12f, 0.28f, fp)
                tmpPath.reset()
                tmpPath.moveTo(-0.24f, 0.02f)
                tmpPath.lineTo(0.24f, 0.02f)
                tmpPath.lineTo(0f, 0.5f)
                tmpPath.close()
                c.drawPath(tmpPath, fp)
                fp.color = Color.rgb(Color.red(bgCur), Color.green(bgCur), Color.blue(bgCur))
                c.drawCircle(0f, -0.12f, 0.1f, fp)
            }
            DND -> {
                sp.strokeWidth = 0.09f
                c.drawCircle(0f, 0f, 0.38f, sp)
                tmpR.set(-0.2f, -0.05f, 0.2f, 0.05f)
                c.drawRoundRect(tmpR, 0.05f, 0.05f, fp)
            }
            ALARM -> {
                sp.strokeWidth = 0.1f
                c.drawCircle(0f, 0.06f, 0.3f, sp)
                c.drawLine(0f, 0.06f, 0f, -0.14f, sp)
                c.drawLine(0f, 0.06f, 0.12f, 0.13f, sp)
                c.drawLine(-0.42f, -0.2f, -0.28f, -0.38f, sp)
                c.drawLine(0.42f, -0.2f, 0.28f, -0.38f, sp)
            }
            VPN -> {
                tmpR.set(-0.3f, 0f, 0.3f, 0.42f)
                c.drawRoundRect(tmpR, 0.07f, 0.07f, fp)
                sp.strokeWidth = 0.1f
                tmpR.set(-0.2f, -0.42f, 0.2f, 0.06f)
                c.drawArc(tmpR, 180f, 180f, false, sp)
                c.drawLine(-0.2f, -0.18f, -0.2f, 0f, sp)
                c.drawLine(0.2f, -0.18f, 0.2f, 0f, sp)
            }
            RINGER -> {
                if (st.ringer == 2) {
                    tmpPath.reset()
                    tmpPath.moveTo(-0.4f, -0.12f)
                    tmpPath.lineTo(-0.2f, -0.12f)
                    tmpPath.lineTo(0f, -0.32f)
                    tmpPath.lineTo(0f, 0.32f)
                    tmpPath.lineTo(-0.2f, 0.12f)
                    tmpPath.lineTo(-0.4f, 0.12f)
                    tmpPath.close()
                    c.drawPath(tmpPath, fp)
                    sp.strokeWidth = 0.1f
                    c.drawLine(0.12f, -0.14f, 0.4f, 0.14f, sp)
                    c.drawLine(0.4f, -0.14f, 0.12f, 0.14f, sp)
                } else {
                    sp.strokeWidth = 0.09f
                    tmpR.set(-0.14f, -0.34f, 0.14f, 0.34f)
                    c.drawRoundRect(tmpR, 0.06f, 0.06f, sp)
                    c.drawLine(-0.28f, -0.14f, -0.28f, 0.14f, sp)
                    c.drawLine(0.28f, -0.14f, 0.28f, 0.14f, sp)
                    c.drawLine(-0.42f, -0.07f, -0.42f, 0.07f, sp)
                    c.drawLine(0.42f, -0.07f, 0.42f, 0.07f, sp)
                }
            }
        }
    }
}
