package com.smarthire.backend.features.job.controller;

import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.features.job.dto.JobResponse;
import com.smarthire.backend.features.job.dto.JobSkillDto;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.features.job.repository.JobSpecifications;
import com.smarthire.backend.features.job.service.JobService;
import com.smarthire.backend.shared.constants.ApiPaths;
import com.smarthire.backend.shared.dto.ApiResponse;
import com.smarthire.backend.shared.enums.JobStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping(ApiPaths.PUBLIC + "/jobs")
@RequiredArgsConstructor
public class PublicJobController {

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;

    private final JobRepository jobRepository;
    private final JobService jobService;

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<JobResponse>>> searchJobs(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String jobLevel,
            @RequestParam(required = false) String jobType,
            @RequestParam(required = false) BigDecimal salaryMin,
            @RequestParam(required = false) BigDecimal salaryMax,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {

        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<Job> jobPage = jobRepository.findAll(
                JobSpecifications.search(keyword, location, jobLevel, jobType, salaryMin, salaryMax),
                pageable);

        List<JobResponse> responses = jobPage.getContent().stream()
                .map(this::toResponse)
                .toList();

        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(jobPage.getTotalElements()))
                .header("X-Total-Pages", String.valueOf(jobPage.getTotalPages()))
                .header("X-Page", String.valueOf(safePage))
                .header("X-Page-Size", String.valueOf(safeSize))
                .body(ApiResponse.success(responses));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<JobResponse>> getJobDetail(@PathVariable Long id) {
        JobResponse response = jobService.getJobById(id);
        if (response.getStatus() != JobStatus.OPEN) {
            throw new ResourceNotFoundException("Job not found with id: " + id);
        }
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    private JobResponse toResponse(Job job) {
        List<JobSkillDto> skillDtos = job.getSkills().stream()
                .map(s -> JobSkillDto.builder()
                        .skillName(s.getSkillName())
                        .skillType(s.getSkillType().name())
                        .build())
                .toList();

        return JobResponse.builder()
                .id(job.getId())
                .companyId(job.getCompany().getId())
                .companyName(job.getCompany().getName())
                .companyLogoUrl(job.getCompany().getLogoUrl())
                .createdBy(job.getCreatedBy().getId())
                .title(job.getTitle())
                .description(job.getDescription())
                .requirements(job.getRequirements())
                .benefits(job.getBenefits())
                .jobType(job.getJobType())
                .jobLevel(job.getJobLevel())
                .location(job.getLocation())
                .isRemote(job.getIsRemote())
                .salaryMin(job.getSalaryMin())
                .salaryMax(job.getSalaryMax())
                .salaryCurrency(job.getSalaryCurrency())
                .deadline(job.getDeadline())
                .status(job.getStatus())
                .skills(skillDtos)
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .build();
    }
}
