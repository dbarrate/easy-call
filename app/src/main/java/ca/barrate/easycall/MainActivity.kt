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
    private var showAllHistory = false
    private var update: Updater.Info? = null
    private var dialed = ""
    private var pendingName: EditText? = null
    private var pendingNum: EditText? = null

    private val ticker = object : Runnable {
        override fun run() { updateStatus(); handler.postDelayed(this, 4000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.WHITE) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        handleDialIntent(intent)
    }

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
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    // ---------------------------------------------------------------- screen

    private fun build() {
        content.removeAllViews()

        content.addView(label("Easy Call", 34f, Color.BLACK, bold = true))
        update?.let { u ->
            content.addView(bigButton("⬆ New version available. Tap to update", Colors.blue, 22f, 80).apply {
                setOnClickListener { confirmUpdate(u) }
            })
        }
        statusView = label("", 22f).apply { setPadding(dp(8), dp(12), dp(8), dp(12)) }
        content.addView(statusView)
        updateStatus()

        // --- setup steps (only shown until done)
        if (!isDefaultDialer()) {
            content.addView(label("One-time setup", 20f, Colors.grey))
            content.addView(bigButton("Step 1: Make Easy Call my phone app", Colors.blue, 22f, 90).apply {
                setOnClickListener { requestDialerRole() }
            })
        }
        if (missingPermissions().isNotEmpty()) {
            content.addView(bigButton("Step 2: Allow phone, microphone & notifications", Colors.blue, 22f, 90).apply {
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
            content.addView(bigButton("📞  $name" + if (auto) "  🔊" else "", Colors.green, 30f, 110).apply {
                setOnClickListener { placeCall(number) }
                setOnLongClickListener { favoriteMenu(name, number); true }
            })
        }
        content.addView(bigButton("+ Add a person", Colors.grey, 22f, 72).apply {
            setOnClickListener { addFavoriteDialog() }
        })

        // --- keypad
        content.addView(bigButton(if (showKeypad) "Hide keypad" else "Dial a number", Colors.blue, 24f, 80).apply {
            setOnClickListener { showKeypad = !showKeypad; build() }
        })
        if (showKeypad) buildKeypad()

        // --- call history
        buildHistory()

        // --- Messenger calls
        buildMessenger()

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
            content.addView(bigButton("🚪  $n   (hold to remove)", Colors.grey, 20f, 64).apply {
                setOnLongClickListener {
                    Prefs.saveBuzzNumbers(this@MainActivity, Prefs.buzzNumbers(this@MainActivity) - n); build(); true
                }
            })
        }
        content.addView(bigButton("+ Add buzzer number", Colors.grey, 20f, 64).apply {
            setOnClickListener { addBuzzerDialog() }
        })
        content.addView(bigButton("Change key to press (now ${Prefs.buzzDigit(this)})", Colors.grey, 20f, 64).apply {
            setOnClickListener { digitDialog() }
        })

        content.addView(bigButton("Ring ${Prefs.autoDelay(this)} sec before auto-answer (tap to change)", Colors.grey, 20f, 64).apply {
            setOnClickListener {
                val opts = listOf(3, 5, 8, 10, 15)
                val cur = Prefs.autoDelay(this@MainActivity)
                Prefs.setAutoDelay(this@MainActivity, opts[(opts.indexOf(cur) + 1) % opts.size])
                build()
            }
        })
        content.addView(bigButton("Check for updates  (version ${Updater.installedCode(this)})", Colors.grey, 20f, 64).apply {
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
        content.addView(bigButton("Phone network settings", Colors.grey, 20f, 64).apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        })
    }

    private fun buildHistory() {
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return
        content.addView(label("Recent calls", 24f, Color.BLACK, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
        val limit = if (showAllHistory) 40 else 8
        val args = Bundle().apply {
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(CallLog.Calls.DATE))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
        }
        var count = 0
        try {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.CACHED_NAME),
                args, null
            )?.use { c ->
                while (c.moveToNext()) {
                    count++
                    val number = c.getString(0) ?: ""
                    val type = c.getInt(1)
                    val whenText = DateUtils.getRelativeTimeSpanString(
                        c.getLong(2), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                        DateUtils.FORMAT_ABBREV_RELATIVE
                    ).toString() + "  ·  " + DateUtils.formatDateTime(
                        this, c.getLong(2), DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
                    )
                    val name = Prefs.nameFor(this, number) ?: c.getString(3)?.takeIf { it.isNotBlank() }
                        ?: number.ifBlank { "Unknown caller" }
                    val (arrow, what, color) = when (type) {
                        CallLog.Calls.MISSED_TYPE -> Triple("✖", "Missed", Colors.red)
                        CallLog.Calls.REJECTED_TYPE -> Triple("✖", "Declined", Colors.red)
                        CallLog.Calls.OUTGOING_TYPE -> Triple("↗", "Called", Colors.grey)
                        CallLog.Calls.BLOCKED_TYPE -> Triple("✖", "Blocked", Colors.red)
                        else -> Triple("↙", "Received", Colors.grey)
                    }
                    content.addView(bigButton("$arrow  $name\n$what · $whenText", color, 20f, 84).apply {
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setPadding(dp(20), 0, dp(12), 0)
                        if (number.isNotBlank()) setOnClickListener { placeCall(number) }
                    })
                }
            }
        } catch (_: Exception) { }
        if (count == 0) content.addView(label("No calls yet", 20f, Colors.grey))
        if (count >= limit || showAllHistory) {
            content.addView(bigButton(if (showAllHistory) "Show fewer" else "Show more", Colors.blue, 20f, 64).apply {
                setOnClickListener { showAllHistory = !showAllHistory; build() }
            })
        }
    }

    private fun listenerEnabled(): Boolean =
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "")
            .contains(packageName)

    private fun buildMessenger() {
        content.addView(label("Messenger calls", 20f, Colors.grey).apply { setPadding(0, dp(24), 0, dp(4)) })
        if (!listenerEnabled()) {
            content.addView(bigButton("Turn on Messenger call help", Colors.blue, 22f, 80).apply {
                setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            })
            content.addView(label("Find Easy Call in the list and switch it on.", 18f, Colors.grey))
        } else {
            content.addView(label("✅ Messenger calls get the big buttons", 18f, Colors.green))
        }
        content.addView(label("Answer these Messenger people by themselves:", 18f, Colors.grey).apply { setPadding(0, dp(8), 0, 0) })
        Prefs.autoNames(this).forEach { n ->
            content.addView(bigButton("🔊  $n   (hold to remove)", Colors.grey, 20f, 64).apply {
                setOnLongClickListener {
                    Prefs.saveAutoNames(this@MainActivity, Prefs.autoNames(this@MainActivity) - n); build(); true
                }
            })
        }
        content.addView(bigButton("+ Add a Messenger name", Colors.grey, 20f, 64).apply {
            setOnClickListener {
                val name = EditText(this@MainActivity).apply { hint = "Name exactly as Messenger shows it"; textSize = 22f }
                val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
                box.addView(name)
                AlertDialog.Builder(this@MainActivity).setTitle("Messenger name").setView(box)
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
        content.addView(label(dialed.ifEmpty { "Enter number" }, 36f, if (dialed.isEmpty()) Color.GRAY else Color.BLACK, bold = true).apply {
            setPadding(0, dp(12), 0, dp(12))
        })
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
        keys.chunked(3).forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { k ->
                line.addView(bigButton(k, Colors.grey, 34f, 84).apply {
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
            setOnClickListener { if (dialed.isNotEmpty()) placeCall(dialed) }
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
        val pick = bigButton("Pick from phone contacts", Colors.blue, 18f, 56).apply {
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
        box.addView(pick); box.addView(name); box.addView(num); box.addView(auto)
        AlertDialog.Builder(this)
            .setTitle("Add a person")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val n = name.text.toString().trim()
                val p = num.text.toString().trim()
                if (n.isNotEmpty() && p.isNotEmpty()) {
                    Prefs.saveFavorites(this, Prefs.favorites(this) + (n to p))
                    Prefs.setAuto(this, p, auto.isChecked)
                    build()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun favoriteMenu(name: String, number: String) {
        val on = Prefs.isAuto(this, number)
        val items = arrayOf(
            if (on) "Turn OFF auto-answer for $name" else "Turn ON auto-answer on speakerphone for $name",
            "Remove $name",
        )
        AlertDialog.Builder(this).setTitle(name).setItems(items) { _, which ->
            if (which == 0) { Prefs.setAuto(this, number, !on); build() } else confirmDelete(name, number)
        }.setNegativeButton("Cancel", null).show()
    }

    private fun addBuzzerDialog() {
        val num = EditText(this).apply {
            hint = "Buzzer / door phone number"; textSize = 22f; inputType = InputType.TYPE_CLASS_PHONE
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        box.addView(num)
        AlertDialog.Builder(this).setTitle("Add buzzer number").setView(box)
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
        AlertDialog.Builder(this).setTitle("Key to press").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val k = d.text.toString().trim().take(1)
                if (k.isNotEmpty() && k[0] in "0123456789*#") { Prefs.setBuzzDigit(this, k); build() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun confirmUpdate(info: Updater.Info) {
        AlertDialog.Builder(this)
            .setTitle("Update Easy Call?")
            .setMessage("A newer version is ready. It will download, then Android asks you to tap Install. Your people and settings are kept.")
            .setPositiveButton("Update") { _, _ ->
                if (Updater.allowedToInstall(this)) {
                    Toast.makeText(this, "Downloading…", Toast.LENGTH_LONG).show()
                    Updater.install(this, info) { err ->
                        if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, "Allow installs for Easy Call, then tap Update again", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    private fun confirmDelete(name: String, number: String) {
        AlertDialog.Builder(this)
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
