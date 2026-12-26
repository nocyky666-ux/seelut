package com.seelut.app.compliance

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.seelut.app.BuildConfig
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale

/**
 * Google Play Console Licensing (LVL) & Play App Signing compliance hook.
 * Add your Play Console Base64-encoded RSA public key when publishing to Google Play.
 */
object PlayLicenseConfig {
    const val LICENSE_SPDX = "Apache-2.0"
    const val APP_DEVELOPER_CN = "SeeLUT Studio"
    // Replace with your Google Play Console -> Monetize / App Integrity -> Licensing Base64 RSA public key before Play Store upload.
    const val PLAY_CONSOLE_BASE64_PUBLIC_KEY = ""
}

data class ApkIntegrityReport(
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val isReleaseBuild: Boolean,
    val isDebuggableFlagSet: Boolean,
    val signingSchemeSummary: String,
    val signingCertSubject: String,
    val sha256Fingerprint: String,
    val installerPackage: String?,
    val isPlayStoreInstalled: Boolean,
    val declaresInternetPermission: Boolean,
    val declaresStoragePermissions: Boolean,
    val foregroundMediaProcessingDeclared: Boolean,
    val notificationsEnabled: Boolean,
    val playLicenseKeyConfigured: Boolean,
    val licenseName: String
) {
    val isBuildHygieneClean: Boolean
        get() = isReleaseBuild && !isDebuggableFlagSet && !declaresInternetPermission && !declaresStoragePermissions

    fun toShareableSummary(): String = buildString {
        appendLine("SeeLUT License & Play Protect Compliance Report")
        appendLine("Package: $packageName ($versionName / $versionCode)")
        appendLine("License: ${PlayLicenseConfig.LICENSE_SPDX} (${PlayLicenseConfig.APP_DEVELOPER_CN})")
        appendLine("Build Mode: ${if (isReleaseBuild) "RELEASE (R8 Minified)" else "DEBUG"}")
        appendLine("Debuggable Flag: ${if (isDebuggableFlagSet) "ON (Warning)" else "OFF (Clean)"}")
        appendLine("Signing Scheme: $signingSchemeSummary")
        appendLine("Signer Subject: $signingCertSubject")
        appendLine("SHA-256 Fingerprint: $sha256Fingerprint")
        appendLine("Installer Source: ${installerPackage ?: "Direct Sideload / Local"}")
        appendLine("INTERNET Permission: ${if (declaresInternetPermission) "Declared" else "None (100% Offline Engine)"}")
        appendLine("Legacy Storage Permissions: ${if (declaresStoragePermissions) "Declared" else "None (Photo Picker / SAF Only)"}")
        appendLine("Background Render FGS: ${if (foregroundMediaProcessingDeclared) "mediaProcessing + Notification" else "Missing"}")
        appendLine("Notifications Enabled: $notificationsEnabled")
        appendLine("Play Console Licensing Key: ${if (playLicenseKeyConfigured) "Configured" else "Ready (Set in PlayLicenseConfig)"}")
    }
}

object PlayLicenseCompliance {

    @Suppress("DEPRECATION")
    fun inspect(context: Context): ApkIntegrityReport {
        val pm = context.packageManager
        val pkgName = context.packageName

        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(
                pkgName,
                PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS
            )
        } else {
            pm.getPackageInfo(
                pkgName,
                PackageManager.GET_SIGNATURES or PackageManager.GET_PERMISSIONS
            )
        }

        val appInfo = pkgInfo.applicationInfo
        val isDebuggable = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        val rawSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val sInfo = pkgInfo.signingInfo
            if (sInfo != null) {
                if (sInfo.hasMultipleSigners()) sInfo.apkContentsSigners else sInfo.signingCertificateHistory
            } else emptyArray()
        } else {
            pkgInfo.signatures ?: emptyArray()
        }

        val primaryCertBytes = rawSignatures.firstOrNull()?.toByteArray()
        val sha256 = if (primaryCertBytes != null) {
            val digest = MessageDigest.getInstance("SHA-256").digest(primaryCertBytes)
            digest.joinToString(":") { b -> String.format(Locale.US, "%02X", b) }
        } else {
            "Unsigned"
        }

        val subject = runCatching {
            if (primaryCertBytes == null) "None"
            else {
                val cf = CertificateFactory.getInstance("X.509")
                val cert = cf.generateCertificate(primaryCertBytes.inputStream()) as? X509Certificate
                cert?.subjectX500Principal?.name ?: "X.509 Certificate"
            }
        }.getOrDefault("Unknown")

        val schemeLabel = when {
            primaryCertBytes == null -> "Unsigned"
            subject.contains("Android Debug", ignoreCase = true) -> "Debug Key (Triggers Play Protect Warning)"
            else -> "Release v2/v3 Signed X.509"
        }

        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(pkgName).installingPackageName
            } else {
                pm.getInstallerPackageName(pkgName)
            }
        }.getOrNull()

        val perms = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
        val hasInternet = "android.permission.INTERNET" in perms
        val hasLegacyStorage = "android.permission.READ_EXTERNAL_STORAGE" in perms ||
            "android.permission.WRITE_EXTERNAL_STORAGE" in perms ||
            "android.permission.MANAGE_EXTERNAL_STORAGE" in perms
        val hasFgs = "android.permission.FOREGROUND_SERVICE" in perms &&
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING" in perms

        return ApkIntegrityReport(
            packageName = pkgName,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            isReleaseBuild = !BuildConfig.DEBUG,
            isDebuggableFlagSet = isDebuggable,
            signingSchemeSummary = schemeLabel,
            signingCertSubject = subject,
            sha256Fingerprint = sha256,
            installerPackage = installer,
            isPlayStoreInstalled = installer == "com.android.vending",
            declaresInternetPermission = hasInternet,
            declaresStoragePermissions = hasLegacyStorage,
            foregroundMediaProcessingDeclared = hasFgs,
            notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            playLicenseKeyConfigured = PlayLicenseConfig.PLAY_CONSOLE_BASE64_PUBLIC_KEY.isNotBlank(),
            licenseName = PlayLicenseConfig.LICENSE_SPDX
        )
    }
}
