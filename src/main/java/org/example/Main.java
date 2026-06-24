package org.example;

import org.example.loader.JobLoader;
import org.example.model.Job;
import org.example.registry.JobRegistry;
import org.example.scheduler.JobScheduler;
import org.example.watcher.JobDirectoryWatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);
    private static final int WORKER_THREADS = 4;

    public static void main(String[] args) {
        String jobsDirPath = args.length > 0 ? args[0] : "jobs";
        Path jobsDir = Path.of(jobsDirPath).toAbsolutePath();

        log.info("=== Job Scheduler starting ===");
        log.info("Jobs directory: {}", jobsDir);

        if (!Files.isDirectory(jobsDir)) {
            log.error("Jobs directory does not exist: {}. Creating it.", jobsDir);
            try {
                Files.createDirectories(jobsDir);
            } catch (Exception e) {
                log.error("Failed to create jobs directory", e);
                System.exit(1);
            }
        }

        // 1. Load existing jobs
        JobLoader loader = new JobLoader();
        JobRegistry registry = new JobRegistry();

        List<Job> initialJobs = loader.loadAll(jobsDir);
        initialJobs.forEach(registry::put);

        log.info("Registry initialized with {} job(s)", registry.size());

        // 2. Start the scheduler
        JobScheduler scheduler = new JobScheduler(registry, WORKER_THREADS);
        scheduler.start();

        // 3. Start directory watcher for dynamic CRUD
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(jobsDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "job-dir-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();

        // 4. Graceful shutdown hook
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutdown signal received...");
            watcher.stop();
            scheduler.shutdown();
        }, "shutdown-hook"));

        log.info("=== Job Scheduler is running. Press Ctrl+C to stop. ===");

        // Keep main thread alive
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}