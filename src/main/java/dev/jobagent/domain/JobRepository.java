package dev.jobagent.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface JobRepository extends JpaRepository<Job, Long> {

    boolean existsByDedupeKey(String dedupeKey);

    List<Job> findByStatusOrderByMatchScoreDesc(JobStatus status);

    List<Job> findByStatusInOrderByUpdatedAtAsc(Collection<JobStatus> statuses);

    @Query("select count(j) from Job j where j.lastContactAt >= :since")
    long countContactsSince(Instant since);

    List<Job> findAllByOrderByIdAsc();
}
