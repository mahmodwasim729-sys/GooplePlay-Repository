package com.yonukitube.goopleplay.installer

import android.os.ParcelFileDescriptor

class InstallerUserService : IInstallerService.Stub() {

    private fun validPackage(name: String): Boolean {
        return name.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))
    }

    private fun command(vararg args: String): Pair<Int, String> {
        val process = ProcessBuilder(*args)
            .redirectErrorStream(true)
            .start()

        val output = process.inputStream.bufferedReader().use {
            it.readText().trim()
        }
        return Pair(process.waitFor(), output)
    }

    override fun checkInstalled(packageName: String): String {
        if (!validPackage(packageName)) return "NOT_INSTALLED"

        return try {
            val (code, output) = command(
                "/system/bin/pm", "path", packageName
            )
            if (code == 0 && output.contains("package:")) {
                "INSTALLED:$output"
            } else {
                "NOT_INSTALLED"
            }
        } catch (e: Exception) {
            "NOT_INSTALLED"
        }
    }

    override fun openApp(packageName: String): String {
        if (!validPackage(packageName)) return "FAILED: Invalid package name"

        return try {
            val (code, output) = command(
                "/system/bin/monkey",
                "-p", packageName,
                "-c", "android.intent.category.LAUNCHER",
                "1"
            )
            if (code == 0 && output.contains("Events injected")) {
                "SUCCESS: Application opened"
            } else {
                "FAILED: ${output.ifBlank { "No launch activity found" }}"
            }
        } catch (e: Exception) {
            "FAILED: ${e.message}"
        }
    }

    override fun uninstallApp(packageName: String): String {
        if (!validPackage(packageName)) return "FAILED: Invalid package name"

        return try {
            val (code, output) = command(
                "/system/bin/pm", "uninstall", packageName
            )
            if (code == 0 && output.contains("Success", ignoreCase = true)) {
                "SUCCESS: $output"
            } else {
                "FAILED: ${output.ifBlank { "Uninstall failed" }}"
            }
        } catch (e: Exception) {
            "FAILED: ${e.message}"
        }
    }

    override fun installApk(apk: ParcelFileDescriptor, size: Long): String {
        if (size <= 0L || size > 200L * 1024L * 1024L) {
            apk.close()
            return "FAILED: Invalid APK size"
        }

        val process = try {
            ProcessBuilder(
                "/system/bin/pm",
                "install",
                "-r",
                "-S",
                size.toString()
            ).redirectErrorStream(true).start()
        } catch (e: Exception) {
            apk.close()
            return "FAILED: Cannot start package installer: ${e.message}"
        }

        return try {
            ParcelFileDescriptor.AutoCloseInputStream(apk).use { input ->
                process.outputStream.use { output ->
                    input.copyTo(output)
                }
            }

            val output = process.inputStream.bufferedReader().use {
                it.readText().trim()
            }
            val exitCode = process.waitFor()

            if (exitCode == 0 && output.contains("Success", ignoreCase = true)) {
                "SUCCESS: $output"
            } else {
                "FAILED: ${output.ifBlank { "Installer exit code $exitCode" }}"
            }
        } catch (e: Exception) {
            process.destroy()
            "FAILED: ${e.message ?: "Installation error"}"
        }
    }

    override fun destroy() {
        System.exit(0)
    }
}
