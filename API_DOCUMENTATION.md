# SmartHire Backend — API Documentation

> **Base URL:** `http://localhost:8080/api/v1` (Swagger UI in dev: `http://localhost:8080/swagger-ui.html`, disabled in `prod`)
>
> **Auth:** JWT Bearer token in `Authorization: Bearer <accessToken>` header (unless marked 🔓 Public).
>
> **Response wrapper:** Most endpoints return the standard `ApiResponse<T>` envelope:
>
> ```json
> {
>   "success": true,
>   "code": "SUCCESS",
>   "message": "optional message",
>   "data": { ... },
>   "timestamp": "2026-01-01T00:00:00",
>   "errors": { "field": "message" }
> }
> ```

---

## Table of Contents

1. [Enums Reference](#1-enums-reference)
2. [Health (`/api/v1/health`)](#2-health)
3. [Auth (`/api/v1/auth`)](#3-auth)
4. [User Profile (`/api/v1/users`)](#4-user-profile)
5. [Candidate Profile & Resume (`/api/v1/candidate/profile`)](#5-candidate-profile--resume)
6. [CV Builder (`/api/v1/cv-builder`)](#6-cv-builder)
7. [Company (`/api/v1/companies`)](#7-company)
8. [Jobs (`/api/v1/jobs`) & Public Jobs (`/api/v1/public/jobs`)](#8-jobs--public-jobs)
9. [Applications (`/api/v1/applications`) & Employer Pipeline (`/api/v1/employer/jobs`)](#9-applications--employer-pipeline)
10. [Interviews (`/api/v1/interviews`)](#10-interviews)
11. [Onboarding (`/api/v1/onboarding`) & Onboarding Documents (`/api/v1/onboarding-documents`)](#11-onboarding--onboarding-documents)
12. [AI Services (`/api/v1/ai`)](#12-ai-services)
13. [Notifications (`/api/v1/notifications`) & WebSocket STOMP (`/ws`)](#13-notifications--websocket-stomp)
14. [Dashboards & CSV Reports (`/api/v1/dashboard`, `/api/v1/admin`)](#14-dashboards--csv-reports)

---

## 1. Enums Reference

| Enum | Values |
| :--- | :--- |
| `Role` | `CANDIDATE`, `HR`, `ADMIN` |
| `Gender` | `MALE`, `FEMALE`, `OTHER` |
| `JobType` | `FULL_TIME`, `PART_TIME`, `CONTRACT`, `INTERNSHIP` |
| `JobLevel` | `INTERN`, `JUNIOR`, `MID`, `SENIOR`, `LEAD`, `MANAGER` |
| `JobStatus` | `DRAFT`, `OPEN`, `CLOSED` |
| `ApplicationStage` | `APPLIED`, `SCREENING`, `INTERVIEW`, `OFFER`, `HIRED`, `REJECTED` |
| `InterviewStatus` | `SCHEDULED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED` |
| `CompanySize` | `STARTUP`, `SMALL`, `MEDIUM`, `LARGE`, `ENTERPRISE` |
| `SkillType` | `MUST_HAVE`, `NICE_TO_HAVE` |
| `CvFileType` | `PDF`, `DOCX` |
| `CvSource` | `UPLOAD`, `BUILDER` |
| `ProficiencyLevel` | `BEGINNER`, `INTERMEDIATE`, `ADVANCED`, `EXPERT` |
| `DocumentType` | `ID_FRONT`, `ID_BACK`, `DEGREE`, `HEALTH_CHECK`, `PORTRAIT`, `BANK_INFO` |
| `VerificationStatus` | `PENDING`, `VERIFIED`, `REJECTED` |

---

## 2. Health

- `GET /api/v1/health` 🔓 Public — Service liveness check.

---

## 3. Auth

> Rate-limited endpoints (`AuthRateLimitInterceptor`): `/register`, `/login`, `/refresh-token`, `/forgot-password`, `/verify-reset-token`, `/reset-password`, `/oauth/exchange` (returns HTTP `429` JSON `ApiResponse` when exceeded).

### `POST /api/v1/auth/register` 🔓 Public
Register a new `CANDIDATE` or `HR` account.

```json
{
  "email": "user@example.com",
  "password": "string (required, 6-100 chars)",
  "fullName": "John Doe (required, max 150)",
  "phone": "string (optional)",
  "role": "CANDIDATE | HR"
}
```

**Response (`201 Created`):**
```json
{
  "success": true,
  "code": "SUCCESS",
  "message": "Registration successful",
  "data": {
    "accessToken": "jwt-access-token",
    "refreshToken": "jwt-refresh-token",
    "tokenType": "Bearer",
    "userId": 1,
    "email": "user@example.com",
    "fullName": "John Doe",
    "role": "CANDIDATE",
    "isOnboarded": false
  }
}
```

### `POST /api/v1/auth/login` 🔓 Public
Authenticate with `email` and `password`. Returns `AuthResponse`.

### `POST /api/v1/auth/refresh-token` 🔓 Public
Body: `{ "refreshToken": "..." }`. Rotates and returns a new `AuthResponse`.

### `POST /api/v1/auth/logout`
Authenticated. Revokes the submitted `refreshToken` owned by the current user.

### `POST /api/v1/auth/forgot-password` 🔓 Public
Body: `{ "email": "user@example.com" }`. Always returns uniform `200 OK` regardless of account existence.

### `GET /api/v1/auth/verify-reset-token?token=...` 🔓 Public
Validates whether a password reset token exists, is unused, and has not expired without exposing email or user information. Returns `200 OK` (`ApiResponse<Void>`) if valid or `400 Bad Request` if invalid/used/expired. Rate-limited.

### `POST /api/v1/auth/reset-password` 🔓 Public
Body: `{ "token": "...", "newPassword": "..." }`.

### `POST /api/v1/auth/change-password`
Authenticated. Changes current user's password.

### `GET /api/v1/auth/me`
Authenticated. Returns current authenticated user info.

### GitHub OAuth2 Flow 🔓 Public
1. `GET /api/v1/auth/github` (legacy alias: `GET /api/auth/github`) — Sets `HttpOnly; SameSite=Lax` cookie `oauth_state` and redirects `302` to GitHub authorize URL.
2. `GET /api/v1/auth/github/callback` (legacy alias: `GET /api/auth/github/callback`) — Validates `state` against cookie, issues a 60-second one-time code, and redirects to `${FRONTEND_URL}/oauth/github-success?code=<one-time-code>` (tokens are never placed in query strings).
3. `POST /api/v1/auth/oauth/exchange` — Body: `{ "code": "<one-time-code>" }`. Atomically consumes the code once and returns `AuthResponse`.

---

## 4. User Profile

> Requires authentication.

- `GET /api/v1/users/me` — Get current user profile.
- `PUT /api/v1/users/me` — Update `fullName`, `phone`.
- `POST /api/v1/users/me/avatar` (`multipart/form-data`, field `file`) — Upload avatar image (magic-byte validated: JPEG/PNG/WebP).

---

## 5. Candidate Profile & Resume

> Requires `CANDIDATE` role.

- `GET /api/v1/candidate/profile` — Get candidate profile.
- `POST /api/v1/candidate/profile` — Create candidate profile.
- `PUT /api/v1/candidate/profile` — Update candidate profile.
- `GET|POST /api/v1/candidate/profile/educations`, `PUT|DELETE /api/v1/candidate/profile/educations/{id}`
- `GET|POST /api/v1/candidate/profile/experiences`, `PUT|DELETE /api/v1/candidate/profile/experiences/{id}`
- `GET|POST /api/v1/candidate/profile/projects`, `PUT|DELETE /api/v1/candidate/profile/projects/{id}`
- `GET|POST /api/v1/candidate/profile/skills`, `PUT|DELETE /api/v1/candidate/profile/skills/{id}`

### CV File Management (`/api/v1/candidate/profile/cv-files`)
> Uploads validate real magic bytes (`%PDF-` for PDF; ZIP with `[Content_Types].xml` + `word/document.xml` for DOCX). Direct `/uploads/cv/**` static access is denied; files are downloaded only via authenticated endpoints with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`.

- `POST /api/v1/candidate/profile/cv-files` (`multipart/form-data`: `file`, optional `source=UPLOAD|BUILDER`)
- `GET /api/v1/candidate/profile/cv-files`
- `GET /api/v1/candidate/profile/cv-files/{id}`
- `PUT /api/v1/candidate/profile/cv-files/{id}/primary`
- `DELETE /api/v1/candidate/profile/cv-files/{id}`
- `GET /api/v1/candidate/profile/cv-files/{id}/download`

---

## 6. CV Builder

> Requires authentication (owner-checked).

- `GET /api/v1/cv-builder` — Get current candidate's primary CV Builder data.
- `POST /api/v1/cv-builder` — Save/create CV Builder data.
- `GET /api/v1/cv-builder/{cvFileId}` — Get CV Builder data for a specific CV owned by current user.
- `PUT /api/v1/cv-builder/{cvFileId}` — Update CV Builder data for a specific CV owned by current user.

---

## 7. Company

- `GET /api/v1/companies` 🔓 Public — List companies.
- `GET /api/v1/companies/{id}` 🔓 Public — Get company details.
- `GET /api/v1/companies/my` (`HR` / `ADMIN`) — List companies owned by current user.
- `POST /api/v1/companies` (`HR` / `ADMIN`) — Create company.
- `PUT /api/v1/companies/{id}` (`HR` / `ADMIN`, owner) — Update company.
- `POST /api/v1/companies/{id}/logo` (`HR` / `ADMIN`, owner, `multipart/form-data`: `file`) — Upload logo (JPEG/PNG/WebP).
- `POST /api/v1/companies/{id}/cover` (`HR` / `ADMIN`, owner, `multipart/form-data`: `file`) — Upload cover (JPEG/PNG/WebP).
- `DELETE /api/v1/companies/{id}` (`HR` / `ADMIN`, owner) — Delete company.

---

## 8. Jobs & Public Jobs

### HR Job Management (`/api/v1/jobs`)
- `POST /api/v1/jobs` (`HR` / `ADMIN`) — Create job.
- `GET /api/v1/jobs/{id}` (Authenticated) — Get job by ID.
- `GET /api/v1/jobs/my` (Authenticated) — List jobs created by current user.
- `GET /api/v1/jobs/company/{companyId}` (Authenticated) — List jobs of a company.
- `PUT /api/v1/jobs/{id}` (`HR` / `ADMIN`, owner) — Update job.
- `PATCH /api/v1/jobs/{id}/status` (`HR` / `ADMIN`, owner) — Change status (`DRAFT` / `OPEN` / `CLOSED`).
- `DELETE /api/v1/jobs/{id}` (`HR` / `ADMIN`, owner) — Delete job.

### Public Jobs (`/api/v1/public/jobs`) 🔓 Public
- `GET /api/v1/public/jobs` — Search/filter `OPEN` jobs with optional pagination:
  - Query params: `keyword`, `location`, `jobLevel`, `jobType`, `salaryMin`, `salaryMax`, `page` (default `0`), `size` (default `50`, max `100`).
  - Body: `ApiResponse<List<JobResponse>>`.
  - Pagination response headers (CORS-exposed): `X-Total-Count`, `X-Total-Pages`, `X-Page`, `X-Page-Size`.
- `GET /api/v1/public/jobs/{id}` — Get detail of an `OPEN` job (`404` for `DRAFT`/`CLOSED`).

---

## 9. Applications & Employer Pipeline

### Candidate & Core Applications (`/api/v1/applications`)
- `POST /api/v1/applications/apply` (`CANDIDATE`) — Apply to an `OPEN` job with own `cvFileId`.
- `GET /api/v1/applications/me` (`CANDIDATE`) — List candidate's applications.
- `DELETE /api/v1/applications/{id}` (`CANDIDATE`, owner, `APPLIED` stage only) — Withdraw application.
- `GET /api/v1/applications/{id}` (Authenticated: applicant, job-owning HR, or ADMIN) — Returns application details (`companyName`, `currentStage`, `appliedAt`, `updatedAt`) including chronological stage transition `history[]` (`id`, `fromStage`, `toStage`, `note`, `createdAt`, `changedByName`).
- `GET /api/v1/applications/job/{jobId}?stage=...` (`HR` / `ADMIN`, job owner).
- `PATCH /api/v1/applications/{id}/stage` (`HR` / `ADMIN`, job owner) — Change stage + emit WebSocket & notification.

### Employer Applicant Management & Smart Filter (`/api/v1/employer/jobs`)
> Requires `HR` or `ADMIN` owning the job/company.

- `GET /api/v1/employer/jobs/applications/all` — List all applications across employer's jobs.
- `GET /api/v1/employer/jobs/{jobId}/applicants` — Paginated applicant list (`page`, `size`, `search`, `sortBy`).
- `GET /api/v1/employer/jobs/{jobId}/applicants/{applicantId}` — Applicant detail (runs AI match outside DB transaction if missing).
- `GET /api/v1/employer/jobs/{jobId}/applicants/{applicantId}/cv` — Authenticated private CV download (`attachment`, `nosniff`).
- `PATCH /api/v1/employer/jobs/{jobId}/applicants/{applicantId}/stage` — Update applicant stage.
- `POST /api/v1/employer/jobs/{jobId}/applicants/{applicantId}/notes` — Add internal HR note.
- `POST /api/v1/employer/jobs/{jobId}/applicants/{applicantId}/re-analyze` — Re-run AI CV–JD analysis.
- `POST /api/v1/employer/jobs/{jobId}/smart-filter` — Run 2-phase Gemini Smart Filter (AI calls executed outside DB transactions).
- `GET /api/v1/employer/jobs/{jobId}/smart-filter/{sessionId}` — Get Smart Filter session results.
- `GET /api/v1/employer/jobs/{jobId}/smart-filter/history` — List Smart Filter history for a job.

---

## 10. Interviews

- `POST /api/v1/interviews` (`HR` / `ADMIN`, job owner) — Schedule interview & email candidate.
- `GET /api/v1/interviews/{id}` (Authenticated: creator, applicant, job owner, or ADMIN).
- `GET /api/v1/interviews/application/{applicationId}` (Authenticated, authorized).
- `GET /api/v1/interviews/my` (Authenticated) — List interviews created by current user.
- `PUT /api/v1/interviews/{id}` (`HR` / `ADMIN`, owner) — Update interview room.
- `PATCH /api/v1/interviews/{id}/status` (`HR` / `ADMIN`, owner) — Body `{ "status": "SCHEDULED|IN_PROGRESS|COMPLETED|CANCELLED" }`.
- `DELETE /api/v1/interviews/{id}` (`HR` / `ADMIN`, owner) — Delete interview room.
- `GET /api/v1/interviews/application/{applicationId}/generate-questions` (`HR` / `ADMIN`, job owner) — Generate AI interview questions.
- `POST /api/v1/interviews/evaluate-answer` (Authenticated) — Body `{ "jobTitle", "question", "answer" }`. Evaluate virtual interview answer.

---

## 11. Onboarding & Onboarding Documents

### Candidate Onboarding (`/api/v1/onboarding`)
> Requires authentication.

- `POST /api/v1/onboarding/upload-cv` (`multipart/form-data`: `file`) — Upload CV for onboarding & initialize parse record.
- `GET /api/v1/onboarding/parse-status/{cv_file_id}` — Owner-checked. Runs/returns AI CV parsing outside DB transaction.
- `POST /api/v1/onboarding/complete` — **Idempotent**: marks user onboarded and upserts profile fields without duplicating existing skills, experiences, or educations on repeated calls.

### Onboarding Documents (`/api/v1/onboarding-documents`)
> Direct `/uploads/onboarding_docs/**` static access is denied.

- `POST /api/v1/onboarding-documents/application/{applicationId}` (`CANDIDATE`/`HR`/`ADMIN`, authorized; `multipart/form-data`: `file`, `type`) — Upload document (magic-byte validated); runs FPT AI CCCD OCR outside DB transaction for `ID_FRONT`/`ID_BACK`.
- `GET /api/v1/onboarding-documents/application/{applicationId}` (`CANDIDATE`/`HR`/`ADMIN`, authorized).
- `GET /api/v1/onboarding-documents/{id}/download` (`CANDIDATE`/`HR`/`ADMIN`, authorized; `attachment`, `nosniff`).
- `PUT /api/v1/onboarding-documents/{id}/status` (`HR`/`ADMIN`, job owner) — Approve/reject document.

---

## 12. AI Services

- `POST /api/v1/ai/cv-jd-match` — Trigger CV–JD match for an `applicationId` (owner/HR/ADMIN checked; AI runs outside DB transaction).
- `GET /api/v1/ai/cv-jd-match/{applicationId}` — Get match result.
- `GET /api/v1/ai/cv-jd-match/job/{jobId}` — Get all match results for a job (`HR`/`ADMIN`, owner).
- `POST /api/v1/ai/cv-jd-match/{applicationId}/re-analyze` — Force re-analyze CV–JD match.
- `POST /api/v1/ai/cv-review/{cvFileId}` — Trigger AI CV review (owner/ADMIN; AI runs outside DB transaction).
- `GET /api/v1/ai/cv-review/{cvFileId}` — Get latest CV review.
- `POST /api/v1/ai/cv-review/{cvFileId}/optimize` — Trigger AI CV optimization (owner/ADMIN; AI runs outside DB transaction).

---

## 13. Notifications & WebSocket STOMP

### REST (`/api/v1/notifications`)
- `GET /api/v1/notifications?page=0&size=20&unreadOnly=false` (size capped at 100) — Paginated notifications; pass `unreadOnly=true` to filter unread notifications at query level.
- `GET /api/v1/notifications/unread-count` — Unread count.
- `PATCH /api/v1/notifications/{id}/read` — Mark notification as read (owner-checked).
- `PATCH /api/v1/notifications/read-all` — Mark all notifications as read.

### WebSocket STOMP (`/ws`, SockJS enabled)
- `CONNECT` requires `Authorization: Bearer <accessToken>` native STOMP header; invalid/expired tokens or disabled accounts are rejected.
- `SUBSCRIBE` authorization (`WebSocketAuthInterceptor`):
  - `/user/queue/notifications` — Allowed (resolved by Spring to the authenticated user).
  - `/user/{userId}/queue/notifications` — Allowed **only** when `{userId}` matches the authenticated user's ID.
  - `/topic/jobs/{jobId}/applications` — Allowed **only** for `ADMIN` or `HR` owning the job/company.
  - All other `/user/**`, `/topic/**`, `/queue/**` destinations are denied.

---

## 14. Dashboards & CSV Reports

- `GET /api/v1/dashboard/candidate/overview` (`CANDIDATE` / `ADMIN`) — Candidate stats, stage breakdown, upcoming interviews, profile completeness.
- `GET /api/v1/dashboard/hr/overview` (`HR` / `ADMIN`) — HR hiring funnel, weekly trend, top jobs, pass rates, recent activity.
- `GET /api/v1/dashboard/hr/jobs/{jobId}/stats` (`HR` owner / `ADMIN`) — Per-job aggregated funnel stats.
- `GET /api/v1/dashboard/reports/applications/csv` (`HR` / `ADMIN`) — Export HR applications CSV (formula-injection protected).
- `GET /api/v1/dashboard/reports/jobs/csv` (`HR` / `ADMIN`) — Export HR jobs CSV (formula-injection protected).
- `GET /api/v1/admin/dashboard/overview` (`ADMIN`) — Platform-wide aggregated overview.
- `GET /api/v1/admin/reports/applications/csv` (`ADMIN`) — Export all applications CSV.
- `GET /api/v1/admin/reports/jobs/csv` (`ADMIN`) — Export all jobs CSV.

### Admin User Management (`/api/v1/admin/users`) — `ADMIN` only
- `GET /api/v1/admin/users?page=0&size=20&keyword=...&role=CANDIDATE|HR|ADMIN&active=true|false` — Paginated user listing with optional search/filter (never returns `passwordHash` or tokens).
- `GET /api/v1/admin/users/{id}` — Get user details by ID.
- `PATCH /api/v1/admin/users/{id}/toggle-active` — Lock or unlock a user account (self-deactivation blocked; revokes all active refresh tokens when locking).
- `PATCH /api/v1/admin/users/{id}/role` — Body `{ "role": "CANDIDATE | HR | ADMIN" }`. Update user role (self-demotion blocked).
