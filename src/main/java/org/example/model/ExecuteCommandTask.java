package org.example.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Task implementation that executes an OS command via ProcessBuilder.
 */
public class ExecuteCommandTask implements Task {

    private static final Logger log = LoggerFactory.getLogger(ExecuteCommandTask.class);

    private final String command;

    public ExecuteCommandTask(String command) {
        this.command = command;
    }

    public String getCommand() {
        return command;
    }

    @Override
    public String getType() {
        return "execute_command";
    }

    @Override
    public ExecutionResult execute(long timeoutSeconds) {
        Instant start = Instant.now();
        try {
            ProcessBuilder pb = new ProcessBuilder("/bin/sh", "-c", command);
            pb.redirectErrorStream(false);
            Process process = pb.start();

            // Read streams in separate threads to avoid blocking before waitFor
            CompletableFuture<String> stdoutFuture = CompletableFuture.supplyAsync(() -> {
                try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    return reader.lines().collect(Collectors.joining("\n"));
                } catch (Exception e) {
                    return "";
                }
            });
            CompletableFuture<String> stderrFuture = CompletableFuture.supplyAsync(() -> {
                try (var reader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                    return reader.lines().collect(Collectors.joining("\n"));
                } catch (Exception e) {
                    return "";
                }
            });

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            Duration elapsed = Duration.between(start, Instant.now());

            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS); // allow cleanup
                String stdout = stdoutFuture.getNow("");
                String stderr = stderrFuture.getNow("");
                log.warn("Command timed out after {}s: {}", timeoutSeconds, command);
                return new ExecutionResult(-1, stdout, stderr, elapsed, true);
            }

            String stdout = stdoutFuture.get(5, TimeUnit.SECONDS);
            String stderr = stderrFuture.get(5, TimeUnit.SECONDS);
            return new ExecutionResult(process.exitValue(), stdout, stderr, elapsed, false);

        } catch (Exception e) {
            Duration elapsed = Duration.between(start, Instant.now());
            log.error("Failed to execute command: {}", command, e);
            return new ExecutionResult(-1, "", e.getMessage(), elapsed, false);
        }
    }

    @Override
    public String toString() {
        return "ExecuteCommandTask{command='" + command + "'}";
    }
}
