package org.example.registry;

import org.example.model.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, in-memory registry of jobs keyed by job_id.
 * Also maintains a reverse mapping from source file name to job_id
 * so that directory-watch events (keyed by filename) can locate the right job.
 */
public class JobRegistry {

    private static final Logger log = LoggerFactory.getLogger(JobRegistry.class);

    private final Map<String, Job> jobsById = new ConcurrentHashMap<>();
    private final Map<String, String> fileToJobId = new ConcurrentHashMap<>();

    /**
     * Add or update a job. If a job with the same id already exists, it is replaced.
     */
    public void put(Job job) {
        String id = job.getJobId();
        Job previous = jobsById.put(id, job);
        if (job.getSourceFileName() != null) {
            fileToJobId.put(job.getSourceFileName(), id);
        }
        if (previous != null) {
            log.info("Updated job '{}'", id);
        } else {
            log.info("Registered job '{}'", id);
        }
    }

    /**
     * Remove a job by its id.
     */
    public Optional<Job> removeById(String jobId) {
        Job removed = jobsById.remove(jobId);
        if (removed != null && removed.getSourceFileName() != null) {
            fileToJobId.remove(removed.getSourceFileName());
        }
        return Optional.ofNullable(removed);
    }

    /**
     * Remove the job that was loaded from the given source file name.
     */
    public Optional<Job> removeByFileName(String fileName) {
        String jobId = fileToJobId.remove(fileName);
        if (jobId != null) {
            Job removed = jobsById.remove(jobId);
            log.info("Removed job '{}' (file: {})", jobId, fileName);
            return Optional.ofNullable(removed);
        }
        return Optional.empty();
    }

    public Optional<Job> get(String jobId) {
        return Optional.ofNullable(jobsById.get(jobId));
    }

    public Collection<Job> getAll() {
        return Collections.unmodifiableCollection(jobsById.values());
    }

    public int size() {
        return jobsById.size();
    }
}
