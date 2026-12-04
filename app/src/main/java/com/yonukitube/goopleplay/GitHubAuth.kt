package com.yonukitube.goopleplay

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

class GitHubAuth {

    companion object {
        private const val CLIENT_ID = "Iv23liwbWys0O7FvhF5g"
        private const val DEVICE_URL = "https://github.com/login/device/code"
        private const val TOKEN_URL = "https://github.com/login/oauth/access_token"
    }

    private val main = Handler(Looper.getMainLooper())

    data class Verification(
        val userCode: String,
        val verificationUrl: String,
        val expiresIn: Int
    )

    fun start(
        onVerification: (Verification) -> Unit,
        onSuccess: (JSONObject) -> Unit,
        onError: (String) -> Unit
    ) {
        thread {
            try {
                val request = post(
                    DEVICE_URL,
                    mapOf(
                        "client_id" to CLIENT_ID,
                        "scope" to "offline_access"
                    )
                )

                val deviceCode = request.getString("device_code")
                val interval = request.optInt("interval", 5)
                val expiresIn = request.optInt("expires_in", 900)

                val verification = Verification(
                    request.getString("user_code"),
                    request.getString("verification_uri"),
                    expiresIn
                )

                main.post { onVerification(verification) }

                var waited = 0
                var delay = interval

                while (waited < expiresIn) {
                    Thread.sleep(delay * 1000L)
                    waited += delay

                    val result = post(
                        TOKEN_URL,
                        mapOf(
                            "client_id" to CLIENT_ID,
                            "device_code" to deviceCode,
                            "grant_type" to
                                "urn:ietf:params:oauth:grant-type:device_code"
                        )
                    )

                    val token = result.optString("access_token")

                    if (token.isNotEmpty()) {
                        main.post { onSuccess(result) }
                        return@thread
                    }

                    when (result.optString("error")) {
                        "authorization_pending" -> Unit

                        "slow_down" -> {
                            delay = result.optInt("interval", delay + 5)
                        }

                        "access_denied" -> {
                            main.post {
                                onError("Authorization was denied.")
                            }
                            return@thread
                        }

                        "expired_token" -> {
                            main.post {
                                onError("Verification code expired. Try again.")
                            }
                            return@thread
                        }

                        else -> {
                            main.post {
                                onError(
                                    result.optString(
                                        "error_description",
                                        "GitHub authorization failed."
                                    )
                                )
                            }
                            return@thread
                        }
                    }
                }

                main.post {
                    onError("Verification timed out. Please try again.")
                }

            } catch (e: Exception) {
                main.post {
                    onError(e.message ?: "Connection error.")
                }
            }
        }
    }

    fun refresh(
        refreshToken: String,
        onSuccess: (JSONObject) -> Unit,
        onError: (String) -> Unit
    ) {
        thread {
            try {
                val result = post(
                    TOKEN_URL,
                    mapOf(
                        "client_id" to CLIENT_ID,
                        "grant_type" to "refresh_token",
                        "refresh_token" to refreshToken
                    )
                )

                if (result.has("access_token")) {
                    main.post { onSuccess(result) }
                } else {
                    main.post {
                        onError(
                            result.optString(
                                "error_description",
                                "Could not refresh GitHub session."
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                main.post {
                    onError(e.message ?: "Connection error.")
                }
            }
        }
    }

    private fun post(
        endpoint: String,
        parameters: Map<String, String>
    ): JSONObject {
        val body = parameters.entries.joinToString("&") {
            encode(it.key) + "=" + encode(it.value)
        }

        val connection =
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty(
                    "Accept",
                    "application/json"
                )
                setRequestProperty(
                    "Content-Type",
                    "application/x-www-form-urlencoded"
                )
            }

        return try {
            connection.outputStream.use {
                it.write(body.toByteArray(Charsets.UTF_8))
            }

            val stream =
                if (connection.responseCode in 200..299)
                    connection.inputStream
                else connection.errorStream

            val response = stream.bufferedReader().use {
                it.readText()
            }

            JSONObject(response)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")
}
