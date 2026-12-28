package com.nismedya.app

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import java.net.URL
import kotlin.concurrent.thread

data class Channel(val name: String, val group: String, val url: String, val id: String = "", val catchup: String = "", val logo: String = "")

class MainActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var search: EditText
    private lateinit var groups: Spinner
    private var epg = mapOf<String, List<Programme>>()
    private lateinit var types: Spinner
    private var unlocked = false
    private lateinit var info: TextView
    private lateinit var shield: FrameLayout
    private var equalizer: android.media.audiofx.Equalizer? = null
    private var loudness: android.media.audiofx.LoudnessEnhancer? = null
    private var preset = -1
    private var boost = 0
    private var ratio = 0
    private lateinit var session: androidx.media3.session.MediaSession
    private val audioPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        if (it) library() else toast("Müzikleri listelemek için izin gerekli")
    }
    private val pickSubtitle = registerForActivityResult(OpenDocument()) { if (it != null) subtitle(it) }
    private var background = false
    private lateinit var page: EditText
    private lateinit var webs: FrameLayout
    private lateinit var progress: ProgressBar
    private val tabs = mutableListOf<WebView>()
    private var incognito = false
    private var custom: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private val timer = android.os.Handler(android.os.Looper.getMainLooper())
    private val ads = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "adnxs.com", "taboola.com", "outbrain.com", "popads.net", "propellerads.com", "adsterra.com")
    private val saveBackup = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { if (it != null) backup(it) }
    private val openBackup = registerForActivityResult(OpenDocument()) { if (it != null) restore(it) }
    private val logos = android.util.LruCache<String, android.graphics.Bitmap>(300)
    private val asked = mutableSetOf<String>()
    private val loader = java.util.concurrent.Executors.newFixedThreadPool(3)
    private val adult = Regex("adult|yetişkin|xxx|erotik|\\+18|18\\+", RegexOption.IGNORE_CASE)
    private val listDir by lazy { File(filesDir, "lists").apply { mkdirs() } }
    private fun current() = File(listDir, prefs.getString("current", "Liste.m3u")!!)
    private lateinit var adapter: ArrayAdapter<String>
    private val panels = mutableListOf<View>()
    private val bars = mutableListOf<View>()
    private var channels = listOf<Channel>()
    private var shown = listOf<Channel>()
    private val captured = java.util.concurrent.CopyOnWriteArrayList<String>()
    private lateinit var capturedButton: Button
    private val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent("Mozilla/5.0 (Linux; Android) Prizma")
    private var full = false
    private val prefs by lazy { getSharedPreferences("prizma", MODE_PRIVATE) }

    private val pickMedia = registerForActivityResult(OpenDocument()) { if (it != null) play(it) }
    private val pickList = registerForActivityResult(OpenDocument()) { uri ->
        if (uri != null) load("Dosya ${System.currentTimeMillis() / 1000}") { decodeText(contentResolver.openInputStream(uri)!!.use { it.readBytes() }) }
    }

    override fun onCreate(state: Bundle?) {
        Thread.setDefaultUncaughtExceptionHandler { _, error ->
            startActivity(Intent(applicationContext, CrashActivity::class.java)
                .putExtra("trace", android.util.Log.getStackTraceString(error).take(4000))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        setTheme(listOf(R.style.Prizma, R.style.PrizmaGreen, R.style.PrizmaLight).getOrElse(prefs.getInt("theme", 0)) { R.style.Prizma })
        super.onCreate(state)
        player = ExoPlayer.Builder(this).setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, http))).build()
        player.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        player.setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
        player.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(m: androidx.media3.common.MediaMetadata) {
                info.text = listOfNotNull(m.title, m.artist, m.albumTitle).joinToString(" • ")
            }
            override fun onAudioSessionIdChanged(id: Int) = effects()
            override fun onPlayerError(error: PlaybackException) = recover(error)
        })

        address = input("Video veya yayın bağlantısı")
        view = PlayerView(this)
        view.player = player
        view.setShowShuffleButton(true)
        view.setRepeatToggleModes(Player.REPEAT_MODE_ONE or Player.REPEAT_MODE_ALL)
        session = androidx.media3.session.MediaSession.Builder(this, player).build()
        Background.session = session
        view.keepScreenOn = true
        gestures()
        view.setShowSubtitleButton(true)
        view.setFullscreenButtonClickListener { fullscreen(it) }
        info = TextView(this)
        info.setPadding(40, 4, 40, 4)
        val playerTop = column(
            row(address, primary("Oynat") { address.value().let { if (it.isNotEmpty()) play(Uri.parse(it)) } }),
            row(tile("Dosya", R.drawable.i_file) { pickMedia.launch(arrayOf("video/*", "audio/*")) },
                tile("Kaydet", R.drawable.i_rec) { job(address.value()) },
                tile("İndirme", R.drawable.i_down) { active() },
                tile("Kayıtlar", R.drawable.i_lib) { recordings() },
                tile("Araçlar", R.drawable.i_more) { tools() }))
        playerTop.setPadding(16, 0, 16, 8)
        (address.layoutParams as LinearLayout.LayoutParams).weight = 3f
        bars.add(playerTop)

        search = input("Kanal ara")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = filter()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        groups = Spinner(this)
        groups.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) = filter()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf<String>()) {
            override fun getView(position: Int, old: View?, parent: android.view.ViewGroup): View {
                val v = super.getView(position, old, parent) as TextView
                val url = shown.getOrNull(position)?.logo ?: ""
                val icon = logos.get(url)?.let { android.graphics.drawable.BitmapDrawable(resources, it) }
                icon?.setBounds(0, 0, 96, 96)
                v.setCompoundDrawables(icon, null, null, null)
                v.compoundDrawablePadding = 24
                v.setBackgroundResource(R.drawable.card)
                v.setPadding(48, 28, 40, 28)
                if (icon == null && url.startsWith("http") && asked.add(url)) loadLogo(url)
                return v
            }
        }
        types = Spinner(this)
        types.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Hepsi", "Canlı TV", "Filmler", "Diziler"))
        types.onItemSelectedListener = groups.onItemSelectedListener
        val list = ListView(this)
        list.adapter = adapter
        list.setDrawSelectorOnTop(true)
        list.divider = null
        list.setOnItemClickListener { _, _, i, _ ->
            val c = shown[i]
            val recent = listOf(c.url) + saved("recent").filter { it != c.url }
            prefs.edit().putString("recent", recent.take(20).joinToString("\n")).apply()
            val series = if (types.selectedItemPosition == 3) episode(c)?.groupValues?.get(1) else null
            if (series != null) seasons(series) else openChannel(c)
        }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val c = shown[i]
            AlertDialog.Builder(this).setItems(arrayOf("Favori ekle / çıkar", "Geçmiş yayın", "Program akışı", "Kayıt zamanla")) { _, n ->
                when (n) { 0 -> favorite(c.url); 1 -> catchUp(c); 2 -> schedule(c); else -> plan(c) }
            }.show()
            true
        }

        page = input("Adres veya arama")
        webs = FrameLayout(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        newTab()


        val content = FrameLayout(this)
        listOf(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(stage(), LinearLayout.LayoutParams(-1, 0, 1f))
                addView(info)
                addView(playerTop)
            },
            column(row(primary("+ Liste ekle") { addList() }, button("Listelerim") { lists() }, button("Rehber") { ask("XMLTV rehber bağlantısı") { u -> guide(u[0]) } }),
                search, row(types, groups), fill = list),
            column(row(page, primary("Git") { go() }).also { (page.layoutParams as LinearLayout.LayoutParams).weight = 4f },
                row(button("‹") { if (web.canGoBack()) web.goBack() }, button("›") { if (web.canGoForward()) web.goForward() },
                    button("⟳") { web.reload() },
                    primary("Yakalananlar (0)") { showCaptured() }.also { capturedButton = it },
                    button("⋮") { browserMenu() }).also { (capturedButton.layoutParams as LinearLayout.LayoutParams).weight = 3f },
                progress, fill = webs)
            , settings()
        ).forEach { panels.add(it); content.addView(it) }

        val nav = row(tile("Oynatıcı", R.drawable.i_play) { tab(0) }, tile("Kanallar", R.drawable.i_tv) { tab(1) },
            tile("Tarayıcı", R.drawable.i_web) { tab(2) }, tile("Ayarlar", R.drawable.i_set) { tab(3) })
        for (n in 0 until nav.childCount) nav.getChildAt(n).background = null
        val header = TextView(this).apply {
            text = "Prizma"
            textSize = 20f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(36, 24, 36, 12)
        }
        bars.add(header)
        bars.add(nav)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(header)
            addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(nav)
        })
        tab(prefs.getInt("start", 0))
        shared(intent)

        val legacy = File(filesDir, "list.m3u")
        if (legacy.exists()) legacy.renameTo(current())
        reload()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (shield.visibility == View.VISIBLE) toast("Ekran kilitli")
                else if (custom != null) closeCustom()
                else if (full) fullscreen(false)
                else if (panels[2].visibility == View.VISIBLE && web.canGoBack()) web.goBack()
                else finish()
            }
        })
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setOnClickListener { action() }
    }
    private fun primary(label: String, action: () -> Unit) = button(label, action).apply {
        setBackgroundResource(R.drawable.primary)
        setTextColor(0xFFFFFFFF.toInt())
    }

    private fun tile(label: String, icon: Int, action: () -> Unit) = button(label, action).apply {
        textSize = 11f
        maxLines = 1
        setPadding(0, 20, 0, 16)
        val image = getDrawable(icon)!!.mutate()
        image.setTint(currentTextColor)
        setCompoundDrawablesWithIntrinsicBounds(null, image, null, null)
    }

    private fun addList() {
        val items = arrayOf("M3U bağlantısı", "M3U dosyası", "Xtream (kullanıcı adı)", "Stalker portal", "Hazır listeler")
        AlertDialog.Builder(this).setTitle("Liste ekle").setItems(items) { _, i ->
            when (i) {
                0 -> ask("M3U bağlantısı") { u -> load(label(u[0])) { fetch(u[0]) } }
                1 -> pickList.launch(arrayOf("*/*"))
                2 -> ask("Sunucu (http://adres:port)", "Kullanıcı adı", "Şifre") { x ->
                    load(label(x[0])) { fetch("${x[0].trimEnd('/')}/get.php?username=${Uri.encode(x[1])}&password=${Uri.encode(x[2])}&type=m3u_plus&output=ts") }
                }
                3 -> ask("Portal (http://adres:port/c)", "MAC adresi (00:1A:79:…)") { x ->
                    load(label(x[0])) { Stalker(x[0], x[1].uppercase()).playlist() }
                }
                else -> presets()
            }
        }.show()
    }

    private fun browserMenu() {
        val items = arrayOf("Sekmeler", "Yer imi ekle", "Yer imleri", "Geçmiş", "Gizlilik")
        AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> tabMenu()
                1 -> web.url?.let { u -> keep("marks", listOf(u) + saved("marks").filter { it != u }); toast("Yer imi eklendi") }
                2 -> pages("marks")
                3 -> pages("history")
                else -> privacy()
            }
            Unit
        }.show()
    }

    private fun input(h: String) = EditText(this).apply { hint = h; isSingleLine = true }
    private fun EditText.value() = text.toString().trim()
    private fun row(vararg items: View) = LinearLayout(this).apply {
        items.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    private fun column(vararg items: View, fill: View? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        items.forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
        if (fill != null) addView(fill, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    private fun tab(n: Int) = panels.forEachIndexed { i, p ->
        p.visibility = if (i == n) View.VISIBLE else View.GONE
        val item = (bars.last() as LinearLayout).getChildAt(i) as Button
        val value = android.util.TypedValue()
        theme.resolveAttribute(if (i == n) android.R.attr.colorAccent else android.R.attr.textColorSecondary, value, true)
        val color = if (value.resourceId != 0) getColor(value.resourceId) else value.data
        item.setTextColor(color)
        item.compoundDrawables[1]?.setTint(color)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shared(intent)
    }

    private fun shared(i: Intent) {
        if (i.action == Intent.ACTION_VIEW) {
            val data = i.data ?: return
            i.action = null
            tab(0)
            play(data)
            return
        }
        if (i.action != Intent.ACTION_SEND) return
        val link = Regex("https?://\\S+").find(i.getStringExtra(Intent.EXTRA_TEXT) ?: "")?.value ?: return
        i.action = null
        address.setText(link)
        tab(0)
        play(Uri.parse(link))
    }

    private fun keep(key: String, items: List<String>) = prefs.edit().putString(key, items.take(50).joinToString("\n")).apply()

    private fun pages(key: String) {
        val items = saved(key)
        if (items.isEmpty()) return toast("Liste boş")
        AlertDialog.Builder(this).setItems(items.toTypedArray()) { _, i -> web.loadUrl(items[i]) }
            .setNegativeButton("Tümünü sil") { _, _ -> keep(key, emptyList()) }.show()
    }

    private fun settings(): View {
        val items = listOf<Pair<String, () -> Unit>>(
            "Arka planda çalma (aç / kapat)" to { toggleBackground() },
            "Uyku zamanlayıcısı" to { sleep() },
            "Açılış ekranı" to { startScreen() },
            "Ebeveyn kilidi (aç / kapat)" to { lock() },
            "PIN değiştir" to { changePin() },
            "Tema ve renk" to { themes() },
            "Tarayıcı gizliliği" to { privacy() },
            "Yedekle" to { saveBackup.launch("prizma-yedek.json") },
            "Yedekten geri yükle" to { openBackup.launch(arrayOf("*/*")) }
        )
        val list = ListView(this)
        list.divider = null
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items.map { it.first }) {
            override fun getView(position: Int, old: View?, parent: android.view.ViewGroup): View =
                super.getView(position, old, parent).apply { setBackgroundResource(R.drawable.card); setPadding(48, 40, 40, 40) }
        }
        list.setOnItemClickListener { _, _, i, _ -> items[i].second() }
        return list
    }

    private fun startScreen() {
        AlertDialog.Builder(this).setItems(arrayOf("Oynatıcı", "Kanallar", "Tarayıcı")) { _, i ->
            prefs.edit().putInt("start", i).apply()
            toast("Kaydedildi")
        }.show()
    }

    private fun changePin() {
        val pin = prefs.getString("pin", null) ?: return toast("Önce ebeveyn kilidinden PIN belirleyin")
        ask("Eski PIN", "Yeni PIN") { x ->
            if (x[0] != pin || x[1].length < 4) toast("Eski PIN yanlış veya yeni PIN çok kısa")
            else { prefs.edit().putString("pin", x[1]).apply(); toast("PIN değiştirildi") }
        }
    }

    private fun openChannel(c: Channel) {
        tab(0)
        if (!c.url.startsWith("stalker://")) {
            address.setText(c.url)
            play(Uri.parse(c.url))
            return
        }
        val header = current().useLines { it.firstOrNull() } ?: ""
        fun value(key: String) = Regex("$key=\"([^\"]*)\"").find(header)?.groupValues?.get(1) ?: ""
        thread {
            try {
                val url = Stalker(value("stalker-portal"), value("stalker-mac")).link(c.url)
                runOnUiThread { address.setText(url); play(Uri.parse(url)) }
            } catch (e: Exception) {
                runOnUiThread { toast("Kanal bağlantısı alınamadı") }
            }
        }
    }

    private fun toggleBackground() {
        background = !background
        val service = Intent(this, Background::class.java)
        if (!background) stopService(service)
        else {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        }
        toast(if (background) "Arka planda çalma açık" else "Arka planda çalma kapalı")
    }

    private fun sleep() {
        val minutes = listOf(0, 15, 30, 60, 90)
        AlertDialog.Builder(this).setItems(minutes.map { if (it == 0) "Kapat" else "$it dakika" }.toTypedArray()) { _, i ->
            timer.removeCallbacksAndMessages(null)
            if (i > 0) timer.postDelayed({ player.pause() }, minutes[i] * 60_000L)
            toast(if (i > 0) "Zamanlayıcı kuruldu" else "Zamanlayıcı kapalı")
        }.show()
    }

    private fun backup(uri: Uri) {
        runCatching {
            val data = org.json.JSONObject()
            for (key in listOf("fav", "recent", "marks", "history")) data.put(key, prefs.getString(key, ""))
            val lists = org.json.JSONObject()
            listDir.listFiles()?.forEach { lists.put(it.name, it.readText()) }
            data.put("lists", lists)
            contentResolver.openOutputStream(uri)!!.use { it.write(data.toString().toByteArray()) }
        }.onSuccess { toast("Yedek alındı") }.onFailure { toast("Yedek alınamadı") }
    }

    private fun restore(uri: Uri) {
        runCatching {
            val data = org.json.JSONObject(contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            val edit = prefs.edit()
            for (key in listOf("fav", "recent", "marks", "history")) edit.putString(key, data.optString(key))
            val lists = data.getJSONObject("lists")
            for (name in lists.keys()) {
                File(listDir, File(name).name).writeText(lists.getString(name))
                edit.putString("current", File(name).name)
            }
            edit.apply()
            reload()
        }.onSuccess { toast("Yedek yüklendi") }.onFailure { toast("Yedek dosyası okunamadı") }
    }

    private fun newTab() {
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, r: WebResourceRequest): Boolean =
                r.url.scheme !in listOf("http", "https")
            override fun onPageFinished(v: WebView?, url: String?) {
                if (v === web) page.setText(url ?: "")
                if (!incognito && url?.startsWith("http") == true) keep("history", listOf(url) + saved("history").filter { it != url })
            }
            override fun onPageStarted(v: WebView?, url: String?, icon: android.graphics.Bitmap?) { if (v === web) { captured.clear(); if (::capturedButton.isInitialized) capturedButton.text = "Yakalananlar (0)" } }
            override fun shouldInterceptRequest(v: WebView?, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url.toString()
                val host = r.url.host ?: ""
                if (ads.any { host == it || host.endsWith(".$it") })
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                if (listOf(".m3u8", ".mpd", ".mp4").any { r.url.path?.endsWith(it) == true } && v === web && u !in captured) {
                    val keep = r.requestHeaders.filterKeys { it.lowercase() in listOf("referer", "user-agent", "origin") }
                    Jobs.headers[u] = keep
                    captured.add(u)
                    runOnUiThread { capturedButton.text = "Yakalananlar (${captured.size})" }
                }
                return null
            }
        }
        val tabView = web
        tabView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView?, p: Int) {
                if (v !== web) return
                progress.progress = p
                progress.visibility = if (p < 100) View.VISIBLE else View.GONE
            }
            override fun onShowCustomView(v: View, callback: WebChromeClient.CustomViewCallback) {
                if (custom != null) return callback.onCustomViewHidden()
                custom = v
                customCallback = callback
                v.setBackgroundColor(0xFF000000.toInt())
                (window.decorView as FrameLayout).addView(v, FrameLayout.LayoutParams(-1, -1))
                immersive(true)
            }
            override fun onHideCustomView() = closeCustom()
        }
        tabView.setDownloadListener { url, agent, disposition, type, _ -> webDownload(url, agent, disposition, type) }
        tabs.add(tabView)
        webs.addView(tabView)
        select(tabs.size - 1)
    }

    private fun select(n: Int) {
        web = tabs[n]
        tabs.forEach { it.visibility = if (it === web) View.VISIBLE else View.GONE }
        page.setText(web.url ?: "")
        progress.visibility = View.GONE
        captured.clear()
        if (::capturedButton.isInitialized) capturedButton.text = "Yakalananlar (0)"
    }

    private fun showCaptured() {
        val links = captured.toList()
        if (links.isEmpty()) return toast("Henüz yayın yakalanmadı. Sayfadaki videoyu başlatın.")
        val names = links.map { it.substringBefore('?').substringAfterLast('/') + "\n" + (Uri.parse(it).host ?: "") }
        AlertDialog.Builder(this).setTitle("Yakalanan yayınlar").setItems(names.toTypedArray()) { _, i -> actions(links[i]) }.show()
    }

    private fun actions(u: String) {
        val items = arrayOf("▶ Prizma'da izle", "● İzle ve kaydet", "⇩ İndir / Kaydet", "↗ Başka oynatıcıda aç", "⧉ Bağlantıyı kopyala")
        AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> watch(u)
                1 -> { watch(u); job(u) }
                2 -> job(u)
                3 -> external(u)
                else -> {
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Yayın", u))
                    toast("Kopyalandı")
                }
            }
        }.show()
    }

    private fun watch(u: String) {
        address.setText(u)
        tab(0)
        play(Uri.parse(u))
    }

    private fun external(u: String) {
        val path = Uri.parse(u).path ?: ""
        val type = if (path.endsWith(".m3u8")) "application/x-mpegURL" else "video/*"
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(u), type)
        try { startActivity(Intent.createChooser(intent, "Oynatıcı seç")) }
        catch (e: Exception) { toast("Uygun oynatıcı bulunamadı") }
    }

    private fun tabMenu() {
        val names = tabs.map { (if (it === web) "● " else "") + (it.title?.ifEmpty { null } ?: "Yeni sekme") }
        AlertDialog.Builder(this).setItems((names + "+ Yeni sekme" + "Bu sekmeyi kapat").toTypedArray()) { _, i ->
            if (i < tabs.size) select(i)
            else if (i == tabs.size) { if (tabs.size < 8) newTab() else toast("En fazla 8 sekme açılabilir") }
            else {
                val old = web
                tabs.remove(old)
                webs.removeView(old)
                old.destroy()
                if (tabs.isEmpty()) newTab() else select(tabs.size - 1)
            }
        }.show()
    }

    private fun go() {
        val t = page.value()
        if (t.isEmpty()) return
        web.loadUrl(when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            "." in t && " " !in t -> "https://$t"
            else -> "https://www.google.com/search?q=" + Uri.encode(t)
        })
    }

    private fun privacy() {
        val items = arrayOf(if (incognito) "Gizli modu kapat" else "Gizli modu aç", "Çerezleri ve önbelleği temizle")
        AlertDialog.Builder(this).setItems(items) { _, i ->
            if (i == 0) {
                incognito = !incognito
                clearWeb()
                toast(if (incognito) "Gizli mod açık" else "Gizli mod kapalı")
            } else { clearWeb(); toast("Temizlendi") }
        }.show()
    }

    private fun clearWeb() {
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        tabs.forEach { it.clearCache(true); it.clearHistory(); it.clearFormData() }
    }

    private fun closeCustom() {
        val v = custom ?: return
        (window.decorView as FrameLayout).removeView(v)
        custom = null
        customCallback?.onCustomViewHidden()
        immersive(false)
    }

    private fun immersive(on: Boolean) {
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.decorView.systemUiVisibility = if (on)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
    }

    private fun webDownload(url: String, agent: String, disposition: String?, type: String?) {
        if (!url.startsWith("http")) return toast("Bu dosya indirilemiyor")
        val name = URLUtil.guessFileName(url, disposition, type)
        AlertDialog.Builder(this).setMessage("$name indirilsin mi?").setNegativeButton("Vazgeç", null)
            .setPositiveButton("İndir") { _, _ ->
                val r = android.app.DownloadManager.Request(Uri.parse(url))
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .addRequestHeader("User-Agent", agent)
                CookieManager.getInstance().getCookie(url)?.let { r.addRequestHeader("Cookie", it) }
                if (Build.VERSION.SDK_INT >= 29) r.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name)
                else r.setDestinationInExternalFilesDir(this, null, name)
                (getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(r)
                toast("İndirme başladı")
            }.show()
    }

    private fun stage() = FrameLayout(this).apply {
        addView(view, FrameLayout.LayoutParams(-1, -1))
        shield = FrameLayout(context)
        shield.isClickable = true
        shield.visibility = View.GONE
        val open = Button(context)
        open.text = "🔒 Açmak için basılı tut"
        open.setOnLongClickListener {
            shield.visibility = View.GONE
            view.useController = true
            fullscreen(false)
            true
        }
        shield.addView(open, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL))
        addView(shield, FrameLayout.LayoutParams(-1, -1))
    }

    private fun tools() {
        val items = arrayOf("Ekran oranı", "Altyazı dosyası yükle", "Ekranı kilitle", "Ekolayzır", "Ses güçlendirme", "Müzik kitaplığı")
        AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> aspect()
                1 -> pickSubtitle.launch(arrayOf("*/*"))
                2 -> { fullscreen(true); view.useController = false; shield.visibility = View.VISIBLE }
                3 -> equalize()
                4 -> amplify()
                else -> openLibrary()
            }
        }.show()
    }

    private val episodePattern = Regex("^(.*?)[\\s._-]*S(\\d{1,2})[\\s._-]*E(\\d{1,4})", RegexOption.IGNORE_CASE)
    private fun episode(c: Channel) = episodePattern.find(c.name)

    private fun seasons(series: String) {
        val all = channels.filter { episode(it)?.groupValues?.get(1) == series && (unlocked || !adult.containsMatchIn(it.group + " " + it.name)) }
        val bySeason = all.groupBy { episode(it)!!.groupValues[2].toInt() }.toSortedMap()
        val numbers = bySeason.keys.toList()
        AlertDialog.Builder(this).setTitle(series).setItems(numbers.map { "Sezon $it" }.toTypedArray()) { _, i ->
            val list = bySeason.getValue(numbers[i]).sortedBy { episode(it)!!.groupValues[3].toInt() }
            AlertDialog.Builder(this).setTitle("$series - Sezon ${numbers[i]}")
                .setItems(list.map { "Bölüm ${episode(it)!!.groupValues[3].toInt()}" }.toTypedArray()) { _, n -> openChannel(list[n]) }.show()
        }.show()
    }

    private fun themes() {
        AlertDialog.Builder(this).setItems(arrayOf("Koyu mor", "Koyu yeşil", "Açık")) { _, i ->
            prefs.edit().putInt("theme", i).apply()
            recreate()
        }.show()
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val media = event.keyCode in listOf(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, android.view.KeyEvent.KEYCODE_MEDIA_REWIND)
        val back = event.keyCode == android.view.KeyEvent.KEYCODE_BACK
        if (!back && shield.visibility != View.VISIBLE && (media || full) && view.dispatchKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun recover(error: PlaybackException) {
        val item = player.currentMediaItem
        val code = error.errorCode
        if (code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
        } else if (item != null && item.localConfiguration?.mimeType == null &&
            (code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)) {
            player.setMediaItem(item.buildUpon().setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8).build())
            player.prepare()
        } else toast(when (code) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Yayın sunucusu isteği reddetti veya yayın kaldırılmış"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Yayına bağlanılamadı"
            else -> "Oynatılamadı: ${error.errorCodeName}"
        })
    }

    private fun reload() {
        val file = current()
        if (!file.exists()) return show(emptyList())
        thread {
            val result = runCatching { parse(file.readText()) }.getOrNull()
            runOnUiThread { if (result == null) toast("Kayıtlı liste okunamadı") else if (file == current()) show(result) }
        }
    }

    private fun openLibrary() {
        val permission = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
        if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) library()
        else audioPermission.launch(permission)
    }

    private fun library() {
        val media = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val songs = mutableListOf<MediaItem>()
        val names = mutableListOf<String>()
        contentResolver.query(media, arrayOf("_id", "title", "artist"), "is_music != 0", null, "title COLLATE NOCASE")?.use {
            while (it.moveToNext()) {
                val title = it.getString(1) ?: "Adsız"
                val artist = it.getString(2) ?: ""
                val meta = androidx.media3.common.MediaMetadata.Builder().setTitle(title).setArtist(artist).build()
                songs.add(MediaItem.Builder().setUri(android.content.ContentUris.withAppendedId(media, it.getLong(0)))
                    .setMediaMetadata(meta).build())
                names.add("$title\n$artist")
            }
        }
        if (songs.isEmpty()) return toast("Telefonda müzik bulunamadı")
        AlertDialog.Builder(this).setTitle("Müzik (${songs.size})").setItems(names.toTypedArray()) { _, i ->
            savePosition()
            http.setDefaultRequestProperties(emptyMap())
            player.setMediaItems(songs, i, 0L)
            player.prepare()
            player.play()
        }.show()
    }

    private fun aspect() {
        AlertDialog.Builder(this).setSingleChoiceItems(arrayOf("Sığdır", "Doldur", "Yakınlaştır"), ratio) { d, i ->
            ratio = i
            view.resizeMode = listOf(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL,
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM)[i]
            d.dismiss()
        }.show()
    }

    private fun subtitle(uri: Uri) {
        val item = player.currentMediaItem ?: return toast("Önce bir video açın")
        val name = contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null
        }?.lowercase() ?: ""
        val type = when {
            name.endsWith(".srt") -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
            name.endsWith(".vtt") -> androidx.media3.common.MimeTypes.TEXT_VTT
            name.endsWith(".ass") || name.endsWith(".ssa") -> androidx.media3.common.MimeTypes.TEXT_SSA
            else -> return toast("srt, vtt veya ass dosyası seçin")
        }
        val sub = MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(type)
            .setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT).build()
        val position = player.currentPosition
        player.setMediaItem(item.buildUpon().setSubtitleConfigurations(listOf(sub)).build(), position)
        player.prepare()
        player.play()
    }

    private fun effects() {
        val session = player.audioSessionId
        equalizer?.release()
        loudness?.release()
        equalizer = null
        loudness = null
        runCatching {
            if (preset >= 0) equalizer = android.media.audiofx.Equalizer(0, session).apply { usePreset(preset.toShort()); enabled = true }
            if (boost > 0) loudness = android.media.audiofx.LoudnessEnhancer(session).apply { setTargetGain(boost); enabled = true }
        }.onFailure { toast("Bu cihaz ses efektini desteklemiyor") }
    }

    private fun equalize() {
        val names = runCatching {
            val e = android.media.audiofx.Equalizer(0, player.audioSessionId)
            val list = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) }
            e.release()
            list
        }.getOrDefault(emptyList())
        if (names.isEmpty()) return toast("Bu cihazda ekolayzır hazır ayarı yok")
        AlertDialog.Builder(this).setItems((listOf("Kapalı") + names).toTypedArray()) { _, i -> preset = i - 1; effects() }.show()
    }

    private fun amplify() {
        AlertDialog.Builder(this).setItems(arrayOf("Kapalı", "Hafif", "Orta", "Yüksek")) { _, i ->
            boost = i * 600
            effects()
        }.show()
    }

    private fun savePosition() {
        val key = "pos:" + (player.currentMediaItem?.localConfiguration?.uri ?: return)
        val length = player.duration
        if (length <= 0 || player.isCurrentMediaItemLive) return
        val position = player.currentPosition
        if (position > length - 15_000) prefs.edit().remove(key).apply()
        else prefs.edit().putLong(key, position).apply()
    }

    private fun gestures() {
        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        var moved = 0f
        val detector = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent): Boolean { moved = 0f; return true }
            override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                if (view.isControllerFullyVisible) view.hideController() else view.showController()
                return true
            }
            override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                if (player.isCurrentMediaItemSeekable) {
                    val step = if (e.x < view.width / 2) -10_000L else 10_000L
                    player.seekTo(maxOf(0L, player.currentPosition + step))
                }
                return true
            }
            override fun onScroll(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, dx: Float, dy: Float): Boolean {
                if (e1 == null || Math.abs(dx) > Math.abs(dy)) return false
                if (e1.x > view.width / 2) {
                    moved += dy
                    if (Math.abs(moved) > 40) {
                        val direction = if (moved > 0) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER
                        audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, android.media.AudioManager.FLAG_SHOW_UI)
                        moved = 0f
                    }
                } else {
                    val a = window.attributes
                    val old = if (a.screenBrightness < 0) 0.5f else a.screenBrightness
                    a.screenBrightness = (old + dy / view.height).coerceIn(0.05f, 1f)
                    window.attributes = a
                }
                return true
            }
        })
        view.setOnTouchListener { _, event -> detector.onTouchEvent(event); true }
    }

    private fun play(uri: Uri) {
        savePosition()
        http.setDefaultRequestProperties(Jobs.headers[uri.toString()].orEmpty())
        player.setMediaItem(MediaItem.fromUri(uri), prefs.getLong("pos:$uri", 0L))
        player.prepare()
        player.play()
    }

    private fun ask(vararg hints: String, done: (List<String>) -> Unit) {
        val fields = hints.map { input(it) }
        AlertDialog.Builder(this).setView(column(*fields.toTypedArray()))
            .setPositiveButton("Tamam") { _, _ -> done(fields.map { it.value() }) }
            .setNegativeButton("Vazgeç", null).show()
    }

    private fun fetch(u: String): String = decodeText(openUrl(u).inputStream.use { it.readBytes() })

    private fun reason(e: Throwable) = when (e) {
        is java.net.UnknownHostException -> "Sunucu adresi bulunamadı. Adresi ve interneti kontrol edin."
        is java.net.SocketTimeoutException -> "Sunucu zamanında yanıt vermedi."
        is java.net.ConnectException -> "Sunucuya bağlanılamadı. Adres veya port yanlış olabilir."
        is javax.net.ssl.SSLException -> "Güvenli bağlantı (HTTPS) kurulamadı."
        is OutOfMemoryError -> "Liste bu telefon için çok büyük."
        else -> if (e.message?.startsWith("Sunucu") == true) e.message!! else "Beklenmeyen hata: ${e.javaClass.simpleName}"
    }

    private fun failed(message: String) {
        AlertDialog.Builder(this).setTitle("Liste yüklenemedi").setMessage(message).setPositiveButton("Tamam", null).show()
    }

    private fun load(name: String, source: () -> String) {
        toast("Liste yükleniyor…")
        thread {
            try {
                val text = source()
                if ("#EXT-X-TARGETDURATION" in text || "#EXT-X-STREAM-INF" in text) {
                    runOnUiThread { failed("Bu bir kanal listesi değil, tek bir yayın. Bağlantıyı Oynatıcı sekmesine yapıştırın.") }
                    return@thread
                }
                val result = parse(text)
                if (result.isNotEmpty()) {
                    File(listDir, "$name.m3u").writeText(text)
                    prefs.edit().putString("current", "$name.m3u").apply()
                }
                runOnUiThread { if (result.isEmpty()) failed("Gelen dosyada kanal bulunamadı. Bağlantı, kullanıcı adı ve şifreyi kontrol edin.") else show(result) }
            } catch (e: Throwable) {
                runOnUiThread { failed(reason(e)) }
            }
        }
    }

    private fun parse(text: String): List<Channel> {
        val out = mutableListOf<Channel>()
        var name = ""
        var group = "Diğer"
        var id = ""
        var catchup = ""
        var logo = ""
        val options = HashMap<String, String>()
        for (line in text.lineSequence().map { it.trim() }) {
            if (line.startsWith("#EXTVLCOPT:http-user-agent=")) options["User-Agent"] = line.substringAfter('=')
            if (line.startsWith("#EXTVLCOPT:http-referrer=")) options["Referer"] = line.substringAfter('=')
            if (line.startsWith("#EXTINF")) {
                id = Regex("tvg-id=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                catchup = Regex("catchup-source=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                name = line.substring(line.lastIndexOf('"') + 1).substringAfter(',').trim()
                group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1)?.ifEmpty { null } ?: "Diğer"
            } else if (line.isNotEmpty() && !line.startsWith("#") && (name.isNotEmpty() || "://" in line)) {
                if (name.isEmpty()) name = line.substringBefore('?').substringAfterLast('/')
                val webPage = listOf("youtube.com/", "youtu.be/", "twitch.tv/", "dailymotion.com/video").any { it in line }
                if (!webPage) out.add(Channel(name, group, line, id, catchup, logo))
                if (options.isNotEmpty()) Jobs.headers[line] = options.toMap()
                options.clear()
                name = ""
            }
        }
        return out
    }

    private fun show(list: List<Channel>) {
        channels = list
        epg = mapOf()
        val header = current().takeIf { it.exists() }?.useLines { it.firstOrNull() } ?: ""
        Regex("(?:url-tvg|x-tvg-url)=\"([^\",]+)").find(header)?.let { guide(it.groupValues[1]) }
        val names = listOf("Tümü", "Favoriler", "Son izlenenler") + list.map { it.group }.distinct()
        groups.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        filter()
    }

    private fun saved(key: String) = prefs.getString(key, "")!!.split("\n").filter { it.isNotEmpty() }

    private fun filter() {
        val g = groups.selectedItemPosition
        val base = when (g) {
            1 -> saved("fav").toSet().let { f -> channels.filter { it.url in f } }
            2 -> saved("recent").mapNotNull { u -> channels.find { it.url == u } }
            in 3..Int.MAX_VALUE -> channels.filter { it.group == groups.selectedItem }
            else -> channels
        }
        shown = base.filter { unlocked || !adult.containsMatchIn(it.group + " " + it.name) }
            .filter { types.selectedItemPosition <= 0 || kind(it) == types.selectedItemPosition }
            .filter { it.name.contains(search.value(), ignoreCase = true) }
        if (types.selectedItemPosition == 3) shown = shown.distinctBy { episode(it)?.groupValues?.get(1) ?: it.name }
        adapter.clear()
        adapter.addAll(shown.map { c -> (if (types.selectedItemPosition == 3) episode(c)?.groupValues?.get(1) else null) ?: now(c.id)?.let { "${c.name}\n▶ $it" } ?: c.name })
    }

    private fun label(address: String) = (Uri.parse(address).host ?: "Liste") + "-" + (address.hashCode() and 0xffff)

    private fun kind(c: Channel) = when {
        "/series/" in c.url -> 3
        "/movie/" in c.url || c.url.endsWith(".mp4") || c.url.endsWith(".mkv") -> 2
        else -> 1
    }

    private fun now(id: String): String? {
        val t = System.currentTimeMillis()
        return epg[id]?.firstOrNull { t >= it.start && t < it.end }?.title
    }

    private fun schedule(c: Channel) {
        val format = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        val items = epg[c.id].orEmpty().sortedBy { it.start }
        if (items.isEmpty()) return toast("Bu kanal için program bilgisi yok")
        AlertDialog.Builder(this).setTitle(c.name)
            .setItems(items.map { "${format.format(it.start)} - ${format.format(it.end)}  ${it.title}" }.toTypedArray(), null)
            .setPositiveButton("Kapat", null).show()
    }

    private fun plan(c: Channel) {
        if (c.url.startsWith("stalker://")) return toast("Stalker kanallarında zamanlı kayıt desteklenmiyor")
        val time = java.util.Calendar.getInstance()
        android.app.TimePickerDialog(this, { _, h, m ->
            time.set(java.util.Calendar.HOUR_OF_DAY, h)
            time.set(java.util.Calendar.MINUTE, m)
            time.set(java.util.Calendar.SECOND, 0)
            if (time.timeInMillis < System.currentTimeMillis()) time.add(java.util.Calendar.DATE, 1)
            ask("Süre (dakika)") { x ->
                val minutes = x[0].toIntOrNull() ?: 60
                val intent = Intent(this, Jobs::class.java).setData(Uri.parse(c.url + "#" + time.timeInMillis))
                    .putExtra("url", c.url).putExtra("minutes", minutes)
                val flags = android.app.PendingIntent.FLAG_IMMUTABLE
                val pending = if (Build.VERSION.SDK_INT >= 26) android.app.PendingIntent.getForegroundService(this, 0, intent, flags)
                    else android.app.PendingIntent.getService(this, 0, intent, flags)
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
                val alarms = getSystemService(android.app.AlarmManager::class.java)
                if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) toast("Ayarlardan alarm izni verin")
                else {
                    alarms.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, time.timeInMillis, pending)
                    toast("Kayıt zamanlandı")
                }
            }
        }, time.get(java.util.Calendar.HOUR_OF_DAY), time.get(java.util.Calendar.MINUTE), true).show()
    }

    private fun presets() {
        val items = listOf(
            "Ücretsiz TV (dünya)" to "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
            "Radyo Türkiye" to "https://de1.api.radio-browser.info/m3u/stations/bycountrycodeexact/TR?hidebroken=true&order=clickcount&reverse=true&limit=200"
        )
        AlertDialog.Builder(this).setItems(items.map { it.first }.toTypedArray()) { _, i ->
            load(items[i].first) { fetch(items[i].second) }
        }.show()
    }

    private fun lists() {
        val files = listDir.listFiles()?.toList().orEmpty()
        if (files.isEmpty()) return toast("Kayıtlı liste yok")
        val names = files.map { it.nameWithoutExtension } + "Seçili listeyi sil"
        AlertDialog.Builder(this).setItems(names.toTypedArray()) { _, i ->
            if (i < files.size) prefs.edit().putString("current", files[i].name).apply()
            else {
                current().delete()
                listDir.listFiles()?.firstOrNull()?.let { prefs.edit().putString("current", it.name).apply() }
            }
            reload()
        }.show()
    }

    private fun lock() {
        if (unlocked) { unlocked = false; filter(); return toast("Kilitlendi") }
        val pin = prefs.getString("pin", null)
        ask(if (pin == null) "Yeni PIN belirleyin" else "PIN") { x ->
            if (x[0].length < 4) toast("PIN en az 4 karakter olmalı")
            else if (pin == null) { prefs.edit().putString("pin", x[0]).apply(); toast("PIN kaydedildi") }
            else if (x[0] == pin) { unlocked = true; filter(); toast("Kilit açıldı") }
            else toast("Yanlış PIN")
        }
    }

    private fun loadLogo(url: String) = loader.execute {
        runCatching {
            val c = openUrl(url)
            val bytes = c.getInputStream().use { it.readBytes() }
            val o = android.graphics.BitmapFactory.Options()
            o.inJustDecodeBounds = true
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 96)
            o.inJustDecodeBounds = false
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)?.let {
                logos.put(url, it)
                runOnUiThread { adapter.notifyDataSetChanged() }
            }
        }
    }

    private fun favorite(url: String) {
        val fav = saved("fav")
        val added = url !in fav
        prefs.edit().putString("fav", (if (added) fav + url else fav - url).joinToString("\n")).apply()
        toast(if (added) "Favorilere eklendi" else "Favorilerden çıkarıldı")
        filter()
    }

    private fun catchUp(c: Channel) {
        val hours = listOf(1, 2, 3, 6, 12, 24)
        AlertDialog.Builder(this).setItems(hours.map { "$it saat önce" }.toTypedArray()) { _, i ->
            val start = System.currentTimeMillis() / 1000 - hours[i] * 3600
            val xtream = Regex("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\\d+)(?:\\.(?:ts|m3u8))?$").find(c.url)
            val url = if (c.catchup.startsWith("http")) {
                c.catchup.replace("\${start}", "$start").replace("{utc}", "$start").replace("{start}", "$start")
                    .replace("\${duration}", "3600").replace("{duration}", "3600")
            } else if (xtream != null) {
                val (server, user, pass, id) = xtream.destructured
                val time = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US).format(java.util.Date(start * 1000))
                "$server/timeshift/$user/$pass/60/$time/$id.ts"
            } else ""
            if (url.isEmpty()) toast("Bu kanalda geçmiş yayın bilgisi yok")
            else { address.setText(url); tab(0); play(Uri.parse(url)) }
        }.show()
    }

    private fun active() {
        val list = Jobs.tasks.values.toList()
        if (list.isEmpty()) return toast("Süren indirme yok")
        AlertDialog.Builder(this).setItems(list.map { (if (it.paused) "⏸ " else "▶ ") + it.name }.toTypedArray()) { _, i ->
            AlertDialog.Builder(this).setItems(arrayOf("Duraklat / Devam", "Durdur")) { _, n ->
                startService(Intent(this, Jobs::class.java).setAction(if (n == 0) "pause" else "stop").putExtra("id", list[i].id))
            }.show()
        }.show()
    }

    private fun job(u: String) {
        if (!u.startsWith("http") || u.substringBefore('?').endsWith(".mpd")) return toast("Bu bağlantı indirilemez")
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val intent = Intent(this, Jobs::class.java).putExtra("url", u)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        toast("Başladı. İndirme düğmesinden yönetebilirsiniz.")
    }

    private fun guide(url: String) {
        thread {
            try {
                val result = loadEpg(url)
                runOnUiThread { epg = result; filter(); toast("Program rehberi yüklendi") }
            } catch (e: Exception) {
                runOnUiThread { toast("Program rehberi alınamadı") }
            }
        }
    }

    private fun recordings() {
        val files = getExternalFilesDir(null)?.listFiles()?.filter { it.isFile } ?: emptyList()
        if (files.isEmpty()) return toast("Henüz kayıt yok")
        AlertDialog.Builder(this).setItems(files.map { "${it.name}  (${it.length() / 1_048_576} MB)" }.toTypedArray()) { _, i ->
            AlertDialog.Builder(this).setItems(arrayOf("Oynat", "İndirilenler klasörüne kopyala", "Sil")) { _, n ->
                when (n) {
                    0 -> play(Uri.fromFile(files[i]))
                    1 -> export(files[i])
                    else -> { files[i].delete(); toast("Silindi") }
                }
                Unit
            }.show()
        }.show()
    }

    private fun export(file: File) {
        if (Build.VERSION.SDK_INT < 29) return toast("Dosya burada: ${file.absolutePath}")
        toast("Kopyalanıyor…")
        thread {
            val done = runCatching {
                val values = android.content.ContentValues()
                values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/Prizma")
                val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            }.isSuccess
            runOnUiThread { toast(if (done) "İndirilenler/Prizma klasörüne kopyalandı" else "Kopyalanamadı") }
        }
    }

    private fun fullscreen(on: Boolean) {
        full = on
        bars.forEach { it.visibility = if (on) View.GONE else View.VISIBLE }
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.decorView.systemUiVisibility = if (on)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!background && Build.VERSION.SDK_INT >= 26 && player.isPlaying && panels[0].visibility == View.VISIBLE) enterPictureInPictureMode()
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, config)
        bars.forEach { it.visibility = if (isInPip || full) View.GONE else View.VISIBLE }
        view.useController = !isInPip && shield.visibility != View.VISIBLE
    }

    override fun onStart() {
        super.onStart()
        tabs.forEach { it.onResume() }
    }

    override fun onStop() {
        tabs.forEach { it.onPause() }
        super.onStop()
        savePosition()
        if (!background) player.pause()
        if (unlocked) { unlocked = false; filter() }
    }

    override fun onDestroy() {
        timer.removeCallbacksAndMessages(null)
        stopService(Intent(this, Background::class.java))
        equalizer?.release()
        loudness?.release()
        Background.session = null
        session.release()
        player.release()
        tabs.forEach { it.destroy() }
        super.onDestroy()
    }
}
