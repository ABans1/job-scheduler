package org.example.model;

/**
 * Represents a scheduled job loaded from a JSON definition file.
 */
public class Job {

    private String jobId;
    private String description;
    private String schedule;
    private Task task;

    // Name of the source file this job was loaded from (for directory-watch tracking)
    private transient String sourceFileName;

    public Job() {
    }

    public Job(String jobId, String description, String schedule, Task task) {
        this.jobId = jobId;
        this.description = description;
        this.schedule = schedule;
        this.task = task;
    }

    public String getJobId() {
        return jobId;
    }

    public void setJobId(String jobId) {
        this.jobId = jobId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getSchedule() {
        return schedule;
    }

    public void setSchedule(String schedule) {
        this.schedule = schedule;
    }

    public Task getTask() {
        return task;
    }

    public void setTask(Task task) {
        this.task = task;
    }

    public String getSourceFileName() {
        return sourceFileName;
    }

    public void setSourceFileName(String sourceFileName) {
        this.sourceFileName = sourceFileName;
    }

    @Override
    public String toString() {
        return "Job{id='" + jobId + "', schedule='" + schedule + "', task=" + task + "}";
    }
}
