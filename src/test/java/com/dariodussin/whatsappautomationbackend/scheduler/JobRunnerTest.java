package com.dariodussin.whatsappautomationbackend.scheduler;

import com.dariodussin.whatsappautomationbackend.model.JobMetadata;
import com.dariodussin.whatsappautomationbackend.model.JobStatus;
import com.dariodussin.whatsappautomationbackend.model.JobType;
import com.dariodussin.whatsappautomationbackend.model.ScheduleJob;
import com.dariodussin.whatsappautomationbackend.service.JobExecutionService;
import com.dariodussin.whatsappautomationbackend.service.JobPollingState;
import com.dariodussin.whatsappautomationbackend.service.LogService;
import com.dariodussin.whatsappautomationbackend.service.RiseApiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JobRunnerTest {

    private final RiseApiService riseApiService = mock(RiseApiService.class);
    private final JobExecutionService jobExecutionService = mock(JobExecutionService.class);
    private final JobPollingState pollingState = mock(JobPollingState.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<LogService> logServiceProvider = mock(ObjectProvider.class);
    private final LogService logService = mock(LogService.class);
    private JobRunner runner;

    @BeforeEach
    void setUp() {
        doAnswer(invocation -> {
            Consumer<LogService> consumer = invocation.getArgument(0);
            consumer.accept(logService);
            return null;
        }).when(logServiceProvider).ifAvailable(any());
        runner = new JobRunner(riseApiService, jobExecutionService, pollingState, logServiceProvider);
    }

    @Test
    void disabledPollingSkipsFetch() {
        when(pollingState.isEnabled()).thenReturn(false);

        runner.runJobs();

        verify(riseApiService, never()).fetchPendingTasks();
        verifyNoInteractions(jobExecutionService);
    }

    @Test
    void enabledPollingFetchesTasks() {
        when(pollingState.isEnabled()).thenReturn(true);
        when(riseApiService.fetchPendingTasks()).thenReturn(List.of());

        runner.runJobs();

        verify(riseApiService).fetchPendingTasks();
        verify(logService, never()).logJobsPolled(any());
    }

    @Test
    void successfulJobWritesLogs() throws Exception {
        ScheduleJob job = sampleJob("job-2");
        when(pollingState.isEnabled()).thenReturn(true);
        when(riseApiService.fetchPendingTasks()).thenReturn(List.of(job));

        runner.runJobs();

        verify(logService).logJobsPolled(List.of(job));
        verify(logService).logJobClaimed(job, null);
        verify(jobExecutionService).execute(job);
        verify(riseApiService).updateJobStatus("job-2", JobStatus.COMPLETED, null);
        verify(logService).logJobCompleted("job-2");
    }

    private static ScheduleJob sampleJob(String id) {
        return new ScheduleJob(
                id,
                "camp-1",
                null,
                JobType.SEND_MESSAGE,
                new JobMetadata(null, null, null, null, "oi", null, false),
                "pending",
                null,
                null,
                null,
                null,
                null);
    }
}
