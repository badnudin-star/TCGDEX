package com.pokemontcg.sammlung.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pokemontcg.sammlung.BuildConfig
import com.pokemontcg.sammlung.R
import com.pokemontcg.sammlung.util.AppLogger
import com.pokemontcg.sammlung.util.AppUpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AppUpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Saveable on purpose: rotation/process death during a download must not lose the
    // download id (the completion receiver re-registers from it) or the pending update.
    var statusText by rememberSaveable { mutableStateOf<String?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by rememberSaveable { mutableStateOf(false) }
    // Nullable saver: the state itself is AppUpdateInfo?, so T must be inferred as the
    // nullable type (a non-null saver makes `pendingUpdate = null` a compile error).
    // Null saves as an empty map and restores back to null.
    val pendingUpdateSaver = remember {
        mapSaver<AppUpdateManager.AppUpdateInfo?, Map<String, Any?>>(
            save = { info ->
                if (info == null) {
                    emptyMap()
                } else {
                    mapOf(
                        "versionCode" to info.versionCode,
                        "versionName" to info.versionName,
                        "apkUrl" to info.apkUrl,
                        "changelog" to info.changelog,
                        "mandatory" to info.mandatory,
                        "sha256" to info.sha256
                    )
                }
            },
            restore = { saved ->
                if (saved.isEmpty()) {
                    null
                } else {
                    AppUpdateManager.AppUpdateInfo(
                        versionCode = saved["versionCode"] as Int,
                        versionName = saved["versionName"] as String,
                        apkUrl = saved["apkUrl"] as String,
                        changelog = saved["changelog"] as String?,
                        mandatory = saved["mandatory"] as Boolean,
                        sha256 = saved["sha256"] as String?
                    )
                }
            }
        )
    }
    var pendingUpdate by rememberSaveable(stateSaver = pendingUpdateSaver) {
        mutableStateOf<AppUpdateManager.AppUpdateInfo?>(null)
    }
    var downloadId by rememberSaveable { mutableStateOf<Long?>(null) }

    val currentPendingUpdate by rememberUpdatedState(pendingUpdate)

    /** Verifies the optional manifest SHA-256 before handing the file to the installer. */
    suspend fun verifyAndInstall(info: AppUpdateManager.AppUpdateInfo?, file: File) {
        val expected = info?.sha256
        if (expected != null) {
            val actual = AppUpdateManager.computeSha256(file)
            if (actual == null || !actual.equals(expected, ignoreCase = true)) {
                withContext(Dispatchers.Main) {
                    isDownloading = false
                    statusText = context.getString(R.string.settings_app_update_checksum_mismatch)
                }
                return
            }
        }
        val ok = withContext(Dispatchers.Main) {
            AppUpdateManager.triggerInstall(context, file)
        }
        if (!ok) {
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_app_update_installer_failed),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // User returns from system settings — re-check permission and proceed if granted.
        // No receiver is registered here on purpose: setting downloadId below makes the
        // single DisposableEffect receiver below observe the completion (registering a
        // second, never unregistered receiver was the old double-install bug).
        if (AppUpdateManager.canRequestPackageInstalls(context)) {
            val file = AppUpdateManager.getDownloadedApkFile(context)
            if (file.exists()) {
                scope.launch { verifyAndInstall(currentPendingUpdate, file) }
            } else if (currentPendingUpdate != null) {
                // No file yet, start download
                try {
                    val id = AppUpdateManager.startDownload(context, currentPendingUpdate!!)
                    downloadId = id
                    isDownloading = true
                    statusText = context.getString(R.string.settings_app_update_downloading)
                } catch (e: Exception) {
                    statusText = context.getString(R.string.settings_app_update_error, e.message ?: "")
                }
            }
        }
    }

    // The one and only completion receiver; re-registered whenever a download is pending
    // (including after rotation/process death, thanks to the saveable downloadId).
    DisposableEffect(downloadId) {
        val id = downloadId
        var receiver: android.content.BroadcastReceiver? = null
        if (id != null) {
            receiver = AppUpdateManager.registerDownloadCompleteReceiver(context, id) { _ ->
                scope.launch {
                    isDownloading = false
                    statusText = context.getString(R.string.settings_app_update_download_complete)
                    verifyAndInstall(
                        currentPendingUpdate,
                        AppUpdateManager.getDownloadedApkFile(context)
                    )
                }
            }
        }
        onDispose {
            receiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) {} }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.settings_section_app_update),
                modifier = Modifier.semantics { heading() },
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.settings_app_update_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(
                    R.string.settings_app_version_current,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE
                ),
                style = MaterialTheme.typography.bodyMedium
            )

            if (statusText != null) {
                Text(
                    statusText!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (isChecking || isDownloading) return@Button
                        isChecking = true
                        statusText = context.getString(R.string.settings_app_update_checking)
                        pendingUpdate = null
                        scope.launch {
                            when (val result = AppUpdateManager.checkForUpdate(context)) {
                                is AppUpdateManager.CheckResult.UpdateAvailable -> {
                                    pendingUpdate = result.info
                                    statusText = context.getString(
                                        R.string.settings_app_update_available,
                                        result.info.versionName,
                                        result.info.versionCode
                                    )
                                    val changelog = result.info.changelog
                                    if (!changelog.isNullOrBlank()) {
                                        statusText = statusText + "\n" + changelog
                                    }
                                }
                                is AppUpdateManager.CheckResult.UpToDate -> {
                                    statusText = context.getString(
                                        R.string.settings_app_update_up_to_date,
                                        BuildConfig.VERSION_NAME
                                    )
                                }
                                is AppUpdateManager.CheckResult.Error -> {
                                    statusText = context.getString(
                                        R.string.settings_app_update_error,
                                        result.message
                                    )
                                }
                            }
                            isChecking = false
                        }
                    },
                    enabled = !isChecking && !isDownloading,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.settings_app_update_check))
                }
            }

            if (pendingUpdate != null) {
                Button(
                    onClick = {
                        val info = pendingUpdate ?: return@Button
                        if (isDownloading) return@Button

                        // Android 8+ needs INSTALL permission
                        if (!AppUpdateManager.canRequestPackageInstalls(context)) {
                            statusText = context.getString(R.string.settings_app_update_install_permission_required)
                            try {
                                installPermissionLauncher.launch(
                                    AppUpdateManager.createInstallPermissionIntent(context)
                                )
                            } catch (e: Exception) {
                                AppLogger.log("AppUpdateSection", "Kein Settings-Intent: ${e.message}")
                            }
                            return@Button
                        }

                        // Start download (completion observed by the DisposableEffect receiver)
                        try {
                            val id = AppUpdateManager.startDownload(context, info)
                            downloadId = id
                            isDownloading = true
                            statusText = context.getString(R.string.settings_app_update_downloading)
                        } catch (e: Exception) {
                            statusText = context.getString(R.string.settings_app_update_error, e.message ?: "")
                        }
                    },
                    enabled = !isDownloading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                    Text(stringResource(R.string.settings_app_update_download))
                }

                if (isDownloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        stringResource(R.string.settings_app_update_downloading_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // If already downloaded file exists, offer direct install (after checksum)
                val apkFile = AppUpdateManager.getDownloadedApkFile(context)
                if (apkFile.exists() && !isDownloading) {
                    OutlinedButton(
                        onClick = {
                            if (!AppUpdateManager.canRequestPackageInstalls(context)) {
                                installPermissionLauncher.launch(
                                    AppUpdateManager.createInstallPermissionIntent(context)
                                )
                                return@OutlinedButton
                            }
                            scope.launch { verifyAndInstall(pendingUpdate, apkFile) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_app_update_install))
                    }
                }
            }

            // Debug info: manifest URL – only in debug builds to avoid beta feel
            if (BuildConfig.DEBUG) {
                Text(
                    stringResource(R.string.settings_app_update_source, AppUpdateManager.manifestUrl),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
