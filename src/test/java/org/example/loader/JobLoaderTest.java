package org.example.loader;

import org.example.model.ExecuteCommandTask;
import org.example.model.Job;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class JobLoaderTest {

    private JobLoader loader;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        loader = new JobLoader();
    }

    private Path writeJson(String fileName, String content) throws IOException {
        Path file = tempDir.resolve(fileName);
        Files.writeString(file, content);
        return file;
    }

    // ---- loadSingle ----

    @Test
    void loadValidJob() throws IOException {
        Path file = writeJson("test.json", """
                {
                  "job_id": "test-001",
                  "description": "A test job",
                  "schedule": "*/5 * * * *",
                  "task": {
                    "type": "execute_command",
                    "command": "echo hello"
                  }
                }
                """);

        Optional<Job> result = loader.loadSingle(file);

        assertTrue(result.isPresent());
        Job job = result.get();
        assertEquals("test-001", job.getJobId());
        assertEquals("A test job", job.getDescription());
        assertEquals("*/5 * * * *", job.getSchedule());
        assertInstanceOf(ExecuteCommandTask.class, job.getTask());
        assertEquals("echo hello", ((ExecuteCommandTask) job.getTask()).getCommand());
        assertEquals("test.json", job.getSourceFileName());
    }

    @Test
    void loadJobMissingJobId() throws IOException {
        Path file = writeJson("bad.json", """
                {
                  "description": "no id",
                  "schedule": "* * * * *",
                  "task": { "type": "execute_command", "command": "echo" }
                }
                """);

        assertTrue(loader.loadSingle(file).isEmpty());
    }

    @Test
    void loadJobMissingSchedule() throws IOException {
        Path file = writeJson("bad.json", """
                {
                  "job_id": "x",
                  "task": { "type": "execute_command", "command": "echo" }
                }
                """);

        assertTrue(loader.loadSingle(file).isEmpty());
    }

    @Test
    void loadJobMissingTask() throws IOException {
        Path file = writeJson("bad.json", """
                {
                  "job_id": "x",
                  "schedule": "* * * * *"
                }
                """);

        assertTrue(loader.loadSingle(file).isEmpty());
    }

    @Test
    void loadJobUnknownTaskType() throws IOException {
        Path file = writeJson("bad.json", """
                {
                  "job_id": "x",
                  "schedule": "* * * * *",
                  "task": { "type": "send_email", "to": "a@b.com" }
                }
                """);

        assertTrue(loader.loadSingle(file).isEmpty());
    }

    @Test
    void loadJobMissingCommand() throws IOException {
        Path file = writeJson("bad.json", """
                {
                  "job_id": "x",
                  "schedule": "* * * * *",
                  "task": { "type": "execute_command" }
                }
                """);

        assertTrue(loader.loadSingle(file).isEmpty());
    }

    @Test
    void loadJobInvalidJson() throws IOException {
        Path file = writeJson("bad.json", "NOT VALID JSON {{{");

        assertTrue(loader.loadSingle(file).isEmpty());
    }

    // ---- loadAll ----

    @Test
    void loadAllFromDirectory() throws IOException {
        writeJson("a.json", """
                {"job_id":"a","schedule":"* * * * *","task":{"type":"execute_command","command":"echo a"}}
                """);
        writeJson("b.json", """
                {"job_id":"b","schedule":"0 1 * * *","task":{"type":"execute_command","command":"echo b"}}
                """);
        // Non-json file should be ignored
        Files.writeString(tempDir.resolve("readme.txt"), "ignore me");

        List<Job> jobs = loader.loadAll(tempDir);
        assertEquals(2, jobs.size());
    }

    @Test
    void loadAllFromNonExistentDir() {
        List<Job> jobs = loader.loadAll(Path.of("/tmp/nonexistent_dir_xyz"));
        assertTrue(jobs.isEmpty());
    }

    @Test
    void loadAllSkipsBadFiles() throws IOException {
        writeJson("good.json", """
                {"job_id":"good","schedule":"* * * * *","task":{"type":"execute_command","command":"echo"}}
                """);
        writeJson("bad.json", "NOT JSON");

        List<Job> jobs = loader.loadAll(tempDir);
        assertEquals(1, jobs.size());
        assertEquals("good", jobs.get(0).getJobId());
    }
}
