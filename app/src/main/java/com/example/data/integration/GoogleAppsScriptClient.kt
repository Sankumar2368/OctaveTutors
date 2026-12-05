package com.example.data.integration

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class HealthCheckResult(
    val ok: Boolean,
    val senderEmail: String? = null,
    val calendarEnabled: Boolean = false,
    val driveEnabled: Boolean = false,
    val remainingEmailQuota: Int = 0,
    val error: String? = null
)

data class MeetCreationResult(
    val ok: Boolean,
    val meetUrl: String? = null,
    val calendarEventId: String? = null,
    val conferenceStatus: String = "NOT_CONFIGURED",
    val error: String? = null
)

data class DriveUploadResult(
    val ok: Boolean,
    val driveFileId: String? = null,
    val fileName: String? = null,
    val error: String? = null
)

data class OtpActionResult(
    val ok: Boolean,
    val verified: Boolean = false,
    val error: String? = null
)

/**
 * Real HTTPS client for the Octave Tutors Google Apps Script Web App backend
 * (MailApp OTP/Notifications from octave.tutors@gmail.com, Google Calendar/Meet conferenceDataVersion=1,
 * and Private Google Drive).
 *
 * Detects HTML sign-in/error redirects returned by misconfigured Apps Script deployments
 * instead of crashing with a raw JSON parsing exception.
 */
class GoogleAppsScriptClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // text/plain avoids CORS/proxy body stripping on Google Apps Script doPost(e)
    private val plainJsonMediaType = "text/plain; charset=utf-8".toMediaType()

    fun isValidAppsScriptUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val parsed = try {
            Uri.parse(url.trim())
        } catch (_: Exception) {
            return false
        }
        val scheme = parsed.scheme?.lowercase() ?: return false
        val host = parsed.host?.lowercase() ?: return false
        if (scheme != "https") return false
        // Allowlist strictly Google Apps Script Web App hosts to prevent SSRF
        return host == "script.google.com" || host == "script.googleusercontent.com"
    }

    suspend fun healthCheck(webhookUrl: String?): HealthCheckResult {
        if (!isValidAppsScriptUrl(webhookUrl)) {
            return HealthCheckResult(
                ok = false,
                error = "Apps Script Web App URL not configured (must start with https://script.google.com/macros/s/.../exec)"
            )
        }
        val cleanUrl = webhookUrl!!.trim()
        if (cleanUrl.endsWith("/dev")) {
            return HealthCheckResult(
                ok = false,
                error = "You pasted a /dev test URL. Deploy as a Web App (Execute as: Me, Who has access: Anyone) and use the /exec URL."
            )
        }
        val response = postJson(cleanUrl, JSONObject().put("action", "health_check"))
        return response.fold(
            onSuccess = { json ->
                HealthCheckResult(
                    ok = json.optBoolean("ok", false),
                    senderEmail = json.optString("senderEmail").takeIf { it.isNotBlank() },
                    calendarEnabled = json.optBoolean("calendarEnabled", false),
                    driveEnabled = json.optBoolean("driveEnabled", false),
                    remainingEmailQuota = json.optInt("remainingEmailQuota", 0),
                    error = json.optString("error").takeIf { it.isNotBlank() }
                )
            },
            onFailure = { HealthCheckResult(ok = false, error = it.localizedMessage ?: "Network error") }
        )
    }

    suspend fun sendOtp(webhookUrl: String?, email: String): OtpActionResult {
        if (!isValidAppsScriptUrl(webhookUrl)) {
            return OtpActionResult(ok = false, error = "Email OTP service is not configured yet.")
        }
        val payload = JSONObject()
            .put("action", "send_otp")
            .put("email", email.trim().lowercase())
        return postJson(webhookUrl!!, payload).fold(
            onSuccess = { json ->
                OtpActionResult(
                    ok = json.optBoolean("ok", false),
                    error = json.optString("error").takeIf { it.isNotBlank() }
                )
            },
            onFailure = { OtpActionResult(ok = false, error = it.localizedMessage ?: "Failed to request OTP") }
        )
    }

    suspend fun verifyOtp(webhookUrl: String?, email: String, code: String): OtpActionResult {
        if (!isValidAppsScriptUrl(webhookUrl)) {
            return OtpActionResult(ok = false, error = "Email OTP service is not configured yet.")
        }
        val payload = JSONObject()
            .put("action", "verify_otp")
            .put("email", email.trim().lowercase())
            .put("code", code.trim())
        return postJson(webhookUrl!!, payload).fold(
            onSuccess = { json ->
                OtpActionResult(
                    ok = json.optBoolean("ok", false),
                    verified = json.optBoolean("verified", false),
                    error = json.optString("error").takeIf { it.isNotBlank() }
                )
            },
            onFailure = { OtpActionResult(ok = false, error = it.localizedMessage ?: "OTP verification failed") }
        )
    }

    suspend fun createMeetSession(
        webhookUrl: String?,
        sessionId: String,
        title: String,
        courseName: String,
        topic: String,
        startIso: String,
        endIso: String,
        timeZone: String,
        attendeeEmails: List<String>,
        calendarId: String? = null
    ): MeetCreationResult {
        if (!isValidAppsScriptUrl(webhookUrl)) {
            return MeetCreationResult(
                ok = false,
                conferenceStatus = "NOT_CONFIGURED",
                error = "Google Calendar & Meet integration is not configured. Configure the Apps Script Web App URL in Admin Settings."
            )
        }
        val payload = JSONObject()
            .put("action", "create_meet_session")
            .put("sessionId", sessionId)
            .put("title", title)
            .put("courseName", courseName)
            .put("topic", topic)
            .put("startIso", startIso)
            .put("endIso", endIso)
            .put("timeZone", timeZone)
            .put("attendeeEmails", JSONArray(attendeeEmails))
        if (!calendarId.isNullOrBlank()) {
            payload.put("calendarId", calendarId.trim())
        }

        return postJson(webhookUrl!!, payload).fold(
            onSuccess = { json ->
                val url = json.optString("meetUrl").takeIf { it.startsWith("https://") }
                val eventId = json.optString("calendarEventId").takeIf { it.isNotBlank() }
                MeetCreationResult(
                    ok = json.optBoolean("ok", false) && url != null,
                    meetUrl = url,
                    calendarEventId = eventId,
                    conferenceStatus = if (url != null) "READY" else "FAILED",
                    error = json.optString("error").takeIf { it.isNotBlank() }
                        ?: if (url == null) "Calendar event created without Meet link" else null
                )
            },
            onFailure = {
                MeetCreationResult(
                    ok = false,
                    conferenceStatus = "FAILED",
                    error = it.localizedMessage ?: "Failed to create Google Meet conference"
                )
            }
        )
    }

    suspend fun cancelMeetSession(
        webhookUrl: String?,
        calendarEventId: String,
        calendarId: String? = null
    ): Result<Unit> {
        if (!isValidAppsScriptUrl(webhookUrl) || calendarEventId.isBlank()) {
            return Result.failure(IllegalStateException("Calendar integration not configured"))
        }
        val payload = JSONObject()
            .put("action", "cancel_meet_session")
            .put("calendarEventId", calendarEventId)
        if (!calendarId.isNullOrBlank()) {
            payload.put("calendarId", calendarId.trim())
        }
        return postJson(webhookUrl!!, payload).map { Unit }
    }

    suspend fun sendNotificationEmail(
        webhookUrl: String?,
        toEmail: String,
        subject: String,
        body: String
    ): Result<Unit> {
        if (!isValidAppsScriptUrl(webhookUrl)) {
            return Result.failure(IllegalStateException("Email service not configured"))
        }
        if (toEmail.isBlank() || !toEmail.contains("@")) {
            return Result.failure(IllegalStateException("Recipient email unavailable"))
        }
        val payload = JSONObject()
            .put("action", "send_notification_email")
            .put("to", toEmail.trim())
            .put("subject", subject)
            .put("body", body)
        return postJson(webhookUrl!!, payload).mapCatching { json ->
            if (!json.optBoolean("ok", false)) {
                error(json.optString("error", "Email delivery failed"))
            }
        }
    }

    suspend fun uploadHomeworkFile(
        webhookUrl: String?,
        fileName: String,
        mimeType: String,
        base64Content: String,
        driveFolderId: String? = null
    ): DriveUploadResult {
        if (!isValidAppsScriptUrl(webhookUrl)) {
            return DriveUploadResult(
                ok = false,
                error = "Google Drive backend not configured; file metadata saved for review."
            )
        }
        val payload = JSONObject()
            .put("action", "upload_homework_file")
            .put("fileName", fileName)
            .put("mimeType", mimeType)
            .put("base64Content", base64Content)
        if (!driveFolderId.isNullOrBlank()) {
            payload.put("driveFolderId", driveFolderId.trim())
        }
        return postJson(webhookUrl!!, payload).fold(
            onSuccess = { json ->
                DriveUploadResult(
                    ok = json.optBoolean("ok", false),
                    driveFileId = json.optString("driveFileId").takeIf { it.isNotBlank() },
                    fileName = json.optString("fileName").takeIf { it.isNotBlank() },
                    error = json.optString("error").takeIf { it.isNotBlank() }
                )
            },
            onFailure = {
                DriveUploadResult(ok = false, error = it.localizedMessage ?: "Drive upload failed")
            }
        )
    }

    private suspend fun postJson(url: String, body: JSONObject): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(url.trim())
                    .header("Accept", "application/json")
                    .post(body.toString().toRequestBody(plainJsonMediaType))
                    .build()
                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty().trim()
                    val finalUrl = response.request.url.toString()

                    if (isHtmlResponse(raw)) {
                        return@withContext Result.failure(
                            IllegalStateException(diagnoseHtmlResponse(raw, finalUrl, response.code))
                        )
                    }
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("HTTP ${response.code}: ${raw.take(160)}")
                        )
                    }
                    if (raw.isBlank()) {
                        return@withContext Result.failure(
                            IllegalStateException("Apps Script returned an empty response. Ensure doPost(e) returns ContentService JSON.")
                        )
                    }
                    Result.success(JSONObject(raw))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun isHtmlResponse(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.startsWith("<head") || lower.startsWith("<body")
    }

    private fun diagnoseHtmlResponse(raw: String, finalUrl: String, code: Int): String {
        val lower = raw.lowercase()
        val titleMatch = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(raw)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim()

        return when {
            finalUrl.contains("accounts.google.com", ignoreCase = true) ||
                lower.contains("servicelogin") ||
                lower.contains("sign in") -> {
                "Apps Script returned a Google Sign-In HTML page. Re-deploy your Web App in Apps Script (Deploy -> Manage deployments -> Edit -> New version) with 'Execute as: Me' and 'Who has access: Anyone', and use the /exec URL."
            }
            lower.contains("script function not found") -> {
                "Apps Script error: doPost/doGet function not found. Paste integrations/octave_apps_script.gs into Code.gs and deploy a New version."
            }
            lower.contains("sorry, unable to open the file") || code == 404 -> {
                "Invalid Apps Script Web App URL (HTTP $code). Verify you copied the complete https://script.google.com/macros/s/.../exec deployment URL."
            }
            !titleMatch.isNullOrBlank() -> {
                "Apps Script returned HTML ('$titleMatch') instead of JSON. Ensure 'Who has access' is set to 'Anyone' and re-deploy a New version."
            }
            else -> {
                "Apps Script returned HTML instead of JSON (HTTP $code). Re-deploy the Web App with 'Execute as: Me' and 'Who has access: Anyone', and verify the /exec URL."
            }
        }
    }
}
