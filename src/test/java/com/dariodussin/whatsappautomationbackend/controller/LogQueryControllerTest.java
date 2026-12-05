package com.dariodussin.whatsappautomationbackend.controller;

import com.dariodussin.whatsappautomationbackend.dto.MessageJobLogPageResponse;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLog;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLogStatus;
import com.dariodussin.whatsappautomationbackend.service.LogService;
import com.dariodussin.whatsappautomationbackend.service.MessageJobLogQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LogQueryControllerTest {

    @Mock
    private LogService logService;

    @Test
    void parseSortDefaultsToScheduledAtDesc() {
        Sort sort = LogQueryController.parseSort(null);
        assertEquals(Sort.by(Sort.Direction.DESC, "scheduledAt"), sort);
    }

    @Test
    void parseSortAcceptsWhitelistedField() {
        Sort sort = LogQueryController.parseSort("polledAt,asc");
        assertEquals(Sort.by(Sort.Direction.ASC, "polledAt"), sort);
    }

    @Test
    void parseSortRejectsUnknownField() {
        assertThrows(ResponseStatusException.class, () -> LogQueryController.parseSort("message,desc"));
    }

    @Test
    void parseSortRejectsInvalidDirection() {
        assertThrows(ResponseStatusException.class, () -> LogQueryController.parseSort("status,sideways"));
    }

    @Test
    void messageJobsUsesDefaultsAndCapsSize() {
        when(logService.searchMessageJobs(any(), any())).thenReturn(
                new MessageJobLogPageResponse(List.of(new MessageJobLog()), 0, 100, 1, 1));

        LogQueryController controller = new LogQueryController(logService);
        MessageJobLogPageResponse response = controller.messageJobs(
                "camp-1",
                MessageJobLogStatus.ERROR,
                "job-9",
                "inst",
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-12-31T00:00:00Z"),
                0,
                500,
                "completedAt,asc");

        assertEquals(1, response.totalElements());

        ArgumentCaptor<MessageJobLogQuery> queryCaptor = ArgumentCaptor.forClass(MessageJobLogQuery.class);
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(logService).searchMessageJobs(queryCaptor.capture(), pageableCaptor.capture());

        MessageJobLogQuery query = queryCaptor.getValue();
        assertEquals("camp-1", query.campaignId());
        assertEquals(MessageJobLogStatus.ERROR, query.status());
        assertEquals("job-9", query.jobId());
        assertEquals("inst", query.instanceName());

        Pageable pageable = pageableCaptor.getValue();
        assertEquals(0, pageable.getPageNumber());
        assertEquals(100, pageable.getPageSize());
        assertEquals(Sort.by(Sort.Direction.ASC, "completedAt"), pageable.getSort());
    }

    @Test
    void messageJobsRejectsNegativePage() {
        LogQueryController controller = new LogQueryController(logService);
        assertThrows(ResponseStatusException.class, () ->
                controller.messageJobs(null, null, null, null, null, null, -1, 20, "scheduledAt,desc"));
    }
}
