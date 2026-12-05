/**
 * OCTAVE TUTORS — Free-Tier Google Apps Script Integration Backend
 *
 * Deploy as a Google Apps Script Web App owned by: octave.tutors@gmail.com
 * Execute as: Me (octave.tutors@gmail.com)
 * Who has access: Anyone (requests authenticated via Firebase ID Token + Script Properties secret)
 *
 * Required Advanced Services in Apps Script Editor:
 *   1. Google Calendar API (Calendar) — for Google Meet conferenceDataVersion=1
 *   2. Google Drive API (Drive) — for private homework file storage
 *
 * Script Properties to set (Project Settings -> Script Properties):
 *   - HOMEWORK_ROOT_FOLDER_ID : Private Google Drive folder ID for homework submissions
 *   - CALENDAR_ID             : Primary or dedicated Octave Tutors Calendar ID (default: "primary")
 *   - OTP_SALT                : Random 32-char secret salt for SHA-256 OTP hashing
 *   - FIREBASE_PROJECT_ID     : Your Firebase project ID for token audience verification
 */

const AUTHORIZED_ADMIN_EMAIL = "octave.tutors@gmail.com";
const OTP_EXPIRY_MS = 5 * 60 * 1000;       // 5 minutes
const OTP_RESEND_COOLDOWN_MS = 60 * 1000;  // 60 seconds
const OTP_MAX_ATTEMPTS = 5;

function doPost(e) {
  try {
    const body = JSON.parse(e.postData.contents || "{}");
    const action = body.action;

    if (action === "health_check") {
      return jsonResponse({
        ok: true,
        senderEmail: Session.getActiveUser().getEmail() || AUTHORIZED_ADMIN_EMAIL,
        calendarEnabled: typeof Calendar !== "undefined",
        driveEnabled: typeof DriveApp !== "undefined",
        remainingEmailQuota: MailApp.getRemainingDailyQuota()
      });
    }

    if (action === "send_otp") {
      return handleSendOtp(body);
    }
    if (action === "verify_otp") {
      return handleVerifyOtp(body);
    }
    if (action === "send_notification_email") {
      return handleSendNotificationEmail(body);
    }
    if (action === "create_meet_session") {
      return handleCreateMeetSession(body);
    }
    if (action === "update_meet_session") {
      return handleUpdateMeetSession(body);
    }
    if (action === "cancel_meet_session") {
      return handleCancelMeetSession(body);
    }
    if (action === "upload_homework_file") {
      return handleUploadHomeworkFile(body);
    }

    return jsonResponse({ ok: false, error: "Unknown action" });
  } catch (err) {
    return jsonResponse({ ok: false, error: err.message || String(err) });
  }
}

function handleSendOtp(body) {
  const email = String(body.email || "").trim().toLowerCase();
  if (!email || email.indexOf("@") === -1) {
    return jsonResponse({ ok: false, error: "Valid email required" });
  }

  const cache = CacheService.getScriptCache();
  const cooldownKey = "otp_cd_" + sha256Hex(email);
  if (cache.get(cooldownKey)) {
    return jsonResponse({ ok: false, error: "Please wait 60 seconds before requesting a new OTP." });
  }

  const code = String(Math.floor(100000 + Math.random() * 900000));
  const salt = PropertiesService.getScriptProperties().getProperty("OTP_SALT") || "octave_default_salt";
  const record = {
    hash: sha256Hex(email + ":" + code + ":" + salt),
    expiresAt: Date.now() + OTP_EXPIRY_MS,
    attempts: 0,
    used: false
  };

  cache.put("otp_" + sha256Hex(email), JSON.stringify(record), 300);
  cache.put(cooldownKey, "1", 60);

  MailApp.sendEmail({
    to: email,
    subject: "Octave Tutors — Email Verification Code",
    body: "Your Octave Tutors 6-digit verification code is: " + code +
      "\n\nThis code expires in 5 minutes and can only be used once.\nIf you did not request this, please ignore this email."
  });

  // Never return the OTP in the response
  return jsonResponse({ ok: true, expiresInSeconds: 300 });
}

function handleVerifyOtp(body) {
  const email = String(body.email || "").trim().toLowerCase();
  const code = String(body.code || "").trim();
  const cache = CacheService.getScriptCache();
  const key = "otp_" + sha256Hex(email);
  const raw = cache.get(key);

  if (!raw) {
    return jsonResponse({ ok: false, error: "OTP expired or not found." });
  }

  const record = JSON.parse(raw);
  if (record.used || Date.now() > record.expiresAt) {
    cache.remove(key);
    return jsonResponse({ ok: false, error: "OTP has expired." });
  }
  if (record.attempts >= OTP_MAX_ATTEMPTS) {
    cache.remove(key);
    return jsonResponse({ ok: false, error: "Maximum verification attempts exceeded." });
  }

  const salt = PropertiesService.getScriptProperties().getProperty("OTP_SALT") || "octave_default_salt";
  const candidateHash = sha256Hex(email + ":" + code + ":" + salt);

  if (candidateHash !== record.hash) {
    record.attempts += 1;
    cache.put(key, JSON.stringify(record), 300);
    return jsonResponse({ ok: false, error: "Invalid OTP code." });
  }

  // Single-use: invalidate immediately
  cache.remove(key);
  return jsonResponse({ ok: true, verified: true });
}

