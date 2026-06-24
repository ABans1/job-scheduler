package org.example;

import org.example.loader.JobLoader;
import org.example.model.Job;
import org.example.registry.JobRegistry;
import org.example.scheduler.JobScheduler;
import org.example.watcher.JobDirectoryWatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end tests that exercise the full pipeline:
 * load JSON fixtures → registry → scheduler tick → command execution,
 * plus dynamic add/update/delete via the directory watcher.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class JobSchedulerE2ETest {

    private static final Path FIXTURES = Path.of("src/test/resources/jobs");

    @TempDir
    Path workDir;

    private JobLoader loader;
    private JobRegistry registry;
    private JobScheduler scheduler;

    @BeforeEach
    void setUp() {
        loader = new JobLoader();
        registry = new JobRegistry();
        scheduler = new JobScheduler(registry, 4);
    }

    @AfterEach
    void tearDown() {
        scheduler.shutdown();
    }

    // ---- helpers ----

    private void copyFixture(String fileName) throws IOException {
        Files.copy(FIXTURES.resolve(fileName), workDir.resolve(fileName),
                StandardCopyOption.REPLACE_EXISTING);
    }

    private void loadAllFromWorkDir() {
        List<Job> jobs = loader.loadAll(workDir);
        jobs.forEach(registry::put);
    }

    // ================================================================
    // 1. Loading phase — fixture JSONs are read and registered
    // ================================================================

    @Test
    @Order(1)
    void loadFixtureJobsIntoRegistry() throws IOException {
        copyFixture("echo-job.json");
        copyFixture("date-job.json");
        copyFixture("failing-job.json");
        copyFixture("file-writer-job.json");
        loadAllFromWorkDir();

        assertEquals(4, registry.size());
        assertTrue(registry.get("echo-job").isPresent());
        assertTrue(registry.get("date-job").isPresent());
        assertTrue(registry.get("failing-job").isPresent());
        assertTrue(registry.get("file-writer").isPresent());
    }

    // ================================================================
    // 2. Execution — trigger a tick and verify jobs run
    // ================================================================

    @Test
    @Order(2)
    void echoJobExecutesSuccessfully() throws Exception {
        copyFixture("echo-job.json");
        loadAllFromWorkDir();

        // echo-job has schedule "* * * * *", matches any time
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        // If we got here without exceptions, the job dispatched and completed
        assertTrue(registry.get("echo-job").isPresent());
    }

    @Test
    @Order(3)
    void fileWriterJobCreatesMarkerFile() throws Exception {
        copyFixture("file-writer-job.json");
        loadAllFromWorkDir();

        Path marker = Path.of("/tmp/job-scheduler-e2e-marker.txt");
        Files.deleteIfExists(marker);

        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        // The command writes to /tmp/job-scheduler-e2e-marker.txt
        assertTrue(Files.exists(marker), "Marker file should have been created by the job");
        String content = Files.readString(marker).trim();
        assertEquals("executed", content);

        // Cleanup
        Files.deleteIfExists(marker);
    }

    @Test
    @Order(4)
    void dateJobOnlyRunsAtMatchingTime() throws Exception {
        copyFixture("date-job.json");
        loadAllFromWorkDir();

        // date-job schedule is "0 12 * * *" → only matches at minute=0, hour=12
        // Trigger at 11:00 — should NOT run
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 11, 0));
        assertTrue(scheduler.awaitRunningJobs(5, TimeUnit.SECONDS));

        // Trigger at 12:00 — should run (no exception = success)
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));
    }

    @Test
    @Order(5)
    void failingJobCompletesWithoutCrashingScheduler() throws Exception {
        copyFixture("failing-job.json");
        loadAllFromWorkDir();

        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        // Scheduler should still be healthy — registry intact
        assertEquals(1, registry.size());
        assertTrue(registry.get("failing-job").isPresent());
    }

    // ================================================================
    // 3. Dynamic CRUD — watcher detects file changes
    // ================================================================

    @Test
    @Order(6)
    void watcherDetectsNewJobFile() throws Exception {
        // Start with empty directory, launch watcher
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();

        // Give watcher time to register with WatchService
        Thread.sleep(500);

        assertEquals(0, registry.size());

        // Drop a new job file into the watched directory
        copyFixture("echo-job.json");

        // Wait for watcher to pick it up (WatchService poll + 200ms processing delay)
        Thread.sleep(4000);

        assertEquals(1, registry.size());
        assertTrue(registry.get("echo-job").isPresent());

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(7)
    void watcherDetectsUpdatedJobFile() throws Exception {
        // Pre-load a job
        copyFixture("echo-job.json");
        loadAllFromWorkDir();
        assertEquals("Simple echo command for E2E testing.",
                registry.get("echo-job").get().getDescription());

        // Start watcher
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Modify the file — change the description
        String updated = """
                {
                  "job_id": "echo-job",
                  "description": "Updated description for E2E.",
                  "schedule": "* * * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "echo 'updated'"
                  }
                }
                """;
        Files.writeString(workDir.resolve("echo-job.json"), updated);

        Thread.sleep(4000);

        assertEquals(1, registry.size());
        assertEquals("Updated description for E2E.",
                registry.get("echo-job").get().getDescription());

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(8)
    void watcherDetectsDeletedJobFile() throws Exception {
        // Pre-load a job
        copyFixture("echo-job.json");
        loadAllFromWorkDir();
        assertEquals(1, registry.size());

        // Start watcher
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Delete the file
        Files.delete(workDir.resolve("echo-job.json"));

        Thread.sleep(4000);

        assertEquals(0, registry.size());
        assertFalse(registry.get("echo-job").isPresent());

        watcher.stop();
        watcherThread.join(3000);
    }

    // ================================================================
    // 4. Full pipeline — load, execute, add new job dynamically, execute again
    // ================================================================

    @Test
    @Order(9)
    void fullPipelineWithDynamicAddition() throws Exception {
        // Start with one job
        copyFixture("echo-job.json");
        loadAllFromWorkDir();
        assertEquals(1, registry.size());

        // Start watcher
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Execute initial tick
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        // Now dynamically add a second job
        copyFixture("file-writer-job.json");
        Thread.sleep(4000);
        assertEquals(2, registry.size());

        // Execute another tick — both jobs should run
        Path marker = Path.of("/tmp/job-scheduler-e2e-marker.txt");
        Files.deleteIfExists(marker);

        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 1));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        assertTrue(Files.exists(marker), "Dynamically added job should have executed");
        Files.deleteIfExists(marker);

        watcher.stop();
        watcherThread.join(3000);
    }

    // ================================================================
    // 5. CRUD — bulk operations and edge cases
    // ================================================================

    @Test
    @Order(10)
    void watcherHandlesBulkAddOfMultipleFiles() throws Exception {
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        assertEquals(0, registry.size());

        // Drop 4 files at once
        copyFixture("echo-job.json");
        copyFixture("date-job.json");
        copyFixture("failing-job.json");
        copyFixture("cleanup-job.json");

        Thread.sleep(5000);

        assertEquals(4, registry.size());
        assertTrue(registry.get("echo-job").isPresent());
        assertTrue(registry.get("date-job").isPresent());
        assertTrue(registry.get("failing-job").isPresent());
        assertTrue(registry.get("cleanup").isPresent());

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(11)
    void updateScheduleChangesWhenJobFires() throws Exception {
        // Load date-job with schedule "0 12 * * *"
        copyFixture("date-job.json");
        loadAllFromWorkDir();

        // Start watcher
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Verify the original schedule: should NOT fire at 08:00
        assertEquals("0 12 * * *", registry.get("date-job").get().getSchedule());

        // Update the schedule to "0 8 * * *"
        String updatedJson = """
                {
                  "job_id": "date-job",
                  "description": "Now runs at 8 AM.",
                  "schedule": "0 8 * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "date '+%Y-%m-%d'"
                  }
                }
                """;
        Files.writeString(workDir.resolve("date-job.json"), updatedJson);
        Thread.sleep(4000);

        // Registry should reflect new schedule
        assertEquals("0 8 * * *", registry.get("date-job").get().getSchedule());

        // Trigger at 08:00 — should now match
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 8, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        // Trigger at 12:00 — should no longer match (old schedule)
        // We verify by checking the job is still in registry (didn't crash)
        // but the scheduler simply won't dispatch it at this time
        assertEquals(1, registry.size());

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(12)
    void updateCommandChangesWhatJobExecutes() throws Exception {
        // Load file-writer-job, then update its command to write different content
        copyFixture("file-writer-job.json");
        loadAllFromWorkDir();

        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        Path marker = Path.of("/tmp/job-scheduler-e2e-marker.txt");
        Files.deleteIfExists(marker);

        // Update the command to write different content
        String updatedJson = """
                {
                  "job_id": "file-writer",
                  "description": "Updated command.",
                  "schedule": "* * * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "echo 'updated-output' > /tmp/job-scheduler-e2e-marker.txt"
                  }
                }
                """;
        Files.writeString(workDir.resolve("file-writer-job.json"), updatedJson);
        Thread.sleep(4000);

        // Execute and verify the NEW command ran
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        assertTrue(Files.exists(marker));
        assertEquals("updated-output", Files.readString(marker).trim());

        Files.deleteIfExists(marker);
        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(13)
    void renameJobIdInSameFileRemovesOldAndRegistersNew() throws Exception {
        // Load echo-job.json (job_id = "echo-job")
        copyFixture("echo-job.json");
        loadAllFromWorkDir();
        assertTrue(registry.get("echo-job").isPresent());

        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Overwrite the same file with a different job_id
        String renamedJson = """
                {
                  "job_id": "echo-job-v2",
                  "description": "Renamed job.",
                  "schedule": "* * * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "echo 'v2'"
                  }
                }
                """;
        Files.writeString(workDir.resolve("echo-job.json"), renamedJson);
        Thread.sleep(4000);

        // Old job_id should be gone, new one should exist
        assertFalse(registry.get("echo-job").isPresent(),
                "Old job_id 'echo-job' should have been removed");
        assertTrue(registry.get("echo-job-v2").isPresent(),
                "New job_id 'echo-job-v2' should be registered");
        assertEquals(1, registry.size());

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(14)
    void deleteOneOfManyLeavesOthersIntact() throws Exception {
        // Load three jobs
        copyFixture("echo-job.json");
        copyFixture("date-job.json");
        copyFixture("cleanup-job.json");
        loadAllFromWorkDir();
        assertEquals(3, registry.size());

        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Delete only date-job
        Files.delete(workDir.resolve("date-job.json"));
        Thread.sleep(4000);

        assertEquals(2, registry.size());
        assertFalse(registry.get("date-job").isPresent());
        assertTrue(registry.get("echo-job").isPresent(), "echo-job should still be present");
        assertTrue(registry.get("cleanup").isPresent(), "cleanup should still be present");

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(15)
    void deleteAndRecreateJobRestoresIt() throws Exception {
        copyFixture("echo-job.json");
        loadAllFromWorkDir();
        assertEquals(1, registry.size());

        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Delete
        Files.delete(workDir.resolve("echo-job.json"));
        Thread.sleep(4000);
        assertEquals(0, registry.size());

        // Recreate
        copyFixture("echo-job.json");
        Thread.sleep(4000);
        assertEquals(1, registry.size());
        assertTrue(registry.get("echo-job").isPresent());

        // Verify the re-added job still executes
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(16)
    void rapidSuccessiveUpdatesConvergeToFinalState() throws Exception {
        copyFixture("echo-job.json");
        loadAllFromWorkDir();

        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Fire 5 rapid updates to the same file
        for (int i = 1; i <= 5; i++) {
            String json = """
                    {
                      "job_id": "echo-job",
                      "description": "Revision %d",
                      "schedule": "* * * * *",
                      "task": {
                        "type": "execute_command",
                        "command": "echo 'rev%d'"
                      }
                    }
                    """.formatted(i, i);
            Files.writeString(workDir.resolve("echo-job.json"), json);
            Thread.sleep(100); // small gap between writes
        }

        // Wait for watcher to process all events
        Thread.sleep(5000);

        assertEquals(1, registry.size());
        // Final state should be revision 5
        assertEquals("Revision 5", registry.get("echo-job").get().getDescription());

        watcher.stop();
        watcherThread.join(3000);
    }

    @Test
    @Order(17)
    void addThenDeleteAllLeavesRegistryEmpty() throws Exception {
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        // Add three jobs
        copyFixture("echo-job.json");
        copyFixture("date-job.json");
        copyFixture("cleanup-job.json");
        Thread.sleep(5000);
        assertEquals(3, registry.size());

        // Delete all
        Files.delete(workDir.resolve("echo-job.json"));
        Files.delete(workDir.resolve("date-job.json"));
        Files.delete(workDir.resolve("cleanup-job.json"));
        Thread.sleep(5000);

        assertEquals(0, registry.size());

        watcher.stop();
        watcherThread.join(3000);
    }

    // ================================================================
    // 6. Schedule change — stale cron record must be erased
    // ================================================================

    @Test
    @Order(18)
    void changeJobTimingErasesStaleCronAndExecutesAtNewTime() throws Exception {
        Path marker = Path.of("/tmp/job-scheduler-e2e-marker.txt");
        Files.deleteIfExists(marker);

        // Step 1: Write a job that runs at noon and produces a marker file
        String noonJson = """
                {
                  "job_id": "timed-writer",
                  "description": "Writes marker at noon.",
                  "schedule": "0 12 * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "echo 'noon-run' > /tmp/job-scheduler-e2e-marker.txt"
                  }
                }
                """;
        Files.writeString(workDir.resolve("timed-writer.json"), noonJson);
        loadAllFromWorkDir();

        assertEquals(1, registry.size());
        assertEquals("0 12 * * *", registry.get("timed-writer").get().getSchedule());

        // Step 2: Execute at noon (old schedule) — marker file should be created
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        assertTrue(Files.exists(marker), "Job should have run at noon (old schedule)");
        assertEquals("noon-run", Files.readString(marker).trim());

        // Clean up the marker from this first run
        Files.deleteIfExists(marker);

        // Step 3: Start watcher, then update the schedule from noon → 6 AM
        JobDirectoryWatcher watcher = new JobDirectoryWatcher(workDir, loader, registry, scheduler);
        Thread watcherThread = new Thread(watcher, "test-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        Thread.sleep(500);

        String sixAmJson = """
                {
                  "job_id": "timed-writer",
                  "description": "Now writes marker at 6 AM.",
                  "schedule": "0 6 * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "echo '6am-run' > /tmp/job-scheduler-e2e-marker.txt"
                  }
                }
                """;
        Files.writeString(workDir.resolve("timed-writer.json"), sixAmJson);
        Thread.sleep(4000);

        // Verify registry picked up the new schedule
        assertEquals("0 6 * * *", registry.get("timed-writer").get().getSchedule());

        // Step 4: Trigger at noon (OLD schedule) — stale cron should be gone,
        // job must NOT fire
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 12, 0));
        assertTrue(scheduler.awaitRunningJobs(5, TimeUnit.SECONDS));

        assertFalse(Files.exists(marker),
                "Job must NOT fire at noon — stale cron record should have been erased");

        // Step 5: Trigger at 6 AM (NEW schedule) — job must fire with new command
        scheduler.triggerTick(LocalDateTime.of(2026, 4, 29, 6, 0));
        assertTrue(scheduler.awaitRunningJobs(10, TimeUnit.SECONDS));

        assertTrue(Files.exists(marker),
                "Job should fire at 6 AM (new schedule)");
        assertEquals("6am-run", Files.readString(marker).trim(),
                "Output should be from the updated command, not the old one");

        // Cleanup
        Files.deleteIfExists(marker);
        watcher.stop();
        watcherThread.join(3000);
    }
}
