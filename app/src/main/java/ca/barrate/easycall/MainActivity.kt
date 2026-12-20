package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.ContentResolver
import android.provider.CallLog
import android.provider.ContactsContract
import android.text.format.DateUtils
import android.provider.Settings
import android.widget.CheckBox
import android.telecom.TelecomManager
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Home screen: signal status, big buttons for the people she calls, and a big keypad. */
class MainActivity : Activity() {

    private lateinit var content: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var statusView: TextView? = null
    private var showKeypad = false
    private var update: Updater.Info? = null
    private var dialed = ""
    private var pendingName: EditText? = null
    private var pendingNum: EditText? = null

    private val ticker = object : Runnable {
        override fun run() { updateStatus(); handler.postDelayed(this, 4000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.activityStyle(this))
        super.onCreate(savedInstanceState)
        SignalWatcher.start(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        heyAli = HeyAli(this, talker!!, null, "Home, Phone, Text messages, or Apps")
        handleDialIntent(intent)
    }

    private var talker: Talker? = null
    private var heyAli: HeyAli? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDialIntent(intent)
        build()
    }

    private fun handleDialIntent(i: Intent?) {
        val data = i?.data
        if (data?.scheme == "tel") {
            dialed = data.schemeSpecificPart ?: ""
            showKeypad = true
        }
    }

    override fun onResume() {
        super.onResume()
        build()
        if (System.currentTimeMillis() - Prefs.lastUpdateCheck(this) > 12 * 3600_000L) {
            Prefs.setLastUpdateCheck(this, System.currentTimeMillis())
            Updater.check(this) { info, _ -> if (info != null) { update = info; build() } }
        }
        handler.post(ticker)
        SignalLog.dbg(this, "SCREEN", "Settings opened")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) heyAli?.start()
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        heyAli?.stop()
        talker?.stop()
        super.onPause()
    }

    override fun onDestroy() { talker?.shutdown(); super.onDestroy() }

    // ---------------------------------------------------------------- screen

    private fun build() {
        content.removeAllViews()

        content.addView(label("Ali's App", 34f, Colors.pink, bold = true))
        content.addView(versionLabel())
        heyAli?.let { content.addView(it.makeLine()) }
        update?.let { u ->
            content.addView(softButton("⬆ New version available. Tap to update", 22f, 80).apply {
                setOnClickListener { confirmUpdate(u) }
            })
        }
        content.addView(softButton("⬆ Check for updates", 22f, 80).apply {
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Checking…", Toast.LENGTH_SHORT).show()
                Updater.check(this@MainActivity) { info, err ->
                    when {
                        err != null -> Toast.makeText(this@MainActivity, err, Toast.LENGTH_LONG).show()
                        info == null -> Toast.makeText(this@MainActivity, "You have the newest version", Toast.LENGTH_LONG).show()
                        else -> { update = info; build(); confirmUpdate(info) }
                    }
                }
            }
        })
        statusView = label("", 22f).apply { setPadding(dp(8), dp(12), dp(8), dp(12)) }
        content.addView(statusView)
        updateStatus()

        // --- setup steps (only shown until done)
        if (!isDefaultDialer()) {
            content.addView(label("One-time setup", 20f, Colors.grey))
            content.addView(softButton("Step 1: Make Ali's App my phone app", 22f, 90).apply {
                setOnClickListener { requestDialerRole() }
            })
        }
        if (missingPermissions().isNotEmpty()) {
            content.addView(softButton("Step 2: Allow phone, microphone & notifications", 22f, 90).apply {
                setOnClickListener { requestPermissions(missingPermissions().toTypedArray(), 7) }
            })
        }

        // --- favourites
        val favs = Prefs.favorites(this)
        if (favs.isNotEmpty()) {
            content.addView(label("Tap a name to call. Hold a name to change it.", 20f, Colors.grey))
            if (favs.any { Prefs.isAuto(this, it.second) })
                content.addView(label("🔊 = answers itself on speakerphone", 18f, Colors.grey))
        }
        favs.forEach { (name, number) ->
            val auto = Prefs.isAuto(this, number)
            val fbOnly = Prefs.isFb(number)
            content.addView(bigButton((if (fbOnly) "💬  $name" else "📞  $name") + if (auto) "  🔊" else "", Colors.green, 30f, 110).apply {
                setOnClickListener { if (fbOnly) favoriteMenu(name, number) else confirmCall("Call $name?") { placeCall(number) } }
                setOnLongClickListener { favoriteMenu(name, number); true }
            })
        }
        content.addView(softButton("+ Add a person", 22f, 72).apply {
            setOnClickListener { addFavoriteDialog() }
        })

        // --- keypad
        content.addView(softButton(if (showKeypad) "Hide keypad" else "Dial a number", 24f, 80).apply {
            setOnClickListener { showKeypad = !showKeypad; build() }
        })
        if (showKeypad) buildKeypad()

        // --- call history (its own screen, so the home screen stays short)
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            content.addView(softButton("📋  Recent calls", 24f, 80).apply {
                setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
            })
        }

        // --- Messenger calls
        buildMessenger()
        buildVoiceSetup()

        // --- settings
        content.addView(label("Settings", 20f, Colors.grey).apply { setPadding(0, dp(24), 0, dp(4)) })
        content.addView(Switch(this).apply {
            text = "Answer calls with my voice\n(say \"answer\" or \"yes\")"
            textSize = 20f
            isChecked = Prefs.voice(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setVoice(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
        content.addView(Switch(this).apply {
            text = "Always use speakerphone on calls"
            textSize = 20f
            isChecked = Prefs.speaker(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setSpeaker(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
        // --- door buzzer
        content.addView(label("Door buzzer", 20f, Colors.grey).apply { setPadding(0, dp(24), 0, dp(4)) })
        content.addView(Switch(this).apply {
            text = "Door buzzer: ring, answer on speaker, then press ${Prefs.buzzDigit(this@MainActivity)} after 10 seconds"
            textSize = 20f
            isChecked = Prefs.buzzEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setBuzzEnabled(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
        Prefs.buzzNumbers(this).forEach { n ->
            content.addView(softButton("🚪  $n   (hold to remove)", 20f, 64).apply {
                setOnLongClickListener {
                    Prefs.saveBuzzNumbers(this@MainActivity, Prefs.buzzNumbers(this@MainActivity) - n); build(); true
                }
            })
        }
        content.addView(softButton("+ Add buzzer number", 20f, 64).apply {
            setOnClickListener { addBuzzerDialog() }
        })
        content.addView(softButton("Change key to press (now ${Prefs.buzzDigit(this)})", 20f, 64).apply {
            setOnClickListener { digitDialog() }
        })

        content.addView(softButton("Ring ${Prefs.autoDelay(this)} sec before auto-answer (tap to change)", 20f, 64).apply {
            setOnClickListener {
                val opts = listOf(3, 5, 8, 10, 15)
                val cur = Prefs.autoDelay(this@MainActivity)
                Prefs.setAutoDelay(this@MainActivity, opts[(opts.indexOf(cur) + 1) % opts.size])
                build()
            }
        })
        content.addView(Switch(this).apply {
            text = "Loud alarm + spoken warning when\nthe phone has no signal"
            textSize = 18f
            isChecked = Prefs.signalAlarm(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setSignalAlarm(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
        content.addView(Switch(this).apply {
            text = "Listen for “Hey Ali” on the main screen\n(uses the microphone while it is open)"
            textSize = 18f
            isChecked = Prefs.wake(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setWake(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
        val voskLabel = when {
            VoskModel.ready(this) -> "✅ “Hey Ali” voice is installed"
            VoskModel.downloading -> "⬇ " + VoskModel.status
            else -> "⬇ Download the “Hey Ali” voice (about 40 MB, use Wi-Fi)"
        }
        content.addView(bigButton(voskLabel, if (VoskModel.ready(this)) Colors.green else Colors.gold, 18f, 72).apply {
            setOnClickListener {
                if (VoskModel.ready(this@MainActivity) || VoskModel.downloading) return@setOnClickListener
                VoskModel.download(this@MainActivity, { runOnUiThread { build() } }) { err ->
                    runOnUiThread {
                        build()
                        Toast.makeText(this@MainActivity, if (err == null) "“Hey Ali” voice installed" else "Download failed: $err", Toast.LENGTH_LONG).show()
                    }
                }
                build()
            }
        })
        val rate = Prefs.speechRate(this)
        val rateName = when { rate < 0.7f -> "very slow"; rate < 0.9f -> "slow"; else -> "normal" }
        content.addView(softButton("🗣 Voice speed: $rateName (tap to change)", 18f, 64).apply {
            setOnClickListener {
                val next = when { rate < 0.7f -> 0.8f; rate < 0.9f -> 1.0f; else -> 0.65f }
                Prefs.setSpeechRate(this@MainActivity, next)
                val t = Talker(this@MainActivity, always = true)
                t.say("This is how fast I will talk.") { t.shutdown() }
                build()
            }
        })
        val helpNow = Prefs.help(this)
        content.addView(softButton("🆘 Help contact: " + (helpNow?.first ?: "not set"), 20f, 64).apply {
            setOnClickListener {
                val favs = Prefs.favorites(this@MainActivity)
                val names = (favs.map { it.first } + "None (hide the help button)").toTypedArray()
                android.app.AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity)).setTitle("Who should the help button call?")
                    .setItems(names) { _, i ->
                        Prefs.setHelp(this@MainActivity, if (i < favs.size) favs[i] else null)
                        build()
                    }.setNegativeButton("Cancel", null).show()
            }
        })
        content.addView(softButton("📈 Activity log (copy it to Claude)", 20f, 64).apply {
            setOnClickListener {
                val tv = android.widget.TextView(this@MainActivity).apply {
                    text = SignalLog.read(this@MainActivity).ifEmpty { "Nothing logged yet." }
                    textSize = 11f
                    typeface = android.graphics.Typeface.MONOSPACE
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    setTextIsSelectable(true)
                }
                val sv = ScrollView(this@MainActivity).apply { addView(tv); post { fullScroll(android.view.View.FOCUS_DOWN) } }
                android.app.AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity)).setTitle("Activity log: signal, calls, voice")
                    .setView(sv)
                    .setPositiveButton("Close", null)
                    .setNeutralButton("Copy") { _, _ ->
                        val cm = getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("log", SignalLog.read(this@MainActivity, 400)))
                        Toast.makeText(this@MainActivity, "Copied", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Clear") { _, _ -> SignalLog.clear(this@MainActivity) }
                    .show()
            }
        })
        content.addView(softButton("Phone network settings", 20f, 64).apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        })
    }

    private fun listenerEnabled(): Boolean =
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "")
            .contains(packageName)

    private fun buildMessenger() {
        getSharedPreferences("report", MODE_PRIVATE).getString("helper", null)?.let { r ->
            content.addView(softButton("Show what the Messenger helper saw", 18f, 64).apply {
                setOnClickListener {
                    android.app.AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity)).setTitle("Messenger helper report")
                        .setMessage(r).setPositiveButton("OK", null).show()
                }
            })
        }
        content.addView(label("Messenger calls", 20f, Colors.grey).apply { setPadding(0, dp(24), 0, dp(4)) })
        if (!listenerEnabled()) {
            content.addView(softButton("Turn on Messenger call help", 22f, 80).apply {
                setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            })
            content.addView(label("Find Ali's App in the list and switch it on.", 18f, Colors.grey))
        } else {
            content.addView(label("✅ Messenger calls get the big buttons", 18f, Colors.green))
        }
        content.addView(label("Answer these Messenger people by themselves:", 18f, Colors.grey).apply { setPadding(0, dp(8), 0, 0) })
        Prefs.autoNames(this).forEach { n ->
            content.addView(softButton("🔊  $n   (hold to remove)", 20f, 64).apply {
                setOnLongClickListener {
                    Prefs.saveAutoNames(this@MainActivity, Prefs.autoNames(this@MainActivity) - n); build(); true
                }
            })
        }
        content.addView(softButton("+ Add a Messenger name", 20f, 64).apply {
            setOnClickListener {
                val name = EditText(this@MainActivity).apply { hint = "Name exactly as Messenger shows it"; textSize = 22f }
                val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
                box.addView(name)
                AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity)).setTitle("Messenger name").setView(box)
                    .setPositiveButton("Save") { _, _ ->
                        val n = name.text.toString().trim()
                        if (n.isNotEmpty()) { Prefs.saveAutoNames(this@MainActivity, Prefs.autoNames(this@MainActivity) + n); build() }
                    }.setNegativeButton("Cancel", null).show()
            }
        })
        content.addView(Switch(this).apply {
            text = "Also auto-answer VIDEO calls\n(this turns her camera on)"
            textSize = 18f
            isChecked = Prefs.autoVideo(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setAutoVideo(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
    }

    private fun buildKeypad() {
        content.addView(label(dialed.ifEmpty { "Enter number" }, 36f, if (dialed.isEmpty()) Colors.grey else Colors.ink, bold = true).apply {
            setPadding(0, dp(12), 0, dp(12))
        })
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
        keys.chunked(3).forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { k ->
                line.addView(softButton(k, 34f, 84).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(84), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                    setOnClickListener { dialed += k; build() }
                })
            }
            content.addView(line)
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(bigButton("⌫", Colors.red, 30f, 90).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(90), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            setOnClickListener { dialed = dialed.dropLast(1); build() }
        })
        actions.addView(bigButton("CALL", Colors.green, 30f, 90).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(90), 2f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            setOnClickListener { if (dialed.isNotEmpty()) confirmCall("Call $dialed?") { placeCall(dialed) } }
        })
        content.addView(actions)
    }

    // ---------------------------------------------------------------- status

    private fun updateStatus() {
        val tv = statusView ?: return
        var inService: Boolean? = null
        try {
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                val ss = getSystemService(TelephonyManager::class.java).serviceState
                if (ss != null) inService = ss.state == ServiceState.STATE_IN_SERVICE
            }
        } catch (_: Exception) { }
        when (inService) {
            true -> { tv.text = "✅ Phone signal OK"; tv.setTextColor(Colors.green) }
            false -> {
                tv.text = "⚠️ No phone signal right now.\nCalls can't go out or come in until it comes back."
                tv.setTextColor(Colors.red)
            }
            null -> { tv.text = "Allow permissions (Step 2) to see phone signal"; tv.setTextColor(Colors.grey) }
        }
    }

    // ---------------------------------------------------------------- actions

    private fun placeCall(number: String) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(missingPermissions().toTypedArray(), 7)
            return
        }
        try {
            getSystemService(TelecomManager::class.java)
                .placeCall(Uri.fromParts("tel", number, null), Bundle())
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't place the call", Toast.LENGTH_LONG).show()
        }
    }

    private fun addFavoriteDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val name = EditText(this).apply { hint = "Name (e.g. Daniel)"; textSize = 22f }
        val num = EditText(this).apply {
            hint = "Phone number"; textSize = 22f; inputType = InputType.TYPE_CLASS_PHONE
        }
        val fbName = EditText(this).apply { hint = "Messenger name (only if no phone number)"; textSize = 20f }
        val pick = softButton("Pick from phone contacts", 18f, 56).apply {
            setOnClickListener {
                pendingName = name; pendingNum = num
                startActivityForResult(
                    Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), 2
                )
            }
        }
        val auto = CheckBox(this).apply {
            text = "Answer their calls by itself on speakerphone"
            textSize = 18f
        }
        box.addView(pick); box.addView(name); box.addView(num); box.addView(fbName); box.addView(auto)
        AlertDialog.Builder(this, Themes.dialogStyle(this))
            .setTitle("Add a person")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val n = name.text.toString().trim()
                var p = num.text.toString().trim()
                val fb = fbName.text.toString().trim()
                if (p.isEmpty() && fb.isNotEmpty()) p = "fb:" + n.lowercase()
                if (n.isNotEmpty() && p.isNotEmpty()) {
                    Prefs.saveFavorites(this, Prefs.favorites(this) + (n to p))
                    if (fb.isNotEmpty()) Prefs.setMessengerId(this, p, fb)
                    if (!Prefs.isFb(p)) Prefs.setAuto(this, p, auto.isChecked)
                    build()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun favoriteMenu(name: String, number: String) {
        val on = Prefs.isAuto(this, number)
        val mid = Prefs.messengerId(this, number)
        val items = arrayOf(
            if (on) "Turn OFF auto-answer for $name" else "Turn ON auto-answer on speakerphone for $name",
            if (mid.isBlank()) "Set $name's Messenger name (for voice calls)" else "Messenger name: $mid (tap to change)",
            "Remove $name",
        )
        AlertDialog.Builder(this, Themes.dialogStyle(this)).setTitle(name).setItems(items) { _, which ->
            when (which) {
                0 -> { Prefs.setAuto(this, number, !on); build() }
                1 -> messengerIdDialog(name, number)
                else -> confirmDelete(name, number)
            }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun addBuzzerDialog() {
        val num = EditText(this).apply {
            hint = "Buzzer / door phone number"; textSize = 22f; inputType = InputType.TYPE_CLASS_PHONE
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        box.addView(num)
        AlertDialog.Builder(this, Themes.dialogStyle(this)).setTitle("Add buzzer number").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val n = num.text.toString().trim()
                if (n.isNotEmpty()) { Prefs.saveBuzzNumbers(this, Prefs.buzzNumbers(this) + n); build() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun digitDialog() {
        val d = EditText(this).apply {
            hint = "One key, like 9"; textSize = 22f; setText(Prefs.buzzDigit(this@MainActivity))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        box.addView(d)
        AlertDialog.Builder(this, Themes.dialogStyle(this)).setTitle("Key to press").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val k = d.text.toString().trim().take(1)
                if (k.isNotEmpty() && k[0] in "0123456789*#") { Prefs.setBuzzDigit(this, k); build() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun messengerIdDialog(name: String, number: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val id = EditText(this).apply {
            hint = "Facebook username or number"; textSize = 22f; setText(Prefs.messengerId(this@MainActivity, number))
        }
        box.addView(id)
        box.addView(label("Find it in their Facebook profile link: facebook.com/THIS-PART", 16f, Colors.grey))
        AlertDialog.Builder(this, Themes.dialogStyle(this)).setTitle("$name on Messenger").setView(box)
            .setPositiveButton("Save") { _, _ -> Prefs.setMessengerId(this, number, id.text.toString()); build() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun clickerEnabled(): Boolean =
        (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .contains(packageName + "/" + MessengerCallClicker::class.java.name)

    private fun isHomeApp(): Boolean {
        val rm = getSystemService(RoleManager::class.java)
        return rm.isRoleAvailable(RoleManager.ROLE_HOME) && rm.isRoleHeld(RoleManager.ROLE_HOME)
    }

    private fun buildVoiceSetup() {
        content.addView(label("Voice screen", 20f, Colors.grey).apply { setPadding(0, dp(24), 0, dp(4)) })
        content.addView(bigButton("🎤  Open the voice screen", Colors.green, 22f, 80).apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, VoiceHomeActivity::class.java)) }
        })
        content.addView(Switch(this).apply {
            text = "Voice screen starts listening when it opens"
            textSize = 18f
            isChecked = Prefs.voiceAuto(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setVoiceAuto(this@MainActivity, v) }
            setPadding(0, dp(12), 0, dp(12))
        })
        if (!clickerEnabled()) {
            content.addView(softButton("Turn on Messenger call button helper", 20f, 72).apply {
                setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            })
            content.addView(label("Needed so \"Messenger\" voice calls can press Messenger's call button. Find Ali's App under installed apps.", 16f, Colors.grey))
        } else {
            content.addView(label("✅ Messenger call button helper is on", 18f, Colors.green))
        }
        content.addView(softButton("🔑  Hey Ali key (Porcupine)", 22f, 72).apply {
            setOnClickListener {
                val box = android.widget.EditText(this@MainActivity).apply {
                    hint = "Paste the AccessKey here"
                    setText(Prefs.porcupineKey(this@MainActivity))
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    setSingleLine(true)
                    setTextColor(Colors.ink); setHintTextColor(Colors.grey)
                }
                val wrap = android.widget.FrameLayout(this@MainActivity).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(box) }
                AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity))
                    .setTitle("Porcupine AccessKey").setView(wrap)
                    .setPositiveButton("Save") { _, _ ->
                        Prefs.setPorcupineKey(this@MainActivity, box.text.toString())
                        VoskWake.retryPorcupine()
                        SignalLog.dbg(this@MainActivity, "PORCUPINE", "key saved (${box.text.toString().trim().length} characters), phrase file in app: ${PorcupineWake.hasPhraseFile(this@MainActivity)}")
                        build()
                    }
                    .setNegativeButton("Cancel", null).show()
            }
        })
        content.addView(label(
            when {
                PorcupineWake.ready(this) -> "✅ The Porcupine Hey Ali detector is on"
                !PorcupineWake.hasPhraseFile(this) -> "Not used yet: this version has no trained Hey Ali file"
                else -> "Not used yet: no key saved"
            }, 16f, if (PorcupineWake.ready(this)) Colors.green else Colors.grey))
        content.addView(android.widget.Switch(this).apply {
            text = "Hey Ali in other apps (Facebook, etc.)"
            textSize = 20f
            setTextColor(Colors.ink)
            isChecked = Prefs.everywhere(this@MainActivity)
            setPadding(0, dp(12), 0, dp(12))
            setOnCheckedChangeListener { _, on ->
                if (on && !VoskWake.available(this@MainActivity)) {
                    isChecked = false
                    Toast.makeText(this@MainActivity, "Download the offline Hey Ali voice first (button above).", Toast.LENGTH_LONG).show()
                } else {
                    Prefs.setEverywhere(this@MainActivity, on)
                    if (on) EverywhereService.startIfWanted(this@MainActivity) else EverywhereService.stop(this@MainActivity)
                }
            }
        })
        content.addView(android.widget.Switch(this).apply {
            text = "Update by itself at night"
            textSize = 20f
            setTextColor(Colors.ink)
            isChecked = Prefs.autoUpdate(this@MainActivity)
            setPadding(0, dp(12), 0, dp(12))
            setOnCheckedChangeListener { _, on ->
                Prefs.setAutoUpdate(this@MainActivity, on)
                if (on && !packageManager.canRequestPackageInstalls()) Updater.allowedToInstall(this@MainActivity)
            }
        })
        content.addView(label("Between 1 and 5 in the morning, with the screen off and no call. It asks for no taps if Android allows it.", 16f, Colors.grey))
        content.addView(softButton("🧩  Choose her apps", 22f, 72).apply {
            setOnClickListener {
                val all = Apps.candidates(this@MainActivity).filter { it.pkg != Apps.FACTOR }
                val hidden = Prefs.hiddenApps(this@MainActivity).toMutableSet()
                val checked = BooleanArray(all.size) { all[it].pkg !in hidden }
                AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity))
                    .setTitle("Apps she can see")
                    .setMultiChoiceItems(all.map { it.label }.toTypedArray(), checked) { _, i, on ->
                        if (on) hidden.remove(all[i].pkg) else hidden.add(all[i].pkg)
                    }
                    .setPositiveButton("Save") { _, _ -> Prefs.setHiddenApps(this@MainActivity, hidden) }
                    .setNegativeButton("Cancel", null).show()
            }
        })
        content.addView(label("🎨 Look of the app", 20f, Colors.grey).apply { setPadding(0, dp(16), 0, dp(4)) })
        Themes.all.forEach { th ->
            val on = th.id == Themes.cur.id
            content.addView(softButton((if (on) "✓  " else "") + th.label, 20f, 64).apply {
                setOnClickListener { Themes.set(this@MainActivity, th.id); recreate() }
            })
        }
        content.addView(softButton("🔄  Restart phone", 22f, 80).apply {
            setOnClickListener {
                if (!clickerEnabled() || MessengerCallClicker.instance == null) {
                    AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity))
                        .setTitle("Turn on the helper first")
                        .setMessage("Restart uses the Messenger call button helper above. Turn it on, then try again.")
                        .setPositiveButton("OK", null).show()
                } else {
                    AlertDialog.Builder(this@MainActivity, Themes.dialogStyle(this@MainActivity))
                        .setTitle("Restart the phone?")
                        .setMessage("The phone's power menu will open. Tap Restart. Calls can't come in until it has started again, and it may ask for her PIN.")
                        .setPositiveButton("Open power menu") { _, _ ->
                            SignalLog.dbg(this@MainActivity, "SCREEN", "restart: power menu opened")
                            MessengerCallClicker.openPowerMenu()
                        }
                        .setNegativeButton("Cancel", null).show()
                }
            }
        })
        if (!isHomeApp()) {
            content.addView(bigButton("🏠  Make Ali's App her Home button", Colors.pink, 20f, 80).apply {
                setOnClickListener {
                    val rm = getSystemService(RoleManager::class.java)
                    if (rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                        startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 3)
                    }
                }
            })
            content.addView(label("Then the phone's round Home button always brings her back here, even from Instagram or Facebook. To undo: phone Settings, Apps, Default apps, Home app.", 16f, Colors.grey))
        } else {
            content.addView(label("✅ The Home button brings her back to Ali's App", 18f, Colors.green))
        }
    }

    private fun confirmUpdate(info: Updater.Info) {
        AlertDialog.Builder(this, Themes.dialogStyle(this))
            .setTitle("Update Ali's App?")
            .setMessage("A newer version is ready. It will download, then Android asks you to tap Install. Your people and settings are kept.")
            .setPositiveButton("Update") { _, _ ->
                if (Updater.allowedToInstall(this)) {
                    Toast.makeText(this, "Downloading…", Toast.LENGTH_LONG).show()
                    Updater.install(this, info) { err ->
                        if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, "Allow installs for Ali's App, then tap Update again", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    private fun confirmDelete(name: String, number: String) {
        AlertDialog.Builder(this, Themes.dialogStyle(this))
            .setTitle("Remove $name?")
            .setPositiveButton("Remove") { _, _ ->
                Prefs.saveFavorites(this, Prefs.favorites(this).filterNot { it.first == name && it.second == number })
                Prefs.setAuto(this, number, false)
                build()
            }
            .setNegativeButton("Keep", null)
            .show()
    }

    private fun isDefaultDialer() =
        getSystemService(TelecomManager::class.java).defaultDialerPackage == packageName

    private fun requestDialerRole() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 1)
        } else {
            Toast.makeText(this, "This phone doesn't allow changing the phone app", Toast.LENGTH_LONG).show()
        }
    }

    private fun missingPermissions(): List<String> = listOf(
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS,
    ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK && data?.data != null) {
            contentResolver.query(
                data.data!!,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    pendingName?.setText(c.getString(0))
                    pendingNum?.setText(c.getString(1))
                }
            }
            return
        }
        build()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        build()
    }
}
