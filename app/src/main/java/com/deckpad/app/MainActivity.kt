package com.deckpad.app

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

private val BG = Color.parseColor("#15171C")
private val KEY = Color.parseColor("#262A33")
private val EDGE = Color.parseColor("#3B404C")
private val TXT = Color.parseColor("#EBE8E2")
private val DIM = Color.parseColor("#8D93A1")
private val OK = Color.parseColor("#5EE0C1")
private val BAD = Color.parseColor("#FF6B6B")

class MainActivity : Activity() {
    private data class Btn(val label: String, val icon: String, val color: String, val image: String)
    private data class Page(val name: String, val icon: String, val image: String, val buttons: List<Btn>)

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private var base = ""
    private var token = ""
    private var pages: List<Page> = emptyList()
    private var cur = 0
    private var lastRaw: String? = null
    private val bitmaps = ConcurrentHashMap<String, Bitmap>()
    private val failed: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>())
    private var inDeck = false
    private var polling = false
    @Volatile private var busy = false
    private var gridHolder: LinearLayout? = null
    private var statusText: TextView? = null
    private var dot: TextView? = null
    private var sizeBar: SeekBar? = null
    private var tabRow: LinearLayout? = null
    private var tabsView: HorizontalScrollView? = null

    private val rebuildRun = Runnable { rebuild() }
    private val pollRun: Runnable = object : Runnable {
        override fun run() {
            if (!polling) return
            refresh(false)
            handler.postDelayed(this, 4000)
        }
    }

    // ---------- lifecycle ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("deckpad", MODE_PRIVATE)
        cur = prefs.getInt("page", 0)
        base = prefs.getString("base", "") ?: ""
        token = prefs.getString("token", "") ?: ""
        if (base.isEmpty() || token.isEmpty()) showSetup(null) else showDeck()
    }

    override fun onResume() {
        super.onResume()
        if (inDeck) startPolling()
    }

    override fun onPause() {
        super.onPause()
        stopPolling()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (inDeck) rebuild()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    private fun startPolling() {
        polling = true
        handler.removeCallbacks(pollRun)
        handler.post(pollRun)
    }

    private fun stopPolling() {
        polling = false
        handler.removeCallbacks(pollRun)
    }

    // ---------- small view helpers ----------
    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun flatButton(label: String, onClick: () -> Unit): Button =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            setTextColor(OK)
            setOnClickListener { onClick() }
        }

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "")

    // ---------- setup screen ----------
    private fun showSetup(error: String?) {
        inDeck = false
        stopPolling()
        val w = minOf(dp(520f), resources.displayMetrics.widthPixels - dp(64f))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            setPadding(dp(32f), dp(24f), dp(32f), dp(24f))
        }
        fun add(v: View, topDp: Float = 12f) {
            root.addView(v, LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(topDp) })
        }
        add(tv("DeckPad", 34f, TXT, true).apply { gravity = Gravity.CENTER }, 0f)
        add(tv("On your PC, open DeckPad and click “Copy link”, then paste it here. Over a USB cable, use the localhost link.", 15f, DIM)
            .apply { gravity = Gravity.CENTER })
        val input = EditText(this).apply {
            setText(if (base.isNotEmpty() && token.isNotEmpty()) "$base/?t=$token" else "")
            hint = "http://192.168.1.20:8765/?t=…"
            setTextColor(TXT)
            setHintTextColor(DIM)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        add(input, 20f)
        val err = tv(error ?: "", 14f, BAD).apply { gravity = Gravity.CENTER }
        add(err, 8f)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(flatButton("Paste link") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!clip.isNullOrEmpty()) input.setText(clip)
        })
        row.addView(Button(this).apply {
            text = "Connect"
            isAllCaps = false
            setOnClickListener { connect(input.text.toString(), err) }
        })
        add(row, 12f)
        setContentView(root)
    }

    private fun parseLink(raw: String): Pair<String, String>? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "http://$s"
        val u = Uri.parse(s)
        val host = u.host ?: return null
        val t = u.getQueryParameter("t") ?: return null
        val port = if (u.port == -1) 8765 else u.port
        return Pair("http://$host:$port", t)
    }

    private fun connect(raw: String, err: TextView) {
        val p = parseLink(raw)
        if (p == null) {
            err.text = "That doesn’t look like a DeckPad link. It should end with ?t=…"
            return
        }
        base = p.first
        token = p.second
        prefs.edit().putString("base", base).putString("token", token).apply()
        lastRaw = null
        failed.clear()
        bitmaps.clear()
        showDeck()
    }

    // ---------- deck screen ----------
    private fun showDeck() {
        inDeck = true
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(10f), dp(12f), dp(6f))
        }
        dot = tv("●", 14f, DIM)
        statusText = tv("Connecting…", 14f, DIM).apply { setPadding(dp(8f), 0, 0, 0) }
        bar.addView(dot)
        bar.addView(statusText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(tv("Size", 13f, DIM))
        val sb = SeekBar(this).apply {
            max = 100
            progress = prefs.getInt("size", 50)
            progressTintList = ColorStateList.valueOf(OK)
            thumbTintList = ColorStateList.valueOf(OK)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        handler.removeCallbacks(rebuildRun)
                        handler.postDelayed(rebuildRun, 40)
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    prefs.edit().putInt("size", s.progress).apply()
                }
            })
        }
        sizeBar = sb
        bar.addView(sb, LinearLayout.LayoutParams(dp(220f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(8f), 0, dp(8f), 0) })
        bar.addView(flatButton("Reload") { lastRaw = null; failed.clear(); refresh(true) })
        bar.addView(flatButton("Settings") { showSetup(null) })
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(24f))
        }
        gridHolder = holder
        val scroll = ScrollView(this)
        scroll.addView(holder, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(bar, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12f), dp(2f), dp(12f), dp(6f))
        }
        tabScroll.addView(tr)
        tabRow = tr
        tabsView = tabScroll
        root.addView(tabScroll, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        rebuild()
        startPolling()
    }

    private fun keyPx(): Int {
        val p = sizeBar?.progress ?: prefs.getInt("size", 50)
        return dp(56f + p * 2.04f)   // 56 dp .. 260 dp
    }

    private fun setStatus(ok: Boolean, msg: String) {
        dot?.setTextColor(if (ok) OK else DIM)
        statusText?.text = msg
    }

    private fun rebuild() {
        val holder = gridHolder ?: return
        holder.removeAllViews()
        val btns = pages.getOrNull(cur)?.buttons ?: emptyList<Btn>()
        buildTabs()
        if (btns.isEmpty()) {
            holder.addView(tv("No buttons yet. Add some in DeckPad on your PC.", 16f, DIM).apply { setPadding(0, dp(40f), 0, 0) })
            return
        }
        val size = keyPx()
        val gap = dp(12f)
        val avail = resources.displayMetrics.widthPixels - dp(24f)
        val cols = maxOf(1, avail / (size + gap))
        var row: LinearLayout? = null
        for ((i, b) in btns.withIndex()) {
            if (i % cols == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_HORIZONTAL }
                holder.addView(row)
            }
            row!!.addView(keyView(i, b, size), LinearLayout.LayoutParams(size, size).apply {
                setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
            })
        }
    }

    private fun buildTabs() {
        val tr = tabRow ?: return
        tr.removeAllViews()
        tabsView?.visibility = if (pages.size > 1) View.VISIBLE else View.GONE
        for ((i, p) in pages.withIndex()) {
            val sel = i == cur
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(8f), dp(16f), dp(8f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(22f).toFloat()
                    setColor(if (sel) KEY else BG)
                    setStroke(dp(1f), if (sel) OK else EDGE)
                }
                isClickable = true
            }
            val bmp = if (p.image.isNotEmpty()) bitmaps[p.image] else null
            if (bmp != null) {
                tab.addView(ImageView(this).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(26f), dp(26f)).apply { rightMargin = dp(8f) })
            } else if (p.icon.isNotEmpty()) {
                tab.addView(tv(p.icon, 18f, TXT).apply { setPadding(0, 0, dp(8f), 0) })
            }
            tab.addView(tv(p.name, 15f, if (sel) TXT else DIM, sel))
            tab.setOnClickListener {
                cur = i
                prefs.edit().putInt("page", i).apply()
                rebuild()
            }
            tr.addView(tab, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8f) })
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
        (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
        (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt())

    private fun keyView(index: Int, b: Btn, size: Int): View {
        val fill = try { if (b.color.isEmpty()) KEY else blend(KEY, Color.parseColor(b.color), 0.28f) } catch (e: IllegalArgumentException) { KEY }
        val bg = GradientDrawable().apply {
            cornerRadius = size * 0.16f
            setColor(fill)
            setStroke(dp(1f), EDGE)
        }
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = bg
            isClickable = true
        }
        val bmp = if (b.image.isNotEmpty()) bitmaps[b.image] else null
        val hasLabel = b.label.isNotEmpty()
        if (bmp != null) {
            val side = if (hasLabel) (size * 0.5f).toInt() else size - (size * 0.2f).toInt()
            v.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(side, side))
        } else {
            val icon = tv(if (b.icon.isEmpty()) "●" else b.icon, 12f, TXT)
            icon.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * (if (hasLabel) 0.36f else 0.5f))
            icon.gravity = Gravity.CENTER
            v.addView(icon)
        }
        if (hasLabel) {
            val lb = tv(b.label, 12f, TXT)
            lb.setTextSize(TypedValue.COMPLEX_UNIT_PX, maxOf(size * 0.105f, dp(11f).toFloat()))
            lb.gravity = Gravity.CENTER
            lb.maxLines = 2
            lb.ellipsize = TextUtils.TruncateAt.END
            lb.setPadding(dp(4f), (size * 0.03f).toInt(), dp(4f), 0)
            v.addView(lb)
        }
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(50).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
            }
            false
        }
        v.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            press(index, bg)
        }
        return v
    }

    // ---------- networking ----------
    private fun connection(path: String, method: String): HttpURLConnection {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 3000
        c.readTimeout = 5000
        c.setRequestProperty("X-Token", token)
        return c
    }

    private fun httpGet(path: String): Pair<Int, String> {
        val c = connection(path, "GET")
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            return Pair(code, stream?.bufferedReader()?.readText() ?: "")
        } finally {
            c.disconnect()
        }
    }

    private fun httpPost(path: String, json: String): Int {
        val c = connection(path, "POST")
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(json.toByteArray()) }
            return c.responseCode
        } finally {
            c.disconnect()
        }
    }

    private fun refresh(force: Boolean) {
        if (busy) return
        busy = true
        thread {
            try {
                val (code, body) = httpGet("/api/config")
                if (code == 401) {
                    runOnUiThread { if (inDeck) showSetup("The PC rejected the pairing token. Paste the newest link from DeckPad.") }
                    return@thread
                }
                if (code != 200) throw RuntimeException("HTTP $code")
                if (force || body != lastRaw) {
                    val root = JSONObject(body)
                    val list = ArrayList<Page>()
                    val pa = root.optJSONArray("pages")
                    if (pa != null) {
                        for (n in 0 until pa.length()) {
                            val po = pa.getJSONObject(n)
                            list.add(Page(po.str("name"), po.str("icon"), po.str("image"), parseButtons(po.getJSONArray("buttons"))))
                        }
                    } else {
                        list.add(Page("Buttons", "", "", parseButtons(root.getJSONArray("buttons"))))
                    }
                    loadImages(list)
                    runOnUiThread {
                        pages = list
                        cur = cur.coerceIn(0, maxOf(0, list.size - 1))
                        lastRaw = body
                        rebuild()
                    }
                }
                runOnUiThread { setStatus(true, "Connected to PC") }
            } catch (e: Exception) {
                runOnUiThread { setStatus(false, "PC not reachable. Same Wi-Fi or USB link? Is DeckPad running?") }
            } finally {
                busy = false
            }
        }
    }

    private fun parseButtons(arr: org.json.JSONArray): List<Btn> {
        val out = ArrayList<Btn>()
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            out.add(Btn(o.str("label"), o.str("icon"), o.str("color"), o.str("image")))
        }
        return out
    }

    private fun loadImages(list: List<Page>) {
        val names = LinkedHashSet<String>()
        for (p in list) {
            if (p.image.isNotEmpty()) names.add(p.image)
            for (b in p.buttons) if (b.image.isNotEmpty()) names.add(b.image)
        }
        for (n in names) {
            if (bitmaps.containsKey(n) || failed.contains(n)) continue
            try {
                val name = URLEncoder.encode(n, "UTF-8").replace("+", "%20")
                val c = connection("/icons/$name?t=" + URLEncoder.encode(token, "UTF-8"), "GET")
                try {
                    val bmp = if (c.responseCode == 200) BitmapFactory.decodeStream(c.inputStream) else null
                    if (bmp != null) bitmaps[n] = bmp else failed.add(n)
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                failed.add(n)
            }
        }
    }

    private fun press(index: Int, bg: GradientDrawable) {
        thread {
            val ok = try { httpPost("/api/press", "{\"page\":$cur,\"index\":$index}") == 200 } catch (e: Exception) { false }
            runOnUiThread {
                bg.setStroke(dp(2f), if (ok) OK else BAD)
                handler.postDelayed({ bg.setStroke(dp(1f), EDGE) }, 350)
                if (!ok) setStatus(false, "Button failed, or the PC is not reachable")
            }
        }
    }
}
