package org.example.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExecuteCommandTaskTest {

    @Test
    void successfulCommandReturnsZeroExitCode() {
        ExecuteCommandTask task = new ExecuteCommandTask("echo 'hello world'");
        ExecutionResult result = task.execute(10);

        assertTrue(result.isSuccess());
        assertEquals(0, result.exitCode());
        assertEquals("hello world", result.stdout().trim());
        assertTrue(result.stderr().isBlank());
        assertFalse(result.timedOut());
        assertNotNull(result.duration());
    }

    @Test
    void failingCommandReturnsNonZeroExitCode() {
        ExecuteCommandTask task = new ExecuteCommandTask("exit 42");
        ExecutionResult result = task.execute(10);

        assertFalse(result.isSuccess());
        assertEquals(42, result.exitCode());
        assertFalse(result.timedOut());
    }

    @Test
    void commandCapturesStderr() {
        ExecuteCommandTask task = new ExecuteCommandTask("echo 'err' >&2");
        ExecutionResult result = task.execute(10);

        assertEquals(0, result.exitCode());
        assertTrue(result.stderr().contains("err"));
    }

    @Test
    void commandTimesOut() {
        ExecuteCommandTask task = new ExecuteCommandTask("sleep 30");
        ExecutionResult result = task.execute(1); // 1-second timeout

        assertTrue(result.timedOut());
        assertFalse(result.isSuccess());
        assertEquals(-1, result.exitCode());
    }

    @Test
    void getTypeReturnsExecuteCommand() {
        ExecuteCommandTask task = new ExecuteCommandTask("echo");
        assertEquals("execute_command", task.getType());
    }

    @Test
    void getCommandReturnsOriginalCommand() {
        ExecuteCommandTask task = new ExecuteCommandTask("/usr/bin/python script.py");
        assertEquals("/usr/bin/python script.py", task.getCommand());
    }

    @Test
    void multiLineStdoutCaptured() {
        ExecuteCommandTask task = new ExecuteCommandTask("printf 'line1\\nline2\\nline3'");
        ExecutionResult result = task.execute(10);

        assertTrue(result.isSuccess());
        String[] lines = result.stdout().split("\n");
        assertEquals(3, lines.length);
        assertEquals("line1", lines[0]);
        assertEquals("line3", lines[2]);
    }
}
