package app.bliss.mobile.snap

import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.bliss.mobile.*
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

open class PageSnapshots {
    init { snapDark = this is DarkSnapshots }
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    @Test fun profile() {
        val s = Screen(page = Page.Profile, server = "https://example.test/", account = me, profile = sample, originalProfile = sample)
        val model = paparazzi.model(s)
        paparazzi.screen { ProfileScreen(s, model) }
    }

    @Test fun settings() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, profile = sample, originalProfile = sample)
        val model = paparazzi.model(s)
        paparazzi.screen { SettingsHome(s, model, sample) {} }
    }

    private val prefs = Preferences(true, true, false, true,
        listOf(LinkedDevice("a".repeat(24), "Pixel 8", 1766500000, false), LinkedDevice("b".repeat(24), "", 1766400000, true)),
        "a".repeat(24), false, false)
    private val blocked = Chat("c9", "Spam Caller", "", 0, 0, false, false, false, blocked = true)

    @Test fun privacy() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs, chats = listOf(blocked))
        val model = paparazzi.model(s)
        paparazzi.screen { PrivacyPage(s, model, false, "", {}) }
    }

    @Test fun privacyLastSeen() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs)
        val model = paparazzi.model(s)
        paparazzi.screen { PrivacyPage(s, model, false, "", {}, start = "presence") }
    }

    @Test fun privacyDevices() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs)
        val model = paparazzi.model(s)
        paparazzi.screen { PrivacyPage(s, model, false, "", {}, start = "devices") }
    }

    @Test fun notifications() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs, notificationsOnly = true)
        val model = paparazzi.model(s)
        paparazzi.screen { NotificationsPage(s, model) }
    }

    private val now = System.currentTimeMillis() / 1000
    private val chats = listOf(
        Chat("c1", "Maya", "See you tomorrow \uD83D\uDC4B", now - 120, 3, false, false, false),
        Chat("c2", "Weekend trip", "Sam: Train at 8", now - 3600, 0, true, false, false, group = true),
        Chat("c3", "Alex Reed", "Private notes and files", now - 7200, 0, false, false, false, self = true),
        Chat("c4", "Work updates", "The build passed", now - 86400, 12, false, false, false, group = true, mutedUntil = now + 99999),
        Chat("c5", "Leo", "Voice message", now - 172800, 0, false, false, true))

    @Test fun chatList() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats)
        val model = paparazzi.model(s)
        paparazzi.screen { ChatList(s, model) }
    }

    @Test fun conversation() {
        val chat = Chat("c1", "Maya", "See you", now - 60, 2, false, false, false)
        val entries = listOf(
            Entry("m1", "Are we still on for tomorrow?", false, now - 3600, false),
            Entry("m2", "Yes! 10 am at the cafe", true, now - 3500, false, status = "read", starred = true),
            Entry("m3", "I'll bring the documents", true, now - 3400, false, status = "delivered", pinned = true, edited = true),
            Entry("m4", "This one disappears", true, now - 3300, false, status = "sent", expires = now + 86400),
            Entry("m5", "Great, see you then", false, now - 120, false),
            Entry("m6", "Don't forget the umbrella", false, now - 60, false))
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            entries = entries, security = Security("f", "1234", 1, true, null, true, true))
        val model = paparazzi.model(s)
        model.editDraft("Sure", "m5")
        paparazzi.screen { History(s, model) }
    }

    private fun cards(vararg rows: Entry, group: Boolean = false, setup: (BlissModel) -> Unit = {}) {
        val chat = Chat("c1", if (group) "Weekend trip" else "Maya", "See you", now - 60, 0, false, false, false, group = group)
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            entries = rows.toList(), security = Security("f", "1234", 1, true, null, true, true))
        val model = paparazzi.model(s)
        setup(model)
        paparazzi.screen { History(s, model) }
    }

    private val contact = MessageCard.Contact("Leo Park", "+1 555 010 0199", "person@example.com")
    private val event = MessageCard.Event("Team lunch", now + 86400, now + 90000, place = "Cafe Mocha")

    @Test fun cardsContactAndEvent() = cards(
        Entry("1", "", false, now - 900, false, card = contact),
        Entry("2", "", true, now - 800, false, status = "read", card = contact),
        Entry("3", "", true, now - 700, false, status = "read", card = event))

    @Test fun cardsPlaceAndFiles() {
        fun file(name: String, mime: String, duration: Int? = null) =
            MediaInfo.seal(name, mime, ByteArray(48_000), false, null, duration, null, false).first
        cards(
            Entry("1", "", true, now - 900, false, status = "read", card = MessageCard.Place(11.25, 75.78, 12.0, "Beach")),
            Entry("2", "", false, now - 800, false, media = file("Plan.pdf", "application/pdf")),
            Entry("3", "", true, now - 700, false, status = "read", media = file("Plan.pdf", "application/pdf")),
            Entry("4", "", true, now - 600, false, status = "sent", media = file("voice.ogg", "audio/ogg", 8000)),
            Entry("5", "Sounds good", true, now - 500, false, status = "delivered", reply = "2"))
    }

    private fun sealed(name: String, mime: String, size: Int = 48_000, duration: Int? = null, kind: String? = null, hd: Boolean = false) =
        MediaInfo.seal(name, mime, ByteArray(size), false, kind, duration, null, hd).first

    @Test fun bubblePictures() = cards(
        Entry("1", "", false, now - 900, false, media = sealed("a.jpg", "image/jpeg", hd = true)),
        Entry("2", "Found the place. Window seat!", false, now - 700, false, media = sealed("b.jpg", "image/jpeg")),
        Entry("3", "", true, now - 500, false, status = "read", starred = true, media = sealed("c.mp4", "video/mp4"))) {
        listOf("1", "2", "3").forEachIndexed { i, id -> it.sentThumbs[id] = scene(i * 7, 800, 660) }
        it.clipLengths["3"] = 14_000
    }
    @Test fun bubbleAlbums() = cards(
        *Array(6) { Entry("${it + 1}", "", true, now - 900 + it, false, status = "delivered", media = sealed("$it.jpg", if (it == 1) "video/mp4" else "image/jpeg")) },
        *Array(3) { Entry("${it + 10}", "", false, now - 500 + it, false, author = "Leo Park", authorId = "r", media = sealed("$it.jpg", "image/jpeg")) }, group = true) { m ->
        (1..12).forEach { m.sentThumbs["$it"] = scene(it * 9, 500, 500) }
    }
    @Test fun bubbleFiles() = cards(
        Entry("1", "", false, now - 900, false, media = sealed("Trip plan for the long weekend in the hills.pdf", "application/pdf", 2_400_000)),
        Entry("2", "The numbers", true, now - 800, false, status = "read", media = sealed("Budget 2027.xlsx", "application/vnd.ms-excel")),
        Entry("3", "", false, now - 700, false, media = sealed("voice-1.ogg", "audio/ogg", duration = 18_000)),
        Entry("4", "", true, now - 600, false, status = "delivered", media = sealed("voice-2.ogg", "audio/ogg", duration = 8_000)),
        Entry("5", "", false, now - 500, false, media = sealed("Morning raga.mp3", "audio/mpeg", 3_900_000, 252_000)),
        Entry("6", "", true, now - 400, false, status = "sent", media = sealed("notes", "application/octet-stream")))
    @Test fun bubbleEvent() = cards(
        Entry("1", "", false, now - 900, false, card = event),
        Entry("2", "", true, now - 800, false, status = "read", card = event.copy(note = "Bring the blue folder")),
        Entry("3", "", false, now - 700, false, card = MessageCard.Rsvp("2", "going")),
        Entry("4", "See you there", true, now - 600, false, status = "read", card = MessageCard.Place(11.25, 75.78, 12.0, "Cafe Mocha")))
    @Test fun bubbleSmall() = cards(
        Entry("1", "", true, now - 3000, false, status = "read", media = sealed("c.jpg", "image/jpeg")),
        Entry("2", "This one is beautiful", false, now - 2000, false, reply = "1"),
        Entry("3", "Me too!", true, now - 1900, false, status = "read", reply = "2"),
        Entry("4", "View once · Photo", true, now - 1800, false, status = "delivered", readable = false),
        Entry("5", "Opened", false, now - 1700, false, readable = false),
        Entry("6", "", false, now - 1600, false, deleted = true),
        Entry("10", "I think the second one is the best of all of them, the light is so good", true, now - 1550, false, status = "read", reply = "1"),
        Entry("7", "Encrypted message · Not addressed to this phone", false, now - 1500, false, readable = false),
        Entry("8", "Where is this?", true, now - 1400, false, status = "read", card = MessageCard.Status("abcdefabcdefabcdefabcdef", "u1", "video"))) {
        it.sentThumbs["1"] = scene(0, 800, 660)
        it.editDraft("", "1")
    }
    /** What is on its way, and photos that aren't here yet. */
    @Test fun bubbleSending() = cards(
        Entry("1", "", false, now - 900, false, media = sealed("a.jpg", "image/jpeg", 1_800_000))) { m ->
        fun up(percent: Int, draft: Draft) = Upload(Outgoing("u$percent", "c1").also { it.percent.value = percent }, draft)
        m.uploads.value = listOf(
            up(62, Draft(file = Document(null, "Photos.zip", "application/zip", 18_000_000, ByteArray(4)))),
            up(20, Draft(file = Document(null, "a.jpg", "image/jpeg", 900_000, ByteArray(4), true))),
            up(35, Draft(file = Document(null, "b.jpg", "image/jpeg", 900_000, ByteArray(4)), remaining = listOf(PendingAttachment(Document(null, "c.jpg", "image/jpeg", 5))))))
    }
    @Test fun bubbleLink() = paparazzi.screen {
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp).width(300.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
            val page = LinkPreview("https://example.com/beaches", "Ten quiet beaches near Lisbon", "Where to go when the city is too loud", "example.com", "")
            for (own in listOf(false, true)) androidx.compose.material3.Surface(shape = bubbleShape(own, false),
                color = if (own) androidx.compose.ui.graphics.Color((if (snapDark) Look.nightBubble else Look.redesignBubble).bg) else webCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, edge)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalBubble provides bubbleTone(own, if (snapDark) Look.nightBubble else Look.redesignBubble)) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                        LinkCard(page, if (own) scene(0, 600, 320).asImageBitmap() else null, true)
                        androidx.compose.material3.Text("https://example.com/beaches")
                    }
                }
            }
        }
    }
    private fun bigText() = paparazzi.unsafeUpdateConfig(app.cash.paparazzi.DeviceConfig.PIXEL_5.copy(screenWidth = 880, screenHeight = 2600, fontScale = 1.5f))
    @Test fun bubbleBigText() { bigText(); bubbleFiles() }
    @Test fun bubbleBigTextCards() { bigText(); bubbleEvent() }
    @Test fun bubbleBigTextPictures() { bigText(); bubblePictures() }
    @Test fun bubbleGift() = cards(Entry("1", "Happy birthday!", false, now - 900, false, fx = MessageFx(gift = true)),
        Entry("2", "Happy birthday!", true, now - 800, false, status = "read", fx = MessageFx(gift = true)))

    /** [still]: a made-up sticker. */
    @Test fun stickerSheet() = paparazzi.screen {
        val still = remember { android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888).also { map ->
            val canvas = android.graphics.Canvas(map)
            canvas.drawCircle(150f, 150f, 130f, android.graphics.Paint(1).apply { color = 0xFFF7C76E.toInt() })
            canvas.drawCircle(105f, 125f, 14f, android.graphics.Paint(1).apply { color = 0xFF3D2803.toInt() })
            canvas.drawCircle(195f, 125f, 14f, android.graphics.Paint(1).apply { color = 0xFF3D2803.toInt() })
        } }
        androidx.compose.foundation.layout.Column(Modifier.background(androidx.compose.material3.MaterialTheme.colorScheme.background).padding(top = 40.dp)) {
            StickerChoices(still, null, true, false, true, false, "", {}, {}, {}) {
                SettingsCard(inset = 0.dp) {
                    SettingLink(R.drawable.ic_reply, "Reply", "", true) {}
                    SettingLink(R.drawable.ic_forward, "Forward", "", true) {}
                    SettingLink(R.drawable.ic_star, "Star message", "", true) {}
                    SettingLink(R.drawable.ic_download, "Save as a picture", "", true) {}
                    SettingLink(R.drawable.ic_trash2, "Delete message", "", true, danger = true) {}
                }
            }
        }
    }
    private fun appearance(name: String, black: Boolean = false) {
        try {
            val model = paparazzi.model(Screen(page = Page.Chats, account = me))
            Look.paint = paints.first { it.name == name } // a new model starts with the stored theme
            Look.pureBlack = black
            paparazzi.screen { androidx.compose.foundation.layout.Column(Modifier.background(sidebar).verticalScroll(rememberScrollState())) { PanelTitle("Appearance", {}); AppearancePage(model) {} } }
        } finally { Look.paint = paints.first(); Look.pureBlack = false }
    }
    @Test fun appearanceLime() = appearance("Lime")
    @Test fun appearanceMint() = appearance("Mint")
    @Test fun appearanceOcean() = appearance("Ocean")
    @Test fun appearanceLilac() = appearance("Lilac")
    @Test fun appearanceRose() = appearance("Rose")
    @Test fun appearanceCoral() = appearance("Coral")
    @Test fun appearanceHoney() = appearance("Honey")
    @Test fun appearanceGraphite() = appearance("Graphite", black = true)
    private fun themed(name: String, test: () -> Unit) { snapPaint = name; try { test() } finally { snapPaint = null; Look.paint = paints.first() } }
    private fun styled(style: AppStyle, wall: StyleWall = StyleWall.Pattern, test: () -> Unit) {
        snapStyle = style
        snapWall = wall
        try { test() } finally { snapStyle = null; Look.style = AppStyle.Classic; snapWall = StyleWall.Pattern; Look.wall = snapWall; Look.scenery = true; Look.paint = paints.first() }
    }
    /** Drawn a moment in: who sits on the bar is known once the list has been laid out. */
    private fun styledList(rows: List<Chat> = chats, scenery: Boolean = true) {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = rows)
        val model = paparazzi.model(s)
        Look.scenery = scenery
        paparazzi.screen(after = 600) { ChatList(s, model) }
    }
    @Test fun styleGarden() = styled(AppStyle.Garden) { styledList() }
    @Test fun styleCats() = styled(AppStyle.Cats) { styledList() }
    @Test fun styleRainy() = styled(AppStyle.Rainy) { styledList() }
    @Test fun styleSpace() = styled(AppStyle.Space) { styledList() }
    @Test fun styleSnacks() = styled(AppStyle.Snacks) { styledList() }
    @Test fun styleOcean() = styled(AppStyle.Ocean) { styledList() }
    @Test fun styleForest() = styled(AppStyle.Forest) { styledList() }
    private fun festival(month: Int) { festiveMonth = month; try { styled(AppStyle.Festival) { styledList() } } finally { festiveMonth = null } }
    @Test fun styleFestival() = festival(10)
    @Test fun styleFestivalSnow() = festival(1)
    @Test fun styleFestivalParty() = festival(6)
    /** A home screen widget, filled in the way the launcher gets it. */
    private fun sheet(context: android.content.Context, kind: WidgetKind, content: WidgetContent, width: Int, height: Int) = android.view.LayoutInflater.from(context).inflate(kind.layout, null).also { view ->
        content.(kind.fill)(context, object : WidgetSheet {
            override fun picture(place: Int, image: android.graphics.Bitmap) = view.findViewById<android.widget.ImageView>(place).setImageBitmap(image)
            override fun words(place: Int, text: String, ink: Color?) { view.findViewById<android.widget.TextView>(place).let { it.text = text; if (ink != null) it.setTextColor(ink.toArgb()) } }
            override fun show(place: Int, visibility: Int) { view.findViewById<android.view.View>(place).let { it.visibility = visibility; it.background = null } }
            override fun label(place: Int, text: String) = Unit
            override fun tap(place: Int, action: String) { checkNotNull(view.findViewById<android.view.View>(place)) }
        }, width, height, 0)
    }
    @androidx.compose.runtime.Composable
    private fun Widget(name: String, content: WidgetContent, size: Pair<Int, Int>? = null) {
        val kind = widgetKinds.first { it.name == name }
        val (width, height) = size ?: (kind.width to kind.height)
        androidx.compose.ui.viewinterop.AndroidView({ sheet(it, kind, content, width, height) }, Modifier.size(width.dp, height.dp))
    }
    private fun look(style: AppStyle) = WidgetContent(style, paints.first { it.name == style.paint }, snapDark, emptyList(), null).sample()
    private fun homeScreen(content: @androidx.compose.runtime.Composable () -> Unit) = paparazzi.screen { androidx.compose.foundation.layout.Column(
        Modifier.background(Color(0xFF6E8CA8)).fillMaxSize().padding(14.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) { content() } }
    private fun widgets(vararg sizes: Pair<Int, Int>) = homeScreen {
        listOf(AppStyle.Ocean, AppStyle.Cats, AppStyle.Festival, AppStyle.Classic).zip(sizes.toList()).forEach { (style, size) -> Widget("Your chats", look(style), size) }
    }
    @Test fun widget() = widgets(360 to 130, 360 to 180, 250 to 110, 300 to 130)
    @Test fun styleLittle() = styled(AppStyle.Cats) { styledList(scenery = false) }
    /** Too many chats to fit: nobody sits on them. */
    @Test fun styleManyChats() = styled(AppStyle.Rainy) { styledList(List(14) { chats[it % 5].copy(id = "m$it") }) }
    @Test fun styleSettings() = styled(AppStyle.Cats, StyleWall.Scene) {
        val model = paparazzi.model(Screen(page = Page.Chats, account = me))
        paparazzi.screen { androidx.compose.foundation.layout.Column(Modifier.background(sidebar).verticalScroll(rememberScrollState())) { PanelTitle("Appearance", {}); AppearancePage(model) {} } }
    }
    private fun wallpapers(scene: Boolean) = paparazzi.screen {
        androidx.compose.foundation.layout.Row { AppStyle.drawn.forEach { style -> androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight()) {
            Paper(usualDesign(style, if (scene) StyleWall.Scene else StyleWall.Pattern) / 6, Color.Transparent) } } }
    }
    @Test fun stylePatterns() = wallpapers(false)
    @Test fun styleScenes() = wallpapers(true)
    @Test fun themedChat() = themed("Ocean") { bubbleFiles() }
    @Test fun themedHome() = themed("Coral") { chatList() }
    @Test fun themedEvent() = themed("Lilac") { bubbleEvent() }

    @Test fun handEffects() {
        val model = paparazzi.model(Screen(page = Page.Chats, account = me))
        model.handEffects.value = true
        model.handModel.state.value = HandModel.Ready
        paparazzi.screen { androidx.compose.foundation.layout.Column(Modifier.background(sidebar).verticalScroll(rememberScrollState())) { HandEffectsChoice(model) } }
    }

    /** Every effect early, in full and on its way out, over a tall picture like the camera's. */
    @Test fun handEffectMoments() = paparazzi.screen {
        androidx.compose.foundation.layout.Column {
            HandEffect.entries.chunked(2).forEach { pair ->
                androidx.compose.foundation.layout.Row(Modifier.weight(1f)) {
                    pair.forEach { effect -> listOf(.25f, 1f, 2.1f).forEach { at ->
                        androidx.compose.foundation.Canvas(Modifier.weight(1f).fillMaxHeight().padding(1.dp).background(Color(0xFF59666B)).clipToBounds()) {
                            drawContext.canvas.nativeCanvas.drawHandEffect(effect, at, size.width, size.height, .6f, .7f)
                        }
                    } }
                }
            }
        }
    }

    private fun filming(pull: Float, on: Boolean) {
        val model = paparazzi.model(home)
        model.freeClip.on = on
        model.freeClip.pull = pull
        paparazzi.screen {
            androidx.compose.foundation.layout.Box {
                ChatList(home, model)
                FilmingLight(on, { pull }, Modifier.matchParentSize())
                if (on) androidx.compose.foundation.layout.Box(Modifier.align(androidx.compose.ui.Alignment.CenterEnd).padding(end = 10.dp)) { StopFilming {} }
            }
        }
    }
    @Test fun filmingPulled() = filming(1f, false)
    @Test fun filmingOn() = filming(0f, true)

    /** The launcher icon in the shapes launchers cut, its one-colour version and the notification symbol. */
    @Test fun logo() = paparazzi.screen {
        @androidx.compose.runtime.Composable fun icon(shape: androidx.compose.ui.graphics.Shape, mono: Boolean) =
            androidx.compose.foundation.layout.Box(Modifier.size(96.dp).clip(shape).background(Color(0xFF3B4420))) {
                // A launcher shows the middle 72 of 108.
                listOf(R.drawable.logo_back, if (mono) R.drawable.logo_mono else R.drawable.logo_front).drop(if (mono) 1 else 0).forEach {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(it), null, Modifier.requiredSize(144.dp))
                }
            }
        androidx.compose.foundation.layout.Column(Modifier.padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                icon(androidx.compose.foundation.shape.CircleShape, false); icon(androidx.compose.foundation.shape.RoundedCornerShape(26.dp), false)
                icon(androidx.compose.foundation.shape.CircleShape, true)
            }
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) { BlissMark(72); BlissMark(44); BlissMark(24) }
            androidx.compose.foundation.layout.Row(Modifier.background(Color(0xFF202427)).padding(12.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                listOf(20, 24, 72).forEach { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.alert), null, Modifier.size(it.dp)) }
            }
        }
    }

    @Test fun callLog() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats, calls = listOf(
            RecentCall("1", chats[0].id, "Maya", false, now - 1800, "ended", true),
            RecentCall("2", chats[0].id, "Maya", true, now - 9000, "missed", false),
            RecentCall("3", chats[4].id, "Leo", false, now - 90000, "ended", false)))
        val model = paparazzi.model(s)
        paparazzi.screen { CallsScreen(s, model, inline = true) }
    }

    /** The shared controls, side by side: buttons, switches, pills, fields, choices. */
    @Test fun controls() = paparazzi.screen {
        androidx.compose.foundation.layout.Column(Modifier.background(sidebar).fillMaxSize().padding(16.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
            androidx.compose.material3.Button({}) { androidx.compose.material3.Text("Primary button") }
            androidx.compose.material3.OutlinedButton({}) { androidx.compose.material3.Text("Outlined button") }
            androidx.compose.material3.TextButton({}) { androidx.compose.material3.Text("Text button") }
            androidx.compose.material3.Button({}, enabled = false) { androidx.compose.material3.Text("Disabled") }
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Pill("All", true) {}; Pill("Unread 3", false) {}; PickMark(true); PickMark(false)
                androidx.compose.material3.Switch(true, {}, colors = switchColors()); androidx.compose.material3.Switch(false, {}, colors = switchColors())
            }
            WebInput("", "Email address") {}
            WebInput("Typed text", "Email address") {}
            QuotePreview("The quoted message", Modifier, "Maya")
            Choice("Dark", true) {}
            Choice("Light", false, detail = "Always light") {}
            BlissMark(56)
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                CallButton(R.drawable.ic_mic, "Mute") {}; CallButton(R.drawable.ic_micoff, "Unmute", CallTone.On) {}
                CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) {}; CallButton(R.drawable.ic_phone, "Answer", CallTone.Answer) {}
            }
        }
    }

    @Test fun chatTheme() = paparazzi.screen { inline { ChatThemePage("Maya", 0, 30, {}) { _, _, _ -> } } }
    /** The same page where a style can be shared, already shared and not. */
    @Test fun chatThemeShared() = paparazzi.screen { inline { ChatThemePage("Maya", 36 * 6, 30, {}, share = StyleShare(true, false) {}) { _, _, _ -> } } }
    @Test fun chatThemeShare() = paparazzi.screen { inline { ChatThemePage("Maya", 31 * 6, 30, {}, share = StyleShare(false, false) {}) { _, _, _ -> } } }
    @Test fun sendLaterTimes() = paparazzi.screen { androidx.compose.foundation.layout.Box(Modifier.padding(20.dp)) {
        val at = java.time.ZonedDateTime.of(2027, 1, 6, 10, 15, 0, 0, java.time.ZoneId.systemDefault())
        TimeRows(at, at.plusHours(1), true, {}) {}
    } }
    @Test fun chatThemePicked() = paparazzi.screen { inline { ChatThemePage("Maya", 17 * 6 + 1, 30, {}) { _, _, _ -> } } }

    @Test fun chatThemeEvening() = paparazzi.screen { inline { ChatThemePage("Maya", 5 * 6 + 2, 30, {}) { _, _, _ -> } } }

    private val home get() = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats, profile = sample, originalProfile = sample)

    private object NoSession : SessionStore {
        override fun read(): String? = null
        override fun write(value: String) = Unit
        override fun clear() = Unit
    }

    /** Hands a page the answer it would get from a server. */
    private fun served(sample: Any, content: @androidx.compose.runtime.Composable () -> Unit) =
        paparazzi.screen { androidx.compose.runtime.CompositionLocalProvider(LocalSample provides sample) { inline(content) } }

    @Test fun updates() {
        val model = paparazzi.model(home)
        fun row(name: String, chat: String, ago: Long, own: Boolean = false) =
            StatusRow(chat, name, chat, now - ago, own, org.json.JSONObject().put("sig", chat), null)
        model.statusRows = listOf(row("You", "c3", 600, true), row("Maya", "c1", 1800), row("Leo", "c5", 9000))
        val url = serverOrigin("https://example.test/")
        val client = StatusClient(BlissApi(url, SessionJar(url, NoSession), okhttp3.OkHttpClient()), "u1", { null }, { null }, null)
        served(client) { UpdatesScreen(home, model, inline = true, me = sample) }
    }

    @Test fun contactInfo() {
        val chat = chats[0]
        val s = home.copy(page = Page.History, selected = chat)
        val model = paparazzi.model(s)
        served(ContactDetails("u2", "Maya", "", "At work", "person@example.com", "+1 555 010 0199", "Lisbon", false, false, "c1",
            listOf(SharedGroup("c2", "Weekend trip")))) { ContactInfo(chat, null, s, model, ChatThumbnails(), true, {}, {}, {}, {}, {}) {} }
    }

    @Test fun messageInfo() {
        val model = paparazzi.model(home)
        served(MessageDetails(now - 900, listOf(Receipt("Maya", "", true, true, now - 800, now - 600)))) {
            MessageInfo(chats[0], Entry("1", "See you at the station at six", true, now - 900, false, status = "read"), model, 4 * 6) {}
        }
    }

    @Test fun attachMenu() = paparazzi.screen { inline { AttachPicker({}, {}, {}, {}, true) {} } }

    @Test fun menuAndDialog() = paparazzi.screen { inline {
        ActionMenu({}, 236, 20) {
            MenuHeading("Conversation")
            MenuAction(R.drawable.ic_lock, "Encryption", "On") {}
            MenuAction(R.drawable.ic_filearchive, "Export chat", enabled = false) {}
            androidx.compose.material3.HorizontalDivider()
            MenuAction(R.drawable.ic_trash2, "Clear chat", danger = true) {}
            MenuAction(R.drawable.ic_ellipsisvertical, "More tools", next = true) {}
        }
        PermissionPrimer(R.drawable.ic_bell, "Never miss a message", "Bliss can tell you when somebody writes.", {}, {})
    } }

    @Test fun newEvent() = paparazzi.screen { inline { EventPicker({}, {}) } }

    @Test fun emojiPanel() {
        val model = paparazzi.model(home)
        paparazzi.screen { ExpressionPanel(chats[0], model, 0, 420.dp, {}, {}, {}, {}) }
    }

    @Test fun newGroup() { val model = paparazzi.model(home); paparazzi.screen { inline { NewGroup(home, model) {} } } }
    @Test fun starred() { val model = paparazzi.model(home); paparazzi.screen { StarsScreen(home, model) } }
    @Test fun search() { val model = paparazzi.model(home); paparazzi.screen { inline { MessageSearch(home, model, "station") {} } } }
    @Test fun accounts() { val model = paparazzi.model(home); paparazzi.screen { AccountsPage(home, model) {} } }
    @Test fun offline() {
        val s = home.copy(cached = listOf(CachedChat("c1", "Maya", now - 600, listOf(Entry("1", "See you tomorrow", false, now - 900, false)))))
        val model = paparazzi.model(s); paparazzi.screen { OfflineScreen(s, model) }
    }
    @Test fun maintenance() = paparazzi.screen { GatePage(Gate("maintenance", "Back in a few minutes.", now + 600), true, {}, {}) }

    @Test fun notice() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats, notice = "Message forwarded to 2 chats.")
        val model = paparazzi.model(s)
        paparazzi.screen {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Column { ChatList(s, model) }
                NoticeSnackbar(s, model, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
            }
        }
    }

    @Test fun signIn() {
        val s = Screen(page = Page.Login, server = "https://example.test/")
        val model = paparazzi.model(s)
        paparazzi.screen { Access(s, model) }
    }

    @Test fun signUp() {
        val s = Screen(page = Page.Register, server = "https://example.test/")
        val model = paparazzi.model(s)
        paparazzi.screen { Access(s, model) }
    }

    @Test fun groupInfo() {
        val chat = Chat("c2", "Weekend trip", "", now, 0, true, false, false, group = true)
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            reports = emptyList(), members = listOf(Member("u1", "Alex Reed", true, true, ""), Member("u2", "Maya", true, false, ""),
                Member("u3", "Leo", false, false, "")))
        val model = paparazzi.model(s)
        paparazzi.screen { inline { GroupInfo(chat, s, model, {}, {}) {} } }
    }

    private fun playing(tune: Tune, at: Int, on: Boolean = true, show: () -> Unit) {
        VoicePlayer.pose(tune, at, on)
        try { show() } finally { VoicePlayer.pose(null) }
    }
    /** A voice message goes on after leaving its chat. */
    @Test fun voicePlaying() = playing(Tune("m9", "c1", "Maya", "Voice message", 47_000), 18_000) { paparazzi.screen { ChatList(home, paparazzi.model(home)) } }
    @Test fun voicePlayingElsewhere() = playing(Tune("x9", "c5", "Alexandra Montgomery from the book club", "Voice message", 47_000), 31_000, on = false) { conversation() }

    @Test fun chatListRings() {
        val model = paparazzi.model(home)
        model.statusRows = listOf("c1", "c5").map { StatusRow(it, it, it, now - 600, false, org.json.JSONObject().put("sig", it), null) }
        // Leo's was already watched: no ring.
        model.watchedStatuses.value = setOf("c5:${now - 600}")
        paparazzi.screen { ChatList(home, model) }
    }

    /** Group info over the chat list, before and after its members arrive. */
    @Test fun groupPeek() {
        val chat = chats.first { it.group }
        val people = listOf(Member("u1", "Alex Reed", true, true, ""), Member("u2", "Maya", true, false, ""))
        paparazzi.screen { inline { GroupInfo(chat, home.copy(members = people), paparazzi.model(home), {}, {}, manage = {}) {} } }
    }

    @Test fun groupPeekFailed() {
        paparazzi.screen { inline { GroupInfo(chats.first { it.group }, home, paparazzi.model(home), {}, {}, manage = {}, failed = true) {} } }
    }

    @Test fun scheduled() {
        val chat = Chat("c1", "Maya", "", now, 0, false, false, false)
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            scheduled = emptyList())
        val model = paparazzi.model(s)
        paparazzi.screen { inline { DeliveryPanel(s, model, "scheduled") {} } }
    }

    private fun tint(color: Long) = android.graphics.Bitmap.createBitmap(60, 60, android.graphics.Bitmap.Config.ARGB_8888)
        .apply { eraseColor(color.toInt()) }
    private val gallery = Chat("c1", "Maya", "", now, 0, false, false, false)
    private val shared = (1..8).map { Entry("p$it", "", it % 2 == 0, now - it * 9 * 86400, false,
        media = MediaInfo.seal(if (it == 3) "clip.mp4" else "p$it.jpg", if (it == 3) "video/mp4" else "image/jpeg", ByteArray(400_000)).first) }.reversed() +
        listOf(Entry("l1", "Look https://www.example.com/places/cafe-by-the-lake", false, now - 7200, false),
            Entry("f1", "", false, now - 3600, false, media = MediaInfo.seal("Invoice December.pdf", "application/pdf", ByteArray(84_000)).first),
            Entry("f2", "", true, now - 1800, false, media = MediaInfo.seal("Interview.mp3", "audio/mpeg", ByteArray(940_000)).first))
    private fun mediaPage(tab: Int) {
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(gallery), selected = gallery, entries = shared, older = true)
        val model = paparazzi.model(s)
        val shades = listOf(0xFFB7C4A1, 0xFF8FA3AD, 0xFFD8C3A5, 0xFF6F7F72, 0xFFC9B6C8, 0xFFA8B8C8, 0xFFE0D3B8, 0xFF94A58C)
        val thumbs = ChatThumbnails().apply { shades.forEachIndexed { i, c -> put("p${i + 1}", tint(c)) } }
        paparazzi.screen { inline { SharedMediaPage(gallery, null, shared, s, model, thumbs, true, {}, {}, start = tab) {} } }
    }
    @Test fun sharedMedia() = mediaPage(0)
    @Test fun sharedLinks() = mediaPage(1)
    @Test fun sharedFiles() = mediaPage(2)

    private fun viewer(text: String = "The view from the top", bare: Boolean = false, photo: android.graphics.Bitmap = scene(0)) {
        val row = shared.first { it.id == "p2" }.copy(text = text)
        paparazzi.screen { inline { MediaViewer(row, Preview(row.id, photo), shared.take(8), false, {}, "Maya", { Tool(R.drawable.ic_ellipsisvertical, "Message actions", true, 20, 52) {} }, {}, {}, {}, { scene(it.id.hashCode() % 8) }, bare) {} } }
    }
    @Test fun mediaViewer() = viewer()
    @Test fun mediaViewerAlone() = viewer(bare = true)
    @Test fun playerControls() = paparazzi.screen {
        androidx.compose.foundation.layout.Column(Modifier.background(sidebar).padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            PlayerIsland(true, 5_200, 14_600, {}, {}); PlayerIsland(false, 0, 754_000, {}, {})
        }
    }

    private fun call(status: String, video: Boolean, ringing: Boolean, live: Boolean = false,
                     muted: Boolean = false, peer: CallPeer = CallPeer(), pictures: Boolean = false, tucked: Boolean = false,
                     controls: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
        val model = paparazzi.model(Screen())
        paparazzi.screen { inline { CallLayout("Maya", status, video, {}, ringing, live, photo = { Avatar(model, "Maya", "", it) }, muted = muted, peer = peer,
            remote = if (pictures) ({ Stand(androidx.compose.ui.graphics.Color(0xFFC9B8A4)) }) else null, local = if (pictures) ({ Stand(androidx.compose.ui.graphics.Color(0xFF8FA3A8)) }) else null,
            shrink = if (video && !ringing) ({}) else null, tucked = tucked, controls = controls) } }
    }
    @Test fun callIncoming() = call("Incoming voice call", false, true) {
        CallButton(R.drawable.ic_phoneoff, "Decline", CallTone.End) {}
        CallButton(R.drawable.ic_phone, "Answer", CallTone.Answer) {}
    }
    @Test fun callVoice() = call("2:14", false, false) {
        CallButton(R.drawable.ic_micoff, "Unmute", CallTone.On) {}
        CallButton(R.drawable.ic_volume2, "Earpiece") {}
        CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) {}
    }
    @Test fun callVideo() = call("2:14", true, false, live = true, pictures = true) {
        CallButton(R.drawable.ic_mic, "Mute") {}
        CallButton(R.drawable.ic_volume2, "Speaker", CallTone.On) {}
        CallButton(R.drawable.ic_video, "Stop video") {}
        CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) {}
    }
    /** The same call once its buttons have slid away. */
    @Test fun callVideoTucked() = call("2:14", true, false, live = true, pictures = true, tucked = true) {
        CallButton(R.drawable.ic_mic, "Mute") {}
        CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) {}
    }
    /** Stands in for a person's video. */
    @androidx.compose.runtime.Composable
    private fun Stand(color: androidx.compose.ui.graphics.Color) = androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.fillMaxSize().background(color), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Glyph(R.drawable.ic_userround, null, 72, androidx.compose.ui.graphics.Color.White)
    }
    /** The call shrunk into a corner over the chat list. */
    @Test fun callCorner() {
        val model = paparazzi.model(home)
        paparazzi.screen { androidx.compose.foundation.layout.Box {
            ChatList(home, model)
            CallCorner("Maya", true, { Avatar(model, "Maya", "", it) }, { Stand(androidx.compose.ui.graphics.Color(0xFFC9B8A4)) }) {}
        } }
    }
    /** Android's small window over other apps: only the picture. */
    @Test fun callFloating() {
        val model = paparazzi.model(home)
        paparazzi.screen { androidx.compose.foundation.layout.Box(Modifier.size(135.dp, 210.dp)) {
            CallFloating(true, true, { Avatar(model, "Maya", "", it) }) { Stand(androidx.compose.ui.graphics.Color(0xFFC9B8A4)) }
        } }
    }
    private fun tour(step: Int) {
        val model = paparazzi.model(home)
        paparazzi.screen { androidx.compose.foundation.layout.BoxWithConstraints {
            ChatList(home, model)
            val pager = androidx.compose.foundation.pager.rememberPagerState { 4 }
            // Where the real button sits.
            val button = androidx.compose.ui.geometry.Offset(constraints.maxWidth / 2f, constraints.maxHeight - constraints.maxWidth * 85f / 461f)
            Tour(model, button, pager, listOf(step)) {}
        } }
    }
    @Test fun tourHold() = tour(0)
    @Test fun tourUp() = tour(TOUR_UP)
    @Test fun tourSide() = tour(TOUR_SIDE)
    @Test fun tourRing() = tour(TOUR_RING)
    @Test fun tourSwipe() = tour(TOUR_PAGES)
    @Test fun tourMore() = tour(TOUR_MORE)
    private fun views(views: StatusViews) {
        val model = paparazzi.model(home)
        paparazzi.screen { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF1F6F64)),
            contentAlignment = androidx.compose.ui.Alignment.BottomCenter) { ViewsSheet(views, model, { "" }, 0.dp) } }
    }
    @Test fun statusViews() = views(StatusViews(true, listOf(StatusView("u2", "Maya", "c1", now - 60), StatusView("u5", "Leo", "c5", now - 4000))))
    @Test fun statusViewsOff() = views(StatusViews(false, emptyList()))

    @Test fun viewOnce() {
        val model = paparazzi.model(Screen())
        paparazzi.screen { inline { OnceViewer(gallery, Entry("5", "", false, now, false,
            once = MediaInfo.seal("p.jpg", "image/jpeg", ByteArray(20), once = true).first), model) {} } }
    }
    @Test fun holdStart() = holding(0f, 0f, false)
    @Test fun holdLight() = holding(1f, 1f, false)
    @Test fun holdHalfLight() = holding(.45f, .45f, false)
    @Test fun holdBack() = holding(0f, 1f, true)

    private fun holding(glow: Float, light: Float, back: Boolean) = paparazzi.screen {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.lerp(
            androidx.compose.ui.graphics.Color(0xFF3A3D3E), androidx.compose.ui.graphics.Color.White, glow)),
            contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            androidx.compose.foundation.layout.Box(Modifier.padding(bottom = 40.dp).size(58.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                RecordBubble(true, 14_000, 1f, glow, light, back) {}
                CameraDisc(Look.danger, androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White)) {}
            }
        }
    }

    @Test fun cameraButton() {
        paparazzi.screen { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.background(sidebar)) {
            listOf(Look.limeBrush).forEach { ring ->
                androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(60.dp))
                HomeTabs(0f, true, 2, camera = { place -> androidx.compose.foundation.layout.Box(place.size(58.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    CameraDisc(if (night) Look.lime1 else Look.ink, ring) { Glyph(app.bliss.mobile.R.drawable.ic_camera, null, 24, if (night) Look.ink else androidx.compose.ui.graphics.Color.White) } } }) {}
            }
        } }
    }
    /** The dial in front, a third of the way round, and with Voice in front. */
    @Test fun cameraButtonTurning() {
        paparazzi.screen { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.background(sidebar)) {
            listOf(0f, .35f, -1f).forEach { turn ->
                androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(90.dp))
                HomeTabs(0f, true, 2, camera = { place -> androidx.compose.foundation.layout.Box(place.size(58.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    CameraDisc(if (night) Look.lime1 else Look.ink, Look.limeBrush) { DialIcons({ turn }, if (night) Look.ink else androidx.compose.ui.graphics.Color.White) }
                    DialDots(buttonAt(turn), androidx.compose.ui.Modifier.offset(y = 47.dp))
                    DialName(turn != 0f, buttonAt(turn).label, androidx.compose.ui.Modifier.offset(y = (-66).dp))
                } }) {}
            }
        } }
    }
    private fun voice(free: Boolean) {
        val model = paparazzi.model(home)
        val levels = androidx.compose.runtime.mutableStateListOf<Float>().apply { repeat(60) { add(.2f + .7f * kotlin.math.abs(kotlin.math.sin(it * .7f))) } }
        paparazzi.screen { androidx.compose.foundation.layout.Box {
            ChatList(home, model)
            var button by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().onSizeChanged {
                button = androidx.compose.ui.geometry.Offset(it.width / 2f, it.height - it.width * 85f / 461f)
            })
            VoiceScene(levels, 6_000, true, free, { 1f }, button, {}) {}
        } }
    }
    /** Swiped up: the list stays as it is, the wave goes round the button. */
    private fun voiceQuick(night: Boolean) {
        val model = paparazzi.model(home)
        fun said(loud: Float) = androidx.compose.runtime.mutableStateListOf(loud)
        paparazzi.screen(dark = night) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            ChatList(home, model)
            androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center).background(webCard).padding(40.dp),
                androidx.compose.foundation.layout.Arrangement.spacedBy(60.dp)) { listOf(0f, .5f, 1f).forEach { loud ->
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(58.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    VoiceRing(said(loud), true, 66.dp)
                    CameraDisc(Look.danger, androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White)) {}
                }
            } }
        } }
    }
    @Test fun voiceQuickDay() = voiceQuick(false)
    @Test fun voiceQuickNight() = voiceQuick(true)
    @Test fun voiceHeld() = voice(false)
    @Test fun voiceHandsFree() = voice(true)
    /** A made-up evening: sky, sun and hills, [tall] like a phone holds it. */
    private fun scene(hue: Int = 0, w: Int = 540, h: Int = 800) = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also {
        val c = android.graphics.Canvas(it)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h * .8f, 0xFF5B7FB8.toInt() + hue, 0xFFF2B880.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFFFFE6B0.toInt(); c.drawCircle(w * (.3f + hue % 5 * .1f), h * .5f, w * .12f, p)
        p.color = 0xFF476A52.toInt(); c.drawOval(-w * .4f, h * .62f, w * .9f, h * 1.4f, p)
        p.color = 0xFF2F4B3C.toInt(); c.drawOval(w * .2f, h * .7f, w * 1.5f, h * 1.5f, p)
    }

    private fun mediaSend(draft: Draft, to: Chat = chats[0]) {
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = chats, selected = to)
        val model = paparazzi.model(s)
        served(Film(List(8) { scene(it) }, true, 14_600)) { ChatMediaSend(to, draft, false, model, null, true, 24.dp, 16.dp, {}, {}) }
    }
    private val clipFile = Document(null, "clip.mp4", "video/mp4", 9_400_000)
    @Test fun sendPhoto() = mediaSend(Draft("Look at this sky", file = Document(null, "a.jpg", "image/jpeg", 900_000, photo = true)))
    @Test fun sendVideo() = mediaSend(Draft(file = clipFile))
    @Test fun sendVideoTrimmed() = mediaSend(Draft(file = clipFile.edited(Cut(2_300, 9_800, true), false)))
    @Test fun sendOnce() = mediaSend(Draft(file = clipFile.edited(null, true)))
    @Test fun sendSeveral() = mediaSend(Draft(file = Document(null, "a.jpg", "image/jpeg", 900_000, photo = true),
        remaining = List(3) { PendingAttachment(if (it == 1) clipFile else Document(null, "b$it.jpg", "image/jpeg", 800_000, photo = true)) }), chats[1])
    @Test fun sendStatus() {
        val model = paparazzi.model(home)
        served(Film(List(8) { scene(it) }, true, 14_600)) {
            StatusMediaSend(StatusDraft("video/mp4", ByteArray(9_400_000)), Cut(0, 11_000), {}, "", {}, 4, {}, false, "", "", null, false, 24.dp, 16.dp,
                { Avatar(model, "Alex Reed", "", 38, own = true) }, true, {}, {})
        }
    }

    /** The switches on the send page: view once drops the caption, and is never possible for one of several. */
    @Test fun sendSwitches() {
        val model = paparazzi.model(Screen(page = Page.History, account = me, chats = chats, selected = chats[0]))
        val id = chats[0].id
        @Suppress("UNCHECKED_CAST")
        val drafts = BlissModel::class.java.getDeclaredField("drafts").apply { isAccessible = true }
            .get(model) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, Draft>>
        fun now() = drafts.value.getValue(id)
        drafts.value = mapOf(id to Draft("Hi", file = clipFile))
        model.changeFile(id, clipFile, clipFile.edited(Cut(1_000, 4_000), true))
        org.junit.Assert.assertTrue(now().file!!.once)
        org.junit.Assert.assertEquals(Cut(1_000, 4_000), now().file!!.cut)
        org.junit.Assert.assertEquals("", now().text)
        model.changeFile(id, now().file!!, now().file!!.edited(now().file!!.cut, false), "Hi")
        org.junit.Assert.assertEquals("Hi", now().text)
        org.junit.Assert.assertEquals(Cut(1_000, 4_000), now().file!!.cut)
        val several = Draft(file = clipFile, remaining = listOf(PendingAttachment(Document(null, "b.jpg", "image/jpeg", 5))))
        drafts.value = mapOf(id to several)
        model.changeFile(id, clipFile, clipFile.edited(null, true))
        org.junit.Assert.assertEquals(several, now())
        model.changeFile(id, clipFile, clipFile.edited(Cut(mute = true), false))
        org.junit.Assert.assertTrue(now().file!!.cut!!.mute)
        org.junit.Assert.assertEquals(1, now().remaining.size)
    }

    @Test fun sendVoice() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats)
        val model = paparazzi.model(s)
        paparazzi.screen { inline { SendVoiceTo(VoiceClip(ByteArray(1), 6_000, encodeWaveform(List(64) { .2f + .7f * (it % 7) / 7 })), s, model) {} } }
    }
    @Test fun sendTo() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats)
        val model = paparazzi.model(s)
        paparazzi.screen { inline { SendTo(Shot(null, null, true, 12), s, model) {} } }
    }
    @Test fun callMuted() = call("2:14", false, false, muted = true, peer = CallPeer(muted = true)) {
        CallButton(R.drawable.ic_micoff, "Unmute", CallTone.On) {}
        CallButton(R.drawable.ic_volume2, "Earpiece") {}
        CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) {}
    }
    @Test fun callCameraOff() = call("2:14", true, false, peer = CallPeer(camera = false), pictures = true) {
        CallButton(R.drawable.ic_mic, "Mute") {}
        CallButton(R.drawable.ic_volume2, "Speaker", CallTone.On) {}
        CallButton(R.drawable.ic_videooff, "Start video", CallTone.On) {}
        CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) {}
    }

    @androidx.compose.runtime.Composable
    private fun inline(content: @androidx.compose.runtime.Composable () -> Unit) =
        androidx.compose.runtime.CompositionLocalProvider(LocalPagesInline provides true, content = content)

    @Test fun preLinkNote() {
        val chat = Chat("c1", "Maya", "Hi", now - 60, 0, false, false, false)
        val entries = (1..6).map { Entry("old$it", "Encrypted message", false, now - 7200 + it, false, readable = false) } +
            listOf(Entry("n1", "Hi! Linked my new phone", false, now - 120, false), Entry("n2", "Welcome back", true, now - 60, false, status = "read"))
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            entries = entries, security = Security("f", "1234", 1, true, null, true, true))
        val model = paparazzi.model(s)
        paparazzi.screen { History(s, model) }
    }

    /** Every character: at rest, its faces, its clothes, and one moment of each act. */
    private fun buddies(names: List<String>) {
        names.map(::BuddyLook).forEach { look ->
            org.junit.Assert.assertTrue(look.name, listOf(look.body, look.cap, look.sun, look.toy).none { it == null } && Mood.entries.none { look.face(it) == null })
            if (look.name.startsWith("Festival")) org.junit.Assert.assertTrue(look.name, look.body!!.marks.any { 'h' in it.moves })
        }
        paparazzi.screen { Buddies(names) }
    }
    @androidx.compose.runtime.Composable private fun Buddies(names: List<String>) {
        androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.fillMaxSize()) {
            val one = .62f * density
            val day = Stance()
            names.forEachIndexed { row, name ->
                val look = BuddyLook(name)
                val shots = listOf<androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit>(
                    { drawBuddy(look, day, Mood.Plain, Wear.None, 0f) },
                    { drawBuddy(look, day, Mood.Happy, Wear.None, 0f, letter = true) },
                    { drawBuddy(look, day, Mood.Sleepy, Wear.Cap, .9f) },
                    { drawBuddy(look, day, Mood.Plain, Wear.Sun, 0f) },
                    { drawBuddy(look, day, Mood.Happy, Wear.None, 0f, wave = .1f) },
                    { val t = if (name == "Rainy") 1.05f else .9f; val pose = stance(Act.Trick, look, t); drawBuddy(look, pose, pose.mood ?: Mood.Plain, Wear.None, 0f); actProps(Act.Trick, look, t) },
                    { val pose = stance(Act.Dance, look, .5f); drawBuddy(look, pose, Mood.Happy, Wear.None, 0f); actProps(Act.Dance, look, .5f) })
                shots.forEachIndexed { i, draw ->
                    val line = row * 2 + i / 4
                    drawAt((i % 4 + .5f) * size.width / 4, (line + 1) * size.height / (names.size * 2f) - 6 * density, one, draw)
                }
            }
        }
    }
    private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAt(x: Float, y: Float, one: Float, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
        drawContext.canvas.save(); drawContext.transform.translate(x, y); drawContext.transform.scale(one, one, androidx.compose.ui.geometry.Offset.Zero); draw(); drawContext.canvas.restore()
    }
    @Test fun buddiesOne() = buddies(listOf("Garden", "Cats", "Rainy", "Space"))
    @Test fun buddiesTwo() = buddies(listOf("Snacks", "Ocean", "Forest"))
    @Test fun buddiesThree() = buddies(listOf("Festival", "FestivalSnow", "FestivalParty"))

    private val waited = Countdown("7", "Weekend trip", java.time.LocalDate.now().plusDays(14).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toEpochSecond(), 0)
    @Test fun countdowns() = paparazzi.screen { androidx.compose.foundation.layout.Column(Modifier.background(sidebar).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        listOf(0, 1, 2, 3, 4, 5, 6, 7).forEach { who -> CountdownCard(waited.copy(who = who, name = if (who == 3) "The long flight home to see everybody again" else waited.name), listOf(14L, 1, 0, 128)[who % 4], false, Modifier.fillMaxWidth()) {} }
        CountdownCard(waited.copy(who = 1), 3, true, Modifier.fillMaxWidth()) {}
    } }
    @Test fun countdownForm() = paparazzi.screen { CountdownForm(chats.first { !it.self && !it.group }, null, {}) { _, _, _ -> } }
    @Test fun widgetsMore() = homeScreen {
        listOf(AppStyle.Cats to (250 to 130), AppStyle.Classic to (180 to 130), AppStyle.Rainy to (330 to 130)).forEach { (style, size) ->
            Widget("One person", look(style), size)
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { Widget("Next reminder", look(style), 230 to 130); Widget("Selfie video", look(style)) }
        }
    }
    private fun newWidgets(style: AppStyle) = homeScreen {
        val content = look(style)
        fun gap() = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
        androidx.compose.foundation.layout.Row(horizontalArrangement = gap()) { Widget("Countdown", content); Widget("Your character", content) }
        androidx.compose.foundation.layout.Row(horizontalArrangement = gap()) { Widget("Latest photo", content); Widget("Voice note", content) }
        Widget("Quick calls", content); Widget("Note to self", content)
        // With the app lock on, and with nothing to show.
        val locked = WidgetContent(style, content.paint, snapDark, emptyList(), "Bliss is locked. Tap to open.")
        androidx.compose.foundation.layout.Row(horizontalArrangement = gap()) { Widget("Latest photo", locked, 150 to 130); Widget("Your character", locked, 110 to 130) }
    }
    @Test fun widgetsNew() = newWidgets(AppStyle.Cats)
    @Test fun widgetsNewClassic() = newWidgets(AppStyle.Classic)
    @Test fun widgetsNewOcean() = newWidgets(AppStyle.Ocean)

    /** Draws the pictures phones before Android 15 show in the list of widgets: run with BLISS_WIDGET_PREVIEWS set to a folder. */
    @Test fun widgetPreviews() {
        val folder = System.getenv("BLISS_WIDGET_PREVIEWS") ?: return
        if (snapDark) return
        val content = look(AppStyle.Cats)
        widgetKinds.forEach { kind ->
            val side = { dp: Int -> android.view.View.MeasureSpec.makeMeasureSpec((dp * paparazzi.context.resources.displayMetrics.density).toInt(), android.view.View.MeasureSpec.EXACTLY) }
            val view = sheet(paparazzi.context, kind, content, kind.width, kind.height)
            view.measure(side(kind.width), side(kind.height))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val map = android.graphics.Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(map))
            java.io.File(folder, kind.receiver.simpleName + ".png").outputStream().use { map.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** Every background behind a wide picture, and every scene a widget can show: nothing may be cut off. */
    @Test fun backdrops() { val picture = scene(0, 800, 450); paparazzi.screen { androidx.compose.foundation.layout.Column(Modifier.background(sidebar)) {
        val ambient = Ambient().also { it.still(picture) }
        Backdrop.entries.chunked(5).forEach { row -> androidx.compose.foundation.layout.Row(Modifier.weight(1f)) { row.forEach { backdrop ->
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                BackdropPaper(backdrop, ambient, false, Modifier.fillMaxSize())
                androidx.compose.foundation.Image(picture.asImageBitmap(), null, Modifier.fillMaxWidth().padding(4.dp))
            }
        } } }
    } } }
    private fun sceneWidgets(height: Int, month: Int) { festiveMonth = month; try { homeScreen {
        AppStyle.drawn.chunked(2).forEach { pair ->
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { pair.forEach { style ->
                Widget("Your chats", look(style), 178 to height)
            } }
        }
        Widget("Countdown", look(AppStyle.Festival), 340 to height)
    } } finally { festiveMonth = null } }
    @Test fun widgetScenes() = sceneWidgets(130, 1)
    @Test fun widgetScenesParty() = sceneWidgets(130, 6)
    @Test fun widgetScenesTall() = sceneWidgets(146, 10)
    private fun backed(backdrop: Backdrop) = clipFile.edited(null, false, backdrop)
    @Test fun sendHearts() = mediaSend(Draft(file = backed(Backdrop.Hearts)))
    @Test fun sendScene() = mediaSend(Draft(file = backed(Backdrop.Garden)))
    private fun backedViewer(backdrop: Backdrop, bare: Boolean = false) {
        val row = Entry("p2", "The view from the top", true, now - 600, false, media = MediaInfo.seal("p2.jpg", "image/jpeg", ByteArray(40), backdrop = backdrop).first)
        paparazzi.screen { inline { MediaViewer(row, Preview(row.id, scene(0, 800, 450)), listOf(row), false, {}, "Alex Reed", null, {}, {}, {}, { null }, bare) {} } }
    }
    @Test fun viewerGlow() = backedViewer(Backdrop.Glow)
    @Test fun viewerGlowAlone() = backedViewer(Backdrop.Glow, true)
    @Test fun viewerSky() = backedViewer(Backdrop.Sky)
    @Test fun viewerCats() = backedViewer(Backdrop.Cats)
    @Test fun viewerPlain() = backedViewer(Backdrop.Plain)

    /** What changed the look of a chat, and the call you are in. */
    @Test fun chatNews() = paparazzi.screen { androidx.compose.foundation.layout.Column(Modifier.background(sidebar).padding(vertical = 30.dp)) {
        fun told(text: String, own: Boolean, author: String = "") = Entry("1", text, own, now, true, author = author, notice = "style")
        ThemeNote(told("Alex Reed set the Cats theme for everyone here.", true), false) {}
        ThemeNote(told("Maya set the Deep sea theme for everyone here.", false, "Maya"), false) {}
        ThemeNote(told("Leo Park set the Space theme for everyone here.", false, "Leo Park"), true) {}
        ThemeNote(told("Maya set a chat style for everyone here.", false), false, null)
        ThemeNote(told("Maya stopped sharing a chat style.", false), false) {}
        ThemeNote(checkNotNull(ownThemeRow("102|$now")), false) {}
        ThemeNote(checkNotNull(ownThemeRow("-1|$now")), false) {}
        LiveCallNote(LiveCall("c", "Maya", true, "Ringing…", null)) {}
        LiveCallNote(LiveCall("c", "Maya", false, "Reconnecting…", 1)) {}
    } }
    @Test fun noteBox() = paparazzi.screen { androidx.compose.foundation.layout.Box(Modifier.background(Color(0xFF3C4C5C))) { NoteBox({}) {} } }
    @Test fun emojiSearching() = paparazzi.screen { androidx.compose.foundation.layout.Column { ReactionPanel(380.dp, false, {}) {}; androidx.compose.foundation.layout.Spacer(Modifier.size(20.dp)); ReactionPanel(EMOJI_SEARCH, true, {}) {} } }
    /** Still ringing, out of the way. */
    @Test fun callCornerRinging() {
        val model = paparazzi.model(home)
        paparazzi.screen { androidx.compose.foundation.layout.Box { ChatList(home, model); CallCorner("Maya", false, { Avatar(model, "Maya", "", it) }, {}, "Ringing…") {} } }
    }
}
