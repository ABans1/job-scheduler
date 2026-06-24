package org.example.scheduler;

import org.example.model.ExecutionResult;
import org.example.model.Job;
import org.example.registry.JobRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

/**
 * Core scheduler that ticks every 60 seconds (aligned to the minute boundary),
 * evaluates each job's cron expression, and dispatches matching jobs to a thread pool.
 * <p>
 * Overlapping-run protection: if a job is still executing when its next tick fires,
 * the new run is skipped.
 */
public class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);
    private static final long DEFAULT_TIMEOUT_SECONDS = 300; // 5 minutes

    private final JobRegistry registry;
    private final ScheduledExecutorService ticker;
    private final ExecutorService workerPool;
    private final Set<String> runningJobs = ConcurrentHashMap.newKeySet();
    private final Map<String, CronExpression> cronCache = new ConcurrentHashMap<>();

    public JobScheduler(JobRegistry registry, int workerThreads) {
        this.registry = registry;
        this.ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "scheduler-tick");
            t.setDaemon(true);
            return t;
        });
        this.workerPool = Executors.newFixedThreadPool(workerThreads, r -> {
            Thread t = new Thread(r, "job-worker");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Starts the tick loop. The first tick is aligned to the start of the next minute.
     */
    public void start() {
        long initialDelayMs = computeInitialDelay();
        log.info("Scheduler starting — first tick in {}ms, then every 60s", initialDelayMs);
        ticker.scheduleAtFixedRate(this::tick, initialDelayMs, 60_000, TimeUnit.MILLISECONDS);
    }

    /**
     * Gracefully shuts down the scheduler and worker pool.
     */
    public void shutdown() {
        log.info("Scheduler shutting down...");
        ticker.shutdownNow();
        workerPool.shutdown();
        try {
            if (!workerPool.awaitTermination(30, TimeUnit.SECONDS)) {
                workerPool.shutdownNow();
            }
        } catch (InterruptedException e) {
            workerPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("Scheduler stopped.");
    }

    /**
     * Invalidate the cached CronExpression for a job (called on job update/removal).
     */
    public void invalidateCron(String jobId) {
        cronCache.remove(jobId);
    }

    /**
     * Manually trigger a tick for the given time. Useful for testing.
     */
    public void triggerTick(LocalDateTime time) {
        tick(time);
    }

    /**
     * Blocks until all currently running jobs have completed (polling-based).
     * Useful for testing to wait for dispatched jobs to finish.
     */
    public boolean awaitRunningJobs(long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        while (!runningJobs.isEmpty()) {
            if (System.nanoTime() > deadline) {
                return false;
            }
            Thread.sleep(50);
        }
        return true;
    }

    // ---- internal ----

    private void tick() {
        tick(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES));
    }

    private void tick(LocalDateTime now) {
        log.debug("Tick at {}", now);

        for (Job job : registry.getAll()) {
            try {
                CronExpression cron = cronCache.computeIfAbsent(
                        job.getJobId(), k -> new CronExpression(job.getSchedule()));

                if (cron.matches(now)) {
                    dispatch(job);
                }
            } catch (IllegalArgumentException e) {
                log.error("Invalid cron for job '{}': {}", job.getJobId(), e.getMessage());
            }
        }
    }

    private void dispatch(Job job) {
        String id = job.getJobId();
        if (!runningJobs.add(id)) {
            log.warn("Skipping job '{}' — still running from previous tick", id);
            return;
        }

        workerPool.submit(() -> {
            try {
                log.info("Executing job '{}'", id);
                ExecutionResult result = job.getTask().execute(DEFAULT_TIMEOUT_SECONDS);
                logResult(id, result);
            } catch (Exception e) {
                log.error("Unexpected error executing job '{}'", id, e);
            } finally {
                runningJobs.remove(id);
            }
        });
    }

    private void logResult(String jobId, ExecutionResult result) {
        if (result.isSuccess()) {
            log.info("Result:  " + result.stdout());
            log.info("Job '{}' completed successfully in {}ms | exit={}", jobId,
                    result.duration().toMillis(), result.exitCode());
        } else if (result.timedOut()) {
            log.error("Job '{}' TIMED OUT after {}ms", jobId, result.duration().toMillis());
        } else {
            log.error("Job '{}' FAILED in {}ms | exit={} | stderr: {}", jobId,
                    result.duration().toMillis(), result.exitCode(), result.stderr());
        }

        if (!result.stdout().isBlank()) {
            log.debug("Job '{}' stdout:\n{}", jobId, result.stdout());
        }
    }

    private long computeInitialDelay() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime nextMinute = now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1);
        return java.time.Duration.between(now, nextMinute).toMillis();
    }
}
