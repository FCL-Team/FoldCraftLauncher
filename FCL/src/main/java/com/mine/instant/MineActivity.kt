package com.mine.instant

import android.app.Dialog
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.tungsten.fcl.setting.Accounts
import com.tungsten.fcl.setting.Controllers
import com.tungsten.fcl.setting.Profile
import com.tungsten.fcl.setting.Profiles
import com.tungsten.fcl.ui.TaskDialog
import com.tungsten.fcl.ui.account.CreateAccountDialog
import com.tungsten.fcl.ui.version.Versions
import com.tungsten.fcl.util.TaskCancellationAction
import com.tungsten.fclcore.auth.microsoft.MicrosoftAccount
import com.tungsten.fclcore.auth.offline.OfflineAccount
import com.tungsten.fclcore.task.TaskExecutor
import com.tungsten.fclcore.task.TaskListener
import com.tungsten.fcllibrary.component.FCLActivity
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * "Mine": the only screen of the app. No launcher menu and no Play button.
 *
 * 1. waits until profiles and controllers are loaded;
 * 2. makes sure there is an account (licensed or offline; offline asks again on every start);
 * 3. finds the newest Minecraft release, installs it when it is missing;
 * 4. launches it.
 *
 * SplashActivity (EULA, permissions, runtime install) still runs before this screen.
 */
class MineActivity : FCLActivity() {

    private lateinit var status: TextView
    private var gameStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildContent())
        run()
    }

    override fun onRestart() {
        super.onRestart()
        // We come back here only after the game was closed: close the app too.
        if (gameStarted) finish()
    }

    private fun buildContent(): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0F1115"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        column.addView(TextView(this).apply {
            text = "Mine"
            textSize = 40f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.parseColor("#B8BCC6"))
            gravity = Gravity.CENTER
            setPadding(48, 24, 48, 24)
        }
        column.addView(status)
        column.addView(ProgressBar(this).apply { isIndeterminate = true })
        return column
    }

    private fun setStatus(text: String) {
        status.text = text
    }

    // ---------------------------------------------------------------- flow

    private fun run() {
        lifecycleScope.launch {
            try {
                setStatus("Загрузка…")
                awaitReady()
                ensureAccount()
                val version = ensureVersion()
                if (version == null) {
                    showFatal(null)
                    return@launch
                }
                val profile = Profiles.getSelectedProfile()
                if (profile.selectedVersion != version) profile.selectedVersion = version
                setStatus("Запуск Minecraft $version…")
                gameStarted = true
                Versions.launch(this@MineActivity, profile, version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showFatal(e.message)
            }
        }
    }

    private suspend fun awaitReady() {
        var waited = 0
        while (waited < 60_000) {
            val profile = Profiles.getSelectedProfile()
            if (profile != null && profile.repository.isLoaded && Controllers.isInitialized()) return
            delay(250)
            waited += 250
        }
    }

    private suspend fun ensureAccount() {
        val microsoft = Accounts.getAccounts().firstOrNull { it is MicrosoftAccount }
        if (microsoft != null) {
            Accounts.setSelectedAccount(microsoft)
            return
        }
        while (true) {
            setStatus("Вход в аккаунт")
            if (askLicensedOrOffline()) {
                showDialogAndWait(CreateAccountDialog(this, Accounts.FACTORY_MICROSOFT))
                val created = Accounts.getAccounts().firstOrNull { it is MicrosoftAccount }
                if (created != null) {
                    Accounts.setSelectedAccount(created)
                    return
                }
            } else {
                var offline = Accounts.getAccounts().firstOrNull { it is OfflineAccount }
                if (offline == null) {
                    showDialogAndWait(CreateAccountDialog(this, Accounts.FACTORY_OFFLINE))
                    offline = Accounts.getAccounts().firstOrNull { it is OfflineAccount }
                }
                if (offline != null) {
                    Accounts.setSelectedAccount(offline)
                    return
                }
            }
        }
    }

    /** true = licensed account, false = offline. */
    private suspend fun askLicensedOrOffline(): Boolean =
        suspendCancellableCoroutine { cont ->
            val builder = FCLAlertDialog.Builder(this)
            builder.setAlertLevel(FCLAlertDialog.AlertLevel.INFO)
            builder.setCancelable(false)
            builder.setTitle("Mine")
            builder.setMessage(
                "Войдите с лицензионным аккаунтом Microsoft.\n\n" +
                    "Офлайн-аккаунт тоже можно, но это окно будет появляться при каждом " +
                    "запуске, пока вы не войдёте с лицензионным аккаунтом."
            )
            builder.setPositiveButton("Лицензионный аккаунт") {
                if (cont.isActive) cont.resume(true)
            }
            builder.setNegativeButton("Офлайн") {
                if (cont.isActive) cont.resume(false)
            }
            builder.create().show()
        }

    private suspend fun showDialogAndWait(dialog: Dialog) =
        suspendCancellableCoroutine<Unit> { cont ->
            dialog.setOnDismissListener { if (cont.isActive) cont.resume(Unit) }
            cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
            dialog.show()
        }

    /** Returns the id of the version to launch, or null if nothing can be launched. */
    private suspend fun ensureVersion(): String? {
        val profile = Profiles.getSelectedProfile()
        val repository = profile.repository
        setStatus("Проверка обновлений…")

        val latest: String? = withContext(Dispatchers.IO) {
            runCatching {
                MineVersionResolver.latestRelease(File(filesDir, "mine_version_manifest.json"))
            }.getOrNull()
        }

        if (latest != null) {
            if (repository.hasVersion(latest)) return latest
            setStatus("Установка Minecraft $latest…")
            if (install(profile, latest)) {
                withContext(Dispatchers.IO) { repository.refreshVersions() }
                if (repository.hasVersion(latest)) return latest
            }
        }

        // Offline or install failed: use what is already installed
        val selected = profile.selectedVersion
        if (selected != null && repository.hasVersion(selected)) return selected
        return repository.versions.firstOrNull()?.id
    }

    private suspend fun install(profile: Profile, id: String): Boolean =
        suspendCancellableCoroutine { cont ->
            val task = profile.getDependency().gameBuilder().name(id).gameVersion(id).buildAsync()
            val dialog = TaskDialog(this, TaskCancellationAction(Runnable { }))
            dialog.setTitle("Minecraft $id")
            val executor: TaskExecutor = task.executor(object : TaskListener() {
                override fun onStop(success: Boolean, executor: TaskExecutor) {
                    if (cont.isActive) cont.resume(success)
                }
            })
            dialog.setExecutor(executor)
            dialog.show()
            executor.start()
        }

    private fun showFatal(details: String?) {
        setStatus("")
        val builder = FCLAlertDialog.Builder(this)
        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
        builder.setCancelable(false)
        builder.setTitle("Mine")
        builder.setMessage(
            "Не удалось получить Minecraft. Проверьте интернет." +
                (if (details.isNullOrEmpty()) "" else "\n\n$details")
        )
        builder.setPositiveButton("Повторить") { run() }
        builder.setNegativeButton("Выйти") { finish() }
        builder.create().show()
    }
}
