package org.example.registry;

import org.example.model.ExecuteCommandTask;
import org.example.model.Job;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class JobRegistryTest {

    private JobRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new JobRegistry();
    }

    private Job createJob(String id, String fileName) {
        Job job = new Job(id, "desc", "* * * * *", new ExecuteCommandTask("echo hi"));
        job.setSourceFileName(fileName);
        return job;
    }

    @Test
    void putAndGetJob() {
        Job job = createJob("job-1", "job-1.json");
        registry.put(job);

        assertEquals(1, registry.size());
        assertTrue(registry.get("job-1").isPresent());
        assertEquals("job-1", registry.get("job-1").get().getJobId());
    }

    @Test
    void putOverwritesExistingJob() {
        Job v1 = createJob("job-1", "job-1.json");
        v1.setDescription("version 1");
        registry.put(v1);

        Job v2 = createJob("job-1", "job-1.json");
        v2.setDescription("version 2");
        registry.put(v2);

        assertEquals(1, registry.size());
        assertEquals("version 2", registry.get("job-1").get().getDescription());
    }

    @Test
    void removeById() {
        registry.put(createJob("job-1", "job-1.json"));
        registry.put(createJob("job-2", "job-2.json"));

        Optional<Job> removed = registry.removeById("job-1");
        assertTrue(removed.isPresent());
        assertEquals("job-1", removed.get().getJobId());
        assertEquals(1, registry.size());
        assertFalse(registry.get("job-1").isPresent());
    }

    @Test
    void removeByIdNonExistent() {
        Optional<Job> removed = registry.removeById("ghost");
        assertFalse(removed.isPresent());
    }

    @Test
    void removeByFileName() {
        registry.put(createJob("job-1", "job-1.json"));
        registry.put(createJob("job-2", "job-2.json"));

        Optional<Job> removed = registry.removeByFileName("job-1.json");
        assertTrue(removed.isPresent());
        assertEquals("job-1", removed.get().getJobId());
        assertEquals(1, registry.size());
    }

    @Test
    void removeByFileNameNonExistent() {
        Optional<Job> removed = registry.removeByFileName("ghost.json");
        assertFalse(removed.isPresent());
    }

    @Test
    void getAllReturnsUnmodifiableView() {
        registry.put(createJob("a", "a.json"));
        registry.put(createJob("b", "b.json"));

        assertEquals(2, registry.getAll().size());
        assertThrows(UnsupportedOperationException.class,
                () -> registry.getAll().add(createJob("c", "c.json")));
    }

    @Test
    void removeByIdCleansUpFileMapping() {
        registry.put(createJob("job-1", "job-1.json"));
        registry.removeById("job-1");

        // File mapping should also be gone, so removeByFileName should return empty
        assertFalse(registry.removeByFileName("job-1.json").isPresent());
    }
}
