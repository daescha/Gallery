package org.fossify.gallery.extensions

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.dialogs.PickDirectoryDialog
import java.io.File

fun BaseSimpleActivity.showCollectDialog() {
    val destinations = config.collectDestinations.sorted()
    val items = destinations.map { it.substringAfterLast('/') } + getString(R.string.collect_sources) + getString(R.string.collect_destinations)
    getAlertDialogBuilder()
        .setTitle(R.string.collect)
        .setItems(items.toTypedArray()) { _, which ->
            when (which) {
                destinations.size -> editCollectFolders(true)
                destinations.size + 1 -> editCollectFolders(false)
                else -> collectInto(destinations[which])
            }
        }
        .show()
}

private fun BaseSimpleActivity.editCollectFolders(sources: Boolean) {
    val folders = (if (sources) config.collectSources else config.collectDestinations).sorted()
    val save = { new: Set<String> -> if (sources) config.collectSources = new else config.collectDestinations = new }
    getAlertDialogBuilder()
        .setTitle(if (sources) R.string.collect_sources else R.string.collect_destinations)
        .setItems(folders.toTypedArray()) { _, which ->
            save(folders.toSet() - folders[which])
            editCollectFolders(sources)
        }
        .setPositiveButton(R.string.collect_add) { _, _ ->
            PickDirectoryDialog(this, "", false, false, true, false) {
                save(folders.toSet() + it)
                editCollectFolders(sources)
            }
        }
        .setNegativeButton(org.fossify.commons.R.string.cancel, null)
        .show()
}

// moves top-level media from each source; skips dot files, recycles files identical to one in the destination
private fun BaseSimpleActivity.collectInto(destination: String) {
    ensureBackgroundThread {
        File(destination).mkdirs()
        var moved = 0
        var failed = 0
        val changed = ArrayList<String>()
        val duplicates = ArrayList<String>()
        config.collectSources.filter { it != destination }.forEach { source ->
            File(source).listFiles()?.filter { it.isFile && !it.name.startsWith(".") && it.path.isMediaFile() }?.forEach { file ->
                var target = File(destination, file.name)
                var n = 1
                while (target.exists() && !isSameFile(file, target)) target = File(destination, "${file.nameWithoutExtension}_${n++}.${file.extension}")
                if (target.exists()) {
                    duplicates += file.path
                } else if (file.renameTo(target)) {
                    updateDBMediaPath(file.path, target.path)
                    changed += file.path
                    changed += target.path
                    moved++
                } else {
                    failed++
                }
            }
        }
        rescanPaths(changed) {}
        if (duplicates.isNotEmpty()) movePathsInRecycleBin(duplicates, null)
        runOnUiThread { toast(getString(R.string.collect_done, moved, duplicates.size, failed)) }
    }
}

private fun isSameFile(a: File, b: File): Boolean {
    var left = a.length()
    if (left != b.length()) return false
    java.io.DataInputStream(a.inputStream()).use { x ->
        java.io.DataInputStream(b.inputStream()).use { y ->
            val bx = ByteArray(65536)
            val by = ByteArray(65536)
            while (left > 0) {
                val n = minOf(left, bx.size.toLong()).toInt()
                x.readFully(bx, 0, n)
                y.readFully(by, 0, n)
                if (!bx.contentEquals(by)) return false
                left -= n
            }
            return true
        }
    }
}
