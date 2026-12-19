package com.example.apk

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.core.ApkSource
import com.example.core.InstallState
import com.example.data.local.ApkEntity
import com.example.data.remote.NexusRestClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

/**
 * Handles APK reception (SAF local import or authenticated HTTPS download), SHA-256 integrity
 * verification, archive/signature/ABI inspection, user-confirmed PackageInstaller flow,
 * launching, and authorized uninstall cleanup.
 *
 * NOTE: A passing SHA-256 check verifies integrity against an expected hash, NOT app safety.
 */
class ApkManager(private val context: Context) {

    private val apkDir: File
        get() = File(context.filesDir, "apks").apply { mkdirs() }

    suspend fun importLocalApk(
        uri: Uri,
        displayName: String,
        expectedSha256: String?,
        maxSizeMb: Int
    ): Result<ApkEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val id = "apk-${UUID.randomUUID().toString().take(8)}"
            val targetFile = File(apkDir, "$id.apk")
            val maxBytes = maxSizeMb.toLong() * 1024L * 1024L

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) {
                            output.close()
                            targetFile.delete()
                            error("APK exceeds configured policy limit of ${maxSizeMb} MB")
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: error("Unable to open selected APK file")

            inspectApkFile(
                apkId = id,
                file = targetFile,
                displayName = displayName.ifBlank { "Imported APK" },
                expectedSha256 = expectedSha256?.trim()?.takeIf { it.isNotEmpty() },
                source = ApkSource.LOCAL_SAF,
                uploadingAgent = "Local Operator"
            )
        }
    }

    suspend fun downloadApkFromUrl(
        downloadUrl: String,
        displayName: String,
        expectedSha256: String?,
        maxSizeMb: Int,
        tokenProvider: () -> String?,
        onProgress: (Float) -> Unit
    ): Result<ApkEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(downloadUrl.trim().startsWith("https://", ignoreCase = true)) {
                "Only HTTPS APK download URLs are allowed"
            }
            val id = "apk-${UUID.randomUUID().toString().take(8)}"
            val targetFile = File(apkDir, "$id.apk")
            val maxBytes = maxSizeMb.toLong() * 1024L * 1024L

            val client = NexusRestClient.buildDownloadClient(tokenProvider)
            val request = Request.Builder().url(downloadUrl.trim()).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("Download failed (HTTP ${response.code})")
                val body = response.body ?: error("Empty APK response body")
                val contentLength = body.contentLength()
                if (contentLength > maxBytes) {
                    error("Remote APK (${contentLength / (1024 * 1024)} MB) exceeds policy limit (${maxSizeMb} MB)")
                }
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > maxBytes) {
                                output.close()
                                targetFile.delete()
                                error("APK download exceeded ${maxSizeMb} MB limit")
                            }
                            output.write(buffer, 0, read)
                            if (contentLength > 0) {
                                onProgress((total.toFloat() / contentLength).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            onProgress(1f)
            inspectApkFile(
                apkId = id,
                file = targetFile,
                displayName = displayName.ifBlank { "Agent APK" },
                expectedSha256 = expectedSha256?.trim()?.takeIf { it.isNotEmpty() },
                source = ApkSource.BACKEND,
                uploadingAgent = "REST Agent"
            )
        }
    }

    private fun inspectApkFile(
        apkId: String,
        file: File,
        displayName: String,
        expectedSha256: String?,
        source: ApkSource,
        uploadingAgent: String
    ): ApkEntity {
        val actualHash = computeSha256(file)
        val hashVerified = if (expectedSha256 != null) {
            actualHash.equals(expectedSha256, ignoreCase = true)
        } else {
            true // No reference hash supplied; actual hash is computed for review
        }

        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES or PackageManager.GET_PERMISSIONS
        }
        val archiveInfo = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: error("File is not a valid readable Android APK archive")

        val pkgName = archiveInfo.packageName ?: "unknown.package"
        val versionName = archiveInfo.versionName ?: "1.0"
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }

        val signerHash = extractSignerFingerprint(archiveInfo)
        val permissions = archiveInfo.requestedPermissions?.toList().orEmpty()
        val apkAbis = extractApkAbis(file)
        val deviceAbis = Build.SUPPORTED_ABIS.toSet()
        val abiCompatible = apkAbis.isEmpty() || apkAbis.any { it in deviceAbis }

        val installedState = if (isPackageInstalled(pkgName)) {
            InstallState.INSTALLED.name
        } else {
            InstallState.NOT_INSTALLED.name
        }

        return ApkEntity(
            apkId = apkId,
            displayName = displayName,
            packageName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            sizeBytes = file.length(),
            sha256 = actualHash,
            expectedSha256 = expectedSha256,
            hashVerified = hashVerified,
            signerSha256 = signerHash,
            supportedAbisJson = JSONArray(apkAbis).toString(),
            abiCompatible = abiCompatible,
            requestedPermissionsJson = JSONArray(permissions).toString(),
            source = source.name,
            localFilePath = file.absolutePath,
            installState = installedState,
            uploadingAgent = uploadingAgent,
            createdAt = System.currentTimeMillis()
        )
    }

    /**
     * Initiates Android's standard user-confirmed PackageInstaller flow. Never installs silently.
     */
    suspend fun startSystemInstall(apk: ApkEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(apk.localFilePath)
            require(file.exists() && file.canRead()) { "APK file missing from local storage" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                error("Enable 'Install unknown apps' permission for NEXUS Lab in Android Settings first")
            }

            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(apk.packageName)
                setSize(file.length())
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                FileInputStream(file).use { input ->
                    session.openWrite("nexus_pkg_${apk.apkId}", 0, file.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val callbackIntent = Intent(context, PackageInstallStatusReceiver::class.java).apply {
                    putExtra(PackageInstallStatusReceiver.EXTRA_APK_ID, apk.apkId)
                    putExtra(PackageInstallStatusReceiver.EXTRA_PACKAGE_NAME, apk.packageName)
                }
                val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, piFlags)
                session.commit(pendingIntent.intentSender)
            }
            "System installer prompt opened for ${apk.packageName}"
        }
    }

    fun isPackageInstalled(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    fun getInstalledVersion(packageName: String): String? = runCatching {
        context.packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull()

    fun launchTargetApp(packageName: String): Result<String> {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return Result.failure(IllegalStateException("Package '$packageName' is not installed or has no launch activity"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            context.startActivity(intent)
            "Launched $packageName"
        }
    }

    /**
     * Opens Android's standard confirmation dialog to uninstall only the explicitly approved target package.
     */
    fun requestTargetUninstall(packageName: String): Result<Unit> {
        if (packageName.isBlank() || packageName == context.packageName) {
            return Result.failure(IllegalArgumentException("Cannot uninstall this package"))
        }
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }
    }

    fun deleteStoredApkFile(localFilePath: String) {
        val file = File(localFilePath)
        val canonicalBase = apkDir.canonicalPath + File.separator
        if (file.exists() && file.canonicalPath.startsWith(canonicalBase)) {
            file.delete()
        }
    }

    private fun extractApkAbis(file: File): List<String> = runCatching {
        ZipFile(file).use { zip ->
            val abis = linkedSetOf<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                if (name.startsWith("lib/") && name.endsWith(".so")) {
                    val parts = name.split("/")
                    if (parts.size >= 3) abis.add(parts[1])
                }
            }
            abis.toList()
        }
    }.getOrDefault(emptyList())

    private fun extractSignerFingerprint(info: PackageInfo): String = runCatching {
        val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return "Unavailable"
        val digest = MessageDigest.getInstance("SHA-256").digest(sigBytes)
        digest.joinToString(":") { "%02X".format(it) }.take(29) + "…"
    }.getOrDefault("Unavailable")

    companion object {
        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
