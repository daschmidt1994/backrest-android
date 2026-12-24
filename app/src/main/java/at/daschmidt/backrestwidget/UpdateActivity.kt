package at.daschmidt.backrestwidget

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

/** Shows whether a newer release exists on GitHub and installs it after download and verification. */
class UpdateActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var status: TextView
    private lateinit var notes: TextView
    private lateinit var progress: ProgressBar
    private lateinit var action: Button
    private var release: AppRelease? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)
        settings = Settings(this)
        applySystemBarInsets(findViewById(R.id.root))
        status = findViewById(R.id.update_status)
        notes = findViewById(R.id.update_notes)
        progress = findViewById(R.id.update_progress)
        action = findViewById(R.id.update_action)

        findViewById<View>(R.id.action_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.update_installed).text =
            getString(R.string.update_installed, Updater.installedVersion(this))
        action.setOnClickListener { onAction() }
        if (intent?.action == Updater.ACTION_INSTALL_STATUS) handleInstallStatus(intent)
        // Always ask GitHub: a stored result may predate the newest release.
        check()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Updater.ACTION_INSTALL_STATUS) handleInstallStatus(intent)
    }

    private fun check() {
        setBusy(true, getString(R.string.update_checking))
        progress.isIndeterminate = true
        val context = applicationContext
        Thread {
            val result = runCatching { Updater.check(context, Settings(context)) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                setBusy(false, null)
                result.onSuccess { show(it) }.onFailure {
                    // Offline: fall back to what the last check found.
                    val stored = settings.availableUpdate
                    if (stored != null) show(stored)
                    status.text = getString(R.string.update_check_failed, it.message ?: it.javaClass.simpleName)
                }
            }
        }.start()
    }

    private fun show(latest: AppRelease?) {
        val newer = latest?.takeIf { Updater.isNewerThanInstalled(this, it) }
        release = newer
        if (newer == null) {
            status.text = getString(R.string.update_none)
            notes.visibility = View.GONE
            action.visibility = View.GONE
            return
        }
        status.text = getString(R.string.update_available, newer.version)
        notes.text = UpdateRules.plainNotes(newer.notes)
        notes.visibility = if (notes.text.isEmpty()) View.GONE else View.VISIBLE
        action.visibility = View.VISIBLE
        action.text = getString(R.string.update_install)
    }

    private fun onAction() {
        val target = release ?: return
        if (busy) return
        if (!packageManager.canRequestPackageInstalls()) {
            status.text = getString(R.string.update_allow_sources)
            try {
                startActivity(
                    Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                )
            } catch (e: ActivityNotFoundException) {
                status.text = getString(R.string.update_failed, e.message ?: "")
            }
            return
        }
        setBusy(true, getString(R.string.update_downloading))
        progress.isIndeterminate = false
        progress.progress = 0
        val context = applicationContext
        Thread {
            val result = runCatching<File> {
                Updater.download(context, target) { done, total ->
                    if (total > 0) runOnUiThread { progress.progress = (done * 1000 / total).toInt() }
                }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { file ->
                    status.text = getString(R.string.update_installing)
                    try {
                        Updater.install(this, file)
                    } catch (e: Exception) {
                        setBusy(false, getString(R.string.update_failed, e.message ?: e.javaClass.simpleName))
                    }
                }.onFailure {
                    setBusy(false, getString(R.string.update_failed, it.message ?: it.javaClass.simpleName))
                }
            }
        }.start()
    }

    private fun handleInstallStatus(intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> setBusy(false, getString(R.string.update_done))
            PackageInstaller.STATUS_FAILURE_ABORTED -> setBusy(false, getString(R.string.update_aborted))
            else -> setBusy(
                false,
                getString(R.string.update_failed, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Installation abgelehnt"),
            )
        }
    }

    private fun setBusy(value: Boolean, message: String?) {
        busy = value
        progress.visibility = if (value) View.VISIBLE else View.INVISIBLE
        action.isEnabled = !value
        message?.let { status.text = it }
    }
}
