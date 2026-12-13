package com.smarthire.backend.features.application.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.application.dto.ApplyJobRequest;
import com.smarthire.backend.features.application.dto.ApplicationResponse;
import com.smarthire.backend.features.application.dto.ChangeStageRequest;
import com.smarthire.backend.features.application.dto.StageHistoryDto;
import com.smarthire.backend.features.application.dto.ApplicationTrackingResponse;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.entity.ApplicationStageHistory;
import com.smarthire.backend.features.application.repository.ApplicationAiResultRepository;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.candidate.entity.CvFile;
import com.smarthire.backend.features.candidate.repository.CandidateProfileRepository;
import com.smarthire.backend.features.candidate.repository.CvFileRepository;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.features.notification.dto.CreateNotificationRequest;
import com.smarthire.backend.features.notification.service.NotificationService;
import com.smarthire.backend.features.notification.service.RealtimeEventService;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.shared.constants.ApiPaths;
import com.smarthire.backend.shared.enums.ApplicationStage;
import com.smarthire.backend.shared.enums.JobStatus;
import com.smarthire.backend.shared.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class ApplicationServiceImpl implements ApplicationService {

    private final ApplicationRepository applicationRepository;
    private final RealtimeEventService realtimeEventService;
    private final CandidateProfileRepository candidateProfileRepository;
    private final CvFileRepository cvFileRepository;
    private final NotificationService notificationService;
    private final JobRepository jobRepository;
    private final AiService aiService;
    private final ApplicationAiResultRepository aiResultRepository;
    private final TransactionTemplate transactionTemplate;

    // ── Apply to a job ──

    @Override
    public ApplicationResponse apply(ApplyJobRequest request) {
        User currentUser = SecurityUtils.getCurrentUser();

        record ApplyResult(Application application, ApplicationResponse response) {}

        // 1. Short write transaction: validate & persist application, preload data needed by AI
        ApplyResult created = transactionTemplate.execute(status -> {
            CandidateProfile profile = candidateProfileRepository.findByUserId(currentUser.getId())
                    .orElseThrow(() -> new BadRequestException(
                            "Bạn cần tạo hồ sơ ứng viên trước khi ứng tuyển"));

            Job job = jobRepository.findById(request.getJobId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Job not found with id: " + request.getJobId()));
            if (job.getStatus() != JobStatus.OPEN) {
                throw new BadRequestException("Tin tuyển dụng này hiện không mở nhận hồ sơ");
            }

            CvFile cvFile = cvFileRepository.findById(request.getCvFileId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "CV not found with id: " + request.getCvFileId()));
            if (cvFile.getCandidateProfile() == null
                    || !cvFile.getCandidateProfile().getId().equals(profile.getId())) {
                throw new ForbiddenException("Bạn không có quyền sử dụng CV này để ứng tuyển");
            }

            if (applicationRepository.existsByJobIdAndCandidateProfileId(
                    request.getJobId(), profile.getId())) {
                throw new BadRequestException("Bạn đã ứng tuyển vào vị trí này rồi");
            }

            Application application = Application.builder()
                    .job(job)
                    .candidateProfile(profile)
                    .cvFile(cvFile)
                    .stage(ApplicationStage.APPLIED)
                    .build();

            Application persisted = applicationRepository.save(application);
            // Initialize lazy relations needed outside the transaction by AI matching
            if (job.getSkills() != null) {
                job.getSkills().size();
            }
            log.info("User {} applied to job {} (application {})",
                    currentUser.getEmail(), request.getJobId(), persisted.getId());
            return new ApplyResult(persisted, toResponse(persisted));
        });

        Application saved = created.application();

        // 2. Outside DB transaction: run AI CV-JD matching (non-blocking)
        try {
            com.smarthire.backend.features.application.entity.ApplicationAiResult aiResult = aiService.matchCvWithJob(saved);
            if (aiResult != null) {
                // 3. Short write transaction: persist AI match result
                transactionTemplate.executeWithoutResult(status -> {
                    Application managed = applicationRepository.findById(saved.getId()).orElse(null);
                    if (managed != null) {
                        aiResult.setApplication(managed);
                        com.smarthire.backend.features.application.entity.ApplicationAiResult savedAi =
                                aiResultRepository.save(aiResult);
                        managed.setAiResult(savedAi);
                        log.info("✅ Auto AI CV-JD match completed for application {} — score={}",
                                managed.getId(), savedAi.getMatchScore());
                    }
                });
            }
        } catch (Exception e) {
            log.warn("⚠️ Auto AI CV-JD match failed (non-blocking): {}", e.getMessage());
        }

        return created.response();
    }

    // ── Get my applications (candidate) ──

    @Override
    @Transactional(readOnly = true)
    public List<ApplicationTrackingResponse> getMyApplications() {
        User currentUser = SecurityUtils.getCurrentUser();

        CandidateProfile profile = candidateProfileRepository.findByUserId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Candidate profile not found"));

        List<Application> apps = applicationRepository
                .findByCandidateProfileIdOrderByAppliedAtDesc(profile.getId());
        return apps.stream().map(this::toTrackingResponse).toList();
    }

    // ── Withdraw application ──

    @Override
    @Transactional
    public void withdrawApplication(Long applicationId) {
        User currentUser = SecurityUtils.getCurrentUser();
        Application app = findOrThrow(applicationId);

        // Verify ownership
        CandidateProfile profile = candidateProfileRepository.findByUserId(currentUser.getId())
                .orElseThrow(() -> new BadRequestException("Candidate profile not found"));
        if (app.getCandidateProfile() == null
                || !app.getCandidateProfile().getId().equals(profile.getId())) {
            throw new ForbiddenException("Bạn không có quyền rút đơn này");
        }

        // Only allow withdraw if still in APPLIED stage
        if (app.getStage() != ApplicationStage.APPLIED) {
            throw new BadRequestException(
                    "Chỉ có thể rút đơn khi đang ở trạng thái APPLIED");
        }

        applicationRepository.delete(app);
        log.info("User {} withdrew application {} for job {}",
                currentUser.getEmail(), applicationId, app.getJob().getId());
    }

    // ── Existing methods ──

    @Override
    @Transactional(readOnly = true)
    public ApplicationResponse getApplicationById(Long id) {
        Application app = findOrThrow(id);
        verifyCanReadApplication(app);
        return toResponse(app);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ApplicationResponse> getApplicationsByJob(Long jobId, String stage) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with id: " + jobId));
        verifyJobOwnerOrAdmin(job);

        List<Application> apps;
        if (stage != null && !stage.isBlank()) {
            ApplicationStage stageEnum = parseStage(stage);
            apps = applicationRepository.findByJobIdAndStageOrderByAppliedAtDesc(jobId, stageEnum);
        } else {
            apps = applicationRepository.findByJobIdOrderByAppliedAtDesc(jobId);
        }
        return apps.stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional
    public ApplicationResponse changeStage(Long applicationId, ChangeStageRequest request) {
        User currentUser = SecurityUtils.getCurrentUser();
        Application app = findOrThrow(applicationId);
        verifyJobOwnerOrAdmin(app.getJob());

        ApplicationStage newStage = parseStage(request.getStage());
        ApplicationStage oldStage = app.getStage();

        if (oldStage == newStage) {
            throw new BadRequestException("Application is already in stage: " + newStage);
        }

        // Record history
        ApplicationStageHistory history = ApplicationStageHistory.builder()
                .application(app)
                .fromStage(oldStage)
                .toStage(newStage)
                .changedBy(currentUser)
                .note(request.getNote())
                .build();
        app.getHistory().add(history);
        app.setStage(newStage);

        Application saved = applicationRepository.save(app);
        log.info("Application {} stage changed: {} -> {} by {}", applicationId, oldStage, newStage,
                currentUser.getEmail());

        // ── Phát realtime event qua WebSocket ──
        Long candidateUserId = lookupCandidateUserId(saved.getCandidateProfile().getId());
        realtimeEventService.publishStageChanged(saved, oldStage, newStage, currentUser.getId(), candidateUserId);

        // ── Tạo in-app notification cho candidate ──
        if (candidateUserId != null) {
            notificationService.createNotification(CreateNotificationRequest.builder()
                    .userId(candidateUserId)
                    .type("APPLICATION_STAGE_CHANGED")
                    .title("Cập nhật trạng thái ứng tuyển")
                    .content("Đơn ứng tuyển \"" + saved.getJob().getTitle() + "\" đã chuyển từ "
                            + oldStage.name() + " sang " + newStage.name())
                    .referenceType("APPLICATION")
                    .referenceId(saved.getId())
                    .build());
        }

        return toResponse(saved);
    }

    // ── Helpers ──

    private void verifyJobOwnerOrAdmin(Job job) {
        User currentUser = SecurityUtils.getCurrentUser();
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        if (currentUser.getRole() != Role.HR) {
            throw new ForbiddenException("Only HR or ADMIN owning this job can manage its applications");
        }
        boolean isJobCreator = job != null && job.getCreatedBy() != null
                && job.getCreatedBy().getId().equals(currentUser.getId());
        boolean isCompanyOwner = job != null && job.getCompany() != null && job.getCompany().getCreatedBy() != null
                && job.getCompany().getCreatedBy().getId().equals(currentUser.getId());
        if (!isJobCreator && !isCompanyOwner) {
            throw new ForbiddenException("You do not have permission to manage applications for this job");
        }
    }

    private void verifyCanReadApplication(Application app) {
        User currentUser = SecurityUtils.getCurrentUser();
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        boolean isCandidate = app.getCandidateProfile() != null
                && app.getCandidateProfile().getUser() != null
                && app.getCandidateProfile().getUser().getId().equals(currentUser.getId());
        if (isCandidate) {
            return;
        }
        verifyJobOwnerOrAdmin(app.getJob());
    }

    private Application findOrThrow(Long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found with id: " + id));
    }

    private ApplicationStage parseStage(String stage) {
        try {
            return ApplicationStage.valueOf(stage.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(
                    "Invalid stage. Must be: APPLIED, SCREENING, INTERVIEW, OFFER, HIRED, REJECTED");
        }
    }

    /**
     * Lookup userId từ candidateProfileId.
     * Trả về null nếu không tìm thấy (event vẫn broadcast topic nhưng không gửi per-user).
     */
    private Long lookupCandidateUserId(Long candidateProfileId) {
        return candidateProfileRepository.findById(candidateProfileId)
                .map(profile -> profile.getUser().getId())
                .orElse(null);
    }

    private ApplicationResponse toResponse(Application app) {
        List<ApplicationStageHistory> rawHistory = app.getHistory() != null ? app.getHistory() : List.of();
        List<StageHistoryDto> historyDtos = rawHistory.stream()
                .sorted(Comparator.comparing(
                        ApplicationStageHistory::getCreatedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(h -> StageHistoryDto.builder()
                        .id(h.getId())
                        .fromStage(h.getFromStage())
                        .toStage(h.getToStage())
                        .changedBy(h.getChangedBy() != null ? h.getChangedBy().getId() : null)
                        .changedByName(h.getChangedBy() != null ? h.getChangedBy().getFullName() : null)
                        .note(h.getNote())
                        .createdAt(h.getCreatedAt())
                        .build())
                .toList();

        return ApplicationResponse.builder()
                .id(app.getId())
                .jobId(app.getJob().getId())
                .jobTitle(app.getJob().getTitle())
                .companyName(app.getJob().getCompany() != null ? app.getJob().getCompany().getName() : "")
                .candidateProfileId(app.getCandidateProfile().getId())
                .cvFileId(app.getCvFile().getId())
                .stage(app.getStage())
                .currentStage(app.getStage())
                .appliedAt(app.getAppliedAt())
                .updatedAt(app.getUpdatedAt())
                .history(historyDtos)
                .stageHistory(historyDtos)
                .build();
    }

    private ApplicationTrackingResponse toTrackingResponse(Application app) {
        return ApplicationTrackingResponse.builder()
                .id(app.getId())
                .jobId(app.getJob().getId())
                .jobTitle(app.getJob().getTitle())
                .companyName(app.getJob().getCompany() != null ? app.getJob().getCompany().getName() : "")
                .currentStage(app.getStage())
                .appliedAt(app.getAppliedAt())
                .updatedAt(app.getUpdatedAt())
                .cvFileName(app.getCvFile() != null ? app.getCvFile().getFileName() : null)
                .cvFileUrl(app.getCvFile() != null
                        ? ApiPaths.CANDIDATE_PROFILE + "/cv-files/" + app.getCvFile().getId() + "/download"
                        : null)
                .build();
    }
}

