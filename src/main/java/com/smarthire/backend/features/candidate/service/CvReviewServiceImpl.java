package com.smarthire.backend.features.candidate.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.candidate.entity.AiCvReview;
import com.smarthire.backend.features.candidate.entity.CvFile;
import com.smarthire.backend.features.candidate.repository.AiCvReviewRepository;
import com.smarthire.backend.features.candidate.repository.CvFileRepository;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.shared.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class CvReviewServiceImpl implements CvReviewService {

    private final AiService aiService;
    private final AiCvReviewRepository cvReviewRepository;
    private final CvFileRepository cvFileRepository;
    private final TransactionTemplate transactionTemplate;

    @Override
    public AiCvReview reviewCv(Long cvFileId) {
        // 1. Short read transaction: verify CV ownership
        transactionTemplate.executeWithoutResult(status -> verifyCvOwnership(cvFileId));
        log.info("🤖 Triggering AI CV review for cvFileId={}", cvFileId);

        // 2. Outside DB transaction: call AI review
        AiCvReview review = aiService.reviewCvFile(cvFileId);

        // 3. Short write transaction: persist review
        AiCvReview saved = transactionTemplate.execute(status -> cvReviewRepository.save(review));

        log.info("✅ CV review saved — id={}, rating={}", saved.getId(), saved.getOverallRating());
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public AiCvReview getLatestReview(Long cvFileId) {
        verifyCvOwnership(cvFileId);
        return cvReviewRepository.findTopByCvFileIdOrderByCreatedAtDesc(cvFileId)
                .orElseThrow(() -> new ResourceNotFoundException("CV Review not found for cvFileId: " + cvFileId));
    }

    @Override
    public String optimizeCv(Long cvFileId) {
        // 1. Short read transaction: verify CV ownership and check optimization guard
        transactionTemplate.executeWithoutResult(status -> {
            verifyCvOwnership(cvFileId);
            var latestReview = cvReviewRepository.findTopByCvFileIdOrderByCreatedAtDesc(cvFileId);
            if (latestReview.isPresent()) {
                String completenessJson = latestReview.get().getDataCompleteness();
                if (completenessJson != null && completenessJson.contains("\"canOptimize\":false")) {
                    log.warn("⛔ CV optimization blocked — CV has insufficient data (cvFileId={})", cvFileId);
                    throw new BadRequestException(
                        "CV thiếu thông tin nghiêm trọng. Vui lòng bổ sung thông tin đầy đủ trong CV Builder trước khi tối ưu."
                    );
                }
            }
        });
        log.info("🔧 Triggering AI CV optimization for cvFileId={}", cvFileId);

        // 2. Outside DB transaction: call AI optimization
        return aiService.optimizeCv(cvFileId);
    }

    private void verifyCvOwnership(Long cvFileId) {
        CvFile cvFile = cvFileRepository.findById(cvFileId)
                .orElseThrow(() -> new ResourceNotFoundException("CV File", cvFileId));
        User currentUser = SecurityUtils.getCurrentUser();
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        Long ownerUserId = cvFile.getCandidateProfile() != null && cvFile.getCandidateProfile().getUser() != null
                ? cvFile.getCandidateProfile().getUser().getId()
                : null;
        if (!currentUser.getId().equals(ownerUserId)) {
            throw new ForbiddenException("You do not have permission to access this CV");
        }
    }
}
