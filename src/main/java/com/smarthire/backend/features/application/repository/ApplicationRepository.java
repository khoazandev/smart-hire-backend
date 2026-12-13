package com.smarthire.backend.features.application.repository;

import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.shared.enums.ApplicationStage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ApplicationRepository extends JpaRepository<Application, Long> {
    boolean existsByJobIdAndCandidateProfileId(Long jobId, Long candidateProfileId);

    @EntityGraph(attributePaths = {"job", "candidateProfile", "candidateProfile.user", "aiResult"})
    Page<Application> findByJobId(Long jobId, Pageable pageable);

    Page<Application> findByCandidateProfileId(Long candidateProfileId, Pageable pageable);

    @EntityGraph(attributePaths = {"job", "job.company", "cvFile"})
    List<Application> findByCandidateProfileIdOrderByAppliedAtDesc(Long candidateProfileId);

    @EntityGraph(attributePaths = {"job", "candidateProfile", "candidateProfile.user", "cvFile"})
    List<Application> findByJobIdAndStageOrderByAppliedAtDesc(Long jobId, ApplicationStage stage);

    @EntityGraph(attributePaths = {"job", "candidateProfile", "candidateProfile.user", "cvFile"})
    List<Application> findByJobIdOrderByAppliedAtDesc(Long jobId);

    // ── Global Pipeline query ──
    @EntityGraph(attributePaths = {"job", "job.company", "candidateProfile", "candidateProfile.user", "aiResult"})
    List<Application> findByJob_CreatedBy_IdOrderByAppliedAtDesc(Long employerId);

    // ── Dashboard queries ──

    long countByJobId(Long jobId);

    long countByJobIdAndStage(Long jobId, ApplicationStage stage);

    @Query("SELECT a.stage, COUNT(a) FROM Application a GROUP BY a.stage")
    List<Object[]> countGroupByStage();

    @Query("SELECT a.stage, COUNT(a) FROM Application a WHERE a.job.id = :jobId GROUP BY a.stage")
    List<Object[]> countGroupByStageByJobId(@Param("jobId") Long jobId);

    @EntityGraph(attributePaths = {"job", "aiResult"})
    List<Application> findByJobIdIn(List<Long> jobIds);

    // ── Report export (eager fetch) ──

    @Query("SELECT a FROM Application a JOIN FETCH a.job")
    List<Application> findAllWithJob();

    @Query("SELECT a FROM Application a JOIN FETCH a.job WHERE a.job.id IN :jobIds")
    List<Application> findByJobIdInWithJob(@Param("jobIds") List<Long> jobIds);
}
