package com.yonukitube.goopleplay

import android.util.Base64

import rikka.shizuku.Shizuku
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.yonukitube.goopleplay.installer.IInstallerService
import com.yonukitube.goopleplay.installer.InstallerUserService

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.io.FileOutputStream

class MainActivity : Activity() {

    private val catalogUrl =
        "https://raw.githubusercontent.com/yonukitube/GooplePlay-Repository/main/catalog/apps.json"

    private val preferences by lazy {
        getSharedPreferences("goople_catalog", MODE_PRIVATE)
    }

    private lateinit var root: LinearLayout
    private lateinit var appList: LinearLayout
    private lateinit var status: TextView
    private lateinit var refreshButton: TextView
    private lateinit var addButton: TextView
    private lateinit var connectButton: TextView
    private lateinit var setupGitHubAppButton: TextView
    private lateinit var shizukuButton: TextView
    private lateinit var shizukuStatus: TextView
    private val shizukuRequestCode = 7312

    private var installerService: IInstallerService? = null
    private var installerServiceBound = false
    private val verifiedInstallStates = mutableMapOf<String, String>()

    private val installerServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(this, InstallerUserService::class.java)
        )
            .daemon(false)
            .processNameSuffix("installer")
            .tag("goopleplay-installer")
            .version(2)
    }

    private val installerConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            installerService = IInstallerService.Stub.asInterface(binder)
            runOnUiThread {
                Toast.makeText(
                    this@MainActivity,
                    if (installerService != null)
                        "Installer service connected"
                    else
                        "Installer service unavailable",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            installerService = null
            installerServiceBound = false
        }
    }


    private val githubAuth by lazy { GitHubAuth() }
    private val githubApi by lazy { GitHubApi() }
    private val tokenStore by lazy { GitHubTokenStore(this) }

    private val currentApps = mutableListOf<StoreApp>()

    data class StoreApp(
        val name: String,
        val downloadUrl: String,
        val version: String,
        val icon: String = "",
        val packageName: String = ""
    )

    data class PendingAppSubmission(
        val name: String,
        val downloadUrl: String,
        val version: String,
        val icon: android.graphics.drawable.Drawable,
        val packageName: String
    )

    private var pendingAppSubmission: PendingAppSubmission? = null

    private enum class LinkStatus {
        VALID, MISSING, UNKNOWN
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        updateGitHubButton()
        refreshGitHubSessionIfNeeded()
        loadCachedCatalog()
        refreshCatalog()

        Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == shizukuRequestCode) {
                updateShizukuStatus()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    bindInstallerService()
                }

                Toast.makeText(
                    this,
                    if (grantResult == PackageManager.PERMISSION_GRANTED)
                        "Shizuku permission granted"
                    else
                        "Shizuku permission denied",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::shizukuStatus.isInitialized) updateShizukuStatus()

        try {
            if (Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            ) {
                bindInstallerService()
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        if (installerServiceBound) {
            try {
                Shizuku.unbindUserService(
                    installerServiceArgs,
                    installerConnection,
                    true
                )
            } catch (_: Exception) {
            }
            installerServiceBound = false
            installerService = null
        }
        super.onDestroy()
    }

    private fun buildInterface() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 28, 20, 16)
            setBackgroundColor(Color.rgb(248, 249, 250))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "Goople Play"
            textSize = 28f
            setTextColor(Color.rgb(32, 33, 36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }

        addButton = TextView(this).apply {
            text = "+ Add App"
            textSize = 15f
            setTextColor(Color.rgb(26, 115, 232))
            setPadding(12, 12, 12, 12)
            setOnClickListener { showAddAppDialog() }
        }

        connectButton = TextView(this).apply {
            text = "Connect GitHub"
            textSize = 13f
            setTextColor(Color.rgb(26, 115, 232))
            setPadding(8, 12, 8, 12)
            setOnClickListener { connectGitHub() }
        }

        refreshButton = TextView(this).apply {
            text = "↻ Refresh"
            textSize = 15f
            setTextColor(Color.rgb(26, 115, 232))
            setPadding(12, 12, 4, 12)
            setOnClickListener { refreshCatalog() }
        }

        header.addView(title)
        header.addView(addButton)
        header.addView(connectButton)
        header.addView(refreshButton)
        root.addView(header)

        setupGitHubAppButton = TextView(this).apply {
            text = "⚙ Set up GitHub App"
            textSize = 14f
            setTextColor(Color.rgb(26, 115, 232))
            setPadding(12, 12, 12, 12)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Set up GooplePlay")
                    .setMessage(
                        "GitHub will open. Choose your account and " +
                        "grant GooplePlay access to GooplePlay-Repository only. " +
                        "Then return to this app."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue") { _, _ ->
                        val page = Uri.parse(
                            "https://github.com/apps/goopleplay/installations/new"
                        )
                        startActivity(
                            Intent(Intent.ACTION_VIEW, page)
                        )
                    }
                    .show()
            }
        }
        root.addView(
            setupGitHubAppButton,
            LinearLayout.LayoutParams(-1, -2)
        )

        shizukuButton = TextView(this).apply {
            text = "Connect Shizuku"
            textSize = 15f
            setTextColor(Color.rgb(26, 115, 232))
            setPadding(12, 12, 12, 12)
            setOnClickListener { connectShizuku() }
        }
        root.addView(shizukuButton)

        shizukuStatus = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(12, 0, 12, 12)
        }
        root.addView(shizukuStatus)
        updateShizukuStatus()

        status = TextView(this).apply {
            text = "Connecting to catalog..."
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(0, 8, 0, 16)
        }
        root.addView(status)

        val searchInput = android.widget.EditText(this).apply {
            hint = "Search apps..."
            textSize = 15f
            isSingleLine = true
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(220, 224, 230))
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderApps(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        val searchParams = LinearLayout.LayoutParams(-1, -2)
        searchParams.setMargins(0, dp(8), 0, dp(12))
        root.addView(searchInput, searchParams)


        val scroll = ScrollView(this)
        appList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        scroll.addView(appList)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }




    private fun connectShizuku() {
        if (!Shizuku.pingBinder()) {
            updateShizukuStatus()
            Toast.makeText(this, "Start Shizuku first", Toast.LENGTH_LONG).show()
            return
        }

        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            updateShizukuStatus()
            bindInstallerService()
        } else {
            Shizuku.requestPermission(shizukuRequestCode)
        }
    }

    private fun bindInstallerService() {
        if (!Shizuku.pingBinder()) return

        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            return
        }

        if (installerServiceBound || installerService != null) return

        try {
            Shizuku.bindUserService(installerServiceArgs, installerConnection)
            installerServiceBound = true
            Toast.makeText(
                this,
                "Connecting installer service...",
                Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            installerServiceBound = false
            Toast.makeText(
                this,
                "Service connection failed: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun updateShizukuStatus() {
        val running = try {
            Shizuku.pingBinder()
        } catch (_: Exception) {
            false
        }

        val granted = running && try {
            Shizuku.checkSelfPermission() ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

        shizukuStatus.text = when {
            !running -> "Shizuku: Not running"
            granted -> "Shizuku: Connected • Permission granted"
            else -> "Shizuku: Connected • Permission required"
        }

        shizukuButton.text = when {
            !running -> "Connect Shizuku"
            granted -> "Shizuku Connected"
            else -> "Grant Shizuku Permission"
        }
    }

    private fun refreshGitHubSessionIfNeeded() {
        val tokens = tokenStore.load() ?: return
        val accessToken = tokens.optString("access_token")
        val refreshToken = tokens.optString("refresh_token")

        if (accessToken.isEmpty() || refreshToken.isEmpty()) return

        val savedAt = tokens.optLong("saved_at", 0L)
        val expiresIn = tokens.optLong("expires_in", 0L)

        val needsRefresh =
            savedAt <= 0L ||
            (expiresIn > 0L &&
                System.currentTimeMillis() >=
                savedAt + (expiresIn - 300L).coerceAtLeast(0L) * 1000L)

        if (!needsRefresh) return

        githubAuth.refresh(
            refreshToken,
            onSuccess = { refreshedTokens ->
                refreshedTokens.put("saved_at", System.currentTimeMillis())
                tokenStore.save(refreshedTokens)
                updateGitHubButton()
                Toast.makeText(
                    this,
                    "GitHub session renewed.",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onError = { message ->
                Toast.makeText(
                    this,
                    "GitHub session renewal failed: $message",
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    private fun updateGitHubButton() {
        val connected = !tokenStore.load()
            ?.optString("access_token").isNullOrEmpty()

        connectButton.text =
            if (connected) "GitHub ✓" else "Connect GitHub"
    }

    private fun connectGitHub() {
        val storedToken = tokenStore.load()?.optString("access_token").orEmpty()

        if (storedToken.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("GitHub connected")
                .setMessage("Your GitHub account is connected.")
                .setNegativeButton("Disconnect") { _, _ ->
                    tokenStore.clear()
                    updateGitHubButton()
                    Toast.makeText(
                        this,
                        "GitHub disconnected.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .setNeutralButton("Close", null)
                .show()
            return
        }

        connectButton.isEnabled = false
        connectButton.text = "Connecting..."

        githubAuth.start(
            onVerification = { verification ->
                AlertDialog.Builder(this)
                    .setTitle("Connect GitHub")
                    .setMessage(
                        "Open the official GitHub verification page:\n\n" +
                        verification.verificationUrl +
                        "\n\nEnter this code:\n" +
                        verification.userCode +
                        "\n\nThe code expires in " +
                        verification.expiresIn + " seconds."
                    )
                    .setPositiveButton("Open GitHub") { _, _ ->
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(verification.verificationUrl)
                            )
                        )
                    }
                    .setNeutralButton("Copy code + Open GitHub") { _, _ ->
                        val clipboard =
                            getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(
                                "GitHub verification code",
                                verification.userCode
                            )
                        )

                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(verification.verificationUrl)
                            )
                        )

                        Toast.makeText(
                            this,
                            "Code copied. Paste it on GitHub.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    .setNegativeButton("Close", null)
                    .show()
            },
            onSuccess = { tokens ->
                tokens.put("saved_at", System.currentTimeMillis())
                tokenStore.save(tokens)
                connectButton.isEnabled = true
                updateGitHubButton()

                Toast.makeText(
                    this,
                    "GitHub connected successfully.",
                    Toast.LENGTH_LONG
                ).show()

                verifyGitHubAccount(tokens.optString("access_token"))
            },
            onError = { message ->
                connectButton.isEnabled = true
                updateGitHubButton()

                AlertDialog.Builder(this)
                    .setTitle("GitHub connection failed")
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun verifyGitHubAccount(token: String) {
        status.text = "Checking GitHub account..."

        Thread {
            try {
                val user = githubApi.getAuthenticatedUser(token)
                val username = user.optString("login", "Unknown")
                val profile = user.optString("html_url", "")

                runOnUiThread {
                    status.text = "GitHub account verified: @$username"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub account verified")
                        .setMessage(
                            "Signed in as: @$username\n\n" +
                            "Account ID: ${user.optLong("id")}\n" +
                            profile
                        )
                        .setPositiveButton("OK", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "GitHub account verification failed"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub API error")
                        .setMessage(e.message ?: "Connection error.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }

    private fun showAddAppDialog() {
        if (tokenStore.load()?.optString("access_token").isNullOrEmpty()) {
            Toast.makeText(
                this,
                "Connect your GitHub account before adding an app.",
                Toast.LENGTH_LONG
            ).show()
            connectGitHub()
            return
        }

        val urlInput = EditText(this).apply {
            hint = "https://github.com/.../app.apk"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(urlInput, LinearLayout.LayoutParams(-1, -2))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Add application")
            .setMessage("Enter the direct GitHub APK download URL:")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val value = urlInput.text.toString().trim()

                    val valid = try {
                        val parsed = URL(value)
                        parsed.protocol == "https" &&
                            isGitHubUrl(value) &&
                            parsed.path.lowercase().endsWith(".apk")
                    } catch (_: Exception) {
                        false
                    }

                    if (!valid) {
                        urlInput.error =
                            "Enter a direct GitHub APK download URL"
                        return@setOnClickListener
                    }

                    dialog.dismiss()

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("External APK warning")
                        .setMessage(
                            "This APK comes from an external GitHub source. " +
                            "GooplePlay checks the APK format and metadata, " +
                            "but does not independently verify that the app is safe.\n\n" +
                            "This download is outside F-Droid and has not passed F-Droid's checks. " +
                            "Continue only if you trust the developer and the source. " +
                            "The APK will be downloaded for review; it will not be installed here."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Download for review") { _, _ ->
                            downloadAndInspectApk(value)
                        }
                        .show()
                }
        }

        dialog.show()
    }

    private fun downloadAndInspectApk(downloadUrl: String) {
        status.text = "Downloading APK for inspection..."

        Thread {
            val apkFile = File(
                cacheDir,
                "goople_preview_${System.currentTimeMillis()}.apk"
            )

            try {
                val connection =
                    (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 20000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "GooplePlay-Android")
                        setRequestProperty("Accept-Encoding", "identity")
                    }

                try {
                    val code = connection.responseCode

                    if (code !in 200..299) {
                        throw Exception("Download failed: HTTP $code")
                    }

                    if (
                        !connection.url.protocol.equals("https", ignoreCase = true) ||
                        !isGitHubUrl(connection.url.toString())
                    ) {
                        throw Exception("Download redirected outside trusted HTTPS GitHub hosting")
                    }

                    val maxBytes = 200L * 1024L * 1024L
                    val expected = connection.contentLengthLong

                    if (expected > maxBytes) {
                        throw Exception("APK is larger than 200 MB")
                    }

                    var downloaded = 0L
                    var lastPercent = -1

                    connection.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(16 * 1024)

                            while (true) {
                                val count = input.read(buffer)
                                if (count == -1) break

                                downloaded += count

                                if (downloaded > maxBytes) {
                                    throw Exception("APK is larger than 200 MB")
                                }

                                output.write(buffer, 0, count)

                                if (expected > 0) {
                                    val percent =
                                        (downloaded * 100 / expected).toInt()

                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        runOnUiThread {
                                            status.text =
                                                "Downloading APK... $percent%"
                                        }
                                    }
                                } else {
                                    runOnUiThread {
                                        status.text =
                                            "Downloaded ${downloaded / 1024} KB..."
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!apkFile.isFile || apkFile.length() == 0L) {
                    throw Exception("Downloaded file is empty")
                }

                runOnUiThread {
                    status.text = "Reading APK information..."
                }

                val packageInfo = packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_META_DATA
                ) ?: throw Exception("This file is not a readable Android APK")

                val packageName = packageInfo.packageName

                val appInfo = packageInfo.applicationInfo
                    ?: throw Exception("APK application information is missing")

                appInfo.sourceDir = apkFile.absolutePath
                appInfo.publicSourceDir = apkFile.absolutePath

                val appName = packageManager
                    .getApplicationLabel(appInfo)
                    .toString()
                    .ifBlank { packageInfo.packageName }

                val appVersion = packageInfo.versionName
                    ?: packageInfo.longVersionCode.toString()

                val appIcon = appInfo.loadIcon(packageManager)

                apkFile.delete()

                runOnUiThread {
                    status.text = "APK metadata extracted successfully"
                    showExtractedPreview(appName, appVersion, packageName, appIcon, downloadUrl)
                }

            } catch (e: Exception) {
                apkFile.delete()

                runOnUiThread {
                    status.text = "APK inspection failed"
                    AlertDialog.Builder(this)
                        .setTitle("Cannot inspect APK")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }

    private fun showExtractedPreview(
        appName: String,
        appVersion: String,
        packageName: String,
        appIcon: android.graphics.drawable.Drawable,
        downloadUrl: String
    ) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 20, 24, 12)
        }

        val iconView = ImageView(this).apply {
            setImageDrawable(appIcon)
            layoutParams = LinearLayout.LayoutParams(112, 112)
        }

        val nameLabel = TextView(this).apply {
            text = "Application name"
            textSize = 14f
            setTextColor(Color.GRAY)
            setPadding(0, 16, 0, 4)
        }

        val nameInput = EditText(this).apply {
            setText(appName)
            textSize = 17f
            setSingleLine(true)
            hint = "Enter application name"
            selectAll()
        }

        val versionView = TextView(this).apply {
            text = "Version: $appVersion"
            textSize = 16f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 0)
        }

        val iconNote = TextView(this).apply {
            text = "App icon is fixed and extracted from the APK."
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 0)
        }

        content.addView(iconView)
        content.addView(nameLabel)
        content.addView(nameInput)
        content.addView(versionView)
        content.addView(iconNote)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Application detected")
            .setView(content)
            .setMessage("You can change the store name. The original APK remains unchanged.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val editedName = nameInput.text.toString().trim()

                if (editedName.isBlank()) {
                    nameInput.error = "Application name cannot be empty"
                    return@setOnClickListener
                }

                pendingAppSubmission = PendingAppSubmission(
                    name = editedName,
                    downloadUrl = downloadUrl,
                    version = appVersion,
                    icon = appIcon,
                    packageName = packageName
                )

                dialog.dismiss()

                startForkForPendingSubmission()
            }
        }

        dialog.show()
    }

    private fun startForkForPendingSubmission() {
        val submission = pendingAppSubmission ?: return
        val token = tokenStore.load()?.optString("access_token").orEmpty()

        if (token.isBlank()) {
            Toast.makeText(this, "Connect GitHub first.", Toast.LENGTH_LONG).show()
            return
        }

        addButton.isEnabled = false
        status.text = "Preparing your GitHub repository..."

        Thread {
            try {
                val user = githubApi.getAuthenticatedUser(token)
                val username = user.optString("login")

                if (username.isBlank()) {
                    throw Exception("Could not identify your GitHub account.")
                }

                val fork = githubApi.getOrCreateFork(
                    "yonukitube",
                    "GooplePlay-Repository",
                    token
                )

                val forkOwner = fork.optJSONObject("owner")
                    ?.optString("login")
                    .orEmpty()
                    .ifBlank { username }

                val readyFork = githubApi.waitForForkReady(
                    forkOwner,
                    "GooplePlay-Repository",
                    token,
                    "yonukitube/GooplePlay-Repository"
                )

                val forkUrl = readyFork.optString(
                    "html_url",
                    "https://github.com/$forkOwner/GooplePlay-Repository"
                )

                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Fork ready: @$forkOwner"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub Fork ready")
                        .setMessage(
                            "Account: @$username\n\n" +
                            "Repository: $forkUrl\n\n" +
                            "Application: ${submission.name}\n" +
                            "Version: ${submission.version}\n\n" +
                            "The application has not been uploaded yet."
                        )
                        .setPositiveButton("Review & create Pull Request") { _, _ ->
                            createPullRequestForPendingSubmission(
                                forkOwner, token, submission
                            )
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Fork creation failed"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub Fork error")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }



    private fun createPullRequestForPendingSubmission(
        forkOwner: String,
        token: String,
        submission: PendingAppSubmission
    ) {
        addButton.isEnabled = false
        status.text = "Preparing application submission..."

        Thread {
            var failedStage = "Starting submission"
            try {
                val repo = "GooplePlay-Repository"
                failedStage = "Reading original repository settings"
                val sourceDefaultBranch = githubApi
                    .getRepository("yonukitube", repo, token)
                    .optString("default_branch")
                    .ifBlank { "main" }
                failedStage = "Checking your Fork"
                githubApi.getRepository(forkOwner, repo, token)

                val branch = "goopleplay-add-" +
                    System.currentTimeMillis().toString()

                failedStage = "Reading latest original repository commit"
                val sourceBranchInfo = githubApi.getBranch(
                    "yonukitube", repo, sourceDefaultBranch, token
                )
                val sourceCommitSha = sourceBranchInfo
                    .getJSONObject("object")
                    .getString("sha")

                failedStage = "Creating branch from original repository"
                githubApi.createBranchAtSha(
                    forkOwner, repo, branch, sourceCommitSha, token
                )

                failedStage = "Downloading original catalog"
                val catalogFile = githubApi.getFile(
                    "yonukitube",
                    repo,
                    "catalog/apps.json",
                    sourceDefaultBranch,
                    token
                )

                val encoded = catalogFile.optString("content")
                    .replace("\\n", "")

                if (encoded.isBlank()) {
                    throw Exception("Original catalog is empty. Upload cancelled.")
                }

                val oldBytes = Base64.decode(
                    encoded,
                    Base64.DEFAULT
                )
                val catalog = JSONObject(
                    String(oldBytes, Charsets.UTF_8)
                )

                val apps = catalog.optJSONArray("apps")
                    ?: throw Exception(
                        "Original catalog does not contain a valid apps array."
                    )

                val catalogSha = catalogFile.optString("sha")
                if (catalogSha.isBlank()) {
                    throw Exception("Could not verify original catalog SHA.")
                }

                for (i in 0 until apps.length()) {
                    val existing = apps.optJSONObject(i) ?: continue
                    if (existing.optString("download_url") ==
                        submission.downloadUrl
                    ) {
                        throw Exception(
                            "This application already exists in the original catalog."
                        )
                    }
                }

                val iconName = submission.name.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-")
                    .trim('-')
                    .ifBlank { "application" }

                val iconPath =
                    "icons/$iconName-${branch.substringAfterLast('-')}.png"

                val item = JSONObject().apply {
                    put("name", submission.name)
                    put("download_url", submission.downloadUrl)
                    put("version", submission.version)
                    put("package_name", submission.packageName)
                    put("icon", iconPath)
                }

                apps.put(item)

                val updatedCatalog = Base64.encodeToString(
                    catalog.toString(2).toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP
                )

                failedStage = "Uploading catalog file"
                failedStage = "Uploading catalog file"
                githubApi.putFile(
                    forkOwner, repo, "catalog/apps.json",
                    "Add ${submission.name} ${submission.version}",
                    updatedCatalog,
                    catalogFile.optString("sha"),
                    branch, token
                )
                val drawable = submission.icon
                val width = drawable.intrinsicWidth.coerceIn(1, 512)
                val height = drawable.intrinsicHeight.coerceIn(1, 512)
                val bitmap = android.graphics.Bitmap.createBitmap(
                    width, height, android.graphics.Bitmap.Config.ARGB_8888
                )
                val canvas = android.graphics.Canvas(bitmap)
                drawable.setBounds(0, 0, width, height)
                drawable.draw(canvas)

                val output = java.io.ByteArrayOutputStream()
                if (!bitmap.compress(
                    android.graphics.Bitmap.CompressFormat.PNG, 100, output
                )) {
                    throw Exception("Could not encode application icon.")
                }
                bitmap.recycle()

                val iconBase64 = android.util.Base64.encodeToString(
                    output.toByteArray(), android.util.Base64.NO_WRAP
                )

                failedStage = "Uploading application icon"
                githubApi.putFile(
                    forkOwner, repo, iconPath,
                    "Add ${submission.name} application icon",
                    iconBase64, null, branch, token
                )

                failedStage = "Creating Pull Request in original repository"
                val pr = githubApi.createPullRequest(
                    "Add ${submission.name} ${submission.version}",
                    "Add ${submission.name} to the GooplePlay catalog.\n\n" +
                        "Version: ${submission.version}\n" +
                        "Download URL: ${submission.downloadUrl}\n" +
                        "Icon: $iconPath",
                    "$forkOwner:$branch",
                    sourceDefaultBranch,
                    token
                )

                val prUrl = pr.optString("html_url")

                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Pull Request created"
                    AlertDialog.Builder(this)
                        .setTitle("Pull Request created!")
                        .setMessage(
                            "Application: ${submission.name}\n" +
                            "Version: ${submission.version}\n\n" +
                            "Your submission is ready for review.\n\n$prUrl"
                        )
                        .setPositiveButton("Open Pull Request") { _, _ ->
                            if (prUrl.isNotBlank()) {
                                startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(prUrl))
                                )
                            }
                        }
                        .setNegativeButton("Close", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Pull Request preparation failed"
                    AlertDialog.Builder(this)
                        .setTitle("Submission error")
                        .setMessage("Failed stage: $failedStage\n\n${e.message ?: "Unknown error"}")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }

    private fun refreshCatalog() {
        status.text = "Connecting to GitHub..."
        refreshButton.isEnabled = false

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = (URL(catalogUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "GooplePlay-Android")
                }

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw Exception("HTTP ${connection.responseCode}")
                }

                val jsonText = connection.inputStream.bufferedReader().use {
                    it.readText()
                }

                val apps = parseCatalog(jsonText)

                preferences.edit()
                    .putString("catalog_json", jsonText)
                    .apply()

                runOnUiThread {
                    displayApps(apps)
                    status.text = "Catalog updated • ${apps.size} apps"
                    refreshButton.isEnabled = true
                }

            } catch (_: Exception) {
                runOnUiThread {
                    status.text = "Connection error • Showing saved catalog"
                    refreshButton.isEnabled = true
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun loadCachedCatalog() {
        val cached = preferences.getString("catalog_json", null) ?: return

        try {
            displayApps(parseCatalog(cached))
            status.text = "Showing saved catalog • ${currentApps.size} apps"
        } catch (_: Exception) {
            status.text = "Saved catalog is invalid"
        }
    }

    private fun isGitHubUrl(value: String): Boolean {
        return try {
            val host = URL(value).host.lowercase()
            host == "github.com" ||
                host == "raw.githubusercontent.com" ||
                host == "objects.githubusercontent.com" ||
                host == "githubusercontent.com" ||
                host.endsWith(".githubusercontent.com")
        } catch (_: Exception) {
            false
        }
    }

    private fun parseCatalog(jsonText: String): List<StoreApp> {
        val json = JSONObject(jsonText)
        val array = json.getJSONArray("apps")
        val result = mutableListOf<StoreApp>()

        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)

            val name = item.optString("name")
            val downloadUrl = item.optString("download_url")
            val version = item.optString("version")
        val packageName = item.optString("package_name")
            val icon = item.optString("icon")

            if (
                name.isNotBlank() &&
                version.isNotBlank() &&
                downloadUrl.startsWith("https://") &&
                isGitHubUrl(downloadUrl)
            ) {
                result.add(StoreApp(name, downloadUrl, version, icon, packageName))
            }
        }

        return result
    }

    private fun checkDownloadLink(downloadUrl: String): LinkStatus {
        // First attempt: HEAD request. It does not download the APK body.
        try {
            val head = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "GooplePlay-Android")
            }

            val code = head.responseCode
            head.disconnect()

            if (code == 404 || code == 410) {
                return LinkStatus.MISSING
            }

            if (code in 200..299) {
                return LinkStatus.VALID
            }
        } catch (_: Exception) {
            // Try the Range request below.
        }

        // Fallback: request only the first byte, without reading the response body.
        return try {
            val get = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "GooplePlay-Android")
                setRequestProperty("Range", "bytes=0-0")
                setRequestProperty("Accept-Encoding", "identity")
            }

            val code = get.responseCode
            get.disconnect()

            when {
                code == 404 || code == 410 -> LinkStatus.MISSING
                code in 200..299 -> LinkStatus.VALID
                else -> LinkStatus.UNKNOWN
            }
        } catch (_: Exception) {
            LinkStatus.UNKNOWN
        }
    }

    private fun onAppClicked(app: StoreApp) {
        status.text = "Checking ${app.name} download link..."

        Thread {
            val result = checkDownloadLink(app.downloadUrl)

            runOnUiThread {
                when (result) {
                    LinkStatus.VALID -> {
                        status.text = "Download link verified"
                        openDetailsAfterInstallCheck(app)
                    }

                    LinkStatus.MISSING -> {
                        removeAppFromList(app)
                        status.text = "${app.name} removed: download link no longer exists"
                    }

                    LinkStatus.UNKNOWN -> {
                        status.text = "Could not verify link • App was kept"
                        Toast.makeText(
                            this,
                            "Temporary connection or server error. App was not deleted.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }.start()
    }


    private fun openDetailsAfterInstallCheck(app: StoreApp) {
        val packageName = app.packageName.trim()

        // Legacy catalog entries need package identification first.
        if (packageName.isBlank() || installerService == null) {
            showAppDetails(app)
            return
        }

        status.text = "Checking whether ${app.name} is installed..."
        Thread {
            val result = try {
                installerService?.checkInstalled(packageName) ?: "NOT_INSTALLED"
            } catch (_: Exception) {
                "NOT_INSTALLED"
            }

            runOnUiThread {
                verifiedInstallStates[app.downloadUrl] = result
                showAppDetails(app)
            }
        }.start()
    }

    private fun showAppDetails(app: StoreApp) {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 20)
            setBackgroundColor(Color.rgb(248, 249, 250))
        }

        val back = TextView(this).apply {
            text = "‹ Back"
            textSize = 17f
            setTextColor(Color.rgb(26, 115, 232))
            setPadding(8, 12, 20, 12)
            setOnClickListener { setContentView(root) }
        }
        page.addView(back)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(16, 48, 16, 24)
        }

        val iconFrame = FrameLayout(this)
        val icon = ImageView(this).apply {
            setImageResource(android.R.drawable.sym_def_app_icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        iconFrame.addView(
            icon,
            FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER)
        )

        val progress = CircularDownloadProgressView(this).apply {
            visibility = android.view.View.GONE
        }
        iconFrame.addView(
            progress,
            FrameLayout.LayoutParams(dp(176), dp(176), Gravity.CENTER)
        )

        content.addView(iconFrame, LinearLayout.LayoutParams(dp(176), dp(176)))
        loadCatalogIcon(app, icon)

        val name = TextView(this).apply {
            text = app.name
            textSize = 23f
            setTextColor(Color.rgb(32, 33, 36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 8)
        }
        content.addView(name)

        val version = TextView(this).apply {
            text = "Version ${app.version}"
            textSize = 16f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        content.addView(version)

        val installStatus = TextView(this).apply {
            text = "Checking installation..."
            textSize = 14f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }
        content.addView(installStatus)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
        }

        lateinit var install: TextView
        install = TextView(this).apply {
            text = "Install"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(24, 14, 24, 14)
            setBackgroundColor(Color.rgb(26, 115, 232))
            isClickable = true
            isFocusable = true

            setOnClickListener {
                if (!Shizuku.pingBinder() ||
                    Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
                ) {
                    Toast.makeText(
                        this@MainActivity,
                        "Shizuku permission is required",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                if (installerService == null) {
                    bindInstallerService()
                    Toast.makeText(
                        this@MainActivity,
                        "Waiting for installer service. Try again when connected.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Install ${app.name}?")
                    .setMessage(
                        "GooplePlay will download this external APK and install it using Shizuku. " +
                        "GooplePlay does not independently verify the APK's safety or the developer's identity. " +
                        "This download is outside F-Droid and has not passed F-Droid's checks. " +
                        "Continue only if you trust the app and its source."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Download & Install") { _, _ ->
                        startAppInstallation(
                            app, progress, install, actions, installStatus
                        )
                    }
                    .show()
            }
        }

        content.addView(install, LinearLayout.LayoutParams(-1, -2))
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))
        page.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(page)

        refreshAppInstallState(app, install, actions, installStatus)
    }

    private fun refreshAppInstallState(
        app: StoreApp,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        val packageName = app.packageName.trim()

        if (packageName.isBlank()) {
            repairMissingPackageName(app, installButton, actions, status)
            return
        }

        checkPackageInstallState(app, packageName, installButton, actions, status)
    }

    private fun checkPackageInstallState(
        app: StoreApp,
        packageName: String,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        val cachedResult = verifiedInstallStates.remove(app.downloadUrl)
        if (cachedResult != null) {
            if (cachedResult.startsWith("INSTALLED:")) {
                installButton.visibility = android.view.View.GONE
                showInstalledActions(app, packageName, installButton, actions, status)
            } else {
                actions.removeAllViews()
                actions.visibility = android.view.View.GONE
                installButton.visibility = android.view.View.VISIBLE
                installButton.isEnabled = true
                status.text = "Not installed"
            }
            return
        }

        if (installerService == null) {
            if (Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            ) {
                bindInstallerService()
            }
            installButton.visibility = android.view.View.VISIBLE
            actions.visibility = android.view.View.GONE
            status.text = "Waiting for Shizuku..."
            return
        }

        status.text = "Checking installation..."

        Thread {
            val result = try {
                installerService?.checkInstalled(packageName) ?: "NOT_INSTALLED"
            } catch (_: Exception) {
                "NOT_INSTALLED"
            }

            runOnUiThread {
                if (result.startsWith("INSTALLED:")) {
                    installButton.visibility = android.view.View.GONE
                    showInstalledActions(app, packageName, installButton, actions, status)
                } else {
                    actions.removeAllViews()
                    actions.visibility = android.view.View.GONE
                    installButton.visibility = android.view.View.VISIBLE
                    installButton.isEnabled = true
                    status.text = "Not installed"
                }
            }
        }.start()
    }

    private fun repairMissingPackageName(
        app: StoreApp,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        installButton.isEnabled = false
        status.text = "Identifying application package..."

        Thread {
            var apkFile: File? = null

            try {
                val connection = (URL(app.downloadUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "GooplePlay-Android")
                    setRequestProperty("Accept-Encoding", "identity")
                }

                apkFile = File(cacheDir, "goople_repair_${System.currentTimeMillis()}.apk")

                try {
                    if (!app.downloadUrl.startsWith("https://") ||
                        !isGitHubUrl(app.downloadUrl)
                    ) {
                        throw Exception("APK URL is not trusted.")
                    }

                    val code = connection.responseCode
                    if (code !in 200..299) {
                        throw Exception("APK download failed: HTTP $code")
                    }

                    if (connection.url.protocol != "https" ||
                        !isGitHubUrl(connection.url.toString())
                    ) {
                        throw Exception("Download redirected outside trusted GitHub hosting.")
                    }

                    val maxBytes = 200L * 1024L * 1024L
                    if (connection.contentLengthLong > maxBytes) {
                        throw Exception("APK exceeds 200 MB.")
                    }

                    val totalBytes = connection.contentLengthLong


                    var downloaded = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                downloaded += count
                                if (downloaded > maxBytes) {
                                    throw Exception("APK exceeds 200 MB.")
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!apkFile.isFile || apkFile.length() <= 0L) {
                    throw Exception("Downloaded APK is empty.")
                }

                val info = packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_META_DATA
                ) ?: throw Exception("Downloaded file is not a valid APK.")

                val packageName = info.packageName.trim()
                if (packageName.isBlank()) {
                    throw Exception("Could not extract package name.")
                }

                val updatedApp = app.copy(packageName = packageName)

                val index = currentApps.indexOfFirst {
                    it.downloadUrl == app.downloadUrl
                }
                if (index >= 0) {
                    currentApps[index] = updatedApp
                    saveCachedCatalog()
                }

                val prResult = try {
                    submitPackageNameRepair(app, packageName)
                } catch (e: Exception) {
                    "PR_FAILED: ${e.message ?: "Unknown GitHub error"}"
                }

                runOnUiThread {
                    installButton.isEnabled = true

                    when {
                        prResult.startsWith("https://") -> {
                            Toast.makeText(
                                this@MainActivity,
                                "Package name saved to GitHub Pull Request",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        prResult == "NO_TOKEN" -> {
                            Toast.makeText(
                                this@MainActivity,
                                "Package identified and cached. Connect GitHub to submit the catalog update.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        prResult.startsWith("PR_FAILED:") -> {
                            Toast.makeText(
                                this@MainActivity,
                                "Package identified and cached, but GitHub update failed: ${prResult.removePrefix("PR_FAILED: ")}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }

                    checkPackageInstallState(
                        updatedApp,
                        packageName,
                        installButton,
                        actions,
                        status
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    installButton.isEnabled = true
                    installButton.visibility = android.view.View.VISIBLE
                    actions.visibility = android.view.View.GONE
                    status.text = "Package identification failed"

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Could not identify application")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            } finally {
                apkFile?.delete()
            }
        }.start()
    }

    private fun submitPackageNameRepair(
        app: StoreApp,
        packageName: String
    ): String {
        val token = tokenStore.load()?.optString("access_token").orEmpty()
        if (token.isBlank()) return "NO_TOKEN"

        val repo = "GooplePlay-Repository"
        val user = githubApi.getAuthenticatedUser(token)
        val username = user.optString("login")
        if (username.isBlank()) {
            throw Exception("Could not identify GitHub account.")
        }

        val fork = githubApi.getOrCreateFork("yonukitube", repo, token)
        val forkOwner = fork.optJSONObject("owner")
            ?.optString("login")
            .orEmpty()
            .ifBlank { username }

        githubApi.waitForForkReady(
            forkOwner,
            repo,
            token,
            "yonukitube/$repo"
        )

        val sourceDefaultBranch = githubApi
            .getRepository("yonukitube", repo, token)
            .optString("default_branch")
            .ifBlank { "main" }

        val sourceBranchInfo = githubApi.getBranch(
            "yonukitube",
            repo,
            sourceDefaultBranch,
            token
        )
        val sourceCommitSha = sourceBranchInfo
            .getJSONObject("object")
            .getString("sha")

        val branch = "goopleplay-repair-package-" +
            System.currentTimeMillis().toString()

        githubApi.createBranchAtSha(
            forkOwner,
            repo,
            branch,
            sourceCommitSha,
            token
        )

        val catalogFile = githubApi.getFile(
            "yonukitube",
            repo,
            "catalog/apps.json",
            sourceDefaultBranch,
            token
        )

        val encoded = catalogFile.optString("content").replace("\\n", "")
        if (encoded.isBlank()) {
            throw Exception("Original catalog is empty.")
        }

        val catalog = JSONObject(
            String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
        )
        val apps = catalog.optJSONArray("apps")
            ?: throw Exception("Catalog has no apps array.")

        var matched = false
        var changed = false

        for (i in 0 until apps.length()) {
            val item = apps.optJSONObject(i) ?: continue
            if (item.optString("download_url") == app.downloadUrl) {
                matched = true

                if (item.optString("package_name").isBlank()) {
                    item.put("package_name", packageName)
                    changed = true
                } else if (item.optString("package_name") != packageName) {
                    throw Exception("Catalog already contains a different package name.")
                }
                break
            }
        }

        if (!matched) {
            throw Exception("Application URL was not found in the original catalog.")
        }

        if (!changed) return "ALREADY_UPDATED"

        val catalogSha = catalogFile.optString("sha")
        if (catalogSha.isBlank()) {
            throw Exception("Could not verify original catalog SHA.")
        }

        val updatedCatalog = Base64.encodeToString(
            catalog.toString(2).toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        githubApi.putFile(
            forkOwner,
            repo,
            "catalog/apps.json",
            "Add missing package name for ${app.name}",
            updatedCatalog,
            catalogSha,
            branch,
            token
        )

        val pr = githubApi.createPullRequest(
            "Add package name for ${app.name}",
            "Repair missing package_name metadata.\n\n" +
                "Application: ${app.name}\n" +
                "Package name: $packageName\n" +
                "Download URL: ${app.downloadUrl}",
            "$forkOwner:$branch",
            sourceDefaultBranch,
            token
        )

        return pr.optString("html_url")
    }

    private fun showInstalledActions(
        app: StoreApp,
        packageName: String,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        installButton.visibility = android.view.View.GONE
        actions.removeAllViews()

        val openButton = TextView(this).apply {
            text = "Open"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(20, 14, 20, 14)
            setBackgroundColor(Color.rgb(46, 125, 50))
            setOnClickListener {
                Thread {
                    val result = try {
                        installerService?.openApp(packageName) ?: "FAILED: Service disconnected"
                    } catch (e: Exception) {
                        "FAILED: ${e.message}"
                    }
                    runOnUiThread {
                        if (!result.startsWith("SUCCESS:")) {
                            Toast.makeText(
                                this@MainActivity, result, Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }.start()
            }
        }

        lateinit var uninstallButton: TextView
        uninstallButton = TextView(this).apply {
            text = "Uninstall"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(20, 14, 20, 14)
            setBackgroundColor(Color.rgb(198, 40, 40))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Uninstall ${app.name}?")
                    .setMessage(
                        "Shizuku will uninstall this application. This action cannot be undone."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Uninstall") { _, _ ->
                        status.text = "Uninstalling..."
                        uninstallButton.isEnabled = false

                        Thread {
                            val result = try {
                                installerService?.uninstallApp(packageName)
                                    ?: "FAILED: Service disconnected"
                            } catch (e: Exception) {
                                "FAILED: ${e.message}"
                            }

                            runOnUiThread {
                                uninstallButton.isEnabled = true
                                if (result.startsWith("SUCCESS:")) {
                                    refreshAppInstallState(
                                        app, installButton, actions, status
                                    )
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Application uninstalled",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    status.text = "Uninstall failed"
                                    Toast.makeText(
                                        this@MainActivity,
                                        result,
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }.start()
                    }
                    .show()
            }
        }

        val openParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(4), 0, dp(4), 0)
        }
        val uninstallParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(4), 0, dp(4), 0)
        }

        actions.addView(openButton, openParams)
        actions.addView(uninstallButton, uninstallParams)
        actions.visibility = android.view.View.VISIBLE
        status.text = "Installed • $packageName"
    }

    private fun startAppInstallation(
        app: StoreApp,
        progress: CircularDownloadProgressView,
        installButton: TextView,
        actions: LinearLayout,
        installStatus: TextView
    ) {
        if (installerService == null) {
            installStatus.text = "Installer service is not connected"
            return
        }

        installButton.isEnabled = false
        progress.visibility = android.view.View.VISIBLE
        installStatus.text = "Downloading APK..."

        Thread {
            val apkFile = File(
                cacheDir,
                "goople_install_${System.currentTimeMillis()}.apk"
            )
            var successful = false

            try {
                val connection =
                    (URL(app.downloadUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 20000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "GooplePlay-Android")
                        setRequestProperty("Accept-Encoding", "identity")
                    }

                try {
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        throw Exception("Download failed: HTTP $code")
                    }

                    if (connection.url.protocol != "https" ||
                        !isGitHubUrl(connection.url.toString())
                    ) {
                        throw Exception("Download redirected outside trusted GitHub hosting")
                    }

                    val maxBytes = 200L * 1024L * 1024L
                    if (connection.contentLengthLong > maxBytes) {
                        throw Exception("APK exceeds 200 MB")
                    }

                    val totalBytes = connection.contentLengthLong
                    var downloaded = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break

                                downloaded += count
                                if (downloaded > maxBytes) {
                                    throw Exception("APK exceeds 200 MB")
                                }
                                output.write(buffer, 0, count)
                                if (totalBytes > 0L) {
                                    val percent = ((downloaded * 100L) / totalBytes)
                                        .coerceIn(0L, 100L).toInt()
                                    runOnUiThread {
                                        progress.progress = percent
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!apkFile.isFile || apkFile.length() <= 0L) {
                    throw Exception("Downloaded APK is empty")
                }

                val info = packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_META_DATA
                ) ?: throw Exception("Downloaded file is not a valid APK")

                if (app.packageName.isNotBlank() &&
                    info.packageName != app.packageName
                ) {
                    throw Exception(
                        "Package mismatch. Expected ${app.packageName}, got ${info.packageName}"
                    )
                }

                runOnUiThread {
                    installStatus.text = "Installing ${info.packageName}..."
                }

                val service = installerService
                    ?: throw Exception("Installer service disconnected")

                val descriptor = ParcelFileDescriptor.open(
                    apkFile,
                    ParcelFileDescriptor.MODE_READ_ONLY
                )

                val result = try {
                    service.installApk(descriptor, apkFile.length())
                } finally {
                    try {
                        descriptor.close()
                    } catch (_: Exception) {
                    }
                }

                if (!result.startsWith("SUCCESS:")) {
                    throw Exception(result)
                }

                successful = true
                val installedPackage = info.packageName

                runOnUiThread {
                    progress.visibility = android.view.View.GONE
                    showInstalledActions(
                        app,
                        installedPackage,
                        installButton,
                        actions,
                        installStatus
                    )
                    Toast.makeText(
                        this@MainActivity,
                        "App installed successfully",
                        Toast.LENGTH_LONG
                    ).show()
                }

            } catch (e: Exception) {
                val message = e.message ?: "Unknown installation error"
                runOnUiThread {
                    progress.visibility = android.view.View.GONE
                    installButton.isEnabled = true
                    installStatus.text = "Installation failed"

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Installation failed")
                        .setMessage(message)
                        .setPositiveButton("OK", null)
                        .show()
                }
            } finally {
                apkFile.delete()
                if (!successful) {
                    runOnUiThread {
                        progress.visibility = android.view.View.GONE
                    }
                }
            }
        }.start()
    }


    private inner class CircularDownloadProgressView(
        context: android.content.Context
    ) : android.view.View(context) {

        var progress: Int = 0
            set(value) {
                field = value.coerceIn(0, 100)
                invalidate()
            }

        private val trackPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG
        ).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(4).toFloat()
            color = Color.rgb(220, 224, 230)
            strokeCap = android.graphics.Paint.Cap.ROUND
        }

        private val progressPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG
        ).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(4).toFloat()
            color = Color.rgb(26, 115, 232)
            strokeCap = android.graphics.Paint.Cap.ROUND
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val inset = trackPaint.strokeWidth / 2f + dp(2).toFloat()
            val rect = android.graphics.RectF(
                inset, inset, width.toFloat() - inset, height.toFloat() - inset
            )
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)
            canvas.drawArc(
                rect, -90f, 360f * progress / 100f, false, progressPaint
            )
        }
    }

    private fun loadCatalogIcon(app: StoreApp, image: ImageView) {
        val path = app.icon.trim()
        if (!path.startsWith("icons/") || path.contains("..") || path.startsWith("/")) return

        Thread {
            var connection: HttpURLConnection? = null
            try {
                val address =
                    "https://raw.githubusercontent.com/yonukitube/GooplePlay-Repository/main/$path"
                connection = (URL(address).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "GooplePlay-Android")
                }

                if (connection.responseCode !in 200..299 ||
                    !isGitHubUrl(connection.url.toString())
                ) return@Thread

                val bitmap = connection.inputStream.use {
                    android.graphics.BitmapFactory.decodeStream(it)
                } ?: return@Thread

                runOnUiThread { image.setImageBitmap(bitmap) }
            } catch (_: Exception) {
                // Keep the default icon if the catalog image cannot be loaded.
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun removeAppFromList(app: StoreApp) {
        currentApps.removeAll {
            it.downloadUrl == app.downloadUrl
        }

        saveCachedCatalog()
        renderApps()
    }

    private fun saveCachedCatalog() {
        val array = JSONArray()

        currentApps.forEach { app ->
            val item = JSONObject()
            item.put("name", app.name)
            item.put("download_url", app.downloadUrl)
            item.put("version", app.version)
            item.put("package_name", app.packageName)
            item.put("icon", app.icon)
            array.put(item)
        }

        val json = JSONObject()
        json.put("apps", array)

        preferences.edit()
            .putString("catalog_json", json.toString())
            .apply()
    }

    private fun displayApps(apps: List<StoreApp>) {
        currentApps.clear()
        currentApps.addAll(apps)
        renderApps()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun renderApps(query: String = "") {
        appList.removeAllViews()
        val visibleApps = currentApps.filter {
            it.name.contains(query.trim(), ignoreCase = true)
        }

        if (visibleApps.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (currentApps.isEmpty()) "No applications available yet." else "No matching applications."
                textSize = 16f
                setTextColor(Color.GRAY)
                gravity = Gravity.CENTER
                setPadding(12, 80, 12, 80)
            }
            appList.addView(empty)
            return
        }


        visibleApps.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }

            pair.forEach { app ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(12), dp(10), dp(12))

                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(18).toFloat()
                    }

                    elevation = dp(2).toFloat()
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onAppClicked(app) }
                }

                val icon = ImageView(this).apply {
                    setImageResource(android.R.drawable.sym_def_app_icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
                }

                card.addView(icon)
                loadCatalogIcon(app, icon)

                val name = TextView(this).apply {
                    text = app.name
                    textSize = 14f
                    setTextColor(Color.rgb(32, 33, 36))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setPadding(0, dp(10), 0, 0)
                }

                card.addView(
                    name,
                    LinearLayout.LayoutParams(-1, -2)
                )

                val params = LinearLayout.LayoutParams(0, dp(156), 1f)
                params.setMargins(dp(6), dp(6), dp(6), dp(6))
                row.addView(card, params)
            }

            if (pair.size == 1) {
                row.addView(
                    android.view.View(this),
                    LinearLayout.LayoutParams(0, dp(156), 1f)
                )
            }

            appList.addView(
                row,
                LinearLayout.LayoutParams(-1, -2)
            )
        }
    }
}
