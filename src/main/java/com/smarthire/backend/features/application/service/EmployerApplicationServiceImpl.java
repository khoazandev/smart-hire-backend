package com.smarthire.backend.features.application.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.application.dto.ChangeStageRequest;
import com.smarthire.backend.features.application.dto.employer.*;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.entity.ApplicationAiResult;
import com.smarthire.backend.features.application.entity.ApplicationNote;
import com.smarthire.backend.features.application.repository.ApplicationAiResultRepository;
import com.smarthire.backend.features.application.repository.ApplicationNoteRepository;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.features.onboarding.entity.OnboardingDocument;
import com.smarthire.backend.features.onboarding.repository.OnboardingDocumentRepository;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.infrastructure.storage.FileStorageService;
import com.smarthire.backend.shared.enums.ApplicationStage;
import com.smarthire.backend.shared.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.MalformedURLException;
import java.nio.file.Path;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmployerApplicationServiceImpl implements EmployerApplicationService {

    private final ApplicationRepository applicationRepository;
    private final ApplicationAiResultRepository aiResultRepository;
    private final ApplicationNoteRepository noteRepository;
    private final UserRepository userRepository;
    private final JobRepository jobRepository;
    private final ApplicationService coreApplicationService;
    private final AiService aiService;
    private final OnboardingDocumentRepository onboardingDocumentRepository;
    private final FileStorageService fileStorageService;

    @Override
    @Transactional(readOnly = true)
    public ApplicantListResponse getApplicantsByJob(Long jobId, Long employerId, String search, String sortBy, Pageable pageable) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with id: " + jobId));
        verifyEmployerOwnsJob(job, employerId);

        Page<Application> applications = applicationRepository.findByJobId(jobId, pageable);
        
        List<EmployerApplicationResponse> dtoList = applications.stream()
                .map(this::toEmployerResponse)
                .toList();
                
        // Filtering and sorting is simplified here for demonstration, ideally handled in DB
        return ApplicantListResponse.builder()
                .data(dtoList)
                .total(applications.getTotalElements())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EmployerApplicationResponse> getAllApplicantsForEmployer(Long employerId) {
        try {
            List<Application> applications = applicationRepository.findByJob_CreatedBy_IdOrderByAppliedAtDesc(employerId);
            return applications.stream()
                    .map(this::toEmployerResponse)
                    .toList();
        } catch (Exception e) {
            log.error("Error fetching applicants for employer {}: {}", employerId, e.getMessage(), e);
            return List.of(); // Return empty list instead of crashing
        }
    }

    @Override
    @Transactional
    public EmployerApplicationResponse getApplicantDetail(Long jobId, Long applicantId, Long employerId) {
        Application app = getApplicationAndVerifyEmployer(jobId, applicantId, employerId);
        
        // Auto-generate AI Result if missing
        if (app.getAiResult() == null) {
            try {
                ApplicationAiResult aiResult = aiService.matchCvWithJob(app);
                aiResult = aiResultRepository.save(aiResult);
                app.setAiResult(aiResult);
                log.info("✅ AI match generated for application {}", app.getId());
            } catch (Exception e) {
                log.error("❌ AI match failed for application {}: {}", app.getId(), e.getMessage());
                // Fallback: create basic result
                ApplicationAiResult fallback = ApplicationAiResult.builder()
                        .application(app)
                        .matchScore(0)
                        .skillMatch(0)
                        .experienceMatch(0)
                        .summary("AI analysis is currently unavailable. Please try re-analyzing.")
                        .strengths(List.of())
                        .gaps(List.of())
                        .recommendations(List.of())
                        .build();
                app.setAiResult(aiResultRepository.save(fallback));
            }
        }
        
        return toEmployerResponse(app);
    }

    @Override
    @Transactional
    public EmployerApplicationResponse updateStage(Long jobId, Long applicantId, Long employerId, ChangeStageRequest request) {
        Application app = getApplicationAndVerifyEmployer(jobId, applicantId, employerId);
        coreApplicationService.changeStage(app.getId(), request);
        try {
            return getApplicantDetail(jobId, applicantId, employerId);
        } catch (Exception e) {
            log.warn("Could not fetch full detail after stage update (e.g. AI analysis failed): {}", e.getMessage());
            // Return a minimal response so the client knows stage update succeeded
            return toEmployerResponse(applicationRepository.findById(applicantId).orElse(app));
        }
    }

    @Override
    @Transactional
    public EmployerApplicationNoteResponse addNote(Long jobId, Long applicantId, Long employerId, AddApplicationNoteRequest request) {
        Application app = getApplicationAndVerifyEmployer(jobId, applicantId, employerId);
        User author = userRepository.findById(employerId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        ApplicationNote note = ApplicationNote.builder()
                .application(app)
                .author(author)
                .text(request.getText())
                .build();

        note = noteRepository.save(note);
        
        return EmployerApplicationNoteResponse.builder()
                .id(note.getId())
                .text(note.getText())
                .author(author.getFullName())
                .createdAt(note.getCreatedAt())
                .build();
    }

    @Override
    @Transactional
    public AiAnalysisResponse reAnalyzeApplicant(Long jobId, Long applicantId, Long employerId) {
        Application app = getApplicationAndVerifyEmployer(jobId, applicantId, employerId);
        
        ApplicationAiResult result = app.getAiResult();
        if (result != null) {
            aiResultRepository.delete(result);
            aiResultRepository.flush();
            app.setAiResult(null);
        }
        
        try {
            ApplicationAiResult newResult = aiService.matchCvWithJob(app);
            newResult = aiResultRepository.save(newResult);
            app.setAiResult(newResult);
            log.info("✅ AI re-analysis completed for application {}", app.getId());
            return toAiAnalysisResponse(newResult);
        } catch (Exception e) {
            log.error("❌ AI re-analysis failed: {}", e.getMessage());
            ApplicationAiResult fallback = ApplicationAiResult.builder()
                    .application(app)
                    .matchScore(0)
                    .skillMatch(0)
                    .experienceMatch(0)
                    .summary("AI re-analysis failed: " + e.getMessage())
                    .strengths(List.of())
                    .gaps(List.of("AI service error"))
                    .recommendations(List.of())
                    .build();
            fallback = aiResultRepository.save(fallback);
            app.setAiResult(fallback);
            return toAiAnalysisResponse(fallback);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Resource downloadApplicantCv(Long jobId, Long applicantId, Long employerId) {
        Application app = getApplicationAndVerifyEmployer(jobId, applicantId, employerId);
        if (app.getCvFile() == null || app.getCvFile().getFilePath() == null) {
            throw new ResourceNotFoundException("CV File not found for application: " + applicantId);
        }

        Path filePath = fileStorageService.getFilePath(app.getCvFile().getFilePath());
        try {
            Resource resource = new UrlResource(filePath.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw new ResourceNotFoundException("CV File on disk not found for application: " + applicantId);
            }
            return resource;
        } catch (MalformedURLException e) {
            throw new ResourceNotFoundException("CV File could not be read for application: " + applicantId);
        }
    }

    private Application getApplicationAndVerifyEmployer(Long jobId, Long applicantId, Long employerId) {
        Application app = applicationRepository.findById(applicantId)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found"));

        if (!app.getJob().getId().equals(jobId)) {
            throw new BadRequestException("Application does not belong to this job");
        }

        verifyEmployerOwnsJob(app.getJob(), employerId);
        return app;
    }

    private void verifyEmployerOwnsJob(Job job, Long employerId) {
        if (SecurityUtils.hasRole(Role.ADMIN)) {
            return;
        }
        if (!SecurityUtils.hasRole(Role.HR)) {
            throw new ForbiddenException("Only HR or ADMIN owning this job can access applicants");
        }
        boolean isJobCreator = job.getCreatedBy() != null && job.getCreatedBy().getId().equals(employerId);
        boolean isCompanyOwner = job.getCompany() != null && job.getCompany().getCreatedBy() != null
                && job.getCompany().getCreatedBy().getId().equals(employerId);
        if (!isJobCreator && !isCompanyOwner) {
            throw new ForbiddenException("You do not have permission to access applicants for this job");
        }
    }

    private EmployerApplicationResponse toEmployerResponse(Application app) {
        CandidateProfile cp = app.getCandidateProfile();
        
        // Lấy skills từ Job requirements thay vì hardcode
        List<String> skills = List.of();
        if (app.getJob().getSkills() != null) {
            skills = app.getJob().getSkills().stream()
                    .map(s -> s.getSkillName())
                    .toList();
        }

        AiAnalysisResponse ai = null;
        if (app.getAiResult() != null) {
            ai = toAiAnalysisResponse(app.getAiResult());
        }

        List<EmployerApplicationActivityResponse> activities = app.getHistory().stream()
                .map(h -> EmployerApplicationActivityResponse.builder()
                        .id(h.getId())
                        .action(h.getToStage() != null ? h.getToStage().name() : "APPLIED")
                        .timestamp(h.getCreatedAt())
                        .build())
                .toList();

        List<EmployerApplicationNoteResponse> notes = app.getNotes().stream()
                .map(n -> EmployerApplicationNoteResponse.builder()
                        .id(n.getId())
                        .text(n.getText())
                        .author(n.getAuthor().getFullName())
                        .createdAt(n.getCreatedAt())
                        .build())
                .toList();

        // Lấy dữ liệu thực từ CandidateProfile & User
        String candidateName = cp.getUser().getFullName();
        String candidatePhone = cp.getUser().getPhone();
        String candidateAvatar = cp.getUser().getAvatarUrl();
        String candidateTitle = cp.getHeadline(); // headline from profile
        Integer candidateExp = cp.getYearsOfExperience();

        return EmployerApplicationResponse.builder()
                .id(app.getId())
                .jobId(app.getJob().getId())
                .candidateId(cp.getId())
                .jobTitle(app.getJob().getTitle())
                .name(candidateName != null ? candidateName : "Ứng viên")
                .email(cp.getUser().getEmail())
                .phone(candidatePhone != null ? candidatePhone : "Chưa cập nhật")
                .avatarUrl(candidateAvatar)
                .currentTitle(candidateTitle != null ? candidateTitle : "Chưa cập nhật")
                .experienceYears(candidateExp != null ? candidateExp : 0)
                .status(app.getStage())
                .appliedAt(app.getAppliedAt())
                .aiAnalysis(ai)
                .skills(skills)
                .activities(activities)
                .notes(notes)
                .onboardingProgress(calculateOnboardingProgress(app))
                .build();
    }

    private String calculateOnboardingProgress(Application app) {
        if (app.getStage() != ApplicationStage.OFFER && app.getStage() != ApplicationStage.HIRED) {
            return null;
        }
        
        List<OnboardingDocument> docs = onboardingDocumentRepository.findByApplication_Id(app.getId());
        // Count all uploaded documents (Verified + Pending) to show activity to HR, but EXCLUDE REJECTED
        long submitted = docs.stream()
            .filter(d -> d.getStatus() != com.smarthire.backend.features.onboarding.enums.VerificationStatus.REJECTED)
            .count();
        
        // Return submitted count / total required (Assumed 6)
        return submitted + "/6";
    }

    private AiAnalysisResponse toAiAnalysisResponse(ApplicationAiResult r) {
        return AiAnalysisResponse.builder()
                .matchScore(r.getMatchScore())
                .summary(r.getSummary())
                .breakdown(AiAnalysisResponse.ScoreBreakdown.builder()
                        .skillMatch(r.getSkillMatch())
                        .experienceMatch(r.getExperienceMatch())
                        .build())
                .strengths(r.getStrengths())
                .gaps(r.getGaps())
                .build();
    }
}
