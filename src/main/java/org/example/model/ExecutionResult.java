package org.example.model;

import java.time.Duration;

public record ExecutionResult(
        int exitCode,
        String stdout,
        String stderr,
        Duration duration,
        boolean timedOut
) {
    public boolean isSuccess() {
        return exitCode == 0 && !timedOut;
    }
}
