const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_octave_001";
const TEACHER_UID = "teacher_001";
const STUDENT_A_UID = "student_a_001";
const STUDENT_B_UID = "student_b_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function adminDb() {
  return testEnv
    .authenticatedContext(ADMIN_UID, {
      email: "octave.tutors@gmail.com",
      email_verified: true,
    })
    .firestore();
}

function spoofedAdminDb() {
  return testEnv
    .authenticatedContext("spoof_uid", {
      email: "octave.tutors@gmail.com",
      email_verified: false,
    })
    .firestore();
}

function teacherDb() {
  return testEnv
    .authenticatedContext(TEACHER_UID, {
      email: "teacher@example.com",
      email_verified: true,
    })
    .firestore();
}

function studentADb() {
  return testEnv
    .authenticatedContext(STUDENT_A_UID, {
      email: "studenta@example.com",
      email_verified: true,
    })
    .firestore();
}

function studentBDb() {
  return testEnv
    .authenticatedContext(STUDENT_B_UID, {
      email: "studentb@example.com",
      email_verified: true,
    })
    .firestore();
}

async function seedTeacherAndStudents(canSchedule = true) {
  const now = pastDate(10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(TEACHER_UID).set({
      uid: TEACHER_UID,
      email: "teacher@example.com",
      fullName: "Prof. Meera Nair",
      role: "TEACHER",
      status: "ACTIVE",
      emailOtpVerified: true,
      canScheduleSessions: canSchedule,
      preferredTimeZone: "Asia/Kolkata",
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("users").doc(STUDENT_A_UID).set({
      uid: STUDENT_A_UID,
      email: "studenta@example.com",
      fullName: "Aarav Sharma",
      role: "STUDENT",
      status: "ACTIVE",
      emailOtpVerified: true,
      canScheduleSessions: false,
      preferredTimeZone: "Asia/Kolkata",
      createdAt: now,
      updatedAt: now,
    });
  });
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").get());
  await assertFails(unauth.collection("sessions").get());
  await assertFails(unauth.collection("homework").get());
  await assertFails(unauth.collection("audit_logs").get());
  await assertFails(
    unauth.collection("courses").doc("crs_1").set({
      name: "Unauthorized Course",
      description: "Test",
      subject: "Math",
      durationWeeks: 8,
      status: "ACTIVE",
      assignedTeacherIds: [],
      enrolledStudentIds: [],
      createdByUid: "anon",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("Email spoofing with unverified admin email is rejected", async () => {
  const spoof = spoofedAdminDb();
  await assertFails(spoof.collection("users").get());
  await assertFails(
    spoof.collection("admins").doc("spoof_uid").set({
      uid: "spoof_uid",
      email: "octave.tutors@gmail.com",
      createdAt: pastDate(),
    })
  );
});

test("Registration enforces PENDING_APPROVAL and blocks role/status self-escalation", async () => {
  const now = pastDate();
  const sDb = studentADb();

  // Valid Kotlin registration payload succeeds
  await assertSucceeds(
    sDb.collection("users").doc(STUDENT_A_UID).set({
      uid: STUDENT_A_UID,
      email: "studenta@example.com",
      fullName: "Aarav Sharma",
      role: "STUDENT",
      status: "PENDING_APPROVAL",
      emailOtpVerified: false,
      courseInterest: "Calculus",
      canScheduleSessions: false,
      preferredTimeZone: "Asia/Kolkata",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Student cannot self-escalate status to ACTIVE or role to ADMIN
  await assertFails(
    sDb.collection("users").doc(STUDENT_A_UID).update({
      status: "ACTIVE",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    sDb.collection("users").doc(STUDENT_A_UID).update({
      role: "ADMIN",
      updatedAt: pastDate(1000),
    })
  );

  // Student cannot register directly as ADMIN or ACTIVE
  const sBDb = studentBDb();
  await assertFails(
    sBDb.collection("users").doc(STUDENT_B_UID).set({
      uid: STUDENT_B_UID,
      email: "studentb@example.com",
      fullName: "Escalator",
      role: "ADMIN",
      status: "ACTIVE",
      emailOtpVerified: true,
      canScheduleSessions: true,
      preferredTimeZone: "Asia/Kolkata",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject ghost field & @DocumentId 'id' inside write payload
  await assertFails(
    sBDb.collection("users").doc(STUDENT_B_UID).set({
      id: STUDENT_B_UID,
      uid: STUDENT_B_UID,
      email: "studentb@example.com",
      fullName: "Bad ID Field",
      role: "STUDENT",
      status: "PENDING_APPROVAL",
      emailOtpVerified: false,
      canScheduleSessions: false,
      preferredTimeZone: "Asia/Kolkata",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-user PII read & users list blocked for non-admin
  await assertFails(sBDb.collection("users").doc(STUDENT_A_UID).get());
  await assertFails(sBDb.collection("users").get());
  await assertFails(teacherDb().collection("users").get());
});

test("Admin can bootstrap, approve users, create courses, assignments, and settings", async () => {
  const aDb = adminDb();
  const now = pastDate();

  await assertSucceeds(
    aDb.collection("admins").doc(ADMIN_UID).set({
      uid: ADMIN_UID,
      email: "octave.tutors@gmail.com",
      createdAt: now,
    })
  );

  await assertSucceeds(
    aDb.collection("courses").doc("crs_math_101").set({
      name: "Linear Algebra",
      description: "Foundations of vectors and matrices",
      subject: "Mathematics",
      durationWeeks: 12,
      status: "ACTIVE",
      assignedTeacherIds: [],
      enrolledStudentIds: [],
      createdByUid: ADMIN_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aDb.collection("teacher_student_assignments").doc("asg_1").set({
      teacherId: TEACHER_UID,
      teacherName: "Prof. Meera Nair",
      studentId: STUDENT_A_UID,
      studentName: "Aarav Sharma",
      courseId: "crs_math_101",
      courseName: "Linear Algebra",
      status: "ACTIVE",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aDb.collection("courses").doc("crs_future").set({
      name: "Future Course",
      description: "Bad clock",
      subject: "Physics",
      durationWeeks: 10,
      status: "ACTIVE",
      assignedTeacherIds: [],
      enrolledStudentIds: [],
      createdByUid: ADMIN_UID,
      createdAt: new Date(Date.now() + 120000),
      updatedAt: new Date(Date.now() + 120000),
    })
  );
});

test("Session scheduling enforces teacher permission and strict student/teacher isolation", async () => {
  await seedTeacherAndStudents(false);
  const now = pastDate();
  const startMs = Date.now() + 3600000;
  const endMs = startMs + 3600000;

  const sessionPayload = {
    title: "Matrices Intro",
    studentId: STUDENT_A_UID,
    studentName: "Aarav Sharma",
    teacherId: TEACHER_UID,
    teacherName: "Prof. Meera Nair",
    courseId: "crs_math_101",
    courseName: "Linear Algebra",
    sessionDate: "2026-12-06",
    startTime: "16:00",
    endTime: "17:00",
    startEpochMillis: startMs,
    endEpochMillis: endMs,
    timeZone: "Asia/Kolkata",
    topic: "Vector spaces",
    meetStatus: "NOT_CONFIGURED",
    status: "SCHEDULED",
    createdByUid: TEACHER_UID,
    createdByRole: "TEACHER",
    createdAt: now,
    updatedAt: now,
  };

  // Teacher without scheduling permission cannot create session
  await assertFails(teacherDb().collection("sessions").doc("ses_1").set(sessionPayload));

  // Enable scheduling for teacher
  await adminDb().collection("users").doc(TEACHER_UID).update({
    canScheduleSessions: true,
    updatedAt: pastDate(1000),
  });

  // Now teacher can create session for themselves
  await assertSucceeds(teacherDb().collection("sessions").doc("ses_1").set(sessionPayload));

  // Query alignment tests: student A can query own sessions, student B cannot read student A's session
  await assertSucceeds(
    studentADb().collection("sessions").where("studentId", "==", STUDENT_A_UID).get()
  );
  await assertFails(studentBDb().collection("sessions").doc("ses_1").get());
  await assertFails(studentBDb().collection("sessions").get());
});

test("Homework workflow enforces tiered permissions (teacher review vs student submit)", async () => {
  await seedTeacherAndStudents(true);
  const now = pastDate();

  await assertSucceeds(
    teacherDb().collection("homework").doc("hw_1").set({
      title: "Matrix Practice Set 1",
      instructions: "Solve problems 1 to 10",
      courseId: "crs_math_101",
      courseName: "Linear Algebra",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Meera Nair",
      studentId: STUDENT_A_UID,
      studentName: "Aarav Sharma",
      dueDate: "2026-12-10",
      dueEpochMillis: Date.now() + 86400000 * 5,
      status: "ASSIGNED",
      maxMarks: 100,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Student A cannot set marks or teacherFeedback
  await assertFails(
    studentADb().collection("homework").doc("hw_1").update({
      marks: 100,
      status: "COMPLETED",
      updatedAt: pastDate(1000),
    })
  );

  // Student A submits valid homework
  await assertSucceeds(
    studentADb().collection("homework").doc("hw_1").update({
      submissionFileName: "solutions.pdf",
      submissionFileType: "application/pdf",
      submissionFileSizeBytes: 245000,
      submissionNotes: "Completed all questions",
      status: "SUBMITTED",
      submittedAt: pastDate(1000),
      updatedAt: pastDate(1000),
    })
  );

  // Student B cannot read or modify Student A's homework
  await assertFails(studentBDb().collection("homework").doc("hw_1").get());

  // Teacher reviews and completes homework
  await assertSucceeds(
    teacherDb().collection("homework").doc("hw_1").update({
      status: "COMPLETED",
      marks: 94,
      teacherFeedback: "Excellent clarity on eigenvalues.",
      reviewedAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );

  // Terminal lock: Student A cannot overwrite COMPLETED homework
  await assertFails(
    studentADb().collection("homework").doc("hw_1").update({
      submissionFileName: "tampered.pdf",
      status: "SUBMITTED",
      updatedAt: pastDate(100),
    })
  );
});

test("Audit logs are append-only and strictly admin-readable", async () => {
  const now = pastDate();
  await assertSucceeds(
    studentADb().collection("audit_logs").doc("aud_1").set({
      actorUid: STUDENT_A_UID,
      actorEmail: "studenta@example.com",
      actorRole: "STUDENT",
      action: "HOMEWORK_SUBMITTED",
      affectedRecord: "homework/hw_1",
      details: "Uploaded PDF",
      createdAt: now,
    })
  );

  await assertFails(studentADb().collection("audit_logs").get());
  await assertFails(teacherDb().collection("audit_logs").get());
  await assertSucceeds(adminDb().collection("audit_logs").get());
  await assertFails(
    adminDb().collection("audit_logs").doc("aud_1").update({ details: "Tampered" })
  );
  await assertFails(adminDb().collection("audit_logs").doc("aud_1").delete());
});

test("Announcements isolate teacher-only posts from students", async () => {
  const now = pastDate();
  await assertSucceeds(
    adminDb().collection("announcements").doc("ann_teachers").set({
      title: "Faculty Sync",
      body: "Internal teachers meeting on Friday.",
      audience: "TEACHERS",
      authorUid: ADMIN_UID,
      authorName: "Octave Admin",
      targetUids: [TEACHER_UID],
      readByUids: [ADMIN_UID],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    teacherDb().collection("announcements").where("targetUids", "array-contains", TEACHER_UID).get()
  );
  await assertFails(studentADb().collection("announcements").doc("ann_teachers").get());
});
