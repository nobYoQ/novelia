package cc.novelia.app.ui.components.documents

import android.net.Uri
import cc.novelia.app.files.importing.readDocumentContent
import cc.novelia.app.ui.navigation.AppController

fun readDocument(c: AppController, uri: Uri): Pair<String, ByteArray> =
    readDocumentContent(c.app.contentResolver, uri)
