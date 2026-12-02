package com.picdedup.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class MainActivity : Activity() {
    private lateinit var controller: AppController
    private val ink = Color.rgb(26, 48, 47)
    private val muted = Color.rgb(87, 108, 105)
    private val teal = Color.rgb(20, 125, 114)
    private val background = Color.rgb(243, 247, 246)
    private lateinit var folderText: TextView
    private lateinit var summary: TextView
    private lateinit var status: TextView
    private lateinit var groupTitle: TextView
    private lateinit var previewInfo: TextView
    private lateinit var previewImage: ImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var choose: Button
    private lateinit var scan: Button
    private lateinit var binButton: Button
    private lateinit var groupsButton: Button
    private lateinit var previous: Button
    private lateinit var next: Button
    private lateinit var keepAll: Button
    private lateinit var recycle: Button
    private lateinit var recycleAll: Button
    private lateinit var openFolder: Button
    private lateinit var warningButton: Button
    private lateinit var detailScroll: ScrollView
    private lateinit var detailPanel: View
    private lateinit var binPanel: View
    private lateinit var emptyBin: Button
    private lateinit var backFromBin: Button
    private lateinit var binTitle: TextView
    private lateinit var copyList: ListView
    private val groupsAdapter = GroupAdapter()
    private val copyAdapter = CopyAdapter()
    private val binAdapter = BinAdapter()
    private var splitFraction = 0.30f
    private var scrollToGroup = -2
    private val actionable = mutableListOf<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = lastNonConfigurationInstance as? AppController ?: AppController(application)
        splitFraction = getSharedPreferences("settings", 0).getFloat("split", .30f)
        buildUi()
        controller.observer = { render() }
        render()
        if (savedInstanceState != null) detailScroll.post { detailScroll.scrollTo(0, savedInstanceState.getInt("scroll")) }
    }

    override fun onRetainNonConfigurationInstance(): Any = controller
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("scroll", detailScroll.scrollY)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        controller.observer = null
        if (isFinishing) controller.close()
        super.onDestroy()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun text(value: String = "", size: Float = 14f, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(ink)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(4), dp(3), dp(4), dp(3))
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun rounded(color: Int, radius: Int = 14) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun button(label: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f; minHeight = dp(44)
        setTextColor(if (primary) Color.WHITE else teal)
        background = rounded(if (primary) teal else Color.rgb(224, 240, 236), 10)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        setOnClickListener { action() }
        actionable.add(this)
    }
    private fun LinearLayout.addFill(view: View, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) {
        addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
    }
    private fun LinearLayout.addWeighted(view: View) {
        addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
    }

    private fun buildUi() {
        val root = column().apply { setBackgroundColor(this@MainActivity.background); setPadding(dp(12), 0, dp(12), dp(6)) }
        root.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(dp(12) + insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                dp(12) + insets.systemWindowInsetRight, dp(6) + insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)
        val header = row()
        header.addView(text("PicDedup", 26f, true), LinearLayout.LayoutParams(0, dp(48), 1f))
        binButton = button("Recycle Bin") { controller.openBin() }
        header.addView(binButton)
        root.addFill(header)
        root.addFill(text("Identical files. Your choice what stays.", 13f).apply { setTextColor(muted) })
        folderText = text("", 12f).apply { maxLines = 2; setTextColor(muted); setTextIsSelectable(true) }
        root.addFill(folderText)
        val commands = row()
        choose = button("Choose folder") { pickFolder() }
        scan = button("Scan media", true) { if (controller.scanning) controller.cancelScan() else controller.scan() }
        commands.addWeighted(choose); commands.addWeighted(scan); root.addFill(commands)
        summary = text("", 13f, true)
        root.addFill(summary)
        val content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        detailPanel = buildReviewPanel()
        content.addView(detailPanel, FrameLayout.LayoutParams(-1, -1))
        binPanel = buildBinPanel()
        content.addView(binPanel, FrameLayout.LayoutParams(-1, -1))
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        root.addFill(progressBar, dp(4))
        val footer = row()
        status = text("", 12f).apply { maxLines = 3; setTextColor(muted) }
        footer.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        warningButton = button("Details") { showErrors() }
        footer.addView(warningButton)
        root.addFill(footer)
    }

    private fun buildReviewPanel(): View {
        detailScroll = ScrollView(this).apply { isFillViewport = true }
        val detail = column().apply { setPadding(dp(8), dp(8), dp(8), dp(12)); background = rounded(Color.WHITE) }
        detailScroll.addView(detail)
        val navigation = row()
        previous = button("‹ Previous") { controller.select(controller.selected - 1) }
        next = button("Next ›") { controller.select(controller.selected + 1) }
        groupsButton = button("Groups") { showGroups() }
        navigation.addWeighted(previous); navigation.addWeighted(groupsButton); navigation.addWeighted(next)
        detail.addFill(navigation)
        groupTitle = text("", 19f, true); detail.addFill(groupTitle)
        detail.addFill(text("Checked = keep · Unchecked = recycle after confirmation", 12f).apply { setTextColor(muted) })
        copyList = ListView(this).apply {
            adapter = copyAdapter; divider = null; isNestedScrollingEnabled = true
        }
        detail.addFill(copyList, dp(260))
        // Let the embedded file list scroll independently when a group has many copies.
        copyList.setOnTouchListener { view, event ->
            view.parent.requestDisallowInterceptTouchEvent(event.action != MotionEvent.ACTION_UP && event.action != MotionEvent.ACTION_CANCEL)
            false
        }
        previewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER; background = rounded(Color.rgb(237, 243, 242))
            contentDescription = "Preview of selected photo or video frame"
        }
        detail.addFill(previewImage, dp(220))
        previewInfo = text("", 12f).apply { setTextColor(muted); setTextIsSelectable(true) }
        detail.addFill(previewInfo)
        openFolder = button("Open selected folder") { openSelectedFolder() }
        detail.addFill(openFolder)
        keepAll = button("Keep all / mark reviewed") { controller.keepAll() }
        detail.addFill(keepAll)
        recycle = button("Recycle unchecked copies…", true) { confirmCleanup(false) }
        detail.addFill(recycle)
        recycleAll = button("Recycle all unchecked copies…") { confirmCleanup(true) }
        detail.addFill(recycleAll)
        detail.addFill(text("Only exact content matches are grouped. At least one copy always stays checked. " +
            "Camera/DCIM/Pictures copies are unchecked only when you first open their group.", 12f).apply { setTextColor(muted) })
        if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE && resources.configuration.screenWidthDp < 700) return detailScroll
        val split = row()
        val list = ListView(this).apply {
            adapter = groupsAdapter; divider = null; background = rounded(Color.WHITE)
            setOnItemClickListener { _, _, position, _ -> controller.select(position) }
        }
        split.addView(list, LinearLayout.LayoutParams(0, -1, splitFraction))
        val divider = text("⋮", 20f, true).apply { gravity = Gravity.CENTER; contentDescription = "Drag to resize group and preview panes" }
        split.addView(divider, LinearLayout.LayoutParams(dp(20), -1))
        split.addView(detailScroll, LinearLayout.LayoutParams(0, -1, 1f - splitFraction))
        divider.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_MOVE) {
                val location = IntArray(2); split.getLocationOnScreen(location)
                splitFraction = ((event.rawX - location[0]) / split.width).coerceIn(.20f, .60f)
                (list.layoutParams as LinearLayout.LayoutParams).weight = splitFraction
                (detailScroll.layoutParams as LinearLayout.LayoutParams).weight = 1f - splitFraction
                split.requestLayout()
            }
            if (event.action == MotionEvent.ACTION_UP) {
                getSharedPreferences("settings", 0).edit().putFloat("split", splitFraction).apply()
                divider.performClick()
            }
            true
        }
        return split
    }

    private fun buildBinPanel(): View {
        val panel = column().apply { background = rounded(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10)) }
        binTitle = text("Recycle Bin", 22f, true); panel.addFill(binTitle)
        panel.addFill(text("Backups live in this app’s internal storage. Restore before uninstalling or clearing app data. " +
            "Emptying the bin permanently deletes backups; recycling alone does not free total device storage.", 13f).apply { setTextColor(muted) })
        val list = ListView(this).apply { adapter = binAdapter; divider = null }
        panel.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = row()
        backFromBin = button("Back to review") { controller.closeBin() }
        emptyBin = button("Empty bin…") {
            AlertDialog.Builder(this).setTitle("Permanently empty Recycle Bin?")
                .setMessage("This permanently deletes all ${controller.trashEntries.size} backups, including interrupted entries. " +
                    "You cannot restore them afterward. Kept copies and originals left by interrupted operations are not touched.")
                .setNegativeButton("Cancel", null).setPositiveButton("Empty permanently") { _, _ -> controller.emptyBin() }.show()
        }
        controls.addWeighted(backFromBin); controls.addWeighted(emptyBin); panel.addFill(controls)
        return panel
    }

    private fun render() {
        val c = controller
        if (c.busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        folderText.text = c.folderUri?.let { runCatching { SafMediaStore.root(it).path }.getOrDefault(it.toString()) } ?: "No folder selected"
        summary.text = "${c.mediaCount} media files · ${c.groups.size} groups · ${bytes(c.groups.sumOf { it.redundantBytes })} redundant" +
            if (c.removedCount > 0) " · ${c.removedCount} recycled" else ""
        status.text = c.message + if (c.total > 0) " (${c.progress}/${c.total})" else ""
        progressBar.visibility = if (c.busy) View.VISIBLE else View.INVISIBLE
        progressBar.isIndeterminate = c.total == 0
        if (c.total > 0) { progressBar.max = c.total; progressBar.progress = c.progress }
        actionable.forEach { it.isEnabled = !c.busy; it.alpha = if (it.isEnabled) 1f else .45f }
        scan.text = if (c.scanning) "Cancel scan" else "Scan media"
        scan.isEnabled = c.scanning || (!c.busy && c.folderUri != null)
        scan.alpha = if (scan.isEnabled) 1f else .45f
        warningButton.visibility = if (c.errors.isEmpty()) View.GONE else View.VISIBLE
        detailPanel.visibility = if (c.showTrash) View.GONE else View.VISIBLE
        binPanel.visibility = if (c.showTrash) View.VISIBLE else View.GONE
        val group = c.groups.getOrNull(c.selected)
        groupTitle.text = if (group == null) {
            if (c.mediaCount > 0) "No exact duplicates found" else "Ready when you are"
        } else "Group ${c.selected + 1} of ${c.groups.size} · ${group.files.size} identical copies"
        groupsButton.text = "Groups (${c.groups.size})"
        groupsButton.isEnabled = !c.busy && c.groups.isNotEmpty()
        previous.isEnabled = !c.busy && c.selected > 0
        next.isEnabled = !c.busy && c.selected in 0 until c.groups.lastIndex
        keepAll.isEnabled = !c.busy && group != null
        recycle.isEnabled = !c.busy && c.selections(false).isNotEmpty()
        recycleAll.isEnabled = !c.busy && c.selections(true).isNotEmpty()
        openFolder.isEnabled = !c.busy && c.selectedFile != null
        copyList.layoutParams.height = dp(if (group == null) 0 else (group.files.size * 100).coerceAtMost(300))
        copyList.requestLayout()
        copyAdapter.notifyDataSetChanged(); groupsAdapter.notifyDataSetChanged(); binAdapter.notifyDataSetChanged()
        previewImage.setImageBitmap(c.preview)
        previewInfo.text = listOfNotNull(c.previewMessage.takeIf { it.isNotBlank() }, c.selectedFile?.path,
            c.selectedFile?.let { "${bytes(it.size)} · ${date(it.modified)}${if (!it.deletable) " · Read-only" else ""}" }).joinToString("\n")
        previewImage.visibility = if (group == null) View.GONE else View.VISIBLE
        binTitle.text = "Recycle Bin · ${c.trashEntries.size} entries"
        emptyBin.isEnabled = !c.busy && c.trashEntries.isNotEmpty()
        if (c.selected != scrollToGroup) { scrollToGroup = c.selected; detailScroll.smoothScrollTo(0, 0); copyList.setSelection(0) }
    }

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            controller.folderUri?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) }
        }
        startActivityForResult(intent, 100)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 100 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            SafMediaStore.root(uri)
            if (data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) error("Folder read access was not granted.")
            if (data.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } else {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            controller.folderChosen(uri)
            if (!getSharedPreferences("settings", 0).getBoolean("safety_shown", false)) {
                AlertDialog.Builder(this).setTitle("Recoverable, not risk-free")
                    .setMessage("Nothing is recycled without confirmation. A verified internal backup is created before a copy is removed. " +
                        "Restore from this app’s Recycle Bin before uninstalling or clearing its data. Keep separate backups and avoid editing files during cleanup.")
                    .setPositiveButton("Understood") { _, _ -> getSharedPreferences("settings", 0).edit().putBoolean("safety_shown", true).apply() }.show()
            }
        } catch (e: Exception) { AlertDialog.Builder(this).setTitle("Folder unavailable").setMessage(e.message).setPositiveButton("OK", null).show() }
    }

    private fun showGroups() {
        val list = ListView(this).apply { adapter = groupsAdapter }
        val dialog = AlertDialog.Builder(this).setTitle("Duplicate groups · ● ready · ✓ reviewed")
            .setView(list).setNegativeButton("Close", null).create()
        list.setOnItemClickListener { _, _, position, _ -> controller.select(position); dialog.dismiss() }
        dialog.show()
        list.setSelection(controller.selected.coerceAtLeast(0))
    }

    private fun confirmCleanup(all: Boolean) {
        val selections = controller.selections(all)
        if (selections.isEmpty()) return
        val unwanted = selections.flatMap { (group, kept) -> group.files.filter { it.id !in kept } }
        val retained = selections.flatMap { (group, kept) -> group.files.filter { it.id in kept } }
        val details = text("RECYCLE (${unwanted.size})\n" + unwanted.joinToString("\n") { "• ${it.path}" } +
            "\n\nKEEP (${retained.size})\n" + retained.joinToString("\n") { "• ${it.path}" }, 13f).apply {
            setPadding(dp(18), dp(10), dp(18), dp(10)); setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(details) }
        AlertDialog.Builder(this).setTitle("Recycle ${unwanted.size} copies · ${bytes(unwanted.sumOf { it.size })}?")
            .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Recycle") { _, _ -> controller.cleanup(all) }.show()
    }

    private fun showErrors() {
        val details = text(controller.errors.joinToString("\n\n"), 13f).apply { setPadding(dp(18), dp(10), dp(18), dp(10)); setTextIsSelectable(true) }
        AlertDialog.Builder(this).setTitle("Warnings / errors").setView(ScrollView(this).apply { addView(details) })
            .setPositiveButton("OK", null).show()
    }

    private fun openSelectedFolder() {
        val file = controller.selectedFile ?: return
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(file.parentId), DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(intent) } catch (_: Exception) { Toast.makeText(this, "No installed file manager can open this folder.\n${file.path.substringBeforeLast('/')}", Toast.LENGTH_LONG).show() }
    }

    override fun onBackPressed() {
        if (controller.busy) {
            if (controller.scanning) controller.cancelScan()
            else Toast.makeText(this, "Wait for the verified file operation to finish.", Toast.LENGTH_SHORT).show()
        } else if (controller.showTrash) controller.closeBin() else super.onBackPressed()
    }

    private inner class GroupAdapter : BaseAdapter() {
        override fun getCount() = if (::controller.isInitialized) controller.groups.size else 0
        override fun getItem(position: Int) = controller.groups[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val group = getItem(position)
            val ready = group.files.any { it.id !in controller.review.kept(group) }
            val marker = if (group.digest in controller.review.reviewed) "✓ " else if (ready) "● " else ""
            return (convertView as? TextView ?: text(size = 14f)).apply {
                text = "$marker${position + 1}. ${group.files.first().name}\n${group.files.size} copies · ${bytes(group.redundantBytes)} redundant"
                setPadding(dp(12), dp(14), dp(12), dp(14))
                setTextColor(if (position == controller.selected) teal else ink)
                background = rounded(if (position == controller.selected) Color.rgb(224, 240, 236) else Color.WHITE, 8)
            }
        }
    }

    private inner class CopyAdapter : BaseAdapter() {
        override fun getCount() = if (::controller.isInitialized) controller.groups.getOrNull(controller.selected)?.files?.size ?: 0 else 0
        override fun getItem(position: Int) = controller.groups[controller.selected].files[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val file = getItem(position)
            val group = controller.groups[controller.selected]
            val item = row().apply {
                setPadding(dp(4), dp(5), dp(4), dp(5))
                background = rounded(if (file.id == controller.selectedFile?.id) Color.rgb(236, 246, 243) else Color.WHITE, 8)
            }
            val check = CheckBox(this@MainActivity).apply {
                text = "Keep"; textSize = 12f; isChecked = file.id in controller.review.kept(group)
                isEnabled = !controller.busy; contentDescription = "Keep ${file.path}"
                setOnCheckedChangeListener { _, checked -> controller.toggle(file, checked) }
            }
            item.addView(check, LinearLayout.LayoutParams(dp(78), -2))
            val info = text("${file.name}\n${file.path}\n${bytes(file.size)} · ${date(file.modified)}", 12f).apply {
                minHeight = dp(88); isEnabled = !controller.busy
                setOnClickListener { controller.previewFile(file) }
            }
            item.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            return item
        }
    }

    private inner class BinAdapter : BaseAdapter() {
        override fun getCount() = if (::controller.isInitialized) controller.trashEntries.size else 0
        override fun getItem(position: Int) = controller.trashEntries[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val entry = getItem(position)
            val item = column().apply { setPadding(dp(5), dp(10), dp(5), dp(10)) }
            item.addFill(text("${entry.original.name}\n${entry.original.path}\n${bytes(entry.original.size)} · ${date(entry.time)}" +
                if (entry.state != "recycled") "\nInterrupted / backup-only operation; original may still exist." else "", 13f))
            // Not registered in actionable: list rows are recycled, and holding every button would leak views.
            val restore = Button(this@MainActivity).apply {
                text = "Restore to original folder"; isAllCaps = false; isEnabled = !controller.busy
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("Restore ${entry.original.name}?")
                        .setMessage("Restore to ${entry.original.path.substringBeforeLast('/')}. Existing different files are never overwritten.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Restore") { _, _ -> controller.restore(entry) }.show()
                }
            }
            item.addFill(restore)
            return item
        }
    }

    private fun date(time: Long) = if (time == 0L) "Date unavailable" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))
    private fun bytes(value: Long): String {
        if (value < 1024) return "$value B"
        var number = value.toDouble(); var unit = 0
        val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB", "PiB")
        while (number >= 1024 && unit < units.lastIndex) { number /= 1024; unit++ }
        return String.format(Locale.getDefault(), "%.1f %s", number, units[unit])
    }
}