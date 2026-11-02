package org.fossify.gallery.helpers

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.sdCardPath
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyTextView
import org.fossify.gallery.R
import org.fossify.gallery.databinding.FolderTreeBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getCachedDirectories
import org.fossify.gallery.extensions.getSortedDirectories
import org.fossify.gallery.models.Directory
import java.io.File

// pinned folders on top, then an expandable tree of the cached media folders or of every folder on storage
class FolderTree(
    private val activity: Activity,
    parent: ViewGroup,
    private val currentPath: String,
    private val pickAny: Boolean,
    private val onPick: (String) -> Unit,
) {
    companion object {
        private var mediaDirs: List<Directory>? = null
        private var allDirs: List<Directory>? = null
        private val expanded = HashSet<String>()
    }

    val binding = FolderTreeBinding.inflate(activity.layoutInflater, parent, true)
    private var showAll = false
    private var query = ""
    private var loaded = false
    private var scrolled = false
    private var rows = ArrayList<Pair<Directory, Int>>()
    private var children = mapOf<String?, List<Directory>>()
    private var pinnedCount = 0
    private val pad = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)

    init {
        binding.root.setBackgroundColor(activity.getProperBackgroundColor())
        binding.folderTreeAll.setTextColor(activity.getProperTextColor())
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, 0, bars.bottom)
            insets
        }
        binding.folderTreeSearch.doAfterTextChanged {
            query = it?.toString()?.trim() ?: ""
            show()
        }
        binding.folderTreeAll.setOnClickListener {
            showAll = !showAll
            binding.folderTreeAll.setText(if (showAll) R.string.media_folders else R.string.all_folders)
            if (showAll && allDirs == null) loadAll() else show()
        }
        generateSequence(File(currentPath).parent) { File(it).parent }.forEach { expanded.add(it) }
        show()
    }

    private val roots get() = listOf(activity.internalStoragePath, activity.sdCardPath).filter { it.isNotEmpty() }

    // shows the in-memory list at once and swaps in a fresh one from the folder cache
    fun load() {
        if (loaded) return
        loaded = true
        activity.getCachedDirectories { cached ->
            val sorted = activity.getSortedDirectories(cached).filter { !it.isRecycleBin() && !it.areFavorites() }
            val parents = sorted.flatMap { dir ->
                val root = roots.firstOrNull { dir.path.startsWith("$it/") } ?: return@flatMap emptyList()
                generateSequence(File(dir.path).parent) { File(it).parent }.takeWhile { it.length >= root.length }.toList()
            }.toSortedSet(String.CASE_INSENSITIVE_ORDER) - sorted.mapTo(HashSet()) { it.path }
            // parent folders without media of their own have mediaCnt 0
            mediaDirs = parents.map { Directory().apply { path = it; name = it.getFilenameFromPath() } } + sorted
            activity.runOnUiThread { if (!activity.isDestroyed) show() }
        }
    }

    // lists every folder on storage, hidden ones too, without looking for media
    private fun loadAll() {
        binding.folderTreeAll.isEnabled = false
        ensureBackgroundThread {
            val known = mediaDirs.orEmpty().associateBy { it.path }
            val found = ArrayList<String>()
            val queue = ArrayDeque(roots)
            while (queue.isNotEmpty()) {
                val path = queue.removeFirst()
                found.add(path)
                File(path).listFiles()?.filter { it.isDirectory }?.forEach { queue.add(it.absolutePath) }
            }
            allDirs = found.sortedWith(String.CASE_INSENSITIVE_ORDER).map { known[it] ?: Directory().apply { path = it; name = it.getFilenameFromPath() } }
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                binding.folderTreeAll.isEnabled = true
                show()
            }
        }
    }

    private fun show() {
        val dirs = (if (showAll) allDirs else mediaDirs) ?: return
        val paths = dirs.mapTo(HashSet()) { it.path }
        children = dirs.groupBy { dir -> generateSequence(File(dir.path).parent) { File(it).parent }.firstOrNull { it in paths } }
        val newRows = ArrayList<Pair<Directory, Int>>()
        fun addTree(parent: String?, depth: Int) {
            children[parent]?.forEach {
                newRows.add(it to depth)
                if (it.path in expanded) addTree(it.path, depth + 1)
            }
        }
        if (query.isEmpty()) {
            val pinned = activity.config.pinnedFolders
            dirs.filter { it.path in pinned }.forEach { newRows.add(it to -1) }
            pinnedCount = newRows.size
            addTree(null, 0)
        } else {
            pinnedCount = 0
            dirs.filter { isPickable(it) && it.name.contains(query, true) }.forEach { newRows.add(it to 0) }
        }
        rows = newRows

        val list = binding.folderTreeList
        if (list.adapter == null) list.adapter = adapter else list.adapter!!.notifyDataSetChanged()
        val current = rows.indexOfFirst { it.second >= 0 && it.first.path.equals(currentPath, true) }
        if (!scrolled && current != -1) {
            scrolled = true
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(current, pad * 8)
        }
    }

    private fun isPickable(dir: Directory) = dir.mediaCnt > 0 || pickAny || showAll

    private fun toggle(path: String) {
        if (!expanded.remove(path)) expanded.add(path)
        show()
    }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val textColor = activity.getProperTextColor()

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val row = LinearLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                gravity = Gravity.CENTER_VERTICAL
                addView(MyTextView(parent.context).apply {
                    gravity = Gravity.CENTER
                    setTextColor(textColor)
                    setBackgroundResource(org.fossify.commons.R.drawable.ripple_background)
                }, LinearLayout.LayoutParams(pad * 3, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(MyTextView(parent.context).apply {
                    setPadding(0, pad, pad, pad)
                    setTextColor(textColor)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setBackgroundResource(org.fossify.commons.R.drawable.ripple_background)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val (dir, depth) = rows[position]
            val row = holder.itemView as LinearLayout
            row.setPadding(depth.coerceAtLeast(0) * pad, if (position == pinnedCount && pinnedCount > 0) pad else 0, 0, 0)
            val expandable = depth >= 0 && query.isEmpty() && children.containsKey(dir.path)
            (row.getChildAt(0) as MyTextView).apply {
                text = when {
                    depth < 0 -> "📌"
                    !expandable -> ""
                    dir.path in expanded -> "▾"
                    else -> "▸"
                }
                isClickable = expandable
                setOnClickListener { toggle(dir.path) }
            }
            (row.getChildAt(1) as MyTextView).apply {
                text = if (dir.mediaCnt > 0) "${dir.name} (${dir.mediaCnt})" else dir.name
                setTypeface(null, if (dir.path.equals(currentPath, true)) Typeface.BOLD else Typeface.NORMAL)
                setOnClickListener { if (isPickable(dir)) onPick(dir.path) else toggle(dir.path) }
            }
        }
    }
}
