package com.smarthire.backend.features.application.service;

import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.application.dto.CvJdMatchResponse;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.entity.ApplicationAiResult;
import com.smarthire.backend.features.application.repository.ApplicationAiResultRepository;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.shared.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * CV-JD Matching Service Implementation (AI003).
 * Xử lý logic trigger matching, lấy kết quả, liệt kê theo job.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CvJdMatchServiceImpl implements CvJdMatchService {

    private final ApplicationRepository applicationRepository;
    private final ApplicationAiResultRepository aiResultRepository;
    private final JobRepository jobRepository;
    private final AiService aiService;
    private final TransactionTemplate transactionTemplate;

    @Override
    public CvJdMatchResponse triggerMatch(Long applicationId, boolean forceReAnalyze) {
        record MatchLoadResult(CvJdMatchResponse cachedResponse, Application application) {}

        // 1. Short read transaction: load application, verify access, preload lazy relations
        MatchLoadResult loaded = transactionTemplate.execute(status -> {
            Application application = applicationRepository.findById(applicationId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Application not found with id: " + applicationId));
            verifyApplicationAccess(application);

            if (!forceReAnalyze && application.getAiResult() != null) {
                log.info("📋 AI Result already exists for application {} — returning cached result", applicationId);
                return new MatchLoadResult(toResponse(application.getAiResult(), application), null);
            }

            // Initialize lazy relations needed outside transaction
            if (application.getCvFile() != null) {
                application.getCvFile().getFilePath();
            }
            if (application.getJob() != null && application.getJob().getSkills() != null) {
                application.getJob().getSkills().size();
            }
            return new MatchLoadResult(null, application);
        });

        if (loaded.cachedResponse() != null) {
            return loaded.cachedResponse();
        }

        // 2. Outside DB transaction: call AI matching
        ApplicationAiResult computed;
        try {
            computed = aiService.matchCvWithJob(loaded.application());
            log.info("✅ AI CV-JD matching completed for application {} — score={}",
                    applicationId, computed.getMatchScore());
        } catch (Exception e) {
            log.error("❌ AI CV-JD matching failed for application {}: {}", applicationId, e.getMessage());
            computed = ApplicationAiResult.builder()
                    .matchScore(0)
                    .skillMatch(0)
                    .experienceMatch(0)
                    .summary("AI analysis could not be completed: " + e.getMessage())
                    .strengths(List.of())
                    .gaps(List.of("AI service error"))
                    .recommendations(List.of("Please try re-analyzing later"))
                    .build();
        }

        // 3. Short write transaction: replace old result if forced and persist new result
        final ApplicationAiResult resultToSave = computed;
        return transactionTemplate.execute(status -> {
            Application managed = applicationRepository.findById(applicationId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Application not found with id: " + applicationId));

            if (managed.getAiResult() != null) {
                if (!forceReAnalyze) {
                    return toResponse(managed.getAiResult(), managed);
                }
                log.info("🔄 Force re-analyze — deleting old AI result for application {}", applicationId);
                aiResultRepository.delete(managed.getAiResult());
                aiResultRepository.flush();
                managed.setAiResult(null);
            }

            resultToSave.setApplication(managed);
            ApplicationAiResult saved = aiResultRepository.save(resultToSave);
            managed.setAiResult(saved);
            return toResponse(saved, managed);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public CvJdMatchResponse getMatchResult(Long applicationId) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Application not found with id: " + applicationId));
        verifyApplicationAccess(application);

        ApplicationAiResult aiResult = aiResultRepository.findByApplicationId(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "AI match result not found for application: " + applicationId));

        return toResponse(aiResult, application);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CvJdMatchResponse> getMatchResultsByJob(Long jobId) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with id: " + jobId));
        verifyJobOwnerOrAdmin(job);

        List<ApplicationAiResult> results = aiResultRepository.findByApplicationJobId(jobId);
        return results.stream()
                .map(r -> toResponse(r, r.getApplication()))
                .toList();
    }

    private void verifyApplicationAccess(Application application) {
        User currentUser = SecurityUtils.getCurrentUser();
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        boolean isCandidate = application.getCandidateProfile() != null
                && application.getCandidateProfile().getUser() != null
                && application.getCandidateProfile().getUser().getId().equals(currentUser.getId());
        if (isCandidate) {
            return;
        }
        verifyJobOwnerOrAdmin(application.getJob());
    }

    private void verifyJobOwnerOrAdmin(Job job) {
        User currentUser = SecurityUtils.getCurrentUser();
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        boolean isJobCreator = job.getCreatedBy() != null && job.getCreatedBy().getId().equals(currentUser.getId());
        boolean isCompanyOwner = job.getCompany() != null && job.getCompany().getCreatedBy() != null
                && job.getCompany().getCreatedBy().getId().equals(currentUser.getId());
        if (!isJobCreator && !isCompanyOwner) {
            throw new ForbiddenException("You do not have permission to access AI match results for this job");
        }
    }

    // ══════════════════════════════════════════════
    //  PRIVATE HELPERS
    // ══════════════════════════════════════════════

    private CvJdMatchResponse toResponse(ApplicationAiResult result, Application application) {
        String candidateName = "Candidate";
        Long candidateProfileId = null;
        try {
            if (application.getCandidateProfile() != null) {
                candidateProfileId = application.getCandidateProfile().getId();
                if (application.getCandidateProfile().getUser() != null) {
                    candidateName = application.getCandidateProfile().getUser().getFullName();
                }
            }
        } catch (Exception e) {
            log.debug("Could not resolve candidate details: {}", e.getMessage());
        }

        return CvJdMatchResponse.builder()
                .applicationId(application.getId())
                .jobId(application.getJob().getId())
                .jobTitle(application.getJob().getTitle())
                .candidateProfileId(candidateProfileId)
                .candidateName(candidateName)
                .scoreTotal(result.getMatchScore())
                .scoreBreakdown(CvJdMatchResponse.ScoreBreakdown.builder()
                        .skillsMatch(result.getSkillMatch())
                        .experienceMatch(result.getExperienceMatch())
                        .build())
                .strengths(result.getStrengths())
                .gaps(result.getGaps())
                .recommendations(result.getRecommendations())
                .explanation(result.getSummary())
                .analyzedAt(result.getAnalyzedAt())
                .build();
    }
}
