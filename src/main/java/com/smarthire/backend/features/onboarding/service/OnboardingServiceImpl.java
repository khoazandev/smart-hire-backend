package com.smarthire.backend.features.onboarding.service;

import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.features.candidate.dto.CvFileResponse;
import com.smarthire.backend.features.candidate.entity.AiCvParsed;
import com.smarthire.backend.features.candidate.entity.CandidateEducation;
import com.smarthire.backend.features.candidate.entity.CandidateExperience;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.candidate.entity.CandidateSkill;
import com.smarthire.backend.features.candidate.entity.CvFile;
import com.smarthire.backend.features.candidate.repository.AiCvParsedRepository;
import com.smarthire.backend.features.candidate.repository.CandidateEducationRepository;
import com.smarthire.backend.features.candidate.repository.CandidateExperienceRepository;
import com.smarthire.backend.features.candidate.repository.CandidateProfileRepository;
import com.smarthire.backend.features.candidate.repository.CandidateSkillRepository;
import com.smarthire.backend.features.candidate.repository.CvFileRepository;
import com.smarthire.backend.features.candidate.service.CvFileService;
import com.smarthire.backend.features.onboarding.dto.OnboardingCompleteRequest;
import com.smarthire.backend.features.onboarding.dto.ParseStatusResponse;
import com.smarthire.backend.features.onboarding.dto.UploadCvResponse;
import com.smarthire.backend.features.onboarding.dto.VerifiedCvData;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.shared.enums.JobLevel;
import com.smarthire.backend.shared.enums.CvSource;
import com.smarthire.backend.shared.enums.ParseStatus;
import com.smarthire.backend.shared.enums.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class OnboardingServiceImpl implements OnboardingService {

    private final CandidateProfileRepository profileRepository;
    private final CvFileService cvFileService;
    private final CvFileRepository cvFileRepository;
    private final AiCvParsedRepository aiCvParsedRepository;
    private final UserRepository userRepository;
    private final AiService aiService;
    private final CandidateSkillRepository skillRepository;
    private final CandidateExperienceRepository experienceRepository;
    private final CandidateEducationRepository educationRepository;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional
    public UploadCvResponse uploadCvForOnboarding(MultipartFile file) {
        User currentUser = SecurityUtils.getCurrentUser();

        // Check and create empty candidate profile if it doesn't exist yet
        if (!profileRepository.existsByUserId(currentUser.getId())) {
            CandidateProfile newProfile = CandidateProfile.builder()
                    .user(currentUser)
                    .build();
            profileRepository.save(newProfile);
        }

        // Delegate to existing CvFileService to store the file
        CvFileResponse cvFileResponse = cvFileService.uploadCv(file, CvSource.UPLOAD);

        CvFile cvFile = cvFileRepository.findById(cvFileResponse.getId())
                .orElseThrow(() -> new ResourceNotFoundException("CvFile", cvFileResponse.getId()));

        // Create AI Parsing entry
        AiCvParsed aiCvParsed = AiCvParsed.builder()
                .cvFile(cvFile)
                .status(ParseStatus.PROCESSING)
                .build();
        aiCvParsedRepository.save(aiCvParsed);

        return UploadCvResponse.builder()
                .cvFileId(cvFile.getId())
                .status(ParseStatus.PROCESSING.name())
                .message("Đang tiến hành trích xuất dữ liệu CV...")
                .build();
    }

    @Override
    public ParseStatusResponse getParseStatus(Long cvFileId) {
        record ParseSnapshot(Long parsedId, ParseStatus status, String parsedData, String errorMessage, String userEmail) {}

        // 1. Short read transaction: verify ownership and snapshot current parse state
        ParseSnapshot snap = transactionTemplate.execute(status -> {
            AiCvParsed aiCvParsed = aiCvParsedRepository.findByCvFileId(cvFileId)
                    .orElseThrow(() -> new ResourceNotFoundException("AiCvParsed for CV", cvFileId));

            User currentUser = SecurityUtils.getCurrentUser();
            Long ownerUserId = aiCvParsed.getCvFile() != null
                    && aiCvParsed.getCvFile().getCandidateProfile() != null
                    && aiCvParsed.getCvFile().getCandidateProfile().getUser() != null
                    ? aiCvParsed.getCvFile().getCandidateProfile().getUser().getId()
                    : null;
            if (currentUser.getRole() != Role.ADMIN && !currentUser.getId().equals(ownerUserId)) {
                throw new ForbiddenException("You do not have permission to access this CV parse status");
            }

            return new ParseSnapshot(
                    aiCvParsed.getId(),
                    aiCvParsed.getStatus(),
                    aiCvParsed.getParsedData(),
                    aiCvParsed.getErrorMessage(),
                    SecurityUtils.getCurrentUserEmail()
            );
        });

        // Nếu đã COMPLETED trước đó → trả kết quả từ DB
        if (snap.status() == ParseStatus.COMPLETED && snap.parsedData() != null) {
            try {
                VerifiedCvData cachedData = objectMapper.readValue(snap.parsedData(), VerifiedCvData.class);
                cachedData.setCvFileId(cvFileId);
                return ParseStatusResponse.builder()
                        .status(ParseStatus.COMPLETED)
                        .message("Trích xuất thành công")
                        .data(cachedData)
                        .build();
            } catch (Exception e) {
                log.warn("Failed to read cached parsed data, re-parsing...", e);
            }
        }

        // 2. Outside DB transaction: nếu PROCESSING hoặc PENDING → gọi AI synchronous
        if (snap.status() == ParseStatus.PROCESSING || snap.status() == ParseStatus.PENDING) {
            try {
                log.info("🤖 Starting AI CV parse for cvFileId={}", cvFileId);
                VerifiedCvData parsedData = aiService.parseCvFile(cvFileId);

                if (parsedData.getEmail() == null || parsedData.getEmail().isEmpty()) {
                    parsedData.setEmail(snap.userEmail());
                }

                String serialized = objectMapper.writeValueAsString(parsedData);

                // 3. Short write transaction: persist COMPLETED result
                transactionTemplate.executeWithoutResult(txStatus -> {
                    AiCvParsed managed = aiCvParsedRepository.findByCvFileId(cvFileId)
                            .orElseThrow(() -> new ResourceNotFoundException("AiCvParsed for CV", cvFileId));
                    managed.setParsedData(serialized);
                    managed.setStatus(ParseStatus.COMPLETED);
                    aiCvParsedRepository.save(managed);
                });

                log.info("✅ AI CV parse completed for cvFileId={}", cvFileId);

                return ParseStatusResponse.builder()
                        .status(ParseStatus.COMPLETED)
                        .message("AI đã trích xuất CV thành công")
                        .data(parsedData)
                        .build();
            } catch (Exception e) {
                log.error("❌ AI CV parse failed for cvFileId={}: {}", cvFileId, e.getMessage());
                String errMsg = "AI parsing failed: " + e.getMessage();
                transactionTemplate.executeWithoutResult(txStatus -> {
                    aiCvParsedRepository.findByCvFileId(cvFileId).ifPresent(managed -> {
                        managed.setStatus(ParseStatus.FAILED);
                        managed.setErrorMessage(errMsg);
                        aiCvParsedRepository.save(managed);
                    });
                });

                return ParseStatusResponse.builder()
                        .status(ParseStatus.FAILED)
                        .message("Trích xuất CV thất bại. Vui lòng thử lại.")
                        .build();
            }
        }

        // FAILED status
        return ParseStatusResponse.builder()
                .status(snap.status())
                .message(snap.errorMessage())
                .build();
    }

    @Override
    @Transactional
    public void completeOnboarding(OnboardingCompleteRequest request) {
        User currentUser = SecurityUtils.getCurrentUser();

        CandidateProfile profile = profileRepository.findByUserId(currentUser.getId())
                .orElseGet(() -> {
                    CandidateProfile newProfile = CandidateProfile.builder()
                            .user(currentUser)
                            .build();
                    return profileRepository.save(newProfile);
                });

        // 1. Update User
        if (request.getVerifiedCvData() != null) {
            VerifiedCvData cvData = request.getVerifiedCvData();
            String firstName = cvData.getFirstName() != null ? cvData.getFirstName().trim() : "";
            String lastName = cvData.getLastName() != null ? cvData.getLastName().trim() : "";
            String fullName = (firstName + " " + lastName).trim();

            if (!fullName.isEmpty()) {
                currentUser.setFullName(fullName);
            }
            if (cvData.getPhone() != null && !cvData.getPhone().isEmpty()) {
                currentUser.setPhone(cvData.getPhone());
            }
            userRepository.save(currentUser);

            // 2. Update CandidateProfile with detailed info
            if (cvData.getGender() != null && !cvData.getGender().isEmpty()) {
                try {
                    profile.setGender(com.smarthire.backend.shared.enums.Gender.valueOf(cvData.getGender().toUpperCase()));
                } catch (IllegalArgumentException e) {
                    log.warn("Invalid gender string received: {}", cvData.getGender());
                }
            }
            profile.setCountry(cvData.getCountry());
            profile.setState(cvData.getState());
            profile.setCity(cvData.getCity());
            profile.setLinkedinUrl(cvData.getLinkedin());
            profile.setPersonalWebsite(cvData.getWebsite());
            profile.setSummary(cvData.getSummary());

            // Save skills (idempotent: skip duplicates already on profile or repeated in request)
            if (cvData.getSkills() != null && !cvData.getSkills().isEmpty()) {
                Set<String> existingSkills = new HashSet<>();
                for (CandidateSkill existing : skillRepository.findByCandidateProfileId(profile.getId())) {
                    if (existing.getSkillName() != null) {
                        existingSkills.add(existing.getSkillName().trim().toLowerCase(Locale.ROOT));
                    }
                }
                for (String skillName : cvData.getSkills()) {
                    if (skillName == null || skillName.trim().isEmpty()) {
                        continue;
                    }
                    String trimmed = skillName.trim();
                    if (existingSkills.add(trimmed.toLowerCase(Locale.ROOT))) {
                        skillRepository.save(CandidateSkill.builder()
                                .candidateProfile(profile)
                                .skillName(trimmed)
                                .proficiencyLevel(com.smarthire.backend.shared.enums.ProficiencyLevel.BEGINNER)
                                .build());
                    }
                }
            }

            // Save experiences (idempotent by company + title + startDate + endDate)
            if (cvData.getExperience() != null && !cvData.getExperience().isEmpty()) {
                Set<String> existingExps = new HashSet<>();
                for (CandidateExperience existing : experienceRepository.findByCandidateProfileIdOrderByStartDateDesc(profile.getId())) {
                    existingExps.add(experienceKey(
                            existing.getCompanyName(), existing.getTitle(),
                            existing.getStartDate(), existing.getEndDate()));
                }
                for (VerifiedCvData.ExperienceData exp : cvData.getExperience()) {
                    if (exp == null) {
                        continue;
                    }
                    String company = exp.getCompany() != null ? exp.getCompany().trim() : "";
                    String title = exp.getTitle() != null ? exp.getTitle().trim() : "";
                    String startDate = exp.getStartDate() != null ? exp.getStartDate().trim() : "";
                    String endDate = exp.getEndDate() != null ? exp.getEndDate().trim() : "";
                    if (existingExps.add(experienceKey(company, title, startDate, endDate))) {
                        experienceRepository.save(CandidateExperience.builder()
                                .candidateProfile(profile)
                                .companyName(company)
                                .title(title)
                                .startDate(startDate)
                                .endDate(endDate)
                                .description(exp.getDescription() != null ? exp.getDescription() : "")
                                .build());
                    }
                }
            }

            // Save educations (idempotent by institution + degree + major + startDate + endDate)
            if (cvData.getEducation() != null && !cvData.getEducation().isEmpty()) {
                Set<String> existingEdus = new HashSet<>();
                for (CandidateEducation existing : educationRepository.findByCandidateProfileIdOrderByStartDateDesc(profile.getId())) {
                    existingEdus.add(educationKey(
                            existing.getInstitution(), existing.getDegree(), existing.getFieldOfStudy(),
                            existing.getStartDate(), existing.getEndDate()));
                }
                for (VerifiedCvData.EducationData edu : cvData.getEducation()) {
                    if (edu == null) {
                        continue;
                    }
                    String school = edu.getSchool() != null ? edu.getSchool().trim() : "";
                    String degree = edu.getDegree() != null ? edu.getDegree().trim() : "";
                    String major = edu.getMajor() != null ? edu.getMajor().trim() : "";
                    String startDate = edu.getStartDate() != null ? edu.getStartDate().trim() : "";
                    String endDate = edu.getEndDate() != null ? edu.getEndDate().trim() : "";
                    if (existingEdus.add(educationKey(school, degree, major, startDate, endDate))) {
                        educationRepository.save(CandidateEducation.builder()
                                .candidateProfile(profile)
                                .institution(school)
                                .degree(degree)
                                .fieldOfStudy(major)
                                .startDate(startDate)
                                .endDate(endDate)
                                .build());
                    }
                }
            }
        }

        // 3. Update job level and role
        if (request.getExperienceLevel() != null && !request.getExperienceLevel().isBlank()) {
            try {
                JobLevel jobLevel = JobLevel.valueOf(request.getExperienceLevel().toUpperCase(Locale.ROOT));
                profile.setJobLevel(jobLevel);
            } catch (IllegalArgumentException e) {
                log.warn("Invalid experience level provided: {}", request.getExperienceLevel());
            }
        }

        profile.setHeadline(request.getRoleId());

        profileRepository.save(profile);

        // Mark user as onboarded
        currentUser.setIsOnboarded(true);
        userRepository.save(currentUser);

        log.info("Onboarding completed for user: {}", currentUser.getEmail());
    }

    private String experienceKey(String company, String title, String startDate, String endDate) {
        return normalize(company) + "|" + normalize(title) + "|" + normalize(startDate) + "|" + normalize(endDate);
    }

    private String educationKey(String institution, String degree, String major, String startDate, String endDate) {
        return normalize(institution) + "|" + normalize(degree) + "|" + normalize(major) + "|"
                + normalize(startDate) + "|" + normalize(endDate);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}