package org.example.watcher;

import org.example.loader.JobLoader;
import org.example.model.Job;
import org.example.registry.JobRegistry;
import org.example.scheduler.JobScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.util.Optional;

import static java.nio.file.StandardWatchEventKinds.*;

/**
 * Monitors a directory for JSON file additions, modifications, and deletions
 * using the Java NIO {@link WatchService}. Changes are reflected in the
 * {@link JobRegistry} without requiring a service restart.
 */
public class JobDirectoryWatcher implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(JobDirectoryWatcher.class);

    private final Path directory;
    private final JobLoader loader;
    private final JobRegistry registry;
    private final JobScheduler scheduler;
    private volatile boolean running = true;

    public JobDirectoryWatcher(Path directory, JobLoader loader, JobRegistry registry, JobScheduler scheduler) {
        this.directory = directory;
        this.loader = loader;
        this.registry = registry;
        this.scheduler = scheduler;
    }

    public void stop() {
        running = false;
    }

    @Override
    public void run() {
        try (WatchService watchService = FileSystems.getDefault().newWatchService()) {
            directory.register(watchService, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE);
            log.info("Watching directory for changes: {}", directory);

            while (running) {
                WatchKey key;
                try {
                    key = watchService.poll(2, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                if (key == null) {
                    continue;
                }

                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();

                    if (kind == OVERFLOW) {
                        log.warn("WatchService overflow — some events may have been lost");
                        continue;
                    }

                    @SuppressWarnings("unchecked")
                    WatchEvent<Path> pathEvent = (WatchEvent<Path>) event;
                    Path fileName = pathEvent.context();

                    if (!fileName.toString().endsWith(".json")) {
                        continue;
                    }

                    Path fullPath = directory.resolve(fileName);

                    if (kind == ENTRY_CREATE || kind == ENTRY_MODIFY) {
                        handleCreateOrModify(fullPath, fileName.toString());
                    } else if (kind == ENTRY_DELETE) {
                        handleDelete(fileName.toString());
                    }
                }

                boolean valid = key.reset();
                if (!valid) {
                    log.error("Watch key no longer valid — directory may have been deleted");
                    break;
                }
            }
        } catch (IOException e) {
            log.error("Failed to watch directory {}: {}", directory, e.getMessage(), e);
        }

        log.info("Directory watcher stopped.");
    }

    private void handleCreateOrModify(Path fullPath, String fileName) {
        // Small delay to allow file writes to complete
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        Optional<Job> jobOpt = loader.loadSingle(fullPath);
        if (jobOpt.isPresent()) {
            Job job = jobOpt.get();
            // Remove old mapping for this file (in case job_id changed)
            registry.removeByFileName(fileName);
            registry.put(job);
            scheduler.invalidateCron(job.getJobId());
            log.info("Job '{}' added/updated from file '{}'", job.getJobId(), fileName);
        } else {
            log.warn("File '{}' changed but could not be parsed as a valid job", fileName);
        }
    }

    private void handleDelete(String fileName) {
        Optional<Job> removed = registry.removeByFileName(fileName);
        removed.ifPresentOrElse(
                job -> {
                    scheduler.invalidateCron(job.getJobId());
                    log.info("Job '{}' removed (file '{}' deleted)", job.getJobId(), fileName);
                },
                () -> log.debug("Deleted file '{}' was not associated with any registered job", fileName)
        );
    }
}
