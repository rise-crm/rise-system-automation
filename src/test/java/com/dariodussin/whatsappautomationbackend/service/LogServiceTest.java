package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.dto.MessageJobLogPageResponse;
import com.dariodussin.whatsappautomationbackend.model.GroupSendStatus;
import com.dariodussin.whatsappautomationbackend.model.JobMetadata;
import com.dariodussin.whatsappautomationbackend.model.JobType;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLog;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLogStatus;
import com.dariodussin.whatsappautomationbackend.model.ScheduleJob;
import com.dariodussin.whatsappautomationbackend.model.ModerationLog;
import com.dariodussin.whatsappautomationbackend.repository.MessageJobLogRepository;
import com.dariodussin.whatsappautomationbackend.repository.ModerationLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LogServiceTest {

    private static final Instant NOW = Instant.parse("2026-04-04T15:00:00Z");

    @Mock
    private MessageJobLogRepository repository;

    @Mock
    private ModerationLogRepository moderationLogRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    private LogService logService;

    @BeforeEach
    void setUp() {
        // Run log writes inline so unit tests stay deterministic.
        logService = new LogService(repository, moderationLogRepository, mongoTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run);
    }

    @Test
    void emptyPollDoesNotTouchRepository() {
        logService.logJobsPolled(List.of());
        verify(repository, never()).save(any());
    }

    @Test
    void polledCreatesDocWithRiseTimestamps() {
        when(repository.findByJobId("job-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        logService.logJobsPolled(List.of(sampleJob("job-1")));

        ArgumentCaptor<MessageJobLog> captor = ArgumentCaptor.forClass(MessageJobLog.class);
        verify(repository).save(captor.capture());
        MessageJobLog saved = captor.getValue();
        assertEquals("job-1", saved.getJobId());
        assertEquals(MessageJobLogStatus.POLLED, saved.getStatus());
        assertEquals(NOW, saved.getPolledAt());
        assertEquals(Instant.parse("2026-04-04T12:00:00Z"), saved.getCreatedAt());
        assertEquals(Instant.parse("2026-04-04T14:00:00Z"), saved.getScheduledAt());
    }

    @Test
    void polledDoesNotDowngradeClaimedStatus() {
        MessageJobLog existing = new MessageJobLog();
        existing.setJobId("job-1");
        existing.setStatus(MessageJobLogStatus.CLAIMED);
        when(repository.findByJobId("job-1")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        logService.logJobsPolled(List.of(sampleJob("job-1")));

        ArgumentCaptor<MessageJobLog> captor = ArgumentCaptor.forClass(MessageJobLog.class);
        verify(repository).save(captor.capture());
        assertEquals(MessageJobLogStatus.CLAIMED, captor.getValue().getStatus());
    }

    @Test
    void claimedSetsScheduleLag() {
        when(repository.findByJobId("job-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        logService.logJobClaimed(sampleJob("job-1"), "inst-1");

        ArgumentCaptor<MessageJobLog> captor = ArgumentCaptor.forClass(MessageJobLog.class);
        verify(repository).save(captor.capture());
        MessageJobLog saved = captor.getValue();
        assertEquals(MessageJobLogStatus.CLAIMED, saved.getStatus());
        assertEquals("inst-1", saved.getInstanceName());
        assertEquals(3_600_000L, saved.getScheduleLagMs());
    }

    @Test
    void groupSentStoresEvolutionMessageId() {
        MessageJobLog existing = new MessageJobLog();
        existing.setJobId("job-1");
        when(repository.findByJobId("job-1")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        logService.logGroupSent("job-1", "g1", "MSG-123");

        ArgumentCaptor<MessageJobLog> captor = ArgumentCaptor.forClass(MessageJobLog.class);
        verify(repository).save(captor.capture());
        MessageJobLog saved = captor.getValue();
        assertEquals(GroupSendStatus.SENT, saved.getGroups().get(0).getStatus());
        assertEquals("MSG-123", saved.getGroups().get(0).getEvolutionMessageId());
        assertTrue(saved.getEvolutionMessageIds().contains("MSG-123"));
    }

    @Test
    void repositoryFailureIsSwallowed() {
        when(repository.findByJobId("job-1")).thenThrow(new RuntimeException("mongo down"));
        logService.logJobCompleted("job-1");
        verify(repository, never()).save(any());
    }

    @Test
    void timestampsUseEnqueueTimeNotPersistTime() {
        AtomicReference<Instant> now = new AtomicReference<>(NOW);
        AtomicReference<Runnable> queued = new AtomicReference<>();
        Clock movingClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        LogService delayed = new LogService(repository, moderationLogRepository, mongoTemplate,
                movingClock, queued::set);

        when(repository.findByJobId("job-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        delayed.logJobCompleted("job-1");
        now.set(NOW.plusSeconds(30));
        queued.get().run();

        ArgumentCaptor<MessageJobLog> captor = ArgumentCaptor.forClass(MessageJobLog.class);
        verify(repository).save(captor.capture());
        assertEquals(NOW, captor.getValue().getCompletedAt());
    }

    @Test
    void searchMessageJobsAppliesFiltersAndPagination() {
        MessageJobLog doc = new MessageJobLog();
        doc.setJobId("job-1");
        when(mongoTemplate.count(any(Query.class), eq(MessageJobLog.class))).thenReturn(21L);
        when(mongoTemplate.find(any(Query.class), eq(MessageJobLog.class))).thenReturn(List.of(doc));

        Instant from = Instant.parse("2026-04-01T00:00:00Z");
        Instant to = Instant.parse("2026-04-30T23:59:59Z");
        MessageJobLogQuery filters = new MessageJobLogQuery(
                "camp-1", MessageJobLogStatus.COMPLETED, "job-1", "inst-a", from, to);
        MessageJobLogPageResponse page = logService.searchMessageJobs(
                filters, PageRequest.of(1, 10, Sort.by(Sort.Direction.DESC, "scheduledAt")));

        assertEquals(1, page.content().size());
        assertEquals("job-1", page.content().get(0).getJobId());
        assertEquals(1, page.page());
        assertEquals(10, page.size());
        assertEquals(21L, page.totalElements());
        assertEquals(3, page.totalPages());

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).count(queryCaptor.capture(), eq(MessageJobLog.class));
        String query = queryCaptor.getValue().toString();
        assertTrue(query.contains("campaignId"));
        assertTrue(query.contains("status"));
        assertTrue(query.contains("jobId"));
        assertTrue(query.contains("instanceName"));
        assertTrue(query.contains("scheduledAt"));
    }

    @Test
    void buildMessageJobQueryOmitsNullFilters() {
        Query query = LogService.buildMessageJobQuery(new MessageJobLogQuery(null, null, null, null, null, null));
        assertEquals("Query: {}, Fields: {}, Sort: {}", query.toString());
    }

    @Test
    void moderationPersistsBanDetails() {
        when(moderationLogRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        logService.logModeration(new ModerationLogRequest(
                "camp-1",
                "group@g.us",
                "5511999@s.whatsapp.net",
                "5511999@s.whatsapp.net",
                "MSG-9",
                "link",
                "guardian",
                "admin",
                "conversation",
                true,
                true,
                false,
                true,
                false,
                false,
                false,
                null,
                "veja https://evil.example"));

        ArgumentCaptor<ModerationLog> captor = ArgumentCaptor.forClass(ModerationLog.class);
        verify(moderationLogRepository).save(captor.capture());
        ModerationLog saved = captor.getValue();
        assertEquals(NOW, saved.getAt());
        assertEquals("link", saved.getReason());
        assertEquals("MSG-9", saved.getEvolutionMessageId());
        assertTrue(saved.isMessageDeleted());
        assertTrue(saved.isParticipantRemoved());
        assertEquals("veja https://evil.example", saved.getMessagePreview());
    }

    private static ScheduleJob sampleJob(String id) {
        return new ScheduleJob(
                id,
                "camp-1",
                OffsetDateTime.parse("2026-04-04T14:00:00Z"),
                JobType.SEND_MESSAGE,
                new JobMetadata(null, null, "2026-04-04", "14:00", "oi", null, false),
                "pending",
                null,
                0,
                OffsetDateTime.parse("2026-04-04T12:00:00Z"),
                OffsetDateTime.parse("2026-04-04T13:00:00Z"),
                null);
    }
}
