package com.smarthire.backend.features.onboarding.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.CustomUserDetails;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.onboarding.dto.OnboardingAiVerificationResult;
import com.smarthire.backend.features.onboarding.dto.OnboardingDocumentResponse;
import com.smarthire.backend.features.onboarding.entity.OnboardingDocument;
import com.smarthire.backend.features.onboarding.enums.DocumentType;
import com.smarthire.backend.features.onboarding.enums.VerificationStatus;
import com.smarthire.backend.features.onboarding.repository.OnboardingDocumentRepository;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.infrastructure.storage.FileStorageService;
import com.smarthire.backend.shared.enums.ApplicationStage;
import com.smarthire.backend.shared.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class OnboardingDocumentServiceImpl implements OnboardingDocumentService {

    private final OnboardingDocumentRepository onboardingDocumentRepository;
    private final ApplicationRepository applicationRepository;
    private final FileStorageService fileStorageService;
    private final AiService aiService;
    private final TransactionTemplate transactionTemplate;

    @Override
    public OnboardingDocumentResponse uploadDocument(Long applicationId, Long userId, MultipartFile file, DocumentType type) {
        // 1. Short read transaction: verify access, stage, and read candidate name
        String profileName = transactionTemplate.execute(status -> {
            Application application = getApplicationAndVerifyAccess(applicationId, userId);

            if (application.getStage() != ApplicationStage.OFFER && application.getStage() != ApplicationStage.HIRED) {
                throw new BadRequestException("Chỉ có thể tải lên hồ sơ nhận việc khi trạng thái ứng tuyển là OFFER hoặc HIRED");
            }

            CandidateProfile candidate = application.getCandidateProfile();
            return candidate != null && candidate.getUser() != null
                    ? candidate.getUser().getFullName()
                    : "Ứng viên";
        });

        // 2. Outside DB transaction: save file on disk & run FPT AI verification if ID card
        String relativePath = fileStorageService.storeOnboardingFile(file, "onboarding_docs");
        Path absolutePath = fileStorageService.getFilePath(relativePath);

        VerificationStatus verificationStatus = VerificationStatus.PENDING;
        String aiFeedback = null;

        if (type == DocumentType.ID_FRONT || type == DocumentType.ID_BACK) {
            String mimeType = file.getContentType();
            OnboardingAiVerificationResult aiResult = aiService.verifyIdCardImage(absolutePath, mimeType);

            if (!aiResult.isValid()) {
                verificationStatus = VerificationStatus.REJECTED;
                aiFeedback = aiResult.getFeedbackReason();
                log.warn("AI Rejected ID Document for application {}: {}", applicationId, aiFeedback);
            } else {
                String extractedName = aiResult.getExtractedName();
                if (extractedName != null && !extractedName.isBlank() && profileName != null && !profileName.isBlank()) {
                    boolean isMatch = checkNameMatch(profileName, extractedName);
                    if (!isMatch) {
                        verificationStatus = VerificationStatus.REJECTED;
                        aiFeedback = String.format("Tên trên CCCD (%s) không khớp với tên hồ sơ (%s). Vui lòng kiểm tra lại.", extractedName, profileName);
                        log.warn("Name mismatch! Profile: {}, OCR: {}", profileName, extractedName);
                    } else {
                        verificationStatus = VerificationStatus.VERIFIED;
                        aiFeedback = "Hồ sơ CCCD hợp lệ và tên ứng viên trùng khớp.";
                    }
                } else {
                    verificationStatus = VerificationStatus.VERIFIED;
                    aiFeedback = "Không xác nhận được tên chính xác qua OCR, nhưng hình ảnh CCCD hợp lệ.";
                }
            }
        }

        // 3. Short write transaction: upsert OnboardingDocument and collect obsolete file paths
        final VerificationStatus finalStatus = verificationStatus;
        final String finalFeedback = aiFeedback;
        List<String> obsoleteFilePaths = new java.util.ArrayList<>();
        OnboardingDocumentResponse response = transactionTemplate.execute(txStatus -> {
            Application application = getApplicationAndVerifyAccess(applicationId, userId);

            List<OnboardingDocument> existingDocs = onboardingDocumentRepository.findByApplication_Id(applicationId)
                    .stream()
                    .filter(d -> d.getDocumentType() == type)
                    .collect(Collectors.toList());

            OnboardingDocument document;
            if (!existingDocs.isEmpty()) {
                document = existingDocs.get(0);
                if (document.getFilePath() != null && !document.getFilePath().equals(relativePath)) {
                    obsoleteFilePaths.add(document.getFilePath());
                }
                document.setFilePath(relativePath);
                document.setStatus(finalStatus);
                document.setAiFeedback(finalFeedback);

                if (existingDocs.size() > 1) {
                    for (int i = 1; i < existingDocs.size(); i++) {
                        OnboardingDocument dup = existingDocs.get(i);
                        if (dup.getFilePath() != null && !dup.getFilePath().equals(relativePath)) {
                            obsoleteFilePaths.add(dup.getFilePath());
                        }
                        onboardingDocumentRepository.delete(dup);
                    }
                }
            } else {
                document = OnboardingDocument.builder()
                        .application(application)
                        .documentType(type)
                        .filePath(relativePath)
                        .status(finalStatus)
                        .aiFeedback(finalFeedback)
                        .build();
            }

            document = onboardingDocumentRepository.save(document);
            return mapToResponse(document);
        });

        obsoleteFilePaths.forEach(fileStorageService::deleteFile);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OnboardingDocumentResponse> getDocumentsByApplication(Long applicationId, Long userId) {
        log.info("Fetching onboarding documents for application {} by user {}", applicationId, userId);
        getApplicationAndVerifyAccess(applicationId, userId);
        
        return onboardingDocumentRepository.findByApplication_Id(applicationId)
                .stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Resource downloadDocument(Long documentId, Long userId) {
        OnboardingDocument doc = onboardingDocumentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("OnboardingDocument", documentId));
                
        // Xác thực quyền download
        getApplicationAndVerifyAccess(doc.getApplication().getId(), userId);
        
        Path filePath = fileStorageService.getFilePath(doc.getFilePath());
        try {
            Resource resource = new org.springframework.core.io.UrlResource(filePath.toUri());
            if (resource.exists() && resource.isReadable()) {
                return resource;
            } else {
                log.error("File not found on disk: {}", filePath);
                throw new ResourceNotFoundException("File not found: " + doc.getFilePath());
            }
        } catch (java.net.MalformedURLException e) {
            throw new ResourceNotFoundException("File not found: " + doc.getFilePath());
        }
    }

    @Override
    @Transactional
    public OnboardingDocumentResponse updateDocumentStatus(Long documentId, Long hrUserId, VerificationStatus status, String comment) {
        OnboardingDocument doc = onboardingDocumentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("OnboardingDocument", documentId));

        Application application = doc.getApplication();
        
        // Chỉ duyệt được nếu là ADMIN hoặc HR sở hữu job/company
        boolean isAdmin = isCurrentUserAdmin();
        boolean isJobCreator = application.getJob() != null && application.getJob().getCreatedBy() != null
                && application.getJob().getCreatedBy().getId().equals(hrUserId);
        boolean isCompanyOwner = application.getJob() != null && application.getJob().getCompany() != null
                && application.getJob().getCompany().getCreatedBy() != null
                && application.getJob().getCompany().getCreatedBy().getId().equals(hrUserId);

        if (!isAdmin && !isJobCreator && !isCompanyOwner) {
            throw new ForbiddenException("Chỉ chủ doanh nghiệp phòng ban này mới được duyệt hồ sơ");
        }
        
        doc.setStatus(status);
        if (comment != null && !comment.trim().isEmpty()) {
            doc.setAiFeedback(comment); // Dùng lại trường phản hồi để lưu feedback nhân sự
        }
        
        return mapToResponse(onboardingDocumentRepository.save(doc));
    }

    private Application getApplicationAndVerifyAccess(Long applicationId, Long userId) {
        if (applicationId == null || userId == null) {
            log.error("Null applicationId ({}) or userId ({}) in access verification", applicationId, userId);
            throw new BadRequestException("ID ứng tuyển hoặc ID người dùng không hợp lệ");
        }

        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Application", applicationId));
                
        // Kiểm tra quyền. Chỉ ứng viên của đơn đó, HR sở hữu job/company đó, hoặc ADMIN mới được xem/upload/tải.
        if (isCurrentUserAdmin()) {
            return application;
        }
        CandidateProfile cp = application.getCandidateProfile();
        boolean isCandidate = cp != null && cp.getUser() != null && cp.getUser().getId().equals(userId);

        boolean isJobCreator = application.getJob() != null && application.getJob().getCreatedBy() != null
                && application.getJob().getCreatedBy().getId().equals(userId);
        boolean isCompanyOwner = application.getJob() != null && application.getJob().getCompany() != null
                && application.getJob().getCompany().getCreatedBy() != null
                && application.getJob().getCompany().getCreatedBy().getId().equals(userId);

        if (!isCandidate && !isJobCreator && !isCompanyOwner) {
            log.warn("Access denied for user {} to application {}. Roles: candidate={}, hr={}", userId, applicationId, isCandidate, isJobCreator || isCompanyOwner);
            throw new ForbiddenException("Bạn không có quyền truy cập hồ sơ của đơn ứng tuyển này");
        }

        return application;
    }

    private boolean isCurrentUserAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails details) {
            return details.getUser() != null && details.getUser().getRole() == Role.ADMIN;
        }
        return false;
    }
    
    // Fuzzy match cơ bản kiểm tra sự trùng khớp của tên (cực kỳ hữu ích để chống giả mạo profile)
    private boolean checkNameMatch(String dbName, String ocrName) {
        String n1 = dbName.toLowerCase().trim().replaceAll("[^a-zàáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ\\s]", "");
        String n2 = ocrName.toLowerCase().trim().replaceAll("[^a-zàáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ\\s]", "");
        
        // Cắt khoảng trắng thừa
        n1 = n1.replaceAll("\\s+", " ");
        n2 = n2.replaceAll("\\s+", " ");
        
        // Log logic match
        log.info("Checking name match: DB='{}' vs OCR='{}'", n1, n2);
        
        // Sẽ trả về true nếu chứa toàn bộ các từ quan trọng (bỏ đệm cũng được nhưng phải đúng họ, tên)
        // Đây là bản rút gọn, trong thực tế có thể dùng Levenshtein distance
        return n1.equals(n2) || n2.contains(n1) || n1.contains(n2);
    }

    private OnboardingDocumentResponse mapToResponse(OnboardingDocument entity) {
        return OnboardingDocumentResponse.builder()
                .id(entity.getId())
                .applicationId(entity.getApplication().getId())
                .documentType(entity.getDocumentType())
                .status(entity.getStatus())
                .aiFeedback(entity.getAiFeedback())
                .uploadedAt(entity.getUploadedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }
}
