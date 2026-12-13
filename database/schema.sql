-- ============================================================
-- SmartHire Database Schema — MySQL 8+ (Synced with JPA Entities)
-- ============================================================

CREATE DATABASE IF NOT EXISTS smart_hire
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE smart_hire;

-- ============================================================
-- MODULE 0: CORE PLATFORM (Auth & RBAC)
-- ============================================================

CREATE TABLE IF NOT EXISTS users (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    email           VARCHAR(255)    NOT NULL,
    password_hash   VARCHAR(255)    NOT NULL,
    role            VARCHAR(50)     NOT NULL DEFAULT 'CANDIDATE',
    full_name       VARCHAR(150)    NOT NULL,
    phone           VARCHAR(20)     NULL,
    avatar_url      VARCHAR(500)    NULL,
    github_id       VARCHAR(255)    NULL,
    auth_provider   VARCHAR(20)     NOT NULL DEFAULT 'LOCAL',
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    is_onboarded    BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email),
    UNIQUE KEY uk_users_github_id (github_id),
    INDEX idx_users_role (role),
    INDEX idx_users_is_active (is_active)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    user_id         BIGINT          NOT NULL,
    token           VARCHAR(512)    NOT NULL,
    expires_at      DATETIME(6)     NOT NULL,
    is_revoked      BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_refresh_tokens_token (token),
    INDEX idx_refresh_tokens_user_id (user_id),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    user_id         BIGINT          NOT NULL,
    token           VARCHAR(255)    NOT NULL,
    expires_at      DATETIME(6)     NOT NULL,
    is_used         BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_password_reset_tokens_token (token),
    INDEX idx_password_reset_tokens_user (user_id),
    CONSTRAINT fk_password_reset_tokens_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- MODULE 1: CANDIDATE PORTAL
-- ============================================================

