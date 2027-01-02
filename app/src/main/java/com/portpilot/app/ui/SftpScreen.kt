package com.portpilot.app.ui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.SftpFile
import com.portpilot.app.data.TransferItem
import com.portpilot.app.util.DebugFileLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.io.File
import java.text.DateFormat
import java.util.Date

private fun mimeTypeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "txt", "log", "md", "conf", "cfg", "ini", "sh", "yaml", "yml", "xml", "csv" -> "text/plain"
    "json" -> "application/json"
    "html", "htm" -> "text/html"
    "pdf" -> "application/pdf"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "zip" -> "application/zip"
    "apk" -> "application/vnd.android.package-archive"
    else -> "application/octet-stream"
}

/**
 * Saves [source] into the public Downloads folder under [relativeDir]
 * (e.g. "Download" or "Download/myfolder"). Uses MediaStore on Android 10+
 * so no storage permission is needed; falls back to the public directory on
 * older Android versions (WRITE_EXTERNAL_STORAGE is declared up to API 28).
 * Returns the display path, e.g. "Download/url.txt".
 */
private fun saveFileToDownloads(
    context: Context,
    displayName: String,
    source: java.io.File,
    relativeDir: String
): String {
    val name = displayName.ifBlank { "file" }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeFor(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (relativeDir.endsWith("/")) relativeDir else "$relativeDir/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create file in Downloads")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } ?: error("Could not open file in Downloads")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    } else {
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = if (relativeDir == Environment.DIRECTORY_DOWNLOADS) base
        else java.io.File(base, relativeDir.removePrefix(Environment.DIRECTORY_DOWNLOADS).trimStart('/'))
        dir.mkdirs()
        source.copyTo(java.io.File(dir, name), overwrite = true)
    }
    return "$relativeDir/$name"
}

/** Recursively saves a locally staged folder into Downloads/[folderName]. Returns file count. */
private fun saveDirectoryToDownloads(context: Context, folderName: String, sourceDir: java.io.File): Int {
    var count = 0
    val baseRelative = Environment.DIRECTORY_DOWNLOADS + "/" + folderName
    sourceDir.walkTopDown().forEach { file ->
        if (file.isFile) {
            val rel = file.relativeTo(sourceDir).path.replace('\\', '/')
            val relDir = if (rel.contains('/')) baseRelative + "/" + rel.substringBeforeLast('/') else baseRelative
            saveFileToDownloads(context, rel.substringAfterLast('/'), file, relDir)
            count++
        }
    }
    return count
}

private suspend fun AppViewModel.awaitDownloadFile(remotePath: String, localPath: String): Result<Unit> =
    suspendCancellableCoroutine { cont ->
        downloadFile(remotePath, localPath) { result ->
            if (cont.isActive) cont.resume(result)
        }
    }

