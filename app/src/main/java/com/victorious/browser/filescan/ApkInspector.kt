package com.victorious.browser.filescan

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Reads APK details with [PackageManager.getPackageArchiveInfo]. That call needs a file path, so the
 * APK is copied to a private cache file for the read and deleted right after. Nothing is installed.
 */
object ApkInspector {
    private const val MAX_APK_COPY = 300L * 1024 * 1024

    @Suppress("DEPRECATION")
    fun inspect(context: Context, open: () -> InputStream?): ApkDetails {
        val dir = File(context.cacheDir, "filescan").apply { mkdirs() }
        val tmp = File.createTempFile("scan", ".apk", dir)
        try {
            val input = open() ?: return ApkDetails(null, null, null, emptyList(), emptyList(), "Couldn't open the APK")
            var total = 0L
            input.use { s ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = s.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_APK_COPY) return ApkDetails(null, null, null, emptyList(), emptyList(), "APK too large to read app details")
                        o.write(buf, 0, n)
                    }
                }
            }
            val pm = context.packageManager
            val flags = PackageManager.GET_PERMISSIONS or
                (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
            val info = pm.getPackageArchiveInfo(tmp.absolutePath, flags)
                ?: return ApkDetails(null, null, null, emptyList(), emptyList(), "Android couldn't read this APK (damaged or unsupported)")
            val perms = info.requestedPermissions?.map { p ->
                val dangerous = runCatching {
                    val pi = pm.getPermissionInfo(p, 0)
                    (pi.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS
                }.getOrDefault(false)
                ApkPermission(p, dangerous)
            }.orEmpty().sortedWith(compareByDescending<ApkPermission> { it.dangerous }.thenBy { it.name })
            val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= 28) {
                val si = info.signingInfo
                when {
                    si == null -> emptyList()
                    si.hasMultipleSigners() -> si.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
                    else -> si.signingCertificateHistory?.map { it.toByteArray() }.orEmpty().take(1)
                }
            } else {
                info.signatures?.map { it.toByteArray() }.orEmpty()
            }
            val signerHashes = certs.map { FileSniffer.hex(MessageDigest.getInstance("SHA-256").digest(it)) }
            val vc = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            return ApkDetails(info.packageName, info.versionName, vc, perms, signerHashes)
        } catch (e: Exception) {
            return ApkDetails(null, null, null, emptyList(), emptyList(), "Couldn't read APK details (" + e.javaClass.simpleName + ")")
        } finally {
            tmp.delete()
        }
    }
}