CREATE TABLE IF NOT EXISTS candidate_profiles (
    id                          BIGINT          NOT NULL AUTO_INCREMENT,
    user_id                     BIGINT          NOT NULL,
    headline                    VARCHAR(255)    NULL,
    summary                     TEXT            NULL,
    date_of_birth               DATE            NULL,
    gender                      VARCHAR(20)     NULL,
    address                     VARCHAR(500)    NULL,
    country                     VARCHAR(100)    NULL,
    state                       VARCHAR(100)    NULL,
    city                        VARCHAR(100)    NULL,
    linkedin_url                VARCHAR(500)    NULL,
    personal_website            VARCHAR(500)    NULL,
    job_titles                  VARCHAR(500)    NULL,
    preferred_locations         VARCHAR(500)    NULL,
    preferred_industry          VARCHAR(100)    NULL,
    employment_type             VARCHAR(100)    NULL,
    preferred_experience_level  VARCHAR(100)    NULL,
    company_size                VARCHAR(50)     NULL,
    work_preference             VARCHAR(50)     NULL,
    willing_to_relocate         BOOLEAN         NULL,
    availability_date           DATE            NULL,
    expected_salary             VARCHAR(100)    NULL,
    years_of_experience         INT             NULL DEFAULT 0,
    job_level                   VARCHAR(30)     NULL,
    created_at                  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at                  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_candidate_profiles_user (user_id),
    CONSTRAINT fk_candidate_profiles_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS candidate_educations (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    candidate_profile_id    BIGINT          NOT NULL,
    institution             VARCHAR(255)    NOT NULL,
    degree                  VARCHAR(100)    NULL,
    field_of_study          VARCHAR(255)    NULL,
    start_date              VARCHAR(50)     NULL,
    end_date                VARCHAR(50)     NULL,
    gpa                     DECIMAL(4,2)    NULL,
    description             TEXT            NULL,
    PRIMARY KEY (id),
    INDEX idx_candidate_educations_profile (candidate_profile_id),
    CONSTRAINT fk_candidate_educations_profile FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS candidate_experiences (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    candidate_profile_id    BIGINT          NOT NULL,
    company_name            VARCHAR(255)    NOT NULL,
    title                   VARCHAR(255)    NOT NULL,
    start_date              VARCHAR(255)    NULL,
    end_date                VARCHAR(255)    NULL,
    is_current              BOOLEAN         NOT NULL DEFAULT FALSE,
    description             TEXT            NULL,
    PRIMARY KEY (id),
    INDEX idx_candidate_experiences_profile (candidate_profile_id),
    CONSTRAINT fk_candidate_experiences_profile FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS candidate_skills (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    candidate_profile_id    BIGINT          NOT NULL,
    skill_name              VARCHAR(100)    NOT NULL,
    proficiency_level       VARCHAR(30)     NULL,
    PRIMARY KEY (id),
    INDEX idx_candidate_skills_profile (candidate_profile_id),
    CONSTRAINT fk_candidate_skills_profile FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS candidate_projects (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    candidate_profile_id    BIGINT          NOT NULL,
    project_name            VARCHAR(255)    NOT NULL,
    description             TEXT            NULL,
    technologies            TEXT            NULL,
    start_date              VARCHAR(50)     NULL,
    end_date                VARCHAR(50)     NULL,
    link                    VARCHAR(255)    NULL,
    PRIMARY KEY (id),
    INDEX idx_candidate_projects_profile (candidate_profile_id),
    CONSTRAINT fk_candidate_projects_profile FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS cv_files (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    candidate_profile_id    BIGINT          NOT NULL,
    file_name               VARCHAR(255)    NOT NULL,
    file_path               VARCHAR(500)    NOT NULL,
    file_type               VARCHAR(20)     NOT NULL,
    file_size               INT             NOT NULL COMMENT 'bytes',
    source                  VARCHAR(20)     NOT NULL DEFAULT 'UPLOAD',
    is_primary              BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at              DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_cv_files_profile (candidate_profile_id),
    CONSTRAINT fk_cv_files_profile FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS cv_builder_data (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    cv_file_id              BIGINT          NOT NULL,
    candidate_profile_id    BIGINT          NOT NULL,
    template_id             VARCHAR(50)     NULL,
    sections_data           JSON            NOT NULL,
    created_at              DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at              DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_cv_builder_cv_file (cv_file_id),
    INDEX idx_cv_builder_profile (candidate_profile_id),
    CONSTRAINT fk_cv_builder_cv_file FOREIGN KEY (cv_file_id) REFERENCES cv_files(id) ON DELETE CASCADE,
    CONSTRAINT fk_cv_builder_profile FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- MODULE 2: EMPLOYER / HR PORTAL
-- ============================================================

CREATE TABLE IF NOT EXISTS companies (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    name            VARCHAR(255)    NOT NULL,
    logo_url        VARCHAR(500)    NULL,
    cover_url       VARCHAR(500)    NULL,
    website         VARCHAR(500)    NULL,
    industry        VARCHAR(150)    NULL,
    company_size    VARCHAR(30)     NULL,
    description     TEXT            NULL,
    address         VARCHAR(500)    NULL,
    city            VARCHAR(100)    NULL,
    tagline         VARCHAR(255)    NULL,
    email           VARCHAR(150)    NULL,
    phone           VARCHAR(50)     NULL,
    founded         VARCHAR(10)     NULL,
    created_by      BIGINT          NOT NULL,
    is_verified     BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_companies_created_by (created_by),
    CONSTRAINT fk_companies_created_by FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS company_tech_stack (
    company_id      BIGINT          NOT NULL,
    technology      VARCHAR(255)    NULL,
    INDEX idx_company_tech_stack_company (company_id),
    CONSTRAINT fk_company_tech_stack_company FOREIGN KEY (company_id) REFERENCES companies(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS company_benefits (
    company_id      BIGINT          NOT NULL,
    id              VARCHAR(50)     NULL,
    icon            VARCHAR(50)     NULL,
    title           VARCHAR(200)    NULL,
    description     VARCHAR(500)    NULL,
    INDEX idx_company_benefits_company (company_id),
    CONSTRAINT fk_company_benefits_company FOREIGN KEY (company_id) REFERENCES companies(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS company_social_links (
    company_id      BIGINT          NOT NULL,
    platform        VARCHAR(50)     NULL,
    url             VARCHAR(500)    NULL,
    INDEX idx_company_social_links_company (company_id),
    CONSTRAINT fk_company_social_links_company FOREIGN KEY (company_id) REFERENCES companies(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS jobs (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    company_id      BIGINT          NOT NULL,
    created_by      BIGINT          NOT NULL,
    title           VARCHAR(255)    NOT NULL,
    description     TEXT            NOT NULL,
    requirements    TEXT            NULL,
    benefits        TEXT            NULL,
    job_type        VARCHAR(30)     NOT NULL DEFAULT 'FULL_TIME',
    job_level       VARCHAR(30)     NOT NULL DEFAULT 'MID',
    location        VARCHAR(255)    NULL,
    is_remote       BOOLEAN         NOT NULL DEFAULT FALSE,
    salary_min      DECIMAL(15,2)   NULL,
    salary_max      DECIMAL(15,2)   NULL,
    salary_currency VARCHAR(10)     NOT NULL DEFAULT 'VND',
    deadline        DATE            NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'DRAFT',
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_jobs_company (company_id),
    INDEX idx_jobs_created_by (created_by),
    INDEX idx_jobs_status_created_at (status, created_at),
    INDEX idx_jobs_level_type (job_level, job_type),
    FULLTEXT INDEX ft_jobs_search (title, description, requirements),
    CONSTRAINT fk_jobs_company FOREIGN KEY (company_id) REFERENCES companies(id) ON DELETE CASCADE,
    CONSTRAINT fk_jobs_created_by FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS job_skills (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    job_id          BIGINT          NOT NULL,
    skill_name      VARCHAR(100)    NOT NULL,
    skill_type      VARCHAR(30)     NOT NULL DEFAULT 'MUST_HAVE',
    PRIMARY KEY (id),
    INDEX idx_job_skills_job (job_id),
    CONSTRAINT fk_job_skills_job FOREIGN KEY (job_id) REFERENCES jobs(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS applications (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    job_id                  BIGINT          NOT NULL,
    candidate_profile_id    BIGINT          NOT NULL,
    cv_file_id              BIGINT          NOT NULL,
    stage                   VARCHAR(30)     NOT NULL DEFAULT 'APPLIED',
    applied_at              DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at              DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_applications_job_candidate (job_id, candidate_profile_id),
    INDEX idx_applications_job_stage (job_id, stage),
    INDEX idx_applications_candidate (candidate_profile_id),
    INDEX idx_applications_stage (stage),
    INDEX idx_applications_applied_at (applied_at),
    CONSTRAINT fk_applications_job FOREIGN KEY (job_id) REFERENCES jobs(id) ON DELETE CASCADE,
    CONSTRAINT fk_applications_candidate FOREIGN KEY (candidate_profile_id) REFERENCES candidate_profiles(id) ON DELETE CASCADE,
    CONSTRAINT fk_applications_cv_file FOREIGN KEY (cv_file_id) REFERENCES cv_files(id) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_stage_history (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    application_id  BIGINT          NOT NULL,
    from_stage      VARCHAR(30)     NULL,
    to_stage        VARCHAR(30)     NOT NULL,
    changed_by      BIGINT          NOT NULL,
    note            TEXT            NULL,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_stage_history_application (application_id),
    INDEX idx_stage_history_created_at (created_at),
    CONSTRAINT fk_stage_history_application FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE,
    CONSTRAINT fk_stage_history_changed_by FOREIGN KEY (changed_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_notes (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    application_id  BIGINT          NOT NULL,
    author_id       BIGINT          NOT NULL,
    text            TEXT            NOT NULL,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_application_notes_application (application_id),
    CONSTRAINT fk_application_notes_application FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE,
    CONSTRAINT fk_application_notes_author FOREIGN KEY (author_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_ai_results (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    application_id      BIGINT          NOT NULL,
    match_score         INT             NOT NULL DEFAULT 0,
    skill_match         INT             NOT NULL DEFAULT 0,
    experience_match    INT             NOT NULL DEFAULT 0,
    summary             TEXT            NULL,
    analyzed_at         DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_application_ai_results_app (application_id),
    CONSTRAINT fk_application_ai_results_app FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_ai_strengths (
    ai_result_id    BIGINT          NOT NULL,
    strength        VARCHAR(255)    NULL,
    INDEX idx_ai_strengths_result (ai_result_id),
    CONSTRAINT fk_ai_strengths_result FOREIGN KEY (ai_result_id) REFERENCES application_ai_results(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_ai_gaps (
    ai_result_id    BIGINT          NOT NULL,
    gap             VARCHAR(255)    NULL,
    INDEX idx_ai_gaps_result (ai_result_id),
    CONSTRAINT fk_ai_gaps_result FOREIGN KEY (ai_result_id) REFERENCES application_ai_results(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_ai_recommendations (
    ai_result_id    BIGINT          NOT NULL,
    recommendation  VARCHAR(255)    NULL,
    INDEX idx_ai_recommendations_result (ai_result_id),
    CONSTRAINT fk_ai_recommendations_result FOREIGN KEY (ai_result_id) REFERENCES application_ai_results(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS interview_rooms (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    application_id      BIGINT          NOT NULL,
    created_by          BIGINT          NOT NULL,
    room_name           VARCHAR(255)    NOT NULL,
    room_code           VARCHAR(100)    NOT NULL,
    scheduled_at        DATETIME(6)     NOT NULL,
    duration_minutes    INT             NOT NULL DEFAULT 60,
    meeting_url         VARCHAR(500)    NULL,
    note                TEXT            NULL,
    status              VARCHAR(30)     NOT NULL DEFAULT 'SCHEDULED',
    created_at          DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at          DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_interview_rooms_code (room_code),
    INDEX idx_interview_rooms_application (application_id),
    INDEX idx_interview_rooms_created_by (created_by),
    INDEX idx_interview_rooms_status_scheduled (status, scheduled_at),
    CONSTRAINT fk_interview_rooms_application FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE,
    CONSTRAINT fk_interview_rooms_created_by FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS onboarding_documents (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    application_id  BIGINT          NOT NULL,
    document_type   VARCHAR(50)     NOT NULL,
    file_path       VARCHAR(1000)   NOT NULL,
    status          VARCHAR(30)     NOT NULL DEFAULT 'PENDING',
    ai_feedback     TEXT            NULL,
    uploaded_at     DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_onboarding_docs_app_type (application_id, document_type),
    INDEX idx_onboarding_docs_status (status),
    CONSTRAINT fk_onboarding_docs_application FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- MODULE 3: AI SERVICE
-- ============================================================

CREATE TABLE IF NOT EXISTS ai_cv_parsed (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    cv_file_id      BIGINT          NOT NULL,
    parsed_data     JSON            NULL,
    status          VARCHAR(30)     NULL DEFAULT 'PENDING',
    error_message   TEXT            NULL,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_ai_cv_parsed_cv_file (cv_file_id),
    INDEX idx_ai_cv_parsed_status (status),
    CONSTRAINT fk_ai_cv_parsed_cv_file FOREIGN KEY (cv_file_id) REFERENCES cv_files(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_cv_reviews (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    cv_file_id          BIGINT          NOT NULL,
    overall_score       INT             NULL,
    ats_score           INT             NULL,
    section_scores      JSON            NULL,
    top_issues          JSON            NULL,
    data_completeness   JSON            NULL,
    issues              JSON            NULL,
    suggestions         JSON            NULL,
    strengths           JSON            NULL,
    weaknesses          JSON            NULL,
    summary             TEXT            NULL,
    overall_rating      DECIMAL(5,2)    NULL,
    created_at          DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_ai_cv_reviews_cv_file (cv_file_id),
    CONSTRAINT fk_ai_cv_reviews_cv_file FOREIGN KEY (cv_file_id) REFERENCES cv_files(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_filter_sessions (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    job_id              BIGINT          NOT NULL,
    created_by          BIGINT          NOT NULL,
    status              VARCHAR(30)     NOT NULL DEFAULT 'PENDING',
    total_candidates    INT             NOT NULL DEFAULT 0,
    suitable_count      INT             NOT NULL DEFAULT 0,
    not_suitable_count  INT             NOT NULL DEFAULT 0,
    filter_conditions   JSON            NULL,
    error_message       TEXT            NULL,
    created_at          DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at        DATETIME(6)     NULL,
    PRIMARY KEY (id),
    INDEX idx_ai_filter_sessions_job_creator (job_id, created_by),
    CONSTRAINT fk_ai_filter_sessions_job FOREIGN KEY (job_id) REFERENCES jobs(id) ON DELETE CASCADE,
    CONSTRAINT fk_ai_filter_sessions_user FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_filter_results (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    filter_session_id       BIGINT          NOT NULL,
    application_id          BIGINT          NOT NULL,
    phase                   VARCHAR(30)     NOT NULL DEFAULT 'PRE_FILTER',
    classification          VARCHAR(30)     NOT NULL DEFAULT 'NEEDS_REVIEW',
    match_score             INT             NULL,
    confidence              VARCHAR(30)     NULL DEFAULT 'MEDIUM',
    summary                 TEXT            NULL,
    strengths               JSON            NULL,
    missing_requirements    JSON            NULL,
    recommendation          TEXT            NULL,
    pre_filter_reason       TEXT            NULL,
    created_at              DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_ai_filter_results_session (filter_session_id),
    INDEX idx_ai_filter_results_application (application_id),
    CONSTRAINT fk_ai_filter_results_session FOREIGN KEY (filter_session_id) REFERENCES ai_filter_sessions(id) ON DELETE CASCADE,
    CONSTRAINT fk_ai_filter_results_application FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ============================================================
-- MODULE 4: NOTIFICATION
-- ============================================================

CREATE TABLE IF NOT EXISTS notifications (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    user_id         BIGINT          NOT NULL,
    type            VARCHAR(50)     NOT NULL,
    title           VARCHAR(255)    NOT NULL,
    content         TEXT            NULL,
    reference_type  VARCHAR(50)     NULL,
    reference_id    BIGINT          NULL,
    is_read         BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX idx_notifications_user (user_id, is_read, created_at),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
