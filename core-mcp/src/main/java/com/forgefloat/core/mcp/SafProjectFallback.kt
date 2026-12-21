package com.forgefloat.core.mcp

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lets ForgeFloat list/read/write `.luau`/`.lua`/`SKILL.md` files directly inside
 * Rustudio Android's SAF-exposed folder (`filesDir` / `externalFilesDir`).
 */
@Singleton
class SafProjectFallback @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun listFiles(treeUriString: String, maxEntries: Int = 60): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
            val out = mutableListOf<Pair<String, String>>()
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < maxEntries) {
                    val docId = c.getString(0)
                    val name = c.getString(1)
                    val mime = c.getString(2)
                    val tag = if (mime == DocumentsContract.Document.MIME_TYPE_DIR) "[DIR]" else "[FILE]"
                    out.add("$tag $name" to docId)
                }
            }
            out
        }

    suspend fun readFile(treeUriString: String, documentId: String, maxChars: Int = 12_000): String =
        withContext(Dispatchers.IO) {
            val fileUri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(treeUriString), documentId)
            context.contentResolver.openInputStream(fileUri)?.bufferedReader()?.use {
                it.readText().take(maxChars)
            } ?: error("Unable to open SAF file: $documentId")
        }

    suspend fun writeOrCreateTextFile(
        treeUriString: String,
        fileName: String,
        content: String,
        mimeType: String = "text/plain"
    ): String = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(treeUriString)
        val existingDocId = listFiles(treeUriString, 200)
            .firstOrNull { it.first == "[FILE] $fileName" }?.second
        val targetUri = if (existingDocId != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existingDocId)
        } else {
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri)
            )
            DocumentsContract.createDocument(context.contentResolver, parentUri, mimeType, fileName)
                ?: error("Failed to create $fileName in SAF folder")
        }
        context.contentResolver.openOutputStream(targetUri, "wt")?.bufferedWriter()?.use {
            it.write(content)
        } ?: error("Unable to write to $targetUri")
        "Saved $fileName"
    }

    /**
     * Exact find-and-replace patch for SAF files. Fails loudly if `findBlock` is missing
     * or ambiguous (matches more than once) to prevent accidental overwrites.
     */
    suspend fun patchFile(
        treeUriString: String,
        documentId: String,
        findBlock: String,
        replaceBlock: String
    ): String = withContext(Dispatchers.IO) {
        require(findBlock.isNotEmpty()) { "find_block cannot be empty" }
        val fileUri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(treeUriString), documentId)
        val original = context.contentResolver.openInputStream(fileUri)?.bufferedReader()?.use {
            it.readText()
        } ?: error("Unable to open SAF file for patch: $documentId")

        val firstIdx = original.indexOf(findBlock)
        if (firstIdx == -1) {
            error("PATCH_FAILED: find_block not found in $documentId")
        }
        val secondIdx = original.indexOf(findBlock, firstIdx + findBlock.length)
        if (secondIdx != -1) {
            error("PATCH_FAILED: find_block matched multiple locations in $documentId; include more surrounding lines")
        }

        val patched = buildString {
            append(original, 0, firstIdx)
            append(replaceBlock)
            append(original, firstIdx + findBlock.length, original.length)
        }
        context.contentResolver.openOutputStream(fileUri, "wt")?.bufferedWriter()?.use {
            it.write(patched)
        } ?: error("Unable to write patched SAF file: $documentId")
        "Patched $documentId (${replaceBlock.length - findBlock.length} char delta)"
    }
}
