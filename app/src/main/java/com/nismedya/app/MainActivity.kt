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
    private lateinit var chips: LinearLayout
    private lateinit var typeBar: LinearLayout
    private var typeSel = 1
    private lateinit var grid: GridView
    private lateinit var empty: Button
    private lateinit var loading: ProgressBar
    private lateinit var home: GridView
    private lateinit var nextAdapter: ArrayAdapter<String>
    private var next = listOf<Channel>()
    private var playing = ""
    private var retries = 0
    private var usageStart = 0L
    private lateinit var stageBox: FrameLayout
    private lateinit var miniBox: FrameLayout
    private var fromChannels = false
    private val pickFolder = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            prefs.edit().putString("folder", uri.toString()).apply()
            toast("Kayıt klasörü seçildi")
        }.onFailure { toast("Bu klasör kullanılamıyor") }
    }
    private var header: TextView? = null
    private lateinit var welcome: LinearLayout
    private lateinit var lastCard: Button
    private var groupSel = "Tümü"
    private var epg = mapOf<String, List<Programme>>()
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
    private val ads = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "adnxs.com", "taboola.com", "outbrain.com", "popads.net", "propellerads.com", "adsterra.com", "adservice.google.com.tr", "amazon-adsystem.com", "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "adform.net", "smartadserver.com", "exoclick.com", "juicyads.com", "trafficjunky.net", "popcash.net", "hilltopads.net", "onclickads.net", "clickadu.com", "mgid.com", "revcontent.com", "yieldmo.com", "scorecardresearch.com")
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
    private val pickCheckList = registerForActivityResult(OpenDocument()) { uri -> if (uri != null) scanList(uri) }
    private val pickList = registerForActivityResult(OpenDocument()) { uri ->
        if (uri != null) load("Dosya ${System.currentTimeMillis() / 1000}") { decodeText(contentResolver.openInputStream(uri)!!.use { it.readBytes() }) }
    }

    override fun onCreate(state: Bundle?) {
        setTheme(listOf(R.style.Prizma, R.style.PrizmaGreen, R.style.PrizmaLight).getOrElse(prefs.getInt("theme", 0)) { R.style.Prizma })
        english = prefs.getString("lang", null)?.let { it == "en" } ?: (java.util.Locale.getDefault().language != "tr")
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
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                welcome.visibility = if (item == null) View.VISIBLE else View.GONE
                if (currentTab == 1) placeVideo(1)
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) retries = 0 }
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
        nextAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        val nextList = ListView(this)
        nextList.adapter = nextAdapter
        nextList.setOnItemClickListener { _, _, i, _ -> val c = next[i]; openChannel(c); upNext(c) }
        val playerTop = column(TextView(this).apply {
            text = tr("Sıradaki kanallar")
            textSize = 16f
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }, fill = nextList)
        bars.add(playerTop)

        search = input(tr("Kanal ara"))
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = filter()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf<String>()) {
            override fun getView(position: Int, old: View?, parent: android.view.ViewGroup): View = card(position)
        }
        val list = GridView(this)
        grid = list
        list.adapter = adapter
        list.setDrawSelectorOnTop(true)
                list.setOnItemClickListener { _, _, i, _ ->
            val c = shown[i]
            val recent = listOf(c.url) + saved("recent").filter { it != c.url }
            prefs.edit().putString(pkey("recent"), recent.take(20).joinToString("\n")).apply()
            val series = if (typeSel == 3) episode(c)?.groupValues?.get(1) else null
            if (series != null) seasons(series) else { openChannel(c); upNext(c) }
        }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val c = shown[i]
            AlertDialog.Builder(this).setItems(arrayOf(tr("Favori ekle / çıkar"), tr("Geçmiş yayın"), tr("Program akışı"), tr("Kayıt zamanla"), tr("Ana ekrana kısayol ekle"))) { _, n ->
                when (n) { 0 -> favorite(c.url); 1 -> catchUp(c); 2 -> schedule(c); 3 -> plan(c); else -> pinShortcut(c) }
            }.show()
            true
        }

        page = input(tr("Adres veya arama"))
        webs = FrameLayout(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        home = GridView(this)
        home.numColumns = 3
        page.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
        page.setOnEditorActionListener { _, _, _ -> go(); true }
        newTab()


        val content = FrameLayout(this)
        listOf(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(FrameLayout(context).apply {
                    addView(stage())
                    val icons = button("⋮") { playerMenu() }
                    icons.textSize = 22f
                    addView(welcomeCards())
                    addView(icons, FrameLayout.LayoutParams(dp(56), dp(56), android.view.Gravity.TOP or android.view.Gravity.END))
                    view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { icons.visibility = if (player.currentMediaItem == null) View.VISIBLE else it })
                }, LinearLayout.LayoutParams(-1, 0, 3f))
                addView(info)
                addView(playerTop, LinearLayout.LayoutParams(-1, 0, 2f))
            },
            column(miniPlayer(), row(search, button("⋮") { channelMenu() }).also { (search.layoutParams as LinearLayout.LayoutParams).weight = 5f },
                typeRow(), android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    chips = LinearLayout(context)
                    addView(chips)
                }, fill = FrameLayout(this).apply {
                    addView(list)
                    empty = button(tr("Henüz listen yok\nListe eklemek için dokun")) { addList() }
                    addView(empty, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
                    loading = ProgressBar(context)
                    loading.visibility = View.GONE
                    addView(loading, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
                }),
            column(row(page, button("⋮") { browserMenu() })
                .also { (page.layoutParams as LinearLayout.LayoutParams).weight = 6f }, progress, fill = FrameLayout(this).apply {
                    addView(webs)
                    addView(home)
                    capturedButton = primary("Yakalananlar (0)") { showCaptured() }
                    capturedButton.visibility = View.GONE
                    capturedButton.addTextChangedListener(object : TextWatcher {
                        override fun afterTextChanged(t: Editable?) { capturedButton.visibility = if ("(0)" in t.toString()) View.GONE else View.VISIBLE }
                        override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                    })
                    addView(capturedButton, FrameLayout.LayoutParams(-2, dp(56), android.view.Gravity.BOTTOM or android.view.Gravity.END))
                })
            , settings()
        ).forEach { panels.add(it); content.addView(it) }

        val nav = row(tile(tr("Oynatıcı"), R.drawable.i_play) { tab(0) }, tile(tr("Kanallar"), R.drawable.i_tv) { tab(1) },
            tile(tr("Tarayıcı"), R.drawable.i_web) { tab(2) }, tile(tr("Ayarlar"), R.drawable.i_set) { tab(3) })
        for (n in 0 until nav.childCount) nav.getChildAt(n).background = null
        val title = TextView(this).apply {
            text = "Prizma"
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
            textSize = 20f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(36, 24, 36, 12)
        }
        bars.add(title)
        header = title
        bars.add(nav)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(title)
            addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(nav)
        })
        tab(prefs.getInt("start", 0))
        background = prefs.getBoolean("bg", false)
        if (background) {
            val service = Intent(this, Background::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        }
        refresh(false)
        shared(intent)

        val legacy = File(filesDir, "list.m3u")
        if (legacy.exists()) legacy.renameTo(current())
        reload()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (shield.visibility == View.VISIBLE) toast(tr("Ekran kilitli"))
                else if (custom != null) closeCustom()
                else if (full) fullscreen(false)
                else if (panels[2].visibility == View.VISIBLE && web.canGoBack()) web.goBack()
                else backTab()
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
        val items = arrayOf(tr("M3U bağlantısı"), tr("M3U dosyası"), tr("Xtream (kullanıcı adı)"), tr("Stalker portal"), tr("Hazır listeler"))
        AlertDialog.Builder(this).setTitle(tr("Liste ekle")).setItems(items) { _, i ->
            when (i) {
                0 -> ask(tr("M3U bağlantısı")) { u -> load(label(u[0]), u[0]) { fetch(u[0]) } }
                1 -> pickList.launch(arrayOf("*/*"))
                2 -> ask("Sunucu (http://adres:port)", tr("Kullanıcı adı"), tr("Şifre")) { x ->
                    val source = "${x[0].trimEnd('/')}/get.php?username=${Uri.encode(x[1])}&password=${Uri.encode(x[2])}&type=m3u_plus&output=ts"
                    load(label(x[0]), source) { fetch(source) }
                }
                3 -> ask("Portal (http://adres:port/c)", "MAC adresi (00:1A:79:…)") { x ->
                    load(label(x[0])) { Stalker(x[0], x[1].uppercase()).playlist() }
                }
                else -> presets()
            }
        }.show()
    }

    private fun browserMenu() = sheet(
        Triple("Geri", R.drawable.i_play) { if (web.canGoBack()) web.goBack() },
        Triple("İleri", R.drawable.i_play) { if (web.canGoForward()) web.goForward() },
        Triple("Yenile", R.drawable.i_web) { web.reload() },
        Triple("Sekmeler", R.drawable.i_tv) { tabMenu() },
        Triple("Yer imi ekle", R.drawable.i_down) { web.url?.let { u -> keep("marks", listOf(u) + saved("marks").filter { it != u }); toast("Yer imi eklendi") }; Unit },
        Triple("Yer imleri", R.drawable.i_file) { pages("marks") },
        Triple("Geçmiş", R.drawable.i_lib) { pages("history") },
        Triple("Gizlilik", R.drawable.i_set) { privacy() },
        Triple("Masaüstü / mobil görünüm", R.drawable.i_tv) {
            prefs.edit().putBoolean("desktop", !prefs.getBoolean("desktop", false)).apply()
            tabs.forEach { applyDesktop(it); it.reload() }
        })

    private fun playerMenu() = sheet(
        Triple("Bağlantı aç", R.drawable.i_web) { openLink() },
        Triple("Dosya aç", R.drawable.i_file) { pickMedia.launch(arrayOf("video/*", "audio/*")) },
        Triple("İndir / Kaydet", R.drawable.i_rec) { job(address.value()) },
        Triple("İndirmeler", R.drawable.i_down) { active() },
        Triple("Kayıtlar", R.drawable.i_lib) { recordings() },
        Triple("Araçlar", R.drawable.i_more) { tools() })

    private fun input(h: String) = EditText(this).apply { hint = h; isSingleLine = true }
    private fun EditText.value() = text.toString().trim()
    private fun row(vararg items: View) = LinearLayout(this).apply {
        items.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    private fun column(vararg items: View, fill: View? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        items.forEach { addView(it, it.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-1, -2)) }
        if (fill != null) addView(fill, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    private val tabHistory = mutableListOf<Int>()
    private var currentTab = -1
    private var lastBack = 0L

    private fun tab(n: Int) {
        if (currentTab >= 0 && currentTab != n) tabHistory.add(currentTab)
        currentTab = n
        showTab(n)
    }

    private fun backTab() {
        if (currentTab == 1 && search.text.isNotEmpty()) search.setText("")
        else if (tabHistory.isNotEmpty()) {
            currentTab = tabHistory.removeAt(tabHistory.lastIndex)
            showTab(currentTab)
        } else if (System.currentTimeMillis() - lastBack < 2000) finish()
        else {
            lastBack = System.currentTimeMillis()
            toast(tr("Çıkmak için tekrar geri basın"))
        }
    }

    private fun showTab(n: Int) {
        placeVideo(n)
        if (n >= 2 && !background) player.pause()
        showPanels(n)
    }

    // Tek oynatıcı görünümü, açık sekmeye taşınır
    private fun placeVideo(n: Int) {
        val mini = n == 1 && player.currentMediaItem != null
        val target = if (mini) miniBox else stageBox
        if (view.parent !== target) {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            target.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
        }
        miniBox.visibility = if (mini) View.VISIBLE else View.GONE
    }

    private fun miniPlayer(): View {
        miniBox = FrameLayout(this)
        miniBox.visibility = View.GONE
        val close = button("✕") {
            player.stop()
            player.clearMediaItems()
            placeVideo(1)
        }
        miniBox.addView(close, FrameLayout.LayoutParams(dp(48), dp(48), android.view.Gravity.TOP or android.view.Gravity.END))
        miniBox.layoutParams = LinearLayout.LayoutParams(-1, dp(210))
        return miniBox
    }

    private fun showPanels(n: Int) = panels.forEachIndexed { i, p ->
        p.visibility = if (i == n) View.VISIBLE else View.GONE
        val item = (bars.last() as LinearLayout).getChildAt(i) as Button
        val value = android.util.TypedValue()
        theme.resolveAttribute(if (i == n) android.R.attr.colorAccent else android.R.attr.textColorSecondary, value, true)
        val color = if (value.resourceId != 0) getColor(value.resourceId) else value.data
        item.setTextColor(color)
        item.compoundDrawables[1]?.setTint(color)
        updateHeader()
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
            .setNegativeButton(tr("Tümünü sil")) { _, _ -> keep(key, emptyList()) }.show()
    }

    private fun settings(): View {
        val items = listOf<Pair<String, (() -> Unit)?>>(
            tr("Oynatma") to null,
            tr("Arka planda çalma (aç / kapat)") to { toggleBackground() },
            tr("Uyku zamanlayıcısı") to { sleep() },
            "İndirme yalnızca Wi‑Fi (aç / kapat)" to {
                val on = !prefs.getBoolean("wifi", false)
                prefs.edit().putBoolean("wifi", on).apply()
                toast(if (on) "Yalnızca Wi‑Fi açık" else "Yalnızca Wi‑Fi kapalı")
            },
            "Kayıt klasörü" to { folderMenu() },
            "Küçük pencere (aç / kapat)" to {
                val on = !prefs.getBoolean("pip", false)
                prefs.edit().putBoolean("pip", on).apply()
                toast(if (on) "Küçük pencere açık" else "Küçük pencere kapalı")
            },
            "Pil tasarrufundan muaf tut" to { batteryExemption() },
            tr("Güvenlik") to null,
            tr("Ebeveyn kilidi (aç / kapat)") to { lock() },
            tr("PIN değiştir") to { changePin() },
            tr("Tarayıcı gizliliği") to { privacy() },
            tr("Yedekleme") to null,
            tr("Yedekle") to { saveBackup.launch("prizma-yedek.json") },
            tr("Yedekten geri yükle") to { openBackup.launch(arrayOf("*/*")) },
            tr("Görünüm") to null,
            tr("Tema ve renk") to { themes() },
            tr("Açılış ekranı") to { startScreen() },
            "Dil / Language" to { language() },
            "Profil" to { profiles() },
            "Çocuk için günlük süre sınırı" to { childLimit() },
            tr("Destek") to null,
            "Son hata" to { showError() },
            tr("Veri kullanımı") to { toast("Son 30 günde yaklaşık " + monthlyUsage() / 1_048_576 + " MB kullanıldı (yalnızca Prizma üzerinden izlerken ölçülür)") }
        )
        val list = ListView(this)
        list.divider = null
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items.map { it.first }) {
            override fun areAllItemsEnabled() = false
            override fun isEnabled(position: Int) = items[position].second != null
            override fun getView(position: Int, old: View?, parent: android.view.ViewGroup): View {
                val title = items[position].second == null
                val v = label(items[position].first, if (title) 13f else 16f, 2)
                if (title) {
                    v.setTypeface(null, android.graphics.Typeface.BOLD)
                    v.alpha = 0.6f
                    v.setPadding(dp(20), dp(18), dp(20), dp(4))
                } else {
                    v.setBackgroundResource(R.drawable.card)
                    v.setPadding(dp(20), dp(16), dp(20), dp(16))
                }
                return v
            }
        }
        list.setOnItemClickListener { _, _, i, _ -> items[i].second?.invoke() }
        return list
    }

    private fun startScreen() {
        AlertDialog.Builder(this).setItems(arrayOf(tr("Oynatıcı"), tr("Kanallar"), tr("Tarayıcı"))) { _, i ->
            prefs.edit().putInt("start", i).apply()
            toast("Kaydedildi")
        }.show()
    }

    private fun changePin() {
        val pin = prefs.getString(Profiles.prefix(this) + "pin", null) ?: return toast("Önce ebeveyn kilidinden PIN belirleyin")
        ask("Eski PIN", "Yeni PIN") { x ->
            if (x[0] != pin || x[1].length < 4) toast("Eski PIN yanlış veya yeni PIN çok kısa")
            else { prefs.edit().putString(Profiles.prefix(this) + "pin", x[1]).apply(); toast("PIN değiştirildi") }
        }
    }

    private fun openChannel(c: Channel) {
        prefs.edit().putInt("count:" + c.url, prefs.getInt("count:" + c.url, 0) + 1).apply()
        playing = c.url
        prefs.edit().putString("last", c.url).apply()
        if (currentTab == 1) window.decorView.post { placeVideo(currentTab) } else tab(0)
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

    private fun batteryExemption() {
        val power = getSystemService(android.os.PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(packageName)) return toast("Zaten muaf")
        try {
            startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun toggleBackground() {
        background = !background
        prefs.edit().putBoolean("bg", background).apply()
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
        AlertDialog.Builder(this).setItems(minutes.map { if (it == 0) tr("Kapat") else "$it dakika" }.toTypedArray()) { _, i ->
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
                if (v === web && currentTab == 2) updateHeader()
                if (!incognito && url?.startsWith("http") == true) keep("history", listOf(url) + saved("history").filter { it != url })
            }
            override fun onPageStarted(v: WebView?, url: String?, icon: android.graphics.Bitmap?) { if (v === web) { home.visibility = View.GONE; captured.clear(); if (::capturedButton.isInitialized) capturedButton.text = "Yakalananlar (0)" } }
            override fun shouldInterceptRequest(v: WebView?, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url.toString()
                val host = r.url.host ?: ""
                if (ads.any { host == it || host.endsWith(".$it") })
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                if (listOf(".m3u8", ".mpd", ".mp4").any { r.url.path?.endsWith(it) == true || (it == ".m3u8" && it in u) } && v === web && u !in captured) {
                    val keep = r.requestHeaders.filterKeys { it.lowercase() in listOf("referer", "user-agent", "origin") }
                    Jobs.headers[u] = keep
                    CookieManager.getInstance().getCookie(u)?.let { Jobs.cookies[u] = it }
                    captured.add(u)
                    runOnUiThread { capturedButton.text = "Yakalananlar (${captured.size})" }
                }
                return null
            }
        }
        val tabView = web
        tabView.settings.setSupportMultipleWindows(true)
        tabView.settings.javaScriptCanOpenWindowsAutomatically = false
        applyDesktop(tabView)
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
            override fun onCreateWindow(v: WebView?, dialog: Boolean, gesture: Boolean, message: android.os.Message?): Boolean {
                toast("Açılır pencere engellendi")
                return false
            }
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
        renderHome()
        progress.visibility = View.GONE
        captured.clear()
        if (::capturedButton.isInitialized) capturedButton.text = "Yakalananlar (0)"
    }

    private fun showCaptured() {
        val links = captured.toList()
        if (links.isEmpty()) return toast("Henüz yayın yakalanmadı. Sayfadaki videoyu başlatın.")
        toast("Yayınlar inceleniyor…")
        thread {
            val labels = HashMap<String, String>()
            val children = HashSet<String>()
            for (u in links) runCatching {
                if (".m3u8" !in u) return@runCatching
                val text = openUrl(u, Jobs.headers[u].orEmpty()).inputStream.bufferedReader().use { it.readText() }
                if ("#EXT-X-STREAM-INF" !in text) return@runCatching
                labels[u] = "★ Ses + Görüntü (ana bağlantı)"
                val refs = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") } +
                    Regex("URI=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }
                refs.forEach { children.add(java.net.URL(java.net.URL(u), it).toString()) }
            }
            val shownLinks = links.filter { it in labels || it !in children }.sortedByDescending { it in labels }
            val names = shownLinks.map { (labels[it] ?: it.substringBefore('?').substringAfterLast('/')) + "\n" + (Uri.parse(it).host ?: "") }
            runOnUiThread {
                AlertDialog.Builder(this).setTitle("Yakalanan yayınlar").setItems(names.toTypedArray()) { _, i -> actions(shownLinks[i]) }.show()
            }
        }
    }

    private fun actions(u: String) {
        val items = arrayOf(tr("▶ Prizma'da izle"), tr("● İzle ve kaydet"), tr("⇩ İndir / Kaydet"), tr("↗ Başka oynatıcıda aç"), tr("⧉ Bağlantıyı kopyala"))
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

    private fun applyDesktop(w: WebView) {
        val on = prefs.getBoolean("desktop", false)
        w.settings.userAgentString = if (on) "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36" else null
        w.settings.useWideViewPort = on
        w.settings.loadWithOverviewMode = on
        w.settings.builtInZoomControls = on
        w.settings.displayZoomControls = false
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
        AlertDialog.Builder(this).setMessage("$name indirilsin mi?").setNegativeButton(tr("Vazgeç"), null)
            .setPositiveButton("İndir") { _, _ ->
                val r = android.app.DownloadManager.Request(Uri.parse(url))
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .addRequestHeader("User-Agent", agent)
                    .setAllowedOverMetered(!prefs.getBoolean("wifi", false))
                CookieManager.getInstance().getCookie(url)?.let { r.addRequestHeader("Cookie", it) }
                if (Build.VERSION.SDK_INT >= 29) r.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name)
                else r.setDestinationInExternalFilesDir(this, null, name)
                (getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(r)
                toast("İndirme başladı")
            }.show()
    }

    private fun stage() = FrameLayout(this).apply {
        stageBox = this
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
        val items = arrayOf(tr("Ekran oranı"), tr("Altyazı dosyası yükle"), tr("Ekranı kilitle"), tr("Ekolayzır"), tr("Ses güçlendirme"), tr("Müzik kitaplığı"), tr("Televizyona yansıt"), "Geri sar")
        AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> aspect()
                1 -> pickSubtitle.launch(arrayOf("*/*"))
                2 -> { fullscreen(true); view.useController = false; shield.visibility = View.VISIBLE }
                3 -> equalize()
                4 -> amplify()
                5 -> openLibrary()
                7 -> rewind()
                else -> try { startActivity(Intent(android.provider.Settings.ACTION_CAST_SETTINGS)) }
                    catch (e: Exception) { toast("Bu telefonda yansıtma ayarı açılamadı") }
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

    private fun showError() {
        val text = lastError(this).ifEmpty { "Kayıtlı hata yok" }
        AlertDialog.Builder(this).setTitle("Son hata").setMessage(text).setPositiveButton("Kopyala") { _, _ ->
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Hata", text))
        }.setNegativeButton("Kapat", null).show()
    }

    private fun profiles() {
        val current = prefs.getString("profile", "") ?: ""
        val list = listOf("Ana profil") + Profiles.list(this)
        val items = list + "+ Yeni profil ekle"
        AlertDialog.Builder(this).setTitle("Profil: " + (if (current.isEmpty()) "Ana profil" else current))
            .setItems(items.toTypedArray()) { _, i ->
                if (i < list.size) {
                    Profiles.switch(this, if (i == 0) "" else list[i])
                    unlocked = false
                    reload()
                    filter()
                    toast("Profil: ${list[i]}")
                } else ask("Profil adı") { x -> if (x[0].isNotEmpty()) { Profiles.switch(this, x[0]); reload(); toast("Profil eklendi") } }
            }.show()
    }

    private fun childLimit() {
        val minutes = listOf(0, 30, 60, 90, 120, 180)
        AlertDialog.Builder(this).setItems(minutes.map { if (it == 0) "Sınır yok" else "$it dakika/gün" }.toTypedArray()) { _, i ->
            prefs.edit().putInt(Profiles.prefix(this) + "limit", minutes[i]).apply()
            toast("Kaydedildi")
        }.show()
    }

    private fun language() {
        AlertDialog.Builder(this).setItems(arrayOf("Türkçe", "English")) { _, i ->
            prefs.edit().putString("lang", if (i == 1) "en" else "tr").apply()
            recreate()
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
        } else if ((code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) && retries < 3) {
            retries++
            toast("Yeniden bağlanılıyor ($retries/3)")
            timer.postDelayed({ if (player.currentMediaItem === item) player.prepare() }, 3000)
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

    private fun playRecording(file: File) {
        play(Uri.fromFile(file))
        val audio = File(file.parentFile, file.nameWithoutExtension + ".ses")
        if (!audio.exists()) return
        val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this)
        player.setMediaSource(androidx.media3.exoplayer.source.MergingMediaSource(
            factory.createMediaSource(MediaItem.fromUri(Uri.fromFile(file))),
            factory.createMediaSource(MediaItem.fromUri(Uri.fromFile(audio)))))
        player.prepare()
        player.play()
    }

    private fun tvGuide() {
        val now = System.currentTimeMillis()
        val from = now - now % 1_800_000
        val items = shown.filter { !epg[it.id].isNullOrEmpty() }.take(50)
        if (items.isEmpty()) return toast("Bu kategoride rehber bilgisi yok")
        val names = column()
        val rows = column()
        val format = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar)
        for (c in items) {
            names.addView(label(c.name, 13f, 2), LinearLayout.LayoutParams(dp(96), dp(72)))
            val line = LinearLayout(this)
            var at = from
            for (p in epg[c.id].orEmpty().sortedBy { it.start }) {
                if (p.end <= at || at >= from + 43_200_000) continue
                if (p.start > at) line.addView(View(this), LinearLayout.LayoutParams(dp(((p.start - at) / 60_000 * 4).toInt()), dp(72)))
                val begin = maxOf(p.start, at)
                val cell = button("${format.format(p.start)}\n${p.title}") { dialog.dismiss(); openChannel(c) }
                cell.maxLines = 3
                line.addView(cell, LinearLayout.LayoutParams(dp(((p.end - begin) / 60_000 * 4).toInt()), dp(72)))
                at = p.end
            }
            rows.addView(line)
        }
        val table = LinearLayout(this)
        table.addView(names)
        table.addView(android.widget.HorizontalScrollView(this).apply { addView(rows) })
        val scroll = android.widget.ScrollView(this)
        scroll.fitsSystemWindows = true
        scroll.addView(table)
        dialog.setContentView(scroll)
        dialog.show()
    }

    private fun rewind() {
        if (!player.isCurrentMediaItemSeekable) return toast("Bu yayın geri sarmaya izin vermiyor")
        val minutes = listOf(1, 3, 5, 10)
        AlertDialog.Builder(this).setItems(minutes.map { "$it dakika geri" }.toTypedArray()) { _, i ->
            player.seekTo(maxOf(0L, player.currentPosition - minutes[i] * 60_000L))
        }.show()
    }

    private fun remind(c: Channel, p: Programme) {
        val at = p.start - 120_000
        if (at < System.currentTimeMillis()) return toast("Program başlamış veya başlamak üzere")
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val intent = Intent(this, ReminderReceiver::class.java).setData(Uri.parse("remind:$at${c.url}")).putExtra("title", "${c.name}: ${p.title}")
        val pending = android.app.PendingIntent.getBroadcast(this, 0, intent, android.app.PendingIntent.FLAG_IMMUTABLE)
        getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pending)
        toast("Hatırlatma kuruldu")
    }

    private fun notifyScan(name: String, ok: Boolean) {
        if (ok) return
        if (Build.VERSION.SDK_INT >= 26) getSystemService(android.app.NotificationManager::class.java)
            .createNotificationChannel(android.app.NotificationChannel("scan", "Liste kontrolü", android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(this, "scan") else android.app.Notification.Builder(this)
        val open = android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        getSystemService(android.app.NotificationManager::class.java).notify(name.hashCode(),
            b.setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle("Prizma")
                .setContentText("$name listesi güncellenemedi, kontrol edin").setContentIntent(open).setAutoCancel(true).build())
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

    private fun trackUsage() {
        val day = System.currentTimeMillis() / 86_400_000L
        val key = "usage:$day"
        val before = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
        if (usageStart > 0) prefs.edit().putLong(key, prefs.getLong(key, 0L) + maxOf(0L, before - usageStart)).apply()
        usageStart = before
    }

    private fun monthlyUsage(): Long {
        val now = System.currentTimeMillis() / 86_400_000L
        var total = 0L
        for (d in now - 30..now) total += prefs.getLong("usage:$d", 0L)
        return total
    }

    private fun savePosition() {
        trackUsage()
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
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                if (!full || e1 == null || Math.abs(e2.x - e1.x) < dp(80) || Math.abs(vx) < Math.abs(vy)) return false
                val at = shown.indexOfFirst { it.url == playing }
                val c = if (at < 0) null else shown.getOrNull(if (vx < 0) at + 1 else at - 1)
                if (c != null) { openChannel(c); upNext(c); toast(c.name) }
                return true
            }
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
        retries = 0
        savePosition()
        http.setDefaultRequestProperties(Jobs.headers[uri.toString()].orEmpty())
        trackUsage()
        player.setMediaItem(MediaItem.fromUri(uri), prefs.getLong("pos:$uri", 0L))
        player.prepare()
        player.play()
    }

    private fun ask(vararg hints: String, done: (List<String>) -> Unit) {
        val fields = hints.map { input(it) }
        AlertDialog.Builder(this).setView(column(*fields.toTypedArray()))
            .setPositiveButton(tr("Tamam")) { _, _ -> done(fields.map { it.value() }) }
            .setNegativeButton(tr("Vazgeç"), null).show()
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
        loading.visibility = View.GONE
        AlertDialog.Builder(this).setTitle(tr("Liste yüklenemedi")).setMessage(message).setPositiveButton(tr("Tamam"), null).show()
    }

    private fun load(name: String, src: String = "", source: () -> String) {
        loading.visibility = View.VISIBLE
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
                    prefs.edit().putString("current", "$name.m3u").putString("src:$name.m3u", src).apply()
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
            if (line.startsWith("#EXTGRP:")) group = line.substringAfter(':').trim()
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
                if (!webPage) out.add(Channel(name, if (group == "Diğer") guess(name) else group, line, id, catchup, logo))
                if (options.isNotEmpty()) Jobs.headers[line] = options.toMap()
                options.clear()
                name = ""
            }
        }
        return out
    }

    private fun show(list: List<Channel>) {
        showLastCard(list)
        loading.visibility = View.GONE
        channels = list
        epg = mapOf()
        val header = current().takeIf { it.exists() }?.useLines { it.firstOrNull() } ?: ""
        Regex("(?:url-tvg|x-tvg-url)=\"([^\",]+)").find(header)?.let { guide(it.groupValues[1]) }
        groupSel = "Tümü"
        filter()
    }

    private fun pkey(key: String) = if (key in listOf("fav", "recent")) Profiles.prefix(this) + key else key

    private fun saved(key: String) = prefs.getString(pkey(key), "")!!.split("\n").filter { it.isNotEmpty() }

    private fun filter() {
        val hidden = if (prefs.getBoolean("hideDead", false)) deadChannels(this).toSet() else emptySet()
        val visible = channels.filter { (unlocked || !adult.containsMatchIn(it.group + " " + it.name)) && kind(it) == typeSel && it.url !in hidden }
        renderChips(listOf("Tümü", "Favoriler", "Son izlenenler", "Sık izlenen") + visible.map { it.group }.distinct().sorted())
        val base = when (groupSel) {
            "Tümü" -> visible
            "Sık izlenen" -> visible.filter { prefs.getInt("count:" + it.url, 0) > 0 }.sortedByDescending { prefs.getInt("count:" + it.url, 0) }.take(30)
            "Favoriler" -> saved("fav").toSet().let { f -> visible.filter { it.url in f } }
            "Son izlenenler" -> saved("recent").mapNotNull { u -> visible.find { it.url == u } }
            else -> visible.filter { it.group == groupSel }
        }
        shown = base.filter { it.name.contains(search.value(), ignoreCase = true) }
        if (typeSel == 3) shown = shown.distinctBy { episode(it)?.groupValues?.get(1) ?: it.name }
        grid.numColumns = if (typeSel == 1) 1 else 3
        empty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        adapter.clear()
        adapter.addAll(shown.map { c -> (if (typeSel == 3) episode(c)?.groupValues?.get(1) else null) ?: now(c.id)?.let { "${c.name}\n▶ $it" } ?: c.name })
    }

    private fun chip(label: String, selected: Boolean, action: () -> Unit): Button {
        val b = if (selected) primary(label, action) else button(label, action)
        b.textSize = 12f
        b.minHeight = dp(34)
        b.minimumHeight = dp(34)
        b.setPadding(dp(14), 0, dp(14), 0)
        return b
    }

    private fun renderChips(names: List<String>) {
        chips.removeAllViews()
        names.forEach { n -> chips.addView(chip(tr(n), n == groupSel) { groupSel = n; filter() }, LinearLayout.LayoutParams(-2, -2)) }
        typeBar.removeAllViews()
        listOf(tr("Canlı TV"), tr("Filmler"), tr("Diziler")).forEachIndexed { i, n ->
            typeBar.addView(chip(n, typeSel == i + 1) { typeSel = i + 1; groupSel = "Tümü"; filter() }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun typeRow() = LinearLayout(this).also { typeBar = it }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun icon(res: Int, action: () -> Unit) = android.widget.ImageButton(this).apply {
        setImageResource(res)
        setColorFilter(0xFFFFFFFF.toInt())
        setBackgroundColor(0x66000000)
        minimumHeight = dp(48)
        setOnClickListener { action() }
    }

    private fun label(t: String, size: Float, lines: Int = 1) = TextView(this).apply {
        text = t
        textSize = size
        maxLines = lines
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun card(position: Int): View {
        val c = shown[position]
        val poster = typeSel != 1
        val image = android.widget.ImageView(this)
        image.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        val bitmap = logos.get(c.logo)
        if (bitmap != null) image.setImageBitmap(bitmap) else {
            image.setImageResource(R.drawable.i_tv)
            image.alpha = 0.4f
            if (c.logo.startsWith("http") && asked.add(c.logo)) loadLogo(c.logo)
        }
        val box = LinearLayout(this)
        box.setBackgroundResource(R.drawable.card)
        box.setPadding(dp(16), dp(12), dp(16), dp(12))
        box.gravity = android.view.Gravity.CENTER_VERTICAL
        if (poster) {
            box.orientation = LinearLayout.VERTICAL
            box.addView(image, LinearLayout.LayoutParams(-1, dp(150)))
            box.addView(label(adapter.getItem(position) ?: c.name, 12f, 2))
            return box
        }
        box.addView(image, LinearLayout.LayoutParams(dp(56), dp(56)))
        val text = column(label(c.name, 16f))
        text.setPadding(dp(12), 0, dp(8), 0)
        val time = System.currentTimeMillis()
        epg[c.id]?.firstOrNull { time >= it.start && time < it.end }?.let { p ->
            text.addView(label(p.title, 13f))
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            bar.progress = ((time - p.start) * 100 / (p.end - p.start)).toInt()
            text.addView(bar, LinearLayout.LayoutParams(-1, dp(6)))
        }
        box.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        val star = label(if (c.url in saved("fav")) "★" else "☆", 26f)
        star.setPadding(dp(12), dp(8), dp(4), dp(8))
        star.isFocusable = false
        star.setOnClickListener { favorite(c.url) }
        box.addView(star)
        return box
    }

    private fun upNext(c: Channel) {
        val at = shown.indexOfFirst { it.url == c.url }
        next = if (at < 0) emptyList() else shown.drop(at + 1).take(20)
        nextAdapter.clear()
        nextAdapter.addAll(next.map { it.name })
    }

    private fun renderHome() {
        val marks = saved("marks")
        val names = marks.map { Uri.parse(it).host ?: it }
        home.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names.ifEmpty { listOf("Yer imi ekleyince burada görünür") })
        home.setOnItemClickListener { _, _, i, _ -> marks.getOrNull(i)?.let { home.visibility = View.GONE; web.loadUrl(it) } }
        home.numColumns = if (marks.isEmpty()) 1 else 3
        home.visibility = if (web.url == null) View.VISIBLE else View.GONE
    }

    private fun sheet(vararg items: Triple<String, Int, () -> Unit>) {
        val dialog = android.app.Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val box = column()
        box.setPadding(dp(8), dp(12), dp(8), dp(12))
        for ((text, image, action) in items) {
            val row = label(tr(text), 16f)
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(image, 0, 0, 0)
            row.compoundDrawablesRelative[0]?.mutate()?.setTint(row.currentTextColor)
            row.compoundDrawablePadding = dp(20)
            row.gravity = android.view.Gravity.CENTER_VERTICAL
            row.setPadding(dp(20), dp(14), dp(20), dp(14))
            row.setBackgroundResource(R.drawable.btn)
            row.isFocusable = true
            row.setOnClickListener { dialog.dismiss(); action() }
            box.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val scroll = android.widget.ScrollView(this)
        scroll.addView(box)
        dialog.setContentView(scroll)
        dialog.show()
        dialog.window?.setLayout(-1, -2)
        dialog.window?.setGravity(android.view.Gravity.BOTTOM)
    }

    private fun welcomeCards(): View {
        lastCard = button(tr("Son kanal")) {}
        lastCard.visibility = View.GONE
        welcome = column(primary(tr("Bağlantı aç")) { openLink() },
            button(tr("Dosya aç")) { pickMedia.launch(arrayOf("video/*", "audio/*")) }, lastCard)
        welcome.gravity = android.view.Gravity.CENTER
        welcome.setPadding(dp(32), 0, dp(32), 0)
        for (n in 0 until welcome.childCount) welcome.getChildAt(n).minimumHeight = dp(64)
        return welcome
    }

    private fun openLink() = ask(tr("Bağlantı aç")) { u -> if (u[0].isNotEmpty()) watch(u[0]) }

    private fun showLastCard(list: List<Channel>) {
        val last = prefs.getString("last", "")
        val c = list.firstOrNull { it.url == last && !adult.containsMatchIn(it.group + " " + it.name) }
        lastCard.visibility = if (c == null) View.GONE else View.VISIBLE
        if (c != null) {
            lastCard.text = tr("Son kanal") + ": " + c.name
            lastCard.setOnClickListener { openChannel(c); upNext(c) }
        }
    }

    private fun updateHeader() {
        val names = listOf("Oynatıcı", "Kanallar", "Tarayıcı", "Ayarlar")
        val back = tabHistory.isNotEmpty() || (currentTab == 2 && web.canGoBack())
        header?.text = (if (back) "‹  " else "") + tr(names.getOrElse(currentTab) { "Oynatıcı" })
    }

    private fun checkList() {
        val files = listDir.listFiles()?.toList().orEmpty()
        val items = mutableListOf("Dosyadan bağlantı tara (.txt)", "Yapıştırarak tara")
        if (files.isNotEmpty()) {
            items.add("Kayıtlı listelerimi kontrol et")
            items.add(if (prefs.getBoolean("hideDead", false)) "Ölü kanalları gizlemeyi kapat" else "Ölü kanalları gizle")
        }
        AlertDialog.Builder(this).setTitle(tr("IPTV Check")).setItems(items.toTypedArray()) { _, i ->
            when (i) {
                0 -> pickCheckList.launch(arrayOf("*/*"))
                1 -> ask("Bağlantıları yapıştırın (her satıra bir tane)") { x -> scanText(x[0]) }
                2 -> if (files.isNotEmpty()) checkAllLists(files)
                3 -> {
                    val on = !prefs.getBoolean("hideDead", false)
                    prefs.edit().putBoolean("hideDead", on).apply()
                    filter()
                    toast(if (on) "Ölü kanallar gizleniyor" else "Ölü kanallar gösteriliyor")
                }
            }
        }.show()
    }

    private fun scanList(uri: Uri) = thread {
        val text = runCatching { decodeText(contentResolver.openInputStream(uri)!!.use { it.readBytes() }) }.getOrNull()
        runOnUiThread { if (text == null) toast("Dosya okunamadı") else scanText(text) }
    }

    private fun scanText(text: String) {
        val links = Regex("https?://\\S+").findAll(text).map { it.value.trim().trimEnd(',', ';') }.distinct().toList()
        if (links.isEmpty()) return toast("Metinde bağlantı bulunamadı")
        val progress = AlertDialog.Builder(this).setTitle("Taranıyor (0/${links.size})").setCancelable(false).create()
        progress.show()
        var stop = false
        progress.setOnDismissListener { stop = true }
        thread {
            val working = java.util.Collections.synchronizedList(mutableListOf<String>())
            val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val futures = links.map { link ->
                pool.submit {
                    if (!stop && runCatching {
                        val c = openUrl(link)
                        val ok = c.responseCode < 400
                        c.disconnect()
                        ok
                    }.getOrDefault(false)) working.add(link)
                    val n = done.incrementAndGet()
                    runOnUiThread { if (!stop) progress.setTitle("Taranıyor ($n/${links.size})") }
                }
            }
            futures.forEach { it.get() }
            pool.shutdown()
            runOnUiThread {
                progress.dismiss()
                if (working.isEmpty()) return@runOnUiThread toast("Çalışan bağlantı bulunamadı")
                val checked = BooleanArray(working.size) { true }
                AlertDialog.Builder(this).setTitle("Çalışan bağlantılar (${working.size})")
                    .setMultiChoiceItems(working.map { it.substringAfter("://").take(60) }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
                    .setPositiveButton("Listeye ekle") { _, _ ->
                        val chosen = working.filterIndexed { i, _ -> checked[i] }
                        if (chosen.isEmpty()) return@setPositiveButton
                        val name = "Kontrol-${System.currentTimeMillis() / 1000}"
                        val m3u = buildString {
                            append("#EXTM3U\n")
                            chosen.forEach { append("#EXTINF:-1,").append(it.substringAfter("://").take(40)).append("\n").append(it).append("\n") }
                        }
                        File(listDir, "$name.m3u").writeText(m3u)
                        prefs.edit().putString("current", "$name.m3u").apply()
                        reload()
                        toast("${chosen.size} bağlantı eklendi")
                    }.setNegativeButton(tr("Vazgeç"), null).show()
            }
        }
    }

    private fun channelMenu() = sheet(
        Triple("IPTV Check", R.drawable.i_down) { checkList() },
        Triple("Liste ekle", R.drawable.i_file) { addList() },
        Triple("Listelerim", R.drawable.i_lib) { lists() },
        Triple("Program rehberi ekle", R.drawable.i_down) { ask("XMLTV rehber bağlantısı") { u -> guide(u[0]) } },
        Triple("Zamanlanmış kayıtlar", R.drawable.i_rec) { planned() },
        Triple("TV rehberi", R.drawable.i_tv) { tvGuide() })

    private fun guess(name: String): String {
        val n = name.lowercase(java.util.Locale("tr"))
        val groups = mapOf("Haber" to listOf("haber", "news", "cnn"), "Spor" to listOf("spor", "sport"),
            "Çocuk" to listOf("çocuk", "kids", "cartoon", "minika"), "Müzik" to listOf("müzik", "music", "power", "kral"),
            "Belgesel" to listOf("belgesel", "documentary", "discovery"), "Sinema" to listOf("sinema", "cinema", "movie"),
            "Dini" to listOf("diyanet", "semerkand"))
        return groups.entries.firstOrNull { e -> e.value.any { it in n } }?.key ?: "Diğer"
    }

    private fun label(address: String) = (Uri.parse(address).host ?: "Liste") + "-" + (address.hashCode() and 0xffff)

    private fun kind(c: Channel) = when {
        "/series/" in c.url -> 3
        "/movie/" in c.url || c.url.startsWith("stalker://vod/") || c.url.endsWith(".mp4") || c.url.endsWith(".mkv") -> 2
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
            .setItems(items.map { "${format.format(it.start)} - ${format.format(it.end)}  ${it.title}" }.toTypedArray()) { _, i -> remind(c, items[i]) }
            .setPositiveButton(tr("Kapat"), null).show()
    }

    private fun plan(c: Channel) {
        if (c.url.startsWith("stalker://")) return toast("Stalker kanallarında zamanlı kayıt desteklenmiyor")
        val time = java.util.Calendar.getInstance()
        android.app.TimePickerDialog(this, { _, h, m ->
            time.set(java.util.Calendar.HOUR_OF_DAY, h)
            time.set(java.util.Calendar.MINUTE, m)
            time.set(java.util.Calendar.SECOND, 0)
            if (time.timeInMillis < System.currentTimeMillis()) time.add(java.util.Calendar.DATE, 1)
            ask(tr("Süre (dakika)")) { x ->
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
                val ok = Plans.add(this, c.name, c.url, time.timeInMillis, x[0].toIntOrNull() ?: 60)
                toast(if (ok) tr("Kayıt zamanlandı") else "Ayarlardan alarm izni verin")
            }
        }, time.get(java.util.Calendar.HOUR_OF_DAY), time.get(java.util.Calendar.MINUTE), true).show()
    }

    private fun planned() {
        val list = Plans.all(this)
        if (list.isEmpty()) return toast("Zamanlanmış kayıt yok")
        val format = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())
        val names = list.map { "${format.format(it.getLong("time"))}  ${it.getString("name")} (${it.getInt("minutes")} dk)" }
        AlertDialog.Builder(this).setTitle("İptal etmek için dokunun").setItems(names.toTypedArray()) { _, i ->
            Plans.cancel(this, list[i])
            toast("İptal edildi")
        }.show()
    }

    private fun presets() {
        val items = listOf(
            "Ücretsiz TV (dünya)" to "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
            "Radyo Türkiye" to "https://de1.api.radio-browser.info/m3u/stations/bycountrycodeexact/TR?hidebroken=true&order=clickcount&reverse=true&limit=200"
        )
        AlertDialog.Builder(this).setItems(items.map { it.first }.toTypedArray()) { _, i ->
            load(items[i].first, items[i].second) { fetch(items[i].second) }
        }.show()
    }

    private fun lists() {
        val files = listDir.listFiles()?.toList().orEmpty()
        if (files.isEmpty()) return toast("Kayıtlı liste yok")
        val names = files.map { it.nameWithoutExtension } + listOf("✎ Seçili listeyi adlandır", "⟳ Seçili listeyi güncelle", "✕ Seçili listeyi sil")
        AlertDialog.Builder(this).setItems(names.toTypedArray()) { _, i ->
            val file = current()
            when (i - files.size) {
                0 -> ask("Yeni ad") { x ->
                    val target = File(listDir, x[0].replace("/", "-") + ".m3u")
                    if (x[0].isEmpty() || target.exists() || !file.renameTo(target)) toast("Bu ad kullanılamıyor")
                    else prefs.edit().putString("current", target.name)
                        .putString("src:" + target.name, prefs.getString("src:" + file.name, "")).remove("src:" + file.name).apply()
                }
                1 -> refresh(true)
                2 -> {
                    file.delete()
                    listDir.listFiles()?.firstOrNull()?.let { prefs.edit().putString("current", it.name).apply() }
                    reload()
                }
                3 -> { prefs.edit().putString("current", files[i].name).apply(); reload(); refresh(false) }
                else -> {}
            }
            Unit
        }.show()
    }

    private fun checkAllLists(files: List<File>) {
        val progress = AlertDialog.Builder(this).setTitle(tr("Kontrol ediliyor…")).setCancelable(false).create()
        progress.show()
        thread {
            val results = files.map { file ->
                val source = prefs.getString("src:" + file.name, "") ?: ""
                val channels = runCatching { parse(decodeText(file.readBytes())) }.getOrDefault(emptyList())
                val start = System.currentTimeMillis()
                val alive = if (source.isEmpty()) channels.isNotEmpty() else runCatching {
                    val c = openUrl(source)
                    val ok = c.responseCode < 400
                    c.disconnect()
                    ok && channels.isNotEmpty()
                }.getOrDefault(false)
                val ms = System.currentTimeMillis() - start
                val sample = channels.filter { !it.url.startsWith("stalker://") }.shuffled().take(8)
                val deadUrls = mutableListOf<String>()
                val dead = sample.count { ch ->
                    val ok = runCatching {
                        val c = openUrl(ch.url, Jobs.headers[ch.url].orEmpty())
                        val result = c.responseCode < 400
                        c.disconnect()
                        result
                    }.getOrDefault(false)
                    if (!ok) deadUrls.add(ch.url)
                    !ok
                }
                if (prefs.getBoolean("hideDead", false)) markDead(this, deadUrls)
                Scans.add(this, file.name, alive, channels.size, dead, ms)
                Triple(file, alive, Triple(channels.size, dead, sample.size)) to ms
            }
            runOnUiThread {
                progress.dismiss()
                val names = results.map { (t, ms) ->
                    val (file, alive, counts) = t
                    val (total, dead, sampled) = counts
                    val trend = Scans.trend(this, file.name)
                    (if (alive) "✓" else "✕") + " ${file.nameWithoutExtension}  •  $total kanal" +
                        (if (sampled > 0) "  •  örneklemede $dead/$sampled ölü" else "") + "  •  ${ms} ms" +
                        (if (trend.isNotEmpty()) "\n$trend" else "")
                }
                AlertDialog.Builder(this).setTitle("Sonuç: ${results.count { it.first.second }} / ${results.size} aktif")
                    .setItems(names.toTypedArray()) { _, i -> prefs.edit().putString("current", results[i].first.first.name).apply(); reload() }
                    .setNeutralButton("Dışa aktar") { _, _ -> exportScan(results.map { it.first }) }
                    .setPositiveButton(tr("Kapat"), null).show()
            }
        }
    }

    private fun exportScan(rows: List<Triple<File, Boolean, Triple<Int, Int, Int>>>) {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        val text = buildString {
            append("Prizma IPTV Check — ${format.format(java.util.Date())}\n\n")
            rows.forEach { (file, alive, counts) ->
                val (total, dead, sampled) = counts
                append((if (alive) "AKTİF" else "PASİF") + "  ${file.nameWithoutExtension}  —  $total kanal")
                if (sampled > 0) append(", örneklemede $dead/$sampled ölü")
                append("\n")
            }
        }
        val file = File(cacheDir, "iptv-check.txt").apply { writeText(text) }
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", file)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Paylaş"))
    }

    private fun refresh(force: Boolean) {
        val file = current()
        val source = prefs.getString("src:" + file.name, "") ?: ""
        if (source.isEmpty()) {
            if (force) toast("Bu liste güncellenemiyor. Bağlantıyla yeniden ekleyin.")
        } else if (force || System.currentTimeMillis() - file.lastModified() > 86_400_000L) {
            val before = file.nameWithoutExtension
            thread {
                val ok = runCatching { fetch(source) }.map { it.isNotEmpty() }.getOrDefault(false)
                if (!ok && Build.VERSION.SDK_INT >= 33) {} // izin ayrı akışta istenir
                if (!ok) notifyScan(before, false)
            }
            load(file.nameWithoutExtension, source) { fetch(source) }
        }
    }

    private fun lock() {
        if (unlocked) { unlocked = false; filter(); return toast("Kilitlendi") }
        val pin = prefs.getString(Profiles.prefix(this) + "pin", null)
        ask(if (pin == null) "Yeni PIN belirleyin" else "PIN") { x ->
            if (x[0].length < 4) toast("PIN en az 4 karakter olmalı")
            else if (pin == null) { prefs.edit().putString(Profiles.prefix(this) + "pin", x[0]).apply(); toast("PIN kaydedildi") }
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
            o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 240)
            o.inJustDecodeBounds = false
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)?.let {
                logos.put(url, it)
                runOnUiThread { adapter.notifyDataSetChanged() }
            }
        }
    }

    private fun pinShortcut(c: Channel) {
        if (Build.VERSION.SDK_INT < 26) return toast("Bu telefon kısayolu desteklemiyor")
        val manager = getSystemService(android.content.pm.ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) return toast("Ana ekran kısayolu desteklenmiyor")
        val intent = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(c.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val shortcut = android.content.pm.ShortcutInfo.Builder(this, "ch_" + c.url.hashCode())
            .setShortLabel(c.name.take(10)).setLongLabel(c.name).setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.i_tv))
            .setIntent(intent).build()
        manager.requestPinShortcut(shortcut, null)
    }

    private fun favorite(url: String) {
        val fav = saved("fav")
        val added = url !in fav
        prefs.edit().putString(pkey("fav"), (if (added) fav + url else fav - url).joinToString("\n")).apply()
        toast(if (added) tr("Favorilere eklendi") else tr("Favorilerden çıkarıldı"))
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
        val box = column()
        box.setPadding(dp(16), dp(8), dp(16), dp(8))
        val handler = android.os.Handler(mainLooper)
        val previous = HashMap<Int, Long>()
        var shownState = ""
        val views = HashMap<Int, Pair<TextView, ProgressBar>>()
        val update = object : Runnable {
            override fun run() {
                val tasks = Jobs.tasks.values.sortedBy { it.id }
                val state = tasks.joinToString { "${it.id}:${it.paused}" } + Jobs.results.size
                if (state != shownState || box.childCount == 0) {
                    shownState = state
                    box.removeAllViews()
                    views.clear()
                    for (t in tasks) {
                        val text = label(t.name, 14f, 2)
                        val bar = ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal)
                        views[t.id] = text to bar
                        fun send(a: String) = startService(Intent(this@MainActivity, Jobs::class.java).setAction(a).putExtra("id", t.id))
                        box.addView(text)
                        box.addView(bar)
                        box.addView(row(button(tr(if (t.paused) "Devam" else "Duraklat")) { send("pause") }, button(tr("Durdur")) { send("stop") }))
                    }
                    Jobs.results.take(20).forEach { box.addView(label(it, 13f, 3)) }
                    val manager = getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager
                    manager.query(android.app.DownloadManager.Query())?.use {
                        while (it.moveToNext()) {
                            val title = it.getString(it.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TITLE))
                            val ok = it.getInt(it.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS)) == android.app.DownloadManager.STATUS_SUCCESSFUL
                            box.addView(label(title + (if (ok) " ✓" else " …") + " (" + tr("Tarayıcı") + ")", 13f, 2))
                        }
                    }
                    box.addView(label("Boş alan: " + getExternalFilesDir(null)!!.usableSpace / 1_048_576 + " MB", 13f))
                    if (box.childCount == 0) box.addView(label(tr("İndirme yok"), 14f))
                }
                for (t in tasks) {
                    val (text, bar) = views[t.id] ?: continue
                    val speed = t.bytes - (previous[t.id] ?: t.bytes)
                    previous[t.id] = t.bytes
                    text.text = "${t.name}\n${t.bytes / 1_048_576} MB  •  ${speed.coerceAtLeast(0) / 1024} KB/s" + (if (t.percent >= 0) "  •  %${t.percent}" else "")
                    bar.isIndeterminate = t.percent < 0 && !t.paused
                    bar.progress = t.percent.coerceAtLeast(0)
                }
                handler.postDelayed(this, 1000)
            }
        }
        val scroll = android.widget.ScrollView(this)
        scroll.addView(box)
        AlertDialog.Builder(this).setTitle(tr("İndirmeler")).setView(scroll).setPositiveButton(tr("Kapat"), null)
            .setOnDismissListener { handler.removeCallbacks(update) }.show()
        update.run()
    }

    private fun job(u: String) {
        val channel = channels.firstOrNull { it.url == playing }
        Jobs.names[u] = if (channel != null && address.value() == u) channel.name else web.title?.ifEmpty { null } ?: "kayit"
        if (getExternalFilesDir(null)!!.usableSpace < 500_000_000L) toast("Dikkat: depolama alanı az")
        if (getExternalFilesDir(null)!!.usableSpace < 100_000_000L) return toast("Yeterli depolama alanı yok")
        if (!u.substringBefore('?').endsWith(".m3u8")) return startJob(u)
        thread {
            val variants = runCatching {
                val lines = openUrl(u, Jobs.headers[u].orEmpty()).inputStream.bufferedReader().use { it.readLines() }
                lines.filter { it.startsWith("#EXT-X-STREAM-INF") }.mapNotNull { line ->
                    val rate = Regex("[:,]BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLong() ?: return@mapNotNull null
                    val size = Regex("RESOLUTION=\\d+x(\\d+)").find(line)?.groupValues?.get(1)
                    rate to ((if (size != null) "${size}p  •  " else "") + "${rate / 1000} kbps")
                }.sortedByDescending { it.first }
            }.getOrDefault(emptyList())
            runOnUiThread {
                if (variants.size < 2) startJob(u)
                else AlertDialog.Builder(this).setTitle("Kalite seçin").setItems(variants.map { it.second }.toTypedArray()) { _, i ->
                    Jobs.quality[u] = variants[i].first
                    startJob(u)
                }.show()
            }
        }
    }

    private fun startJob(u: String) {
        if (prefs.getBoolean("wifi", false) && isMetered(this)) toast("Wi‑Fi bağlanınca başlayacak")
        if (!u.startsWith("http")) return toast(tr("Bu bağlantı indirilemez"))
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val intent = Intent(this, Jobs::class.java).putExtra("url", u)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            toast(tr("Başladı. İndirme düğmesinden yönetebilirsiniz."))
        } catch (e: Exception) {
            saveError(this, android.util.Log.getStackTraceString(e))
            toast("Başlatılamadı. Ayarlar > Son hata bölümüne bakın.")
        }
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
        val files = getExternalFilesDir(null)?.listFiles()?.filter { it.isFile && it.extension != "ses" } ?: emptyList()
        if (files.isEmpty()) return toast(tr("Henüz kayıt yok"))
        AlertDialog.Builder(this).setItems(files.map { "${it.name}  (${it.length() / 1_048_576} MB)" }.toTypedArray()) { _, i ->
            AlertDialog.Builder(this).setItems(arrayOf(tr("Oynat"), tr("Kayıt klasörüne kopyala"), tr("Sil"))) { _, n ->
                when (n) {
                    0 -> playRecording(files[i])
                    1 -> export(files[i])
                    else -> { files[i].delete(); File(files[i].parentFile, files[i].nameWithoutExtension + ".ses").delete(); toast("Silindi") }
                }
                Unit
            }.show()
        }.show()
    }

    private fun export(file: File) {
        val chosen = prefs.getString("folder", "") != ""
        if (!chosen && Build.VERSION.SDK_INT < 29) return toast("Önce Ayarlar > Kayıt klasörü bölümünden klasör seçin")
        toast("Kopyalanıyor…")
        thread {
            val done = saveCopy(this, file)
            runOnUiThread { toast(if (done) "Kopyalandı" else "Kopyalanamadı. Kayıt klasörünü yeniden seçin.") }
        }
    }

    private fun folderMenu() {
        val current = prefs.getString("folder", "") ?: ""
        val name = if (current.isEmpty()) "Varsayılan" else Uri.decode(current.substringAfterLast('/'))
        AlertDialog.Builder(this).setTitle("Kayıt klasörü: $name")
            .setPositiveButton("Klasör seç") { _, _ -> pickFolder.launch(null) }
            .setNeutralButton("Varsayılan") { _, _ -> prefs.edit().remove("folder").apply() }
            .setNegativeButton(tr("Kapat"), null).show()
    }

    private fun fullscreen(on: Boolean) {
        if (on && currentTab == 1) {
            fromChannels = true
            currentTab = 0
            showTab(0)
        } else if (!on && fromChannels) {
            fromChannels = false
            currentTab = 1
            showTab(1)
        }
        full = on
        bars.forEach { it.visibility = if (on) View.GONE else View.VISIBLE }
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.decorView.systemUiVisibility = if (on)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!background && prefs.getBoolean("pip", false) && Build.VERSION.SDK_INT >= 26 && player.isPlaying && panels[0].visibility == View.VISIBLE) enterPictureInPictureMode()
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