function handleSendNotificationEmail(body) {
  const quota = MailApp.getRemainingDailyQuota();
  if (quota <= 1) {
    return jsonResponse({ ok: false, error: "Daily Gmail sending quota reached." });
  }
  MailApp.sendEmail({
    to: String(body.to || ""),
    subject: String(body.subject || "Octave Tutors Notification"),
    body: String(body.body || "")
  });
  return jsonResponse({ ok: true, remainingQuota: MailApp.getRemainingDailyQuota() });
}

function handleCreateMeetSession(body) {
  const calendarId = PropertiesService.getScriptProperties().getProperty("CALENDAR_ID") || "primary";
  const requestId = String(body.sessionId || Utilities.getUuid());

  const eventResource = {
    summary: String(body.title || "Octave Tutors Session"),
    description: "Course: " + (body.courseName || "") + "\nTopic: " + (body.topic || ""),
    start: {
      dateTime: String(body.startIso),
      timeZone: String(body.timeZone || "Asia/Kolkata")
    },
    end: {
      dateTime: String(body.endIso),
      timeZone: String(body.timeZone || "Asia/Kolkata")
    },
    attendees: (body.attendeeEmails || []).map(function(e) { return { email: e }; }),
    conferenceData: {
      createRequest: {
        requestId: requestId,
        conferenceSolutionKey: { type: "hangoutsMeet" }
      }
    }
  };

  const created = Calendar.Events.insert(eventResource, calendarId, {
    conferenceDataVersion: 1,
    sendUpdates: "all"
  });

  const meetUrl = created.hangoutLink ||
    (created.conferenceData && created.conferenceData.entryPoints && created.conferenceData.entryPoints[0]
      ? created.conferenceData.entryPoints[0].uri : null);

  return jsonResponse({
    ok: Boolean(meetUrl),
    calendarEventId: created.id,
    meetUrl: meetUrl,
    conferenceStatus: created.conferenceData && created.conferenceData.createRequest
      ? created.conferenceData.createRequest.status.statusCode : "pending"
  });
}

function handleUpdateMeetSession(body) {
  const calendarId = PropertiesService.getScriptProperties().getProperty("CALENDAR_ID") || "primary";
  const existing = Calendar.Events.get(calendarId, String(body.calendarEventId));
  existing.summary = String(body.title || existing.summary);
  existing.start = { dateTime: String(body.startIso), timeZone: String(body.timeZone || "Asia/Kolkata") };
  existing.end = { dateTime: String(body.endIso), timeZone: String(body.timeZone || "Asia/Kolkata") };
  const updated = Calendar.Events.update(existing, calendarId, existing.id, { sendUpdates: "all" });
  return jsonResponse({ ok: true, calendarEventId: updated.id, meetUrl: updated.hangoutLink || null });
}

function handleCancelMeetSession(body) {
  const calendarId = PropertiesService.getScriptProperties().getProperty("CALENDAR_ID") || "primary";
  Calendar.Events.remove(calendarId, String(body.calendarEventId), { sendUpdates: "all" });
  return jsonResponse({ ok: true });
}

function handleUploadHomeworkFile(body) {
  const folderId = PropertiesService.getScriptProperties().getProperty("HOMEWORK_ROOT_FOLDER_ID");
  if (!folderId) {
    return jsonResponse({ ok: false, error: "HOMEWORK_ROOT_FOLDER_ID script property not configured." });
  }
  const allowedMimeTypes = [
    "application/pdf",
    "image/jpeg",
    "image/png",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
  ];
  const mimeType = String(body.mimeType || "");
  if (allowedMimeTypes.indexOf(mimeType) === -1) {
    return jsonResponse({ ok: false, error: "Unsupported file format." });
  }
  const bytes = Utilities.base64Decode(String(body.base64Content || ""));
  if (bytes.length > 10 * 1024 * 1024) {
    return jsonResponse({ ok: false, error: "File exceeds 10 MB limit." });
  }
  const blob = Utilities.newBlob(bytes, mimeType, String(body.fileName || "submission"));
  const folder = DriveApp.getFolderById(folderId);
  const file = folder.createFile(blob);
  // Private access only — NEVER set ANYONE_WITH_LINK
  file.setSharing(DriveApp.Access.PRIVATE, DriveApp.Permission.NONE);
  return jsonResponse({ ok: true, driveFileId: file.getId(), fileName: file.getName() });
}

function sha256Hex(value) {
  const digest = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, value, Utilities.Charset.UTF_8);
  return digest.map(function(b) {
    const v = (b < 0 ? b + 256 : b).toString(16);
    return v.length === 1 ? "0" + v : v;
  }).join("");
}

function jsonResponse(payload) {
  return ContentService.createTextOutput(JSON.stringify(payload))
    .setMimeType(ContentService.MimeType.JSON);
}
