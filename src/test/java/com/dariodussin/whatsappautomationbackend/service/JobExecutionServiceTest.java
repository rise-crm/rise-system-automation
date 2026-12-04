package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.model.JobMetadata;
import com.dariodussin.whatsappautomationbackend.model.JobType;
import com.dariodussin.whatsappautomationbackend.model.ScheduleJob;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobExecutionServiceTest {

    @Mock
    private RiseApiService riseApiService;

    @Mock
    private EvolutionApiService evolutionApiService;

    @Mock
    private LogService logService;

    @Mock
    private ObjectProvider<LogService> logServiceProvider;

    @Test
    void sendsAndLogsEvolutionMessageIds() throws Exception {
        doAnswer(invocation -> {
            invocation.getArgument(0, java.util.function.Consumer.class).accept(logService);
            return null;
        }).when(logServiceProvider).ifAvailable(any());

        JobExecutionService service = new JobExecutionService(
                riseApiService, evolutionApiService, logServiceProvider, millis -> {});
        ScheduleJob job = sampleJob("job-1");
        when(riseApiService.getInstanceNameByCampaignId("camp-1")).thenReturn("inst-1");
        when(riseApiService.getGroupIdsByCampaignId("camp-1")).thenReturn(List.of("g1"));
        when(evolutionApiService.sendTextMessage(anyString(), anyString(), any())).thenReturn("MSG-OK");

        service.execute(job);

        verify(logService).logJobInstance("job-1", "inst-1");
        verify(evolutionApiService).sendTextMessage("inst-1", "g1", job.metadata());
        verify(logService).logGroupSent("job-1", "g1", "MSG-OK");
    }

    @Test
    void failureLogsGroupFailed() {
        doAnswer(invocation -> {
            invocation.getArgument(0, java.util.function.Consumer.class).accept(logService);
            return null;
        }).when(logServiceProvider).ifAvailable(any());

        JobExecutionService service = new JobExecutionService(
                riseApiService, evolutionApiService, logServiceProvider, millis -> {});
        ScheduleJob job = sampleJob("job-2");
        when(riseApiService.getInstanceNameByCampaignId("camp-1")).thenReturn("inst-1");
        when(riseApiService.getGroupIdsByCampaignId("camp-1")).thenReturn(List.of("g1"));
        doThrow(new RuntimeException("boom")).when(evolutionApiService).sendTextMessage(eq("inst-1"), eq("g1"), any());

        Exception error = assertThrows(Exception.class, () -> service.execute(job));
        assertTrue(error.getMessage().contains("g1"));
        verify(logService).logGroupFailed(eq("job-2"), eq("g1"), anyString());
        verify(logService, never()).logGroupSent(any(), any(), any());
    }

    private static ScheduleJob sampleJob(String id) {
        return new ScheduleJob(
                id,
                "camp-1",
                null,
                JobType.SEND_MESSAGE,
                new JobMetadata(null, null, null, null, "oi", null, false),
                "executing",
                null,
                null,
                null,
                null,
                null);
    }
}
