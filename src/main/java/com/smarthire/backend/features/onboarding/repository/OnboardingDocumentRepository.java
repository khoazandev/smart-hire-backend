package com.smarthire.backend.features.onboarding.repository;

import com.smarthire.backend.features.onboarding.entity.OnboardingDocument;
import com.smarthire.backend.features.onboarding.enums.DocumentType;
import com.smarthire.backend.features.onboarding.enums.VerificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface OnboardingDocumentRepository extends JpaRepository<OnboardingDocument, Long> {
    
    List<OnboardingDocument> findByApplication_Id(Long applicationId);
    
    List<OnboardingDocument> findByApplication_IdAndDocumentType(Long applicationId, DocumentType documentType);

    @Query("SELECT d.application.id, COUNT(d) FROM OnboardingDocument d " +
           "WHERE d.application.id IN :applicationIds AND d.status <> :excludedStatus " +
           "GROUP BY d.application.id")
    List<Object[]> countByApplicationIdsExcludingStatus(
            @Param("applicationIds") Collection<Long> applicationIds,
            @Param("excludedStatus") VerificationStatus excludedStatus);
}
