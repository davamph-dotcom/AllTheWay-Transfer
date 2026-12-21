package com.davide.allthewaytransfer.transfer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * Esito delle sessioni PackageInstaller per i gruppi split installati senza
 * Shizuku: gestisce la conferma utente (STATUS_PENDING_USER_ACTION) e
 * riporta successo/fallimento nella checklist di LocalTransfer.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val packageName = intent.getStringExtra("package").orEmpty()
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(
                        Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) runCatching { context.startActivity(confirm) }
            }
            PackageInstaller.STATUS_SUCCESS ->
                LocalTransfer.onPackageInstallerResult(context, packageName, true, "")
            else -> {
                val message = intent.getStringExtra(
                    PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                LocalTransfer.onPackageInstallerResult(
                    context, packageName, false,
                    message.ifBlank { "codice di stato $status" })
            }
        }
    }
}
