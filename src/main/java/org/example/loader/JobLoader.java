package org.example.loader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.model.ExecuteCommandTask;
import org.example.model.Job;
import org.example.model.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Loads {@link Job} definitions from JSON files in a directory.
 */
public class JobLoader {

    private static final Logger log = LoggerFactory.getLogger(JobLoader.class);
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Load all .json job files from the given directory.
     */
    public List<Job> loadAll(Path directory) {
        List<Job> jobs = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            log.error("Jobs directory does not exist or is not a directory: {}", directory);
            return jobs;
        }

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : stream) {
                loadSingle(file).ifPresent(jobs::add);
            }
        } catch (IOException e) {
            log.error("Failed to list job files in {}", directory, e);
        }

        log.info("Loaded {} job(s) from {}", jobs.size(), directory);
        return jobs;
    }

    /**
     * Load a single job definition from a JSON file.
     */
    public Optional<Job> loadSingle(Path file) {
        try {
            JsonNode root = mapper.readTree(file.toFile());

            String jobId = root.path("job_id").asText(null);
            if (jobId == null || jobId.isBlank()) {
                log.warn("Skipping file {} — missing or empty 'job_id'", file.getFileName());
                return Optional.empty();
            }

            String description = root.path("description").asText("");
            String schedule = root.path("schedule").asText(null);
            if (schedule == null || schedule.isBlank()) {
                log.warn("Skipping file {} — missing or empty 'schedule'", file.getFileName());
                return Optional.empty();
            }

            Task task = parseTask(root.path("task"), file);
            if (task == null) {
                return Optional.empty();
            }

            Job job = new Job(jobId, description, schedule, task);
            job.setSourceFileName(file.getFileName().toString());

            log.info("Loaded job '{}' from {}", jobId, file.getFileName());
            return Optional.of(job);

        } catch (Exception e) {
            log.error("Failed to parse job file {}: {}", file.getFileName(), e.getMessage());
            return Optional.empty();
        }
    }

    private Task parseTask(JsonNode taskNode, Path file) {
        if (taskNode.isMissingNode() || taskNode.isNull()) {
            log.warn("Skipping file {} — missing 'task' section", file.getFileName());
            return null;
        }

        String type = taskNode.path("type").asText("");
        return switch (type) {
            case "execute_command" -> {
                String command = taskNode.path("command").asText(null);
                if (command == null || command.isBlank()) {
                    log.warn("Skipping file {} — 'execute_command' task has no 'command'", file.getFileName());
                    yield null;
                }
                yield new ExecuteCommandTask(command);
            }
            default -> {
                log.warn("Skipping file {} — unknown task type '{}'", file.getFileName(), type);
                yield null;
            }
        };
    }
}
