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

// moves the media files directly inside each source folder; dot files are skipped as unfinished downloads
private fun BaseSimpleActivity.collectInto(destination: String) {
    ensureBackgroundThread {
        File(destination).mkdirs()
        var moved = 0
        var failed = 0
        val changed = ArrayList<String>()
        config.collectSources.filter { it != destination }.forEach { source ->
            File(source).listFiles()?.filter { it.isFile && !it.name.startsWith(".") && it.path.isMediaFile() }?.forEach { file ->
                var target = File(destination, file.name)
                var n = 1
                while (target.exists()) target = File(destination, "${file.nameWithoutExtension}_${n++}.${file.extension}")
                if (file.renameTo(target)) {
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
        runOnUiThread { toast(getString(R.string.collect_done, moved, failed)) }
    }
}
