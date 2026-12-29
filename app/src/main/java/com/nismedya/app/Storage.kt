package com.nismedya.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

// Seçilen klasöre, seçilmediyse İndirilenler/Prizma'ya kopyalar. Kopyalanamazsa false döner.
fun saveCopy(c: Context, file: File): Boolean = runCatching {
    if (file.length() == 0L) return false
    val folder = c.getSharedPreferences("prizma", Context.MODE_PRIVATE).getString("folder", "") ?: ""
    val type = when (file.extension) { "mp4" -> "video/mp4"; "ts" -> "video/mp2t"; else -> "application/octet-stream" }
    val target: Uri = if (folder.isNotEmpty()) {
        val tree = Uri.parse(folder)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        DocumentsContract.createDocument(c.contentResolver, parent, type, file.name) ?: return false
    } else if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Prizma")
        c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
    } else return false
    c.contentResolver.openOutputStream(target)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    true
}.getOrDefault(false)
