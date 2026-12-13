package com.smarthire.backend.features.application.service;

import com.smarthire.backend.features.application.dto.ChangeStageRequest;
import com.smarthire.backend.features.application.dto.employer.*;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface EmployerApplicationService {
    ApplicantListResponse getApplicantsByJob(Long jobId, Long employerId, String search, String sortBy, Pageable pageable);
    
    List<EmployerApplicationResponse> getAllApplicantsForEmployer(Long employerId);
    
    EmployerApplicationResponse getApplicantDetail(Long jobId, Long applicantId, Long employerId);
    
    EmployerApplicationResponse updateStage(Long jobId, Long applicantId, Long employerId, ChangeStageRequest request);
    
    EmployerApplicationNoteResponse addNote(Long jobId, Long applicantId, Long employerId, AddApplicationNoteRequest request);
    
    AiAnalysisResponse reAnalyzeApplicant(Long jobId, Long applicantId, Long employerId);

    Resource downloadApplicantCv(Long jobId, Long applicantId, Long employerId);
}
