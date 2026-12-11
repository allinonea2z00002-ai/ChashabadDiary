package com.chashabad.diary

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

data class Crop(
    var id: Long, var name: String, var emoji: String, var plantDate: String,
    var landBigha: Double, var workers: Int, var baseCost: Int,
    var progress: Int, var demo: Boolean, var note: String
)

data class DiaryEvent(
    var id: Long, var cropId: Long, var type: String, var title: String,
    var date: String, var kg: Double, var cost: Int, var demo: Boolean
)

class MainActivity : Activity() {

    private val crops = mutableListOf<Crop>()
    private val events = mutableListOf<DiaryEvent>()
    private var tab = 0
    private var query = ""
    private var detailId: Long = -1L
    private var showBackup = false
    private val backupHandler = Handler(Looper.getMainLooper())
    private var backupRunnable: Runnable? = null
    companion object {
        const val REQ_EXPORT = 1001
        const val REQ_IMPORT = 1002
        const val REQ_PICK_AUTO = 1003
    }

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private var listBox: LinearLayout? = null
    private var listRenderer: (() -> Unit)? = null

    // ---------- helpers ----------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun bn(s: String): String {
        val d = "০১২৩৪৫৬৭৮৯"
        return s.map { if (it in '0'..'9') d[it - '0'] else it }.joinToString("")
    }
    private fun money(n: Int): String {
        val s = n.toString()
        val sb = StringBuilder()
        for (i in s.indices) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
            sb.append(s[i])
        }
        return bn(sb.toString())
    }
    private fun num(v: Double): String =
        if (v == v.toLong().toDouble()) bn(v.toLong().toString()) else bn(v.toString())

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false,
                   gravity: Int = Gravity.START, serif: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text; t.textSize = size; t.setTextColor(color); t.gravity = gravity
        if (bold) t.setTypeface(if (serif) Typeface.SERIF else Typeface.DEFAULT, Typeface.BOLD)
        else if (serif) t.typeface = Typeface.SERIF
        return t
    }
    private fun rounded(bg: Int, radius: Int, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(bg); g.cornerRadius = dp(radius).toFloat()
        if (stroke > 0) g.setStroke(dp(stroke), strokeColor)
        return g
    }
    private fun box(vertical: Boolean = true): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        return l
    }
    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT,
                   h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
                   weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight)
    private fun margins(v: View, l: Int, t: Int, r: Int, b: Int) {
        val p = v.layoutParams as? LinearLayout.LayoutParams ?: lp()
        p.setMargins(dp(l), dp(t), dp(r), dp(b)); v.layoutParams = p
    }
    private fun pad(v: View, l: Int, t: Int, r: Int, b: Int) =
        v.setPadding(dp(l), dp(t), dp(r), dp(b))
    private fun btn(text: String, bg: Int, fg: Int = Color.WHITE, size: Float = 15f): Button {
        val b = Button(this)
        b.text = text; b.textSize = size; b.setTextColor(fg)
        b.background = rounded(bg, 14); b.isAllCaps = false
        return b
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------- data ----------
    private fun cropCost(c: Crop): Int =
        c.baseCost + events.filter { it.cropId == c.id && it.type != "বিক্রি" }.sumOf { it.cost }
    private fun totalCost(): Int = crops.sumOf { cropCost(it) }
    private fun totalIncome(): Int = events.filter { it.type == "বিক্রি" }.sumOf { it.cost }
    private fun cropEvents(c: Crop) = events.filter { it.cropId == c.id }
    private fun fertilizerEvents(c: Crop) = cropEvents(c).filter { it.type == "সার" }
    private fun filtered(): List<Crop> =
        if (query.isBlank()) crops else crops.filter { it.name.contains(query.trim()) }

    private fun seedDemo() {
        crops.clear(); events.clear()
        crops.add(Crop(1, "ধান", "🌾", "১৫ জুন", 2.0, 8, 11200, 70, true, "পরের বছর একই সময়ে সার দিতে হবে।"))
        crops.add(Crop(2, "বাদাম", "🥜", "২৮ মে", 1.0, 5, 8200, 45, true, ""))
        crops.add(Crop(3, "ভুট্টা", "🌽", "৫ জুন", 3.0, 10, 15000, 60, true, ""))
        events.add(DiaryEvent(11, 1, "সার", "ইউরিয়া", "১ জুলাই", 20.0, 550, true))
        events.add(DiaryEvent(12, 1, "সার", "টিএসপি", "১০ জুলাই", 15.0, 750, true))
        events.add(DiaryEvent(13, 1, "বিক্রি", "আগের মৌসুমের ধান বিক্রি", "২০ জুলাই", 0.0, 43700, true))
    }

    private fun cropsJson(): JSONArray {
        val ca = JSONArray()
        for (c in crops) ca.put(JSONObject()
            .put("id", c.id).put("name", c.name).put("emoji", c.emoji)
            .put("plantDate", c.plantDate).put("land", c.landBigha)
            .put("workers", c.workers).put("baseCost", c.baseCost)
            .put("progress", c.progress).put("demo", c.demo).put("note", c.note))
        return ca
    }
    private fun eventsJson(): JSONArray {
        val ea = JSONArray()
        for (e in events) ea.put(JSONObject()
            .put("id", e.id).put("cropId", e.cropId).put("type", e.type)
            .put("title", e.title).put("date", e.date).put("kg", e.kg)
            .put("cost", e.cost).put("demo", e.demo))
        return ea
    }
    private fun backupJson(): String = JSONObject()
        .put("app", "chashabad-diary").put("version", 1)
        .put("exportedAt", System.currentTimeMillis())
        .put("crops", cropsJson()).put("events", eventsJson()).toString(2)

    private fun save() {
        // Local save first — always succeeds, offline-first.
        getSharedPreferences("diary", Context.MODE_PRIVATE).edit()
            .putString("crops", cropsJson().toString())
            .putString("events", eventsJson().toString()).apply()
        scheduleAutoBackup()
    }

    // ---------- Backup: file + Google Drive (SAF) ----------
    // Clear-data/uninstall wipes SharedPreferences, but NOT a file the user
    // picked in Downloads or Google Drive. Auto-backup writes the full JSON
    // to that picked file on every change; picking Drive = cloud backup.
    private fun backupPrefs() = getSharedPreferences("backup", Context.MODE_PRIVATE)

    private fun scheduleAutoBackup() {
        val uriStr = backupPrefs().getString("auto_uri", null) ?: return
        backupRunnable?.let { backupHandler.removeCallbacks(it) }
        val r = Runnable { writeBackupTo(Uri.parse(uriStr), auto = true) }
        backupRunnable = r
        backupHandler.postDelayed(r, 800)
    }

    private fun writeBackupTo(uri: Uri, auto: Boolean) {
        val json = backupJson()
        Thread {
            try {
                val out = contentResolver.openOutputStream(uri, "wt")
                    ?: throw IllegalStateException("open failed")
                out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                backupPrefs().edit()
                    .putLong("last_backup_ms", System.currentTimeMillis())
                    .putBoolean("last_backup_ok", true).apply()
                if (!auto) runOnUiThread { toast("ব্যাকআপ সেভ হয়েছে ✅"); if (showBackup) rebuild() }
                else if (showBackup) runOnUiThread { rebuild() }
            } catch (e: Exception) {
                backupPrefs().edit().putBoolean("last_backup_ok", false).apply()
                // Local data is already saved — only warn, never lose data.
                runOnUiThread {
                    toast("⚠ ব্যাকআপ ফাইলে লেখা যায়নি (ইন্টারনেট/Drive দেখুন)। ফোনে হিসাব সেভ আছে।")
                    if (showBackup) rebuild()
                }
            }
        }.start()
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) return cur.getString(0) ?: "chashabad-diary-backup.json"
            }
        } catch (e: Exception) { }
        return uri.lastPathSegment ?: "chashabad-diary-backup.json"
    }

    private fun pickExportFile() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "chashabad-diary-backup.json")
        }
        try { startActivityForResult(i, REQ_EXPORT) }
        catch (e: Exception) { toast("ফাইল বাছাই করা যায়নি") }
    }
    private fun pickAutoBackupFile() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "chashabad-diary-backup.json")
        }
        try { startActivityForResult(i, REQ_PICK_AUTO) }
        catch (e: Exception) { toast("ফাইল বাছাই করা যায়নি") }
    }
    private fun pickImportFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
        }
        try { startActivityForResult(i, REQ_IMPORT) }
        catch (e: Exception) { toast("ফাইল বাছাই করা যায়নি") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT -> writeBackupTo(uri, auto = false)
            REQ_PICK_AUTO -> {
                try {
                    contentResolver.takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } catch (e: Exception) { }
                backupPrefs().edit().putString("auto_uri", uri.toString())
                    .putString("auto_name", displayName(uri)).apply()
                toast("অটো ব্যাকআপ চালু হয়েছে ✅")
                writeBackupTo(uri, auto = false)
                if (showBackup) rebuild()
            }
            REQ_IMPORT -> readAndConfirmImport(uri)
        }
    }

    private fun readAndConfirmImport(uri: Uri) {
        Thread {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText()
                    ?: throw IllegalStateException("read failed")
                val rootObj = JSONObject(text)
                val ca = rootObj.getJSONArray("crops")
                val ea = rootObj.optJSONArray("events") ?: JSONArray()
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("হিসাব ফিরিয়ে আনবেন?")
                        .setMessage("ব্যাকআপে ${bn(ca.length().toString())}টি ফসল আছে। এখনকার হিসাব বদলে ব্যাকআপের হিসাব বসবে।")
                        .setPositiveButton("হ্যাঁ, ফিরিয়ে আনুন") { _, _ ->
                            try {
                                val newCrops = mutableListOf<Crop>()
                                val newEvents = mutableListOf<DiaryEvent>()
                                for (i in 0 until ca.length()) {
                                    val o = ca.getJSONObject(i)
                                    newCrops.add(Crop(o.getLong("id"), o.getString("name"),
                                        o.optString("emoji", "🌱"), o.optString("plantDate"),
                                        o.optDouble("land", 0.0), o.optInt("workers"),
                                        o.optInt("baseCost"), o.optInt("progress"),
                                        o.optBoolean("demo"), o.optString("note")))
                                }
                                for (i in 0 until ea.length()) {
                                    val o = ea.getJSONObject(i)
                                    newEvents.add(DiaryEvent(o.getLong("id"), o.getLong("cropId"),
                                        o.optString("type"), o.optString("title"),
                                        o.optString("date"), o.optDouble("kg", 0.0),
                                        o.optInt("cost"), o.optBoolean("demo")))
                                }
                                crops.clear(); crops.addAll(newCrops)
                                events.clear(); events.addAll(newEvents)
                                detailId = -1; showBackup = false; save()
                                toast("হিসাব ফিরে এসেছে ✅"); rebuild()
                            } catch (e: Exception) {
                                toast("❌ ব্যাকআপ ফাইলটা ঠিক নেই, হিসাব বদলানো হয়নি")
                            }
                        }
                        .setNegativeButton("না", null).show()
                }
            } catch (e: Exception) {
                runOnUiThread { toast("❌ এই ফাইল পড়া যায়নি। ঠিক ব্যাকআপ ফাইল বাছুন।") }
            }
        }.start()
    }

    private fun renderBackup() {
        content.setBackgroundColor(Color.parseColor("#FDF6E3")); pad(content, 16, 14, 16, 24)
        val back = btn("← ফিরে যান", Color.parseColor("#9A3412"), size = 14f)
        back.setOnClickListener { showBackup = false; rebuild() }
        content.addView(back)
        val title = tv("💾 ব্যাকআপ — হিসাব নিরাপদ রাখুন", 22f, Color.parseColor("#292524"), bold = true)
        margins(title, 0, 14, 0, 8); content.addView(title)
        content.addView(tv(
            "ফোনে অ্যাপের ডাটা clear করলে বা অ্যাপ মুছে ফেললে অ্যাপের ভেতরের হিসাব মুছে যায়। " +
            "কিন্তু Downloads বা Google Drive-এ রাখা ব্যাকআপ ফাইল মুছে যায় না — সেখান থেকে সব হিসাব ফিরিয়ে আনা যায়।",
            15f, Color.parseColor("#44403C")))
        val p = backupPrefs()
        val autoName = p.getString("auto_name", null)
        val lastMs = p.getLong("last_backup_ms", 0L)
        val lastText = if (lastMs > 0)
            bn(SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.ENGLISH).format(Date(lastMs)))
            else "এখনো হয়নি"
        val status = tv(
            if (autoName != null)
                "অটো ব্যাকআপ: চালু ✅\nফাইল: $autoName\nশেষ ব্যাকআপ: $lastText" +
                if (!p.getBoolean("last_backup_ok", true)) "\n⚠ শেষবার লেখা যায়নি — ইন্টারনেট/Drive দেখুন, ফোনে হিসাব সেভ আছে।" else ""
            else "অটো ব্যাকআপ: বন্ধ\nশেষ ব্যাকআপ: $lastText",
            15f, Color.parseColor("#292524"))
        status.background = rounded(Color.WHITE, 12, 1, Color.parseColor("#E3D5B8"))
        pad(status, 14, 12, 14, 12); margins(status, 0, 14, 0, 14); content.addView(status)

        content.addView(tv("১) ক্লাউড / অটো ব্যাকআপ", 17f, Color.BLACK, bold = true))
        content.addView(tv(
            "নিচের বোতামে চাপ দিয়ে Google Drive বাছুন — তাহলে প্রতিবার হিসাব বদলালেই Drive-এ অটো সেভ হবে, এটাই ক্লাউড ব্যাকআপ। " +
            "Downloads বাছলে ফোনের ফাইলে অটো সেভ হবে। ইন্টারনেট না থাকলেও ফোনে লেখা যাবে, Drive পরে আপডেট হবে।",
            14f, Color.parseColor("#44403C")))
        val pickAuto = btn("☁ Drive / Downloads-এ অটো ব্যাকআপ চালু করুন", Color.parseColor("#1B8A3C"), size = 15f)
        pad(pickAuto, 0, 10, 0, 10); margins(pickAuto, 0, 10, 0, 8)
        pickAuto.setOnClickListener { pickAutoBackupFile() }
        content.addView(pickAuto)
        if (autoName != null) {
            val off = btn("অটো ব্যাকআপ বন্ধ করুন", Color.parseColor("#78716C"), size = 14f)
            off.setOnClickListener {
                backupPrefs().edit().remove("auto_uri").remove("auto_name").apply()
                toast("অটো ব্যাকআপ বন্ধ হয়েছে"); rebuild()
            }
            content.addView(off); margins(off, 0, 0, 0, 8)
        }

        content.addView(tv("২) ফাইলে ব্যাকআপ", 17f, Color.BLACK, bold = true))
        content.addView(tv("এখনই পুরো হিসাব একটা ফাইলে সেভ করুন। Downloads-এ রাখলে ডাটা clear করলেও ফাইল থাকবে।",
            14f, Color.parseColor("#44403C")))
        val exp = btn("📁 ব্যাকআপ ফাইল সেভ করুন", Color.parseColor("#2563EB"), size = 15f)
        pad(exp, 0, 10, 0, 10); margins(exp, 0, 10, 0, 14)
        exp.setOnClickListener { pickExportFile() }
        content.addView(exp)

        content.addView(tv("৩) হিসাব ফিরিয়ে আনা", 17f, Color.BLACK, bold = true))
        content.addView(tv("ডাটা clear / নতুন ফোনের পর Drive বা Downloads থেকে ব্যাকআপ ফাইলটা বাছুন, সব হিসাব ফিরে আসবে।",
            14f, Color.parseColor("#44403C")))
        val imp = btn("↩ ব্যাকআপ থেকে হিসাব ফিরিয়ে আনুন", Color.parseColor("#9A3412"), size = 15f)
        pad(imp, 0, 10, 0, 10); margins(imp, 0, 10, 0, 8)
        imp.setOnClickListener { pickImportFile() }
        content.addView(imp)
    }

    private fun load() {
        val p = getSharedPreferences("diary", Context.MODE_PRIVATE)
        val cs = p.getString("crops", null)
        if (cs == null) { seedDemo(); save(); return }
        try {
            val ca = JSONArray(cs)
            for (i in 0 until ca.length()) {
                val o = ca.getJSONObject(i)
                crops.add(Crop(o.getLong("id"), o.getString("name"), o.optString("emoji", "🌱"),
                    o.optString("plantDate"), o.optDouble("land", 0.0), o.optInt("workers"),
                    o.optInt("baseCost"), o.optInt("progress"), o.optBoolean("demo"),
                    o.optString("note")))
            }
            val ea = JSONArray(p.getString("events", "[]"))
            for (i in 0 until ea.length()) {
                val o = ea.getJSONObject(i)
                events.add(DiaryEvent(o.getLong("id"), o.getLong("cropId"), o.optString("type"),
                    o.optString("title"), o.optString("date"), o.optDouble("kg", 0.0),
                    o.optInt("cost"), o.optBoolean("demo")))
            }
        } catch (e: Exception) { crops.clear(); events.clear(); seedDemo(); save() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load()
        root = box(); root.setBackgroundColor(Color.WHITE)
        content = box()
        val scroll = ScrollView(this); scroll.addView(content)
        root.addView(tabBar())
        root.addView(backupBar())
        root.addView(scroll, lp(h = 0, weight = 1f))
        setContentView(root)
        render()
    }

    private fun tabBar(): LinearLayout {
        val bar = box(false); bar.setBackgroundColor(Color.parseColor("#F1F5F1"))
        pad(bar, 6, 8, 6, 8)
        val names = listOf("১ মাঠের কার্ড", "২ খাতা", "৩ টাইমলাইন", "৪ ডায়েরি")
        for (i in names.indices) {
            val b = btn(names[i], if (i == tab) Color.parseColor("#1B8A3C") else Color.WHITE,
                if (i == tab) Color.WHITE else Color.parseColor("#14532D"), 13f)
            b.setOnClickListener { tab = i; detailId = -1; query = ""; showBackup = false; rebuild() }
            bar.addView(b, lp(w = 0, weight = 1f))
            margins(b, 3, 0, 3, 0)
        }
        return bar
    }

    private fun backupBar(): LinearLayout {
        val bar = box(false); bar.setBackgroundColor(Color.parseColor("#FFF7ED"))
        pad(bar, 10, 4, 10, 4)
        val p = backupPrefs()
        val on = p.getString("auto_uri", null) != null
        val label = tv(if (on) "☁ অটো ব্যাকআপ চালু" else "⚠ ব্যাকআপ বন্ধ — ডাটা clear হলে হিসাব মুছবে",
            12f, if (on) Color.parseColor("#166534") else Color.parseColor("#9A3412"), bold = true)
        bar.addView(label, lp(w = 0, weight = 1f))
        val b = btn("💾 ব্যাকআপ", Color.parseColor("#9A3412"), size = 13f)
        b.setOnClickListener { showBackup = true; detailId = -1; rebuild() }
        bar.addView(b)
        return bar
    }

    private fun rebuild() {
        root.removeAllViews()
        root.addView(tabBar())
        root.addView(backupBar())
        val scroll = ScrollView(this)
        content = box(); scroll.addView(content)
        root.addView(scroll, lp(h = 0, weight = 1f))
        render()
    }

    private fun render() {
        content.removeAllViews(); listBox = null; listRenderer = null
        if (showBackup) { renderBackup(); return }
        val detail = crops.firstOrNull { it.id == detailId }
        if (detail != null) { renderDetail(detail); return }
        when (tab) {
            0 -> designField()
            1 -> designKhata()
            2 -> designTimeline()
            else -> designNotebook()
        }
    }

    private fun searchBox(hint: String, bg: Int, stroke: Int): EditText {
        val e = EditText(this)
        e.hint = hint; e.textSize = 15f; e.setSingleLine(true)
        e.background = rounded(bg, 24, 1, stroke); pad(e, 16, 10, 16, 10)
        e.setText(query)
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                query = s?.toString() ?: ""; listRenderer?.invoke()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        return e
    }

    private fun demoFooter(parent: LinearLayout, color: Int) {
        if (crops.any { it.demo }) {
            val t = tv("ডেমো হিসাব দেওয়া আছে — নিজের হিসাব লিখতে ডেমো মুছে ফেলুন।", 12f, color)
            margins(t, 4, 14, 4, 4); parent.addView(t)
            val b = btn("ডেমো হিসাব মুছুন", Color.parseColor("#B3261E"), size = 13f)
            b.setOnClickListener {
                val demoIds = crops.filter { it.demo }.map { it.id }.toSet()
                crops.removeAll { it.demo }
                events.removeAll { it.demo || it.cropId in demoIds }
                save(); toast("ডেমো মোছা হয়েছে"); rebuild()
            }
            parent.addView(b)
        }
    }

    // ---------- Design 1: মাঠের কার্ড ----------
    private fun designField() {
        content.setBackgroundColor(Color.parseColor("#EAF7EE")); pad(content, 14, 14, 14, 24)
        val header = box()
        val grad = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#29B6C8"), Color.parseColor("#1B8A3C")))
        grad.cornerRadius = dp(22).toFloat(); header.background = grad; pad(header, 20, 20, 20, 26)
        header.addView(tv("☀ আজ সুন্দর দিন", 13f, Color.WHITE))
        header.addView(tv("আমার ফসলের মাঠ", 30f, Color.WHITE, bold = true))
        header.addView(tv("${bn(crops.size.toString())}টি ফসল • মোট খরচ ${money(totalCost())} টাকা",
            15f, Color.WHITE))
        content.addView(header)
        val search = searchBox("🔍 ধান খুঁজুন...", Color.WHITE, Color.parseColor("#BFE3CB"))
        margins(search, 0, 14, 0, 14); content.addView(search)
        val list = box(); content.addView(list); listBox = list
        listRenderer = {
            list.removeAllViews()
            val items = filtered()
            var i = 0
            while (i < items.size) {
                val row = box(false)
                row.addView(fieldCard(items[i]), lp(w = 0, weight = 1f))
                if (i + 1 < items.size) row.addView(fieldCard(items[i + 1]), lp(w = 0, weight = 1f))
                else row.addView(newCropCard(), lp(w = 0, weight = 1f))
                list.addView(row); i += 2
            }
            if (items.size % 2 == 0) {
                val row = box(false)
                row.addView(newCropCard(), lp(w = 0, weight = 1f))
                val spacer = View(this); row.addView(spacer, lp(w = 0, weight = 1f))
                list.addView(row)
            }
            if (items.isEmpty()) list.addView(tv("কোনো ফসল পাওয়া যায়নি।", 15f, Color.DKGRAY))
            val lastFert = events.filter { it.type == "সার" }.lastOrNull()
            if (lastFert != null) {
                val cropName = crops.firstOrNull { it.id == lastFert.cropId }?.name ?: ""
                val note = tv("✏ ${cropName}ে শেষ সার: ${lastFert.title} ${num(lastFert.kg)} কেজি — ${lastFert.date}",
                    14f, Color.parseColor("#14532D"), bold = true)
                note.background = rounded(Color.WHITE, 14); pad(note, 14, 12, 14, 12)
                margins(note, 4, 10, 4, 4); list.addView(note)
            }
            demoFooter(list, Color.parseColor("#3F6212"))
        }
        listRenderer?.invoke()
    }

    private fun fieldCard(c: Crop): LinearLayout {
        val card = box(); card.background = rounded(Color.WHITE, 20); pad(card, 14, 16, 14, 16)
        margins(card, 4, 4, 4, 4)
        card.addView(tv(c.emoji, 44f, Color.BLACK, gravity = Gravity.CENTER))
        card.addView(tv(c.name + if (c.demo) " (ডেমো)" else "", 20f, Color.BLACK, bold = true,
            gravity = Gravity.CENTER))
        card.addView(tv("${c.plantDate} • ${num(c.landBigha)} বিঘা", 14f, Color.GRAY,
            gravity = Gravity.CENTER))
        card.addView(tv("${money(cropCost(c))} টাকা • ${bn(c.workers.toString())} জন", 14f,
            Color.GRAY, gravity = Gravity.CENTER))
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100; bar.progress = c.progress
        val barColor = when { c.progress >= 70 -> "#1B8A3C"; c.progress >= 50 -> "#E53935"; else -> "#FB8C00" }
        bar.progressTintList = ColorStateList.valueOf(Color.parseColor(barColor))
        margins(bar, 2, 10, 2, 2); card.addView(bar)
        card.addView(tv("${bn(c.progress.toString())}% শেষ", 13f, Color.parseColor(barColor),
            gravity = Gravity.CENTER))
        card.setOnClickListener { detailId = c.id; rebuild() }
        return card
    }

    private fun newCropCard(): LinearLayout {
        val card = box(); card.background = rounded(Color.parseColor("#1B8A3C"), 20)
        pad(card, 14, 28, 14, 28); margins(card, 4, 4, 4, 4)
        card.addView(tv("+", 36f, Color.WHITE, bold = true, gravity = Gravity.CENTER))
        card.addView(tv("নতুন\nফসল", 19f, Color.WHITE, bold = true, gravity = Gravity.CENTER))
        card.setOnClickListener { cropForm(null) }
        return card
    }

    // ---------- Design 2: খাতা ----------
    private fun designKhata() {
        content.setBackgroundColor(Color.parseColor("#EFE6D0")); pad(content, 12, 12, 12, 24)
        val page = box()
        page.background = rounded(Color.parseColor("#FFF8E1"), 6, 2, Color.parseColor("#8D5524"))
        pad(page, 18, 18, 18, 18); content.addView(page)
        page.addView(tv("🖋 চাষের খাতা", 26f, Color.parseColor("#5D3A12"), bold = true,
            gravity = Gravity.CENTER, serif = true))
        page.addView(tv("সন ২০২৬ • মিরাজের খাতা", 14f, Color.parseColor("#7A5A2E"),
            gravity = Gravity.CENTER, serif = true))
        val rule = View(this); rule.setBackgroundColor(Color.parseColor("#8D5524"))
        page.addView(rule, lp(h = dp(2))); margins(rule, 0, 12, 0, 12)
        page.addView(tv("তারিখ: ১১ ডিসেম্বর ২০২৬", 15f, Color.parseColor("#5D3A12"), serif = true))
        page.addView(tv("মোট ফসল: ${bn(crops.size.toString())}টি  |  মোট খরচ: ${money(totalCost())} টাকা",
            15f, Color.parseColor("#5D3A12"), serif = true))
        val search = searchBox("খুঁজুন: ধান / বাদাম / ভুট্টা", Color.WHITE, Color.parseColor("#C89B5A"))
        margins(search, 0, 14, 0, 10); page.addView(search)
        val list = box(); page.addView(list); listBox = list
        listRenderer = {
            list.removeAllViews()
            val head = box(false)
            for ((label, w) in listOf("ফসল" to 1.2f, "লাগানো" to 1f, "জন" to 0.6f, "খরচ" to 1f)) {
                head.addView(tv(label, 15f, Color.parseColor("#5D3A12"), bold = true, serif = true),
                    lp(w = 0, weight = w))
            }
            list.addView(head)
            val hr = View(this); hr.setBackgroundColor(Color.parseColor("#8D5524"))
            list.addView(hr, lp(h = dp(2))); margins(hr, 0, 6, 0, 4)
            for (c in filtered()) {
                val row = box(false); pad(row, 0, 9, 0, 9)
                row.addView(tv(c.name + if (c.demo) " (ডেমো)" else "", 15f,
                    Color.parseColor("#3E2A0E"), serif = true), lp(w = 0, weight = 1.2f))
                row.addView(tv(c.plantDate, 15f, Color.parseColor("#3E2A0E"), serif = true),
                    lp(w = 0, weight = 1f))
                row.addView(tv(bn(c.workers.toString()), 15f, Color.parseColor("#3E2A0E"),
                    serif = true), lp(w = 0, weight = 0.6f))
                row.addView(tv(money(cropCost(c)), 15f, Color.parseColor("#3E2A0E"), serif = true),
                    lp(w = 0, weight = 1f))
                row.setOnClickListener { detailId = c.id; rebuild() }
                list.addView(row)
                val dash = View(this); dash.setBackgroundColor(Color.parseColor("#D8C49A"))
                list.addView(dash, lp(h = dp(1)))
            }
            if (filtered().isEmpty()) list.addView(tv("কোনো ফসল পাওয়া যায়নি।", 14f, Color.GRAY, serif = true))
            // Fertilizer box for first crop with fertilizer (ধান in demo)
            val fc = filtered().firstOrNull { fertilizerEvents(it).isNotEmpty() }
            if (fc != null) {
                val fbox = box(); fbox.background = rounded(Color.parseColor("#FFF3C4"), 4)
                pad(fbox, 14, 12, 14, 12); margins(fbox, 0, 14, 0, 6)
                fbox.addView(tv("${fc.name}ের সারের হিসাব:", 15f, Color.parseColor("#5D3A12"),
                    bold = true, serif = true))
                for (e in fertilizerEvents(fc)) {
                    fbox.addView(tv("• ${e.title} — ${num(e.kg)} কেজি — ${e.date} — ${money(e.cost)} টাকা",
                        14f, Color.parseColor("#3E2A0E"), serif = true))
                }
                list.addView(fbox)
            }
            val add = btn("+ নতুন পাতা যোগ করুন", Color.parseColor("#8D3B0F"), size = 16f)
            margins(add, 0, 14, 0, 4); pad(add, 0, 10, 0, 10)
            add.setOnClickListener { cropForm(null) }
            list.addView(add)
            demoFooter(list, Color.parseColor("#7A5A2E"))
        }
        listRenderer?.invoke()
    }

    // ---------- Design 3: টাইমলাইন (ছোট লেখা) ----------
    private fun designTimeline() {
        content.setBackgroundColor(Color.WHITE); pad(content, 18, 16, 18, 24)
        content.addView(tv("চাষাবাদ ডায়েরি", 22f, Color.parseColor("#111827"), bold = true))
        content.addView(tv("দিন ধরে ধরে সব লেখা", 13f, Color.parseColor("#64748B")))
        val search = searchBox("খুঁজুন...", Color.WHITE, Color.parseColor("#E2E8F0"))
        margins(search, 0, 12, 0, 12); content.addView(search)
        val list = box(); content.addView(list); listBox = list
        listRenderer = {
            list.removeAllViews()
            data class Entry(val date: String, val title: String, val detail: String,
                             val cropId: Long, val color: String)
            val entries = mutableListOf<Entry>()
            val colors = listOf("#111827", "#16A34A", "#F59E0B", "#2563EB", "#DB2777")
            for ((idx, c) in filtered().withIndex()) {
                entries.add(Entry("${c.plantDate} ২০২৬", "${c.emoji} ${c.name} লাগালাম",
                    "${num(c.landBigha)} বিঘা • ${bn(c.workers.toString())} জন • ${money(cropCost(c))} টাকা",
                    c.id, colors[idx % colors.size]))
            }
            for (e in events) {
                val c = crops.firstOrNull { it.id == e.cropId } ?: continue
                if (query.isNotBlank() && !c.name.contains(query.trim()) &&
                    !e.title.contains(query.trim())) continue
                val title = when (e.type) {
                    "সার" -> "🧪 ${c.name}ে ${e.title} ${num(e.kg)} কেজি"
                    "বিক্রি" -> "💰 ${e.title}"
                    else -> "${c.emoji} ${c.name}: ${e.title}"
                }
                entries.add(Entry("${e.date} ২০২৬", title, "${money(e.cost)} টাকা", c.id, "#FFFFFF"))
            }
            if (entries.isEmpty()) list.addView(tv("কিছু পাওয়া যায়নি।", 13f, Color.GRAY))
            for (en in entries) {
                val row = box(false)
                val rail = box(); rail.gravity = Gravity.CENTER_HORIZONTAL
                val dot = View(this)
                val dg = GradientDrawable(); dg.shape = GradientDrawable.OVAL
                if (en.color == "#FFFFFF") { dg.setColor(Color.WHITE); dg.setStroke(dp(2), Color.parseColor("#111827")) }
                else dg.setColor(Color.parseColor(en.color))
                dot.background = dg
                rail.addView(dot, lp(w = dp(11), h = dp(11)))
                val line = View(this); line.setBackgroundColor(Color.parseColor("#111827"))
                rail.addView(line, lp(w = dp(2), h = dp(38)))
                row.addView(rail, lp(w = dp(24)))
                val texts = box(); pad(texts, 6, 0, 0, 8)
                texts.addView(tv(en.date, 11f, Color.parseColor("#64748B")))
                texts.addView(tv(en.title, 14f, Color.parseColor("#111827"), bold = true))
                texts.addView(tv(en.detail, 12f, Color.parseColor("#475569")))
                row.addView(texts, lp(w = 0, weight = 1f))
                row.setOnClickListener { detailId = en.cropId; rebuild() }
                list.addView(row)
            }
            val add = btn("+ নতুন দিন যোগ করুন", Color.parseColor("#0F172A"), size = 14f)
            pad(add, 0, 8, 0, 8); margins(add, 0, 10, 0, 4)
            add.setOnClickListener { cropForm(null) }
            list.addView(add)
            demoFooter(list, Color.GRAY)
        }
        listRenderer?.invoke()
    }

    // ---------- Design 4: নতুন ডায়েরি (কাগজের নোটবুক) ----------
    private fun designNotebook() {
        content.setBackgroundColor(Color.parseColor("#F3EAD3")); pad(content, 12, 12, 12, 24)
        val page = box(false)
        page.background = rounded(Color.parseColor("#FDF6E3"), 4, 1, Color.parseColor("#E3D5B8"))
        val marginLine = View(this); marginLine.setBackgroundColor(Color.parseColor("#E8A0A0"))
        page.addView(marginLine, lp(w = dp(2)))
        val inner = box(); pad(inner, 16, 18, 16, 18)
        page.addView(inner, lp(w = 0, weight = 1f))
        content.addView(page)
        inner.addView(tv("১১ ডিসেম্বর ২০২৬", 13f, Color.parseColor("#9A3412"), bold = true, serif = true))
        inner.addView(tv("চাষাবাদ ডায়েরি", 27f, Color.parseColor("#292524"), bold = true, serif = true))
        inner.addView(tv("পরিষ্কার হিসাব, এক পাতায় সব", 13f, Color.parseColor("#78716C"), serif = true))
        val summary = box(false); margins(summary, 0, 14, 0, 6)
        val profit = totalIncome() - (crops.firstOrNull { c ->
            events.any { it.cropId == c.id && it.type == "বিক্রি" } }?.let { cropCost(it) } ?: 0)
        summary.addView(summaryCard("চলমান খরচ", "${money(totalCost())} টাকা"), lp(w = 0, weight = 1f))
        summary.addView(summaryCard("মোট আয়", "${money(totalIncome())} টাকা"), lp(w = 0, weight = 1f))
        summary.addView(summaryCard("শেষ ফসলে লাভ",
            (if (profit >= 0) "+" else "-") + money(kotlin.math.abs(profit)) + " টাকা"),
            lp(w = 0, weight = 1f))
        inner.addView(summary)
        val search = searchBox("ধান / বাদাম / ভুট্টা খুঁজুন...", Color.WHITE, Color.parseColor("#E3D5B8"))
        margins(search, 0, 10, 0, 8); inner.addView(search)
        val list = box(); inner.addView(list); listBox = list
        listRenderer = {
            list.removeAllViews()
            for (c in filtered()) {
                val row = box(); pad(row, 4, 10, 4, 10)
                val top = box(false)
                top.addView(tv("${c.emoji} ${c.name}" + if (c.demo) " (ডেমো)" else "", 17f,
                    Color.parseColor("#292524"), bold = true, serif = true), lp(w = 0, weight = 1f))
                top.addView(tv("${money(cropCost(c))} টাকা", 15f, Color.parseColor("#9A3412"),
                    bold = true, serif = true))
                row.addView(top)
                val perBigha = if (c.landBigha > 0) (cropCost(c) / c.landBigha).toInt() else 0
                row.addView(tv("লাগানো ${c.plantDate} • ${num(c.landBigha)} বিঘা • " +
                    "${bn(c.workers.toString())} জন • বিঘা প্রতি ${money(perBigha)} টাকা • " +
                    "${bn(c.progress.toString())}% শেষ", 13f, Color.parseColor("#57534E"), serif = true))
                val fert = fertilizerEvents(c)
                if (fert.isNotEmpty()) {
                    row.addView(tv("সার: " + fert.joinToString("  •  ") {
                        "${it.title} ${num(it.kg)} কেজি (${it.date}, ${money(it.cost)} টাকা)" },
                        13f, Color.parseColor("#57534E"), serif = true))
                }
                row.setOnClickListener { detailId = c.id; rebuild() }
                list.addView(row)
                val rule = View(this); rule.setBackgroundColor(Color.parseColor("#EADFC6"))
                list.addView(rule, lp(h = dp(1)))
            }
            if (filtered().isEmpty()) list.addView(tv("কোনো ফসল পাওয়া যায়নি।", 14f, Color.GRAY, serif = true))
            val add = btn("+ নতুন ফসল লিখুন", Color.parseColor("#9A3412"), size = 15f)
            pad(add, 0, 8, 0, 8); margins(add, 0, 14, 0, 4)
            add.setOnClickListener { cropForm(null) }
            list.addView(add)
            demoFooter(list, Color.parseColor("#78716C"))
        }
        listRenderer?.invoke()
    }

    private fun summaryCard(label: String, value: String): LinearLayout {
        val card = box(); card.background = rounded(Color.WHITE, 10, 1, Color.parseColor("#E3D5B8"))
        pad(card, 8, 10, 8, 10); margins(card, 3, 0, 3, 0)
        card.addView(tv(label, 11f, Color.parseColor("#78716C"), gravity = Gravity.CENTER, serif = true))
        card.addView(tv(value, 14f, Color.parseColor("#292524"), bold = true,
            gravity = Gravity.CENTER, serif = true))
        return card
    }

    // ---------- Detail (সব ডিজাইনে একই পুরো প্রসেস) ----------
    private fun renderDetail(c: Crop) {
        val themes = listOf(
            Triple("#EAF7EE", "#1B8A3C", false),
            Triple("#FFF8E1", "#8D3B0F", true),
            Triple("#FFFFFF", "#0F172A", false),
            Triple("#FDF6E3", "#9A3412", true))
        val (bg, accent, serif) = themes[tab]
        content.setBackgroundColor(Color.parseColor(bg)); pad(content, 16, 14, 16, 24)
        val back = btn("← ফিরে যান", Color.parseColor(accent), size = 14f)
        back.setOnClickListener { detailId = -1; rebuild() }
        content.addView(back)
        val title = tv("${c.emoji} ${c.name}" + if (c.demo) " (ডেমো)" else "", 26f,
            Color.parseColor("#1C1917"), bold = true, serif = serif)
        margins(title, 0, 14, 0, 8); content.addView(title)
        val perBigha = if (c.landBigha > 0) (cropCost(c) / c.landBigha).toInt() else 0
        val income = cropEvents(c).filter { it.type == "বিক্রি" }.sumOf { it.cost }
        val rows = listOf(
            "লাগানোর তারিখ" to c.plantDate,
            "জমি" to "${num(c.landBigha)} বিঘা",
            "মোট খরচ" to "${money(cropCost(c))} টাকা",
            "বিঘা প্রতি খরচ" to "${money(perBigha)} টাকা",
            "কতজন লেগেছে" to "${bn(c.workers.toString())} জন",
            "অগ্রগতি" to "${bn(c.progress.toString())}% শেষ",
            "মোট আয় (বিক্রি)" to "${money(income)} টাকা",
            "লাভ / ক্ষতি" to (if (income - cropCost(c) >= 0) "+" else "-") +
                money(kotlin.math.abs(income - cropCost(c))) + " টাকা")
        for ((k, v) in rows) {
            val row = box(false); pad(row, 4, 7, 4, 7)
            row.addView(tv(k, 15f, Color.parseColor("#57534E"), serif = serif), lp(w = 0, weight = 1f))
            row.addView(tv(v, 15f, Color.parseColor("#1C1917"), bold = true, serif = serif))
            content.addView(row)
            val rule = View(this); rule.setBackgroundColor(Color.parseColor("#E7E5E4"))
            content.addView(rule, lp(h = dp(1)))
        }
        if (c.note.isNotBlank()) {
            val n = tv("আগামী বছরের নোট: ${c.note}", 14f, Color.parseColor("#44403C"), serif = serif)
            margins(n, 4, 12, 4, 4); content.addView(n)
        }
        val fertTitle = tv("সারের হিসাব", 18f, Color.parseColor("#1C1917"), bold = true, serif = serif)
        margins(fertTitle, 0, 16, 0, 6); content.addView(fertTitle)
        val fert = fertilizerEvents(c)
        if (fert.isEmpty()) content.addView(tv("এখনো সার লেখা হয়নি।", 14f, Color.GRAY, serif = serif))
        for (e in fert) eventRow(e, serif)
        val diaryTitle = tv("কাজের দিনপঞ্জি", 18f, Color.parseColor("#1C1917"), bold = true, serif = serif)
        margins(diaryTitle, 0, 16, 0, 6); content.addView(diaryTitle)
        val others = cropEvents(c).filter { it.type != "সার" }
        if (others.isEmpty()) content.addView(tv("আর কোনো কাজ লেখা হয়নি।", 14f, Color.GRAY, serif = serif))
        for (e in others) eventRow(e, serif)

        val quick = box(false); margins(quick, 0, 18, 0, 6)
        for (type in listOf("সার", "সেচ", "মজুরি", "বিক্রি")) {
            val b = btn("+ $type", Color.parseColor(accent), size = 13f)
            b.setOnClickListener { eventForm(c, type) }
            quick.addView(b, lp(w = 0, weight = 1f)); margins(b, 3, 0, 3, 0)
        }
        content.addView(quick)
        val actions = box(false); margins(actions, 0, 6, 0, 6)
        val edit = btn("✏️ বদলাও", Color.parseColor("#2563EB"), size = 14f)
        edit.setOnClickListener { cropForm(c) }
        actions.addView(edit, lp(w = 0, weight = 1f)); margins(edit, 3, 0, 3, 0)
        val del = btn("🗑 মুছুন", Color.parseColor("#B3261E"), size = 14f)
        del.setOnClickListener {
            AlertDialog.Builder(this).setTitle("মুছে ফেলবেন?")
                .setMessage("${c.name} আর তার সব হিসাব মুছে যাবে।")
                .setPositiveButton("হ্যাঁ, মুছুন") { _, _ ->
                    crops.removeAll { it.id == c.id }; events.removeAll { it.cropId == c.id }
                    detailId = -1; save(); toast("মোছা হয়েছে"); rebuild()
                }
                .setNegativeButton("না", null).show()
        }
        actions.addView(del, lp(w = 0, weight = 1f)); margins(del, 3, 0, 3, 0)
        content.addView(actions)
    }

    private fun eventRow(e: DiaryEvent, serif: Boolean) {
        val row = box(false); pad(row, 4, 8, 4, 8)
        val texts = box()
        val kgText = if (e.kg > 0) " • ${num(e.kg)} কেজি" else ""
        texts.addView(tv("${e.type}: ${e.title}$kgText", 15f, Color.parseColor("#1C1917"),
            bold = true, serif = serif))
        texts.addView(tv("${e.date} • ${money(e.cost)} টাকা" + if (e.demo) " (ডেমো)" else "",
            13f, Color.parseColor("#57534E"), serif = serif))
        row.addView(texts, lp(w = 0, weight = 1f))
        val del = btn("মুছুন", Color.parseColor("#B3261E"), size = 12f)
        del.setOnClickListener {
            events.removeAll { it.id == e.id }; save(); toast("মোছা হয়েছে"); rebuild()
        }
        row.addView(del)
        content.addView(row)
        val rule = View(this); rule.setBackgroundColor(Color.parseColor("#E7E5E4"))
        content.addView(rule, lp(h = dp(1)))
    }

    // ---------- Forms ----------
    private fun field(label: String, value: String, numeric: Boolean = false,
                      decimal: Boolean = false): Pair<TextView, EditText> {
        val e = EditText(this); e.setText(value); e.textSize = 16f
        if (numeric) e.inputType = InputType.TYPE_CLASS_NUMBER or
            if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
        return tv(label, 14f, Color.DKGRAY, bold = true) to e
    }
    private fun parseInt(s: String): Int =
        s.filter { it.isDigit() }.toIntOrNull() ?: 0
    private fun parseDouble(s: String): Double {
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        val en = s.map { val i = bnDigits.indexOf(it); if (i >= 0) ('0' + i) else it }
            .joinToString("").filter { it.isDigit() || it == '.' }
        return en.toDoubleOrNull() ?: 0.0
    }

    private fun cropForm(existing: Crop?) {
        val form = box(); pad(form, 20, 10, 20, 10)
        val fields = listOf(
            field("ফসলের নাম (যেমন ধান)", existing?.name ?: ""),
            field("ইমোজি", existing?.emoji ?: "🌱"),
            field("লাগানোর তারিখ (যেমন ১৫ জুন)", existing?.plantDate ?: ""),
            field("জমি (বিঘা)", existing?.let { num(it.landBigha) } ?: "", numeric = true, decimal = true),
            field("কতজন লেগেছে", existing?.workers?.toString() ?: "", numeric = true),
            field("শুরুর খরচ (টাকা)", existing?.baseCost?.toString() ?: "", numeric = true),
            field("অগ্রগতি % (০-১০০)", existing?.progress?.toString() ?: "০", numeric = true),
            field("আগামী বছরের নোট", existing?.note ?: ""))
        for ((label, input) in fields) { form.addView(label); form.addView(input) }
        val scroll = ScrollView(this); scroll.addView(form)
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "নতুন ফসল যোগ করুন" else "ফসল বদলাও")
            .setView(scroll)
            .setPositiveButton("সেভ করুন") { _, _ ->
                val name = fields[0].second.text.toString().trim()
                if (name.isEmpty()) { toast("ফসলের নাম লিখুন"); return@setPositiveButton }
                val emoji = fields[1].second.text.toString().trim().ifEmpty { "🌱" }
                val date = fields[2].second.text.toString().trim()
                val land = parseDouble(fields[3].second.text.toString())
                val workers = parseInt(fields[4].second.text.toString())
                val cost = parseInt(fields[5].second.text.toString())
                val progress = parseInt(fields[6].second.text.toString()).coerceIn(0, 100)
                val note = fields[7].second.text.toString().trim()
                if (existing == null) {
                    val c = Crop(System.currentTimeMillis(), name, emoji, date, land,
                        workers, cost, progress, false, note)
                    crops.add(c); detailId = c.id
                } else {
                    existing.name = name; existing.emoji = emoji; existing.plantDate = date
                    existing.landBigha = land; existing.workers = workers
                    existing.baseCost = cost; existing.progress = progress
                    existing.note = note; existing.demo = false
                }
                save(); toast("সেভ হয়েছে"); rebuild()
            }
            .setNegativeButton("বাতিল", null).show()
    }

    private fun eventForm(c: Crop, presetType: String) {
        val form = box(); pad(form, 20, 10, 20, 10)
        val fields = listOf(
            field("ধরন (সার / সেচ / মজুরি / বিক্রি / কাজ)", presetType),
            field("নাম (যেমন ইউরিয়া)", ""),
            field("তারিখ (যেমন ১ জুলাই)", ""),
            field("কত কেজি (সার হলে)", "", numeric = true, decimal = true),
            field(if (presetType == "বিক্রি") "কত টাকা পেলেন" else "কত টাকা লাগলো", "",
                numeric = true))
        for ((label, input) in fields) { form.addView(label); form.addView(input) }
        val scroll = ScrollView(this); scroll.addView(form)
        AlertDialog.Builder(this)
            .setTitle("${c.name} — $presetType যোগ করুন")
            .setView(scroll)
            .setPositiveButton("সেভ করুন") { _, _ ->
                val type = fields[0].second.text.toString().trim().ifEmpty { presetType }
                val title = fields[1].second.text.toString().trim()
                if (title.isEmpty()) { toast("নাম লিখুন"); return@setPositiveButton }
                events.add(DiaryEvent(System.currentTimeMillis(), c.id, type, title,
                    fields[2].second.text.toString().trim(),
                    parseDouble(fields[3].second.text.toString()),
                    parseInt(fields[4].second.text.toString()), false))
                save(); toast("সেভ হয়েছে"); rebuild()
            }
            .setNegativeButton("বাতিল", null).show()
    }
}