private suspend fun AppViewModel.awaitDownloadDirectory(remotePath: String, localPath: String): Result<Int> =
    suspendCancellableCoroutine { cont ->
        downloadDirectory(remotePath, localPath) { result ->
            if (cont.isActive) cont.resume(result)
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SftpScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val connections by viewModel.connections.collectAsState()
    val sftpConnectionId by viewModel.sftpConnectionId.collectAsState()
    val connectedServers = connections.filter { viewModel.isConnected(it.id) }
    val activeServer = connectedServers.firstOrNull { it.id == sftpConnectionId }
        ?: connectedServers.firstOrNull()

    LaunchedEffect(activeServer?.id, connectedServers.map { it.id }) {
        if (activeServer != null) {
            runCatching { viewModel.ensureSftpLoaded() }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (connectedServers.isEmpty() || activeServer == null) {
            EmptySftpState("Connect to a server to browse files")
        } else {
            SftpConnectedContent(
                viewModel = viewModel,
                activeServer = activeServer,
                connectedServers = connectedServers,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Connected SFTP content — extracted to a separate composable for slot-table stability. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SftpConnectedContent(
    viewModel: AppViewModel,
    activeServer: Connection,
    connectedServers: List<Connection>,
    modifier: Modifier = Modifier
) {
    val state by viewModel.sftpState.collectAsState()
    val transfers by viewModel.transferState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentPath = state.path.ifBlank { "/" }
    var pathDraft by remember { mutableStateOf(currentPath) }
    var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isTransferDrawerOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SftpFile?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var editTarget by remember { mutableStateOf<SftpFile?>(null) }
    var serverMenuExpanded by remember { mutableStateOf(false) }
    var copyDialogOpen by remember { mutableStateOf(false) }
    var copyFiles by remember { mutableStateOf<List<SftpFile>>(emptyList()) }

    LaunchedEffect(state.path) {
        runCatching {
            pathDraft = state.path.ifBlank { "/" }
        }
    }

    // Reset stale selection/path only when the SFTP server actually changes.
    var lastServerId by remember { mutableStateOf(activeServer.id) }
    LaunchedEffect(activeServer.id) {
        if (lastServerId != activeServer.id) {
            lastServerId = activeServer.id
            selectedFiles = emptySet()
            pathDraft = "/"
            copyDialogOpen = false
        }
    }

    fun submitPath() {
        runCatching {
            viewModel.refreshSftp(pathDraft.ifBlank { "/" })
        }
    }

    fun toggleSelection(file: SftpFile) {
        val key = file.path ?: ""
        selectedFiles = if (selectedFiles.contains(key)) {
            selectedFiles - key
        } else {
            selectedFiles + key
        }
    }

    fun selectAll() {
        selectedFiles = state.files.mapNotNull { it.path }.toSet()
    }

    fun clearSelection() {
        selectedFiles = emptySet()
    }

    fun selectedFileObjects(): List<SftpFile> =
        state.files.filter { selectedFiles.contains(it.path ?: "") }

    // Downloads files/folders to public Downloads via MediaStore (scoped
    // storage safe) and reports the outcome. Direct writes to /sdcard/Download
    // fail on Android 10+ without MediaStore.
    fun startDownload(files: List<SftpFile>) {
        if (files.isEmpty()) return
        clearSelection()
        scope.launch {
            val stagingRoot = File(context.cacheDir, "sftp-download-${System.currentTimeMillis()}")
                .apply { mkdirs() }
            var savedFiles = 0
            val errors = mutableListOf<String>()
            try {
                files.forEachIndexed { index, file ->
                    val name = file.name ?: "file"
                    val itemStage = File(stagingRoot, "item$index").apply { mkdirs() }
                    if (file.isDirectory) {
                        val localDir = File(itemStage, name)
                        val res = viewModel.awaitDownloadDirectory(file.path ?: "", localDir.absolutePath)
                        res.onSuccess {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    saveDirectoryToDownloads(context, name, localDir)
                                }
                            }.onSuccess { n -> savedFiles += n }
                                .onFailure { errors += "$name: ${it.message ?: "could not save to Downloads"}" }
                        }.onFailure { errors += "$name: ${it.message ?: "download failed"}" }
                    } else {
                        val temp = File(itemStage, name)
                        val res = viewModel.awaitDownloadFile(file.path ?: "", temp.absolutePath)
                        res.onSuccess {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    saveFileToDownloads(context, name, temp, Environment.DIRECTORY_DOWNLOADS)
                                }
                            }.onSuccess { savedFiles++ }
                                .onFailure { errors += "$name: ${it.message ?: "could not save to Downloads"}" }
                        }.onFailure { errors += "$name: ${it.message ?: "download failed"}" }
                    }
                }
            } finally {
                withContext(Dispatchers.IO) { stagingRoot.deleteRecursively() }
            }
            val message = when {
                errors.isNotEmpty() && savedFiles > 0 ->
                    "Saved $savedFiles file(s); failed: ${errors.first()}"
                errors.isNotEmpty() -> "Download failed: ${errors.first()}"
                savedFiles > 0 -> "Downloaded $savedFiles file(s) to Downloads"
                else -> "Nothing downloaded"
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    fun displayNameFor(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val value = cursor.getString(index)
                        if (!value.isNullOrBlank()) return value
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "upload.bin"
    }

    // Picked documents come from Android's Storage Access Framework as URIs.
    // Copy each into our cache (on IO) and let SSH upload the local file, then
    // delete the cache copy and refresh the remote directory.
    fun uploadNext(uris: List<Uri>, index: Int, okCount: Int, failCount: Int, firstError: String? = null) {
        if (index >= uris.size) {
            val message = when {
                failCount == 0 -> "Uploaded $okCount file(s)"
                okCount == 0 -> firstError?.let { "Upload failed: $it" } ?: "Upload failed"
                else -> "Uploaded $okCount, failed $failCount" + (firstError?.let { ": $it" } ?: "")
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            return
        }
        val uri = uris[index]
        val name = displayNameFor(uri)
        val cacheFile = File(context.cacheDir, "${System.nanoTime()}_${cacheFileNameFor(name)}")
        val destination = joinRemotePath(state.path.ifBlank { "/" }, name)
        scope.launch {
            DebugFileLog.log("SFTP picker: copying uri=$uri name=$name to cache=${cacheFile.name}")
            var copyFailure: Throwable? = null
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cacheFile.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Could not open picked file")
                    true
                }.onFailure { copyFailure = it }.getOrDefault(false)
            }
            if (!copied) {
                DebugFileLog.log(
                    "SFTP picker: copy FAILED name=$name error=" +
                        "${copyFailure?.javaClass?.simpleName}: ${copyFailure?.message}"
                )
                cacheFile.delete()
                uploadNext(
                    uris,
                    index + 1,
                    okCount,
                    failCount + 1,
                    firstError ?: "Could not read picked file"
                )
                return@launch
            }
            DebugFileLog.log("SFTP picker: uploading ${cacheFile.length()} bytes to $destination")
            viewModel.uploadFile(cacheFile.absolutePath, destination) { result ->
                val ok = result.isSuccess
                val error = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                DebugFileLog.log(
                    "SFTP picker: upload result ok=$ok destination=$destination" +
                        (error?.let { " error=$it" } ?: "")
                )
                cacheFile.delete()
                uploadNext(
                    uris,
                    index + 1,
                    okCount + if (ok) 1 else 0,
                    failCount + if (ok) 0 else 1,
                    firstError ?: error
                )
            }
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            uploadNext(uris, 0, 0, 0)
        }
    }

    // Copies a SAF document tree into the app cache (so the SFTP layer works
    // with plain Files) and uploads it recursively as "<current dir>/<name>".
    fun copyTreeToCache(treeUri: Uri, dest: File): Int {
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
            ?: return 0
        fun copyDir(doc: androidx.documentfile.provider.DocumentFile, target: File): Int {
            target.mkdirs()
            var count = 0
            for (child in doc.listFiles()) {
                val name = child.name ?: continue
                val childFile = File(target, name)
                if (child.isDirectory) {
                    count += copyDir(child, childFile)
                } else if (child.isFile) {
                    runCatching {
                        context.contentResolver.openInputStream(child.uri)?.use { input ->
                            childFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        count++
                    }
                }
            }
            return count
        }
        return copyDir(root, dest)
    }

    val uploadFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val staged = runCatching {
                withContext(Dispatchers.IO) {
                    val rootName = androidx.documentfile.provider.DocumentFile
                        .fromTreeUri(context, uri)?.name ?: "folder"
                    val dest = File(context.cacheDir, "folder-upload-${System.currentTimeMillis()}")
                    val count = copyTreeToCache(uri, dest)
                    if (count == 0) error("The picked folder has no files")
                    dest to rootName
                }
            }
            val (dest, rootName) = staged.getOrElse { e ->
                Toast.makeText(
                    context,
                    "Folder upload failed: ${e.message ?: "unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            val remoteTarget = state.path.ifBlank { "/" }.trimEnd('/') + "/" + rootName
            viewModel.uploadDirectory(dest.absolutePath, remoteTarget) { result ->
                dest.deleteRecursively()
                result.onSuccess { n ->
                    Toast.makeText(context, "Uploaded $n file(s) to $remoteTarget", Toast.LENGTH_LONG).show()
                }.onFailure { e ->
                    Toast.makeText(
                        context,
                        "Folder upload failed: ${e.message ?: "unknown error"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExposedDropdownMenuBox(
                expanded = serverMenuExpanded,
                onExpandedChange = { serverMenuExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = "${activeServer.name} · ${activeServer.username}@${activeServer.host}",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Server") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = serverMenuExpanded)
                    },
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = serverMenuExpanded,
                    onDismissRequest = { serverMenuExpanded = false }
                ) {
                    connectedServers.forEach { conn ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(conn.name)
                                    Text(
                                        text = "${conn.username}@${conn.host}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                if (conn.id == activeServer.id) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_check_circle),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            },
                            onClick = {
                                serverMenuExpanded = false
                                if (conn.id != activeServer.id) {
                                    selectedFiles = emptySet()
                                    copyDialogOpen = false
                                    editTarget = null
                                    renameTarget = null
                                    runCatching { viewModel.selectSftpConnection(conn.id) }
                                }
                            }
                        )
                    }
                }
            }
        }
        HorizontalDivider()

        // Single toolbar: navigation controls normally, selection actions when
        // files are selected. (Previously there were two separate path bars, one
        // of which was emitted inside the file-list Box and floated centered on
        // top of the list — the permanent overlaying path box.)
        if (selectedFiles.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedFiles.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = { selectAll() }) { Text("Select all") }
                    TextButton(onClick = { clearSelection() }) { Text("Clear") }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { startDownload(selectedFileObjects()) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download")
                    }
                    OutlinedButton(
                        onClick = {
                            copyFiles = selectedFileObjects()
                            copyDialogOpen = true
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_content_copy),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy to…")
                    }
                    OutlinedButton(
                        onClick = {
                            val files = selectedFileObjects()
                            if (files.size == 1) {
                                renameTarget = files.first()
                                renameDraft = renameTarget?.name ?: ""
                            }
                        },
                        enabled = selectedFileObjects().size == 1,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Rename")
                    }
                    OutlinedButton(
                        onClick = {
                            val files = selectedFileObjects()
                            if (files.isNotEmpty()) {
                                runCatching {
                                    viewModel.deleteFiles(files.map { it.path ?: "" }) { ok ->
                                        if (ok) {
                                            viewModel.refreshSftp(state.path.ifBlank { "/" })
                                            clearSelection()
                                        }
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = pathDraft,
                    onValueChange = { pathDraft = it },
                    singleLine = true,
                    label = { Text("Path") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submitPath() }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    clearSelection()
                    runCatching { viewModel.openSftpHome() }
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_home),
                        contentDescription = "Home directory"
                    )
                }
                IconButton(onClick = { submitPath() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = "Refresh"
                    )
                }
                IconButton(onClick = {
                    val parent = parentOf(state.path.ifBlank { "/" })
                    pathDraft = parent
                    clearSelection()
                    runCatching {
                        viewModel.refreshSftp(parent)
                    }
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_upward),
                        contentDescription = "Parent directory"
                    )
                }
                IconButton(onClick = {
                    runCatching { uploadLauncher.launch(arrayOf("*/*")) }
                        .onFailure { Toast.makeText(context, "No file picker available", Toast.LENGTH_SHORT).show() }
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_upload),
                        contentDescription = "Upload files"
                    )
                }
                IconButton(onClick = {
                    runCatching { uploadFolderLauncher.launch(null) }
                        .onFailure { Toast.makeText(context, "No folder picker available", Toast.LENGTH_SHORT).show() }
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_folder),
                        contentDescription = "Upload folder"
                    )
                }
                IconButton(onClick = { showNewFolderDialog = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = "New folder"
                    )
                }
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when {
                state.isLoading && state.files.isEmpty() -> {
                    CircularProgressIndicator()
                }
                state.error != null -> {
                    SftpErrorState(
                        message = state.error ?: "Could not list files",
                        onRetry = {
                            val p = state.path.ifBlank { "/" }
                            runCatching {
                                viewModel.refreshSftp(p)
                            }
                        }
                    )
                }
                state.files.isEmpty() -> {
                    EmptySftpState("No files in ${state.path.ifBlank { "/" }}")
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = state.files,
                            key = { file -> "${file.path ?: ""}|${file.name ?: ""}" }
                        ) { file ->
                            val isSelected = selectedFiles.contains(file.path ?: "")
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = file.isDirectory) {
                                            if (file.isDirectory) {
                                                val p = file.path.ifBlank { "/" }
                                                pathDraft = p
                                                runCatching {
                                                    viewModel.refreshSftp(p)
                                                }
                                                clearSelection()
                                            } else {
                                                toggleSelection(file)
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!file.isDirectory) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { toggleSelection(file) },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = MaterialTheme.colorScheme.primary,
                                                uncheckedColor = MaterialTheme.colorScheme.outline
                                            )
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.size(48.dp))
                                    }

                                    Icon(
                                        painter = painterResource(
                                            if (file.isDirectory) R.drawable.ic_folder else R.drawable.ic_insert_drive_file
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                        tint = if (file.isDirectory || isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.name ?: "",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val details = buildString {
                                            append(if (file.isDirectory) "Folder" else formatSize(file.size))
                                            if (file.modifiedAt > 0) {
                                                append(" · ")
                                                append(formatTimestamp(file.modifiedAt))
                                            }
                                        }
                                        Text(
                                            text = details,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_check_circle),
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else if (file.isDirectory) {
                                        IconButton(
                                            onClick = { startDownload(listOf(file)) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_download),
                                                contentDescription = "Download folder ${file.name}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else {
                                        IconButton(
                                            onClick = { startDownload(listOf(file)) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_download),
                                                contentDescription = "Download ${file.name}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { editTarget = file },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_edit),
                                                contentDescription = "Edit ${file.name}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        NewFolderDialog(
            onDismiss = { showNewFolderDialog = false; newFolderName = "" },
            onCreate = { name ->
                if (name.isNotBlank()) {
                    val newPath = "${state.path.ifBlank { "/" }}/$name".replace(Regex("//+"), "/")
                    runCatching {
                        viewModel.mkdir(newPath) { ok ->
                            if (ok) {
                                viewModel.refreshSftp(state.path)
                                showNewFolderDialog = false
                                newFolderName = ""
                            }
                        }
                    }
                }
            },
            folderName = newFolderName,
            onFolderNameChange = { newFolderName = it }
        )
    }

    if (renameTarget != null) {
        RenameDialog(
            file = renameTarget!!,
            onDismiss = { renameTarget = null; renameDraft = "" },
            onRename = { newName ->
                val target = renameTarget
                if (target != null && newName.isNotBlank() && newName != target.name) {
                    val oldPath = target.path
                    val newPath = parentOf(oldPath) + "/" + newName
                    runCatching {
                        viewModel.renameFile(oldPath, newPath) { ok ->
                            if (ok) {
                                viewModel.refreshSftp(state.path)
                                renameTarget = null
                                renameDraft = ""
                            }
                        }
                    }
                }
            },
            newName = renameDraft,
            onNewNameChange = { renameDraft = it }
        )
    }

    if (isTransferDrawerOpen) {
        // Full-screen dialog: as a plain Box child of this Column it would get
        // zero height below the file list (invisible overlay bug).
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { isTransferDrawerOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            TransferDrawer(
                viewModel = viewModel,
                onDismiss = { isTransferDrawerOpen = false },
                transfers = transfers
            )
        }
    }

    if (copyDialogOpen && copyFiles.isNotEmpty()) {
        CopyToServerDialog(
            sourceServer = activeServer,
            connectedServers = connectedServers,
            files = copyFiles,
            viewModel = viewModel,
            onCopyStarted = { clearSelection() },
            onDismiss = { copyDialogOpen = false }
        )
    }

    editTarget?.let { file ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { editTarget = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            SftpEditorOverlay(
                viewModel = viewModel,
                file = file,
                onClose = { editTarget = null }
            )
        }
    }
}

/**
 * Full-screen remote text file editor: loads the file over SFTP, allows
 * editing, and streams the content back on Save.
 */
@Composable
private fun SftpEditorOverlay(
    viewModel: AppViewModel,
    file: SftpFile,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var content by remember { mutableStateOf<String?>(null) }
    var savedContent by remember { mutableStateOf("") }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(file.path) {
        viewModel.readRemoteTextFile(file.path ?: "") { result ->
            result.onSuccess { text ->
                content = text
                savedContent = text
            }.onFailure { error ->
                loadError = error.message ?: "Could not read the file"
            }
        }
    }

    val dirty = content != null && content != savedContent

    fun save() {
        val text = content ?: return
        saving = true
        viewModel.writeRemoteTextFile(file.path ?: "", text) { result ->
            saving = false
            if (result.isSuccess) {
                savedContent = text
                Toast.makeText(context, "Saved to ${file.name}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    context,
                    "Save failed: ${result.exceptionOrNull()?.message ?: "unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    Box(modifier = Modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Editor header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_downward),
                        contentDescription = "Close editor"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name ?: "file",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            loadError != null -> "Not loaded"
                            dirty && saving -> "Saving…"
                            dirty -> "Unsaved changes"
                            else -> (file.path ?: "") + " · " + (content?.length ?: 0) + " chars"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (dirty) MaterialTheme.colorScheme.warning
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = { save() }, enabled = dirty && !saving) {
                    Text("Save")
                }
            }
            HorizontalDivider()

            when {
                loadError != null -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_error_outline),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = loadError ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(onClick = onClose) { Text("Close") }
                    }
                }
                content == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                else -> {
                    OutlinedTextField(
                        value = content ?: "",
                        onValueChange = { content = it },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontSize = androidx.compose.ui.unit.TextUnit(
                                13f,
                                androidx.compose.ui.unit.TextUnitType.Sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun NewFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    folderName: String,
    onFolderNameChange: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Folder") },
        text = {
            TextField(
                value = folderName,
                onValueChange = onFolderNameChange,
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onCreate(folderName) }) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun RenameDialog(
    file: SftpFile,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    newName: String,
    onNewNameChange: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            Column {
                Text(
                    text = "Current: ${file.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = newName,
                    onValueChange = onNewNameChange,
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onRename(newName) }) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun TransferDrawer(
    viewModel: AppViewModel,
    onDismiss: () -> Unit,
    transfers: List<TransferItem>
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x80000000))
            .clickable(onClick = { onDismiss() })
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(24.dp)
                .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
                .width(320.dp)
                .clickable(onClick = { /* consume click to prevent dismiss */ })
        ) {
            Text(
                text = "Transfers",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (transfers.isEmpty()) {
                Text(
                    text = "No active transfers",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(transfers) { transfer ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = transfer.fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${transfer.direction} · ${transfer.progress}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            CircularProgressIndicator(
                                progress = transfer.progress / 100f,
                                modifier = Modifier.size(24.dp)
                            )
                            IconButton(onClick = { viewModel.cancelTransfer(transfer.id) }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = "Cancel",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    }
}

@Composable
private fun EmptySftpState(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_folder_off),
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SftpErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_error_outline),
            contentDescription = "SFTP error",
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) {
            Text("Retry")
        }
    }
}

private fun parentOf(path: String): String {
    val normalized = path.trim().trimEnd('/').ifBlank { "/" }
    if (normalized == "/") return "/"
    val index = normalized.lastIndexOf('/')
    return if (index <= 0) "/" else normalized.substring(0, index)
}

private fun formatTimestamp(millis: Long): String =
    runCatching { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis)) }
        .getOrDefault("")

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

/**
 * Copy selected remote files/folders to another connected server (or another
 * folder on the same server). Lets the user pick the destination host and
 * edit the destination directory, which is pre-filled with that host's home.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CopyToServerDialog(
    sourceServer: Connection,
    connectedServers: List<Connection>,
    files: List<SftpFile>,
    viewModel: AppViewModel,
    onCopyStarted: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var destServerId by remember {
        mutableStateOf((connectedServers.firstOrNull { it.id != sourceServer.id } ?: sourceServer).id)
    }
    val destServer = connectedServers.firstOrNull { it.id == destServerId }
        ?: connectedServers.firstOrNull { it.id != sourceServer.id }
        ?: sourceServer
    var destPath by remember { mutableStateOf("") }
    var loadingPath by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var homeRequest by remember { mutableStateOf(0) }

    LaunchedEffect(destServer.id) {
        val request = ++homeRequest
        loadingPath = true
        viewModel.resolveRemoteHome(destServer.id) { home ->
            if (request == homeRequest) {
                destPath = home
                loadingPath = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!copying) onDismiss() },
        title = {
            Text(if (files.size == 1) "Copy “${files.first().name}”" else "Copy ${files.size} items")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "From ${sourceServer.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { if (!copying) expanded = it },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = "${destServer.name} · ${destServer.username}@${destServer.host}",
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        enabled = !copying,
                        label = { Text("Destination server") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                        },
                        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        connectedServers.forEach { conn ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(conn.name)
                                        Text(
                                            text = "${conn.username}@${conn.host}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                leadingIcon = {
                                    if (conn.id == destServer.id) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_check_circle),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                onClick = {
                                    expanded = false
                                    destServerId = conn.id
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = destPath,
                    onValueChange = { destPath = it },
                    singleLine = true,
                    enabled = !copying,
                    label = { Text("Destination folder") },
                    supportingText = {
                        Text(
                            if (loadingPath) "Resolving home folder…"
                            else "Existing files with the same name are overwritten"
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !copying && !loadingPath && destPath.isNotBlank(),
                onClick = {
                    copying = true
                    val dest = destServer
                    val path = destPath.trim().ifBlank { "/" }
                    onCopyStarted()
                    Toast.makeText(
                        context,
                        "Copying ${files.size} item(s) to ${dest.name}…",
                        Toast.LENGTH_SHORT
                    ).show()
                    viewModel.copySftpFiles(
                        sourceConnectionId = sourceServer.id,
                        destinationConnectionId = dest.id,
                        files = files,
                        destinationDir = path
                    ) { result ->
                        copying = false
                        onDismiss()
                        result.onSuccess { copied ->
                            Toast.makeText(
                                context,
                                "Copied $copied file(s) to ${dest.name}:$path",
                                Toast.LENGTH_LONG
                            ).show()
                        }.onFailure { error ->
                            Toast.makeText(
                                context,
                                "Copy failed: ${error.message ?: "unknown error"}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            ) {
                Text(if (copying) "Copying…" else "Copy")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !copying) {
                Text("Cancel")
            }
        }
    )
}
