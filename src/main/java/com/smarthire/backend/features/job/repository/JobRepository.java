package com.smarthire.backend.features.job.repository;

import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.shared.enums.JobStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface JobRepository extends JpaRepository<Job, Long>, JpaSpecificationExecutor<Job> {

    @Override
    @EntityGraph(attributePaths = {"company"})
    Page<Job> findAll(@Nullable Specification<Job> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"company"})
    List<Job> findByCreatedByIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"company"})
    List<Job> findByCompanyIdOrderByCreatedAtDesc(Long companyId);

    @EntityGraph(attributePaths = {"company"})
    List<Job> findByStatusOrderByCreatedAtDesc(JobStatus status);

    @Query("SELECT CASE WHEN COUNT(j) > 0 THEN true ELSE false END FROM Job j LEFT JOIN j.company c " +
           "WHERE j.id = :jobId AND (j.createdBy.id = :userId OR c.createdBy.id = :userId)")
    boolean isOwnedByUser(@Param("jobId") Long jobId, @Param("userId") Long userId);

    // ── Dashboard queries ──

    long countByCreatedById(Long userId);

    long countByCreatedByIdAndStatus(Long userId, JobStatus status);
    long countByStatus(JobStatus status);

    // ── Report export (eager fetch) ──

    @Query("SELECT j FROM Job j LEFT JOIN FETCH j.company")
    List<Job> findAllWithCompany();

    @Query("SELECT j FROM Job j LEFT JOIN FETCH j.company WHERE j.createdBy.id = :userId ORDER BY j.createdAt DESC")
    List<Job> findByCreatedByIdWithCompany(@Param("userId") Long userId);
}
