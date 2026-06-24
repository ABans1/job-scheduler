package org.example.model;

/**
 * Extensible interface for job tasks.
 * Implement this interface to support new task types beyond command execution.
 */
public interface Task {

    /**
     * Execute the task and return the result.
     */
    ExecutionResult execute(long timeoutSeconds);

    /**
     * @return the task type identifier (e.g. "execute_command")
     */
    String getType();
}
