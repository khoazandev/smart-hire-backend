<div align="center">
  <img src="docs/smarthire_backend_banner.png" alt="SmartHire Backend Banner" width="100%" />

  # SmartHire Backend

  **REST & WebSocket API powering the SmartHire Applicant Tracking System (ATS) — combining Spring Security, multi-provider AI CV/OCR workflows, and real-time hiring pipelines.**

  [![CI](https://github.com/khoazandev/smart-hire-backend/actions/workflows/ci.yml/badge.svg)](https://github.com/khoazandev/smart-hire-backend/actions/workflows/ci.yml)
  ![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
  ![Spring Boot 4.0.10](https://img.shields.io/badge/Spring%20Boot-4.0.10-6DB33F?logo=springboot&logoColor=white)
  ![MySQL](https://img.shields.io/badge/MySQL-8+-4479A1?logo=mysql&logoColor=white)

  [Live Frontend Demo (Static Mock Mode)](https://khoazandev.github.io/smart-hire-web/) · [Frontend Repository (`smart-hire-web`)](https://github.com/khoazandev/smart-hire-web) · [Architecture Guide](BACKEND_ARCHITECTURE.md) · [API Reference](API_DOCUMENTATION.md)
</div>

> **Demo Note:** The [live frontend demo](https://khoazandev.github.io/smart-hire-web/) is a static deployment running in **mock mode** and does not call a live backend server.

<!-- TODO: screenshots (Swagger UI, recruitment pipeline API flow) -->

---

## Key Features

- **Authentication & RBAC**: Local email/password (BCrypt) and GitHub OAuth2 sign-in, stateless JWT access tokens + refresh token rotation, SMTP password recovery, and role-based access control (`CANDIDATE`, `HR`, `ADMIN`) enforced at URL, method (`@PreAuthorize`), and service ownership layers.
- **Candidate Portal & CV Management**: Candidate profile & resume sections (education, experience, skills, projects), structured CV Builder, PDF/DOCX upload & versioning with local text extraction (Apache PDFBox & Apache POI).
- **Employer & Recruitment Pipeline**: Company profiles, HR job CRUD (`DRAFT` / `OPEN` / `CLOSED`), public job search & filtering, candidate application tracking, multi-stage hiring pipeline with history & internal notes, and interview scheduling.
- **AI-Assisted Recruitment & Onboarding**:
  - CV parsing, CV–JD matching & scoring, CV review, and virtual interview question/answer evaluation via **Ollama** (`OllamaClient`).
  - AI candidate filtering & ranking via **Google Gemini SDK** (`GeminiClient`).
  - Vietnamese ID card (CCCD) OCR cross-check during candidate onboarding via **FPT AI IDR** (`FptAiClient`).
- **Real-Time Notifications & Reporting**: Authenticated STOMP/SockJS WebSocket notifications (`/ws`), in-app & Gmail SMTP notifications, role-specific dashboards (Candidate / HR / Admin), and CSV report exports.
- **Dev-Only API Docs**: Interactive Swagger UI (`/swagger-ui.html`) and OpenAPI spec (`/v3/api-docs`) via SpringDoc, automatically disabled in the `prod` profile.

---

## Architecture

The codebase uses a **Package-by-Feature** layout under `src/main/java/com/smarthire/backend/` to keep each business domain self-contained (`controller/`, `service/`, `repository/`, `entity/`, `dto/`):

```text
com.smarthire.backend
├── core/            # SecurityConfig, JwtAuthenticationFilter, WebSocketAuthInterceptor,
│                    # AuthRateLimitInterceptor, SwaggerConfig (!prod), StartupValidator, GlobalExceptionHandler
├── features/        # 11 domain modules: auth, candidate, company, job, application,
│                    # interview, cv, onboarding, notification, dashboard, report
├── infrastructure/  # ai (Gemini, Ollama, FPT AI, PDFBox/POI), storage (FileStorageService), database seeders
└── shared/          # ApiResponse, RealtimeEvent, enums, constants, EmailService
```

```mermaid
flowchart LR
    Client["smart-hire-web (Next.js)"]

    subgraph Security["Security & Transport Layer"]
        CORS["SecurityConfig (CORS + RBAC)"]
        RL["AuthRateLimitInterceptor"]
        JWT["JwtAuthenticationFilter"]
        WSAuth["WebSocketAuthInterceptor (STOMP JWT)"]
    end

    subgraph App["Spring Boot 4 (Package-by-Feature)"]
        Ctrl["REST Controllers & STOMP Broker (/ws)"]
        Svc["Domain Services (11 Feature Modules)"]
        Repo["Spring Data JPA Repositories"]
    end

    subgraph Infra["Infrastructure & External Services"]
        DB[("MySQL 8+ (H2 in tests)")]
        FS["Local File Storage (Private CV & Onboarding Docs)"]
        AI["AI Clients (Ollama / Gemini / FPT AI)"]
        Mail["Gmail SMTP"]
        GH["GitHub OAuth2"]
    end

    Client -->|"HTTPS / REST"| CORS --> RL --> JWT --> Ctrl
    Client -->|"WS / STOMP"| WSAuth --> Ctrl
    Ctrl --> Svc --> Repo --> DB
    Svc --> FS
    Svc --> AI
    Svc --> Mail
    Svc --> GH
```

---

## Tech Stack

| Layer | Technologies |
| :--- | :--- |
| **Runtime & Framework** | Java 17, Spring Boot 4.0.10, Spring Web MVC, Spring Validation, Spring WebSocket (STOMP/SockJS), Spring Mail |
| **Security & Auth** | Spring Security, JJWT 0.13.0, BCrypt, GitHub OAuth2 (state cookie + one-time code exchange) |
| **Persistence** | MySQL 8+ (`mysql-connector-j`), Spring Data JPA / Hibernate, H2 (MySQL compatibility mode for tests) |
| **AI & Document Parsing** | Google GenAI SDK (`google-genai` 2.9.0), Ollama HTTP API, FPT AI IDR API, Apache PDFBox 3.0.8, Apache POI 6.0.0 |
| **API Docs & Tooling** | SpringDoc OpenAPI 3.0.3 (dev only), Maven Wrapper (`mvnw`), `springboot4-dotenv` (5.1.0), Lombok, Multi-stage Temurin 17 `Dockerfile`, Docker Compose (MySQL 8), GitHub Actions CI |

---

## Technical Highlights & Engineering Trade-Offs

1. **Layered Authorization & IDOR Prevention**: URL-level RBAC in `SecurityConfig` is paired with `@PreAuthorize` annotations and service-layer ownership checks across applications, employer pipelines, interviews, onboarding documents, and CV downloads so candidates and HRs cannot read or mutate another tenant's records.
2. **Hardened GitHub OAuth2 Without Token-in-URL Leaks**: `OAuthFlowService` binds a random `HttpOnly`/`SameSite=Lax` state cookie verified in constant time (`MessageDigest.isEqual`) and redirects the browser with a 60-second single-use code exchanged via `POST /api/v1/auth/oauth/exchange` rather than placing JWTs in query strings. *Trade-off*: pending exchange codes and auth rate-limit windows use bounded in-memory `ConcurrentHashMap` stores (5,000 codes / 10,000 IPs) — minimal operational footprint for single-instance deployment, designed to move to Redis when horizontally scaling.
3. **Private Document Isolation & Magic-Byte Validation**: `WebConfig` and `SecurityConfig` deny direct static serving of `/uploads/cv/**` and `/uploads/onboarding_docs/**`; sensitive files are streamed only via authenticated endpoints with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`. `FileStorageService` verifies file magic bytes (and caps DOCX ZIP entries at 1,000) instead of trusting client-supplied MIME types.
4. **Authenticated & Topic-Authorized WebSockets + Non-Transactional AI Calls**: `WebSocketAuthInterceptor` validates JWTs on STOMP `CONNECT`, enforces ownership on `SUBSCRIBE` (`/user/{userId}/queue/notifications` restricted to self; `/topic/jobs/{jobId}/applications` restricted to job-owning HR/ADMIN), and rejects unauthenticated `SEND` frames. Long-running AI calls (Ollama, Gemini, FPT AI) execute outside `@Transactional` boundaries using short `TransactionTemplate` read/write blocks so HikariCP connections are never held during LLM latency. In `prod`, `application-prod.properties`, `@Profile("!prod")` on `SwaggerConfig`, and `StartupValidator` disable Swagger/OpenAPI, turn off dev seeders, drop localhost CORS defaults, and abort startup if `spring.jpa.hibernate.ddl-auto` is set to `update` or `create`.
5. **Security Regression Tests & Export Hygiene**: `ReportExportServiceImpl` neutralizes CSV formula injection prefixes (`=`, `+`, `-`, `@`, `\t`, `\r`), `EmailTemplates` escapes user-supplied HTML, and `AuthController`/`AuthServiceImpl` return uniform rate-limited responses on forgot-password to prevent account enumeration — all guarded by 17 targeted tests in `SecurityHardeningTest`.

---

## My Contributions & Team

This is a collaborative group project. Companion frontend repository: **[khoazandev/smart-hire-web](https://github.com/khoazandev/smart-hire-web)**.

### My Contributions — Lê Văn Khoa ([`@khoazandev`](https://github.com/khoazandev))

Verified via `git log` on `main` (**66 total commits / 36 non-merge commits** out of 149 total / 82 non-merge commits):

- **Security, Auth & Production Hardening (`core/security`, `core/config`, `features/auth`)**: Implemented Spring Security & RBAC (`BE005`), user profile API (`BE006`), password recovery + SMTP email integration (`BE008`, `ADV001`), global exception handling (`BE009`), GitHub OAuth2 state/one-time-exchange hardening, auth rate limiting, WebSocket STOMP JWT enforcement, private file download protection, `StartupValidator`, dev-only Swagger lockout, `SecurityHardeningTest`, and SHA-pinned GitHub Actions CI.
- **Employer & Recruitment APIs (`features/company`, `features/job`, `features/application`, `features/interview`)**: Built company management (`BE010`), HR job management (`BE011`), public job search/listing (`BE012`), HR application & pipeline stage management (`BE013`/`BE014`), interview scheduling (`BE015`), and candidate apply-job API wiring (`BE020`).
- **Onboarding, Storage, Dashboards & Reporting (`features/onboarding`, `infrastructure/storage`, `features/dashboard`, `features/report`, `shared/service`)**: Built avatar/file storage with magic-byte validation (`BE007`), onboarding document verification with FPT AI CCCD OCR, email notification service (`BE024`), HR & Admin dashboard APIs (`BE025`/`BE026`), CSV report exports with formula-injection protection (`BE027`), dev data seeders, and Docker setup.

### Team Members

- **[`@khoazandev`](https://github.com/khoazandev)** (Lê Văn Khoa) — Security & Auth, Employer/HR APIs, Onboarding & FPT AI, Dashboards, Reporting, CI & Hardening
- **[`@ttadev24`](https://github.com/ttadev24)** (Trần Tuấn Anh) — Auth & Security foundation, Gemini AI filtering/review, Application & CV workflows
- **[`@TanDatVK`](https://github.com/TanDatVK)** (Trần Tấn Đạt) — Candidate profile/resume/CV versioning, WebSocket STOMP & in-app notifications, CV–JD matching, Candidate dashboard
- **Nguyen Huu Ngu Binh** — CV Builder, Candidate apply & tracking APIs, Ollama AI integration (CV parsing, matching, review, virtual interview)
- **Trần Văn Bắc** — Dashboard & password-reset integration fixes

---

## Running Locally

### Prerequisites

- **Java 17** (Temurin / OpenJDK)
- **MySQL 8+** (auto-creates `smart_hire` on first boot in default dev profile, or initialize via `database/schema.sql`)
- Optional for AI/OAuth features: **Ollama** (`http://localhost:11434`), **Gemini API key**, **FPT AI API key**, **GitHub OAuth App**, **Gmail App Password**

### 1. Configure Environment Variables

Copy `.env.example` to `.env` (loaded automatically via `springboot4-dotenv`) and set your local values:

```bash
cp .env.example .env
```

| Variable | Purpose | Default / Example |
| :--- | :--- | :--- |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | MySQL host, port, database name | `127.0.0.1`, `3306`, `smart_hire` |
| `DB_USERNAME`, `DB_PASSWORD` | MySQL credentials | `root`, `<your_password>` |
| `JWT_SECRET` | Secret for signing JWTs (min 32 bytes / 64 chars recommended) | Required |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Gmail SMTP credentials for notifications & password reset | Optional in local dev |
| `GEMINI_API_KEY` | Google Gemini API key for AI candidate filtering | Optional |
| `FPT_AI_API_KEY` | FPT AI IDR API key for CCCD OCR verification | Optional |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET`, `GITHUB_REDIRECT_URI` | GitHub OAuth2 app credentials | Optional |
| `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS` | Allowed frontend origin(s) for CORS & OAuth redirects | `http://localhost:3000` |
| `APP_SEED_ENABLED`, `APP_SEED_PASSWORD` | Enable dev seed accounts (`false` by default; random password logged if omitted) | `false` |

### 2. Start the Server

```bash
# macOS / Linux
./mvnw spring-boot:run

# Windows PowerShell
.\mvnw.cmd spring-boot:run
```

- Base URL: `http://localhost:8080/api/v1`
- Health check: `GET http://localhost:8080/api/v1/health`
- Swagger UI (dev only): `http://localhost:8080/swagger-ui.html` (disabled when running with `--spring.profiles.active=prod`)

### Production Container Build

A multi-stage Eclipse Temurin 17 `Dockerfile` (non-root `spring` user, `SPRING_PROFILES_ACTIVE=prod`) is included:

```bash
docker build -t smart-hire-backend .
```

> Note: Production mode (`--spring.profiles.active=prod`) enforces `ddl-auto=validate`, disables Swagger/OpenAPI and seeders, and requires explicit `CORS_ALLOWED_ORIGINS` and `FRONTEND_URL`.

---

## Testing & Quality

Tests run against an isolated in-memory **H2 database in MySQL compatibility mode** (`src/test/resources/application-test.properties`), requiring no external database or third-party API keys:

```bash
# macOS / Linux (same command as .github/workflows/ci.yml)
./mvnw -B test

# Windows PowerShell
.\mvnw.cmd -B test
```

**Test Suite (27 tests across 4 classes):**

- `SmartHireBackendApplicationTests` (1 test) — Spring Boot 4.0.10 application context startup check (H2 MySQL mode, SpringDoc 3.0.3, JPA repositories).
- `AuthServiceImplTest` (2 tests) — User registration token issuance and duplicate-email conflict handling.
- `SecurityHardeningTest` (17 tests) — Role & ownership/IDOR checks, upload magic-byte & DOCX ZIP validation, authenticated download headers, GitHub OAuth state & one-time exchange code flow, STOMP WebSocket JWT enforcement, rate-limited uniform forgot-password responses, CSV formula injection neutralization, HTML email escaping, prod Swagger lockout, and safe database seeder defaults.
- `UpgradeRound5Test` (7 tests) — STOMP `SUBSCRIBE` user/topic authorization, AI calls executing outside DB transactions, idempotent `POST /api/v1/onboarding/complete`, DB aggregation & public job pagination headers, and Java 17 smoke tests for PDFBox 3.0.8, Apache POI 6.0.0, and Jackson 3.

**CI Pipeline:** `.github/workflows/ci.yml` runs `./mvnw -B test` on Temurin JDK 17 for every push and pull request using SHA-pinned GitHub Actions (`actions/checkout`, `actions/setup-java`).
