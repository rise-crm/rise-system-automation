package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.dto.MessageJobLogPageResponse;
import com.dariodussin.whatsappautomationbackend.model.GroupSendLog;
import com.dariodussin.whatsappautomationbackend.model.GroupSendStatus;
import com.dariodussin.whatsappautomationbackend.model.JobMetadata;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLog;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLogStatus;
import com.dariodussin.whatsappautomationbackend.model.ModerationLog;
import com.dariodussin.whatsappautomationbackend.model.ScheduleJob;
import com.dariodussin.whatsappautomationbackend.repository.MessageJobLogRepository;
import com.dariodussin.whatsappautomationbackend.repository.ModerationLogRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

@Service
@ConditionalOnProperty(name = "app.logs.mongo.enabled", matchIfMissing = true)
public class LogService {

    private static final int MESSAGE_PREVIEW_LIMIT = 200;

    private static final Set<MessageJobLogStatus> ACTIVE_OR_TERMINAL = EnumSet.of(
            MessageJobLogStatus.CLAIMED,
            MessageJobLogStatus.COMPLETED,
            MessageJobLogStatus.ERROR);

    private final MessageJobLogRepository repository;
    private final ModerationLogRepository moderationLogRepository;
    private final MongoTemplate mongoTemplate;
    private final Clock clock;
    private final Executor logExecutor;

    public LogService(MessageJobLogRepository repository,
                      ModerationLogRepository moderationLogRepository,
                      MongoTemplate mongoTemplate,
                      Clock clock,
                      @Qualifier("logExecutor") Executor logExecutor) {
        this.repository = repository;
        this.moderationLogRepository = moderationLogRepository;
        this.mongoTemplate = mongoTemplate;
        this.clock = clock;
        this.logExecutor = logExecutor;
    }

    public MessageJobLogPageResponse searchMessageJobs(MessageJobLogQuery filters, Pageable pageable) {
        Query query = buildMessageJobQuery(filters);
        long total = mongoTemplate.count(query, MessageJobLog.class);
        query.with(pageable);
        List<MessageJobLog> content = mongoTemplate.find(query, MessageJobLog.class);
        int totalPages = pageable.getPageSize() == 0
                ? 0
                : (int) Math.ceil((double) total / pageable.getPageSize());
        return new MessageJobLogPageResponse(
                content,
                pageable.getPageNumber(),
                pageable.getPageSize(),
                total,
                totalPages);
    }

    static Query buildMessageJobQuery(MessageJobLogQuery filters) {
        Query query = new Query();
        if (filters == null) {
            return query;
        }
        if (filters.campaignId() != null) {
            query.addCriteria(Criteria.where("campaignId").is(filters.campaignId()));
        }
        if (filters.status() != null) {
            query.addCriteria(Criteria.where("status").is(filters.status()));
        }
        if (filters.jobId() != null) {
            query.addCriteria(Criteria.where("jobId").is(filters.jobId()));
        }
        if (filters.instanceName() != null) {
            query.addCriteria(Criteria.where("instanceName").is(filters.instanceName()));
        }
        if (filters.scheduledFrom() != null || filters.scheduledTo() != null) {
            Criteria range = Criteria.where("scheduledAt");
            if (filters.scheduledFrom() != null) {
                range = range.gte(filters.scheduledFrom());
            }
            if (filters.scheduledTo() != null) {
                range = range.lte(filters.scheduledTo());
            }
            query.addCriteria(range);
        }
        return query;
    }

    public void logJobsPolled(List<ScheduleJob> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            return;
        }
        for (ScheduleJob job : jobs) {
            safeRun("polled", job != null ? job.id() : null, at -> upsertPolled(job, at));
        }
    }

    public void logJobClaimed(ScheduleJob job, String instanceName) {
        if (job == null || job.id() == null || job.id().isBlank()) {
            return;
        }
        safeRun("claimed", job.id(), at -> {
            MessageJobLog log = findOrCreate(job);
            applyJobSnapshot(log, job);
            log.setClaimedAt(at);
            if (instanceName != null && !instanceName.isBlank()) {
                log.setInstanceName(instanceName);
            }
            if (log.getScheduledAt() != null) {
                log.setScheduleLagMs(at.toEpochMilli() - log.getScheduledAt().toEpochMilli());
            }
            log.setStatus(MessageJobLogStatus.CLAIMED);
            repository.save(log);
        });
    }

    /** Sets WhatsApp instance after claim without rewriting claimedAt/status. */
    public void logJobInstance(String jobId, String instanceName) {
        if (jobId == null || jobId.isBlank() || instanceName == null || instanceName.isBlank()) {
            return;
        }
        safeRun("instance", jobId, at -> {
            MessageJobLog log = findOrCreateByJobId(jobId);
            log.setInstanceName(instanceName);
            repository.save(log);
        });
    }

    public void logGroupSent(String jobId, String groupId, String evolutionMessageId) {
        upsertGroup(jobId, groupId, GroupSendStatus.SENT, null, evolutionMessageId);
    }

    public void logGroupFailed(String jobId, String groupId, String error) {
        upsertGroup(jobId, groupId, GroupSendStatus.FAILED, error, null);
    }

    public void logJobCompleted(String jobId) {
        if (jobId == null || jobId.isBlank()) {
            return;
        }
        safeRun("completed", jobId, at -> {
            MessageJobLog log = findOrCreateByJobId(jobId);
            log.setCompletedAt(at);
            log.setStatus(MessageJobLogStatus.COMPLETED);
            repository.save(log);
        });
    }

    public void logJobFailed(String jobId, String error) {
        if (jobId == null || jobId.isBlank()) {
            return;
        }
        safeRun("failed", jobId, at -> {
            MessageJobLog log = findOrCreateByJobId(jobId);
            log.setFailedAt(at);
            log.setErrorMessage(error);
            log.setStatus(MessageJobLogStatus.ERROR);
            repository.save(log);
        });
    }

    public void logModeration(ModerationLogRequest request) {
        if (request == null) {
            return;
        }
        safeRun("moderation", request.evolutionMessageId(), at -> {
            ModerationLog log = new ModerationLog();
            log.setAt(at);
            log.setCampaignId(request.campaignId());
            log.setGroupJid(request.groupJid());
            log.setParticipantJid(request.participantJid());
            log.setDeleteJid(request.deleteJid());
            log.setEvolutionMessageId(request.evolutionMessageId());
            log.setReason(request.reason());
            log.setGuardianInstance(request.guardianInstance());
            log.setAdminInstance(request.adminInstance());
            log.setMessageType(request.messageType());
            log.setMessageDeleted(request.messageDeleted());
            log.setParticipantRemoved(request.participantRemoved());
            log.setRemovalSkipped(request.removalSkipped());
            log.setHasLink(request.hasLink());
            log.setTemplate(request.template());
            log.setSpam(request.spam());
            log.setGroupClosed(request.groupClosed());
            log.setError(request.error());
            log.setMessagePreview(trimPreview(request.messagePreview()));
            moderationLogRepository.save(log);
        });
    }

    private static String trimPreview(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.strip();
        if (normalized.length() <= MESSAGE_PREVIEW_LIMIT) {
            return normalized;
        }
        return normalized.substring(0, MESSAGE_PREVIEW_LIMIT) + "...";
    }

    private void upsertPolled(ScheduleJob job, Instant at) {
        if (job == null || job.id() == null || job.id().isBlank()) {
            return;
        }
        MessageJobLog log = findOrCreate(job);
        applyJobSnapshot(log, job);
        log.setPolledAt(at);
        if (log.getStatus() == null || !ACTIVE_OR_TERMINAL.contains(log.getStatus())) {
            log.setStatus(MessageJobLogStatus.POLLED);
        }
        repository.save(log);
    }

    private void upsertGroup(String jobId, String groupId, GroupSendStatus status, String error, String evolutionMessageId) {
        if (jobId == null || jobId.isBlank() || groupId == null || groupId.isBlank()) {
            return;
        }
        safeRun("group-" + status, jobId, at -> {
            MessageJobLog log = findOrCreateByJobId(jobId);
            if (log.getGroups() == null) {
                log.setGroups(new ArrayList<>());
            }
            GroupSendLog entry = findGroup(log, groupId);
            if (entry == null) {
                entry = new GroupSendLog();
                entry.setGroupId(groupId);
                log.getGroups().add(entry);
            }
            entry.setStatus(status);
            entry.setAt(at);
            entry.setError(error);
            if (evolutionMessageId != null && !evolutionMessageId.isBlank()) {
                entry.setEvolutionMessageId(evolutionMessageId);
                if (log.getEvolutionMessageIds() == null) {
                    log.setEvolutionMessageIds(new ArrayList<>());
                }
                if (!log.getEvolutionMessageIds().contains(evolutionMessageId)) {
                    log.getEvolutionMessageIds().add(evolutionMessageId);
                }
            }
            repository.save(log);
        });
    }

    private GroupSendLog findGroup(MessageJobLog log, String groupId) {
        for (GroupSendLog group : log.getGroups()) {
            if (groupId.equals(group.getGroupId())) {
                return group;
            }
        }
        return null;
    }

    private MessageJobLog findOrCreate(ScheduleJob job) {
        return repository.findByJobId(job.id()).orElseGet(() -> {
            MessageJobLog created = new MessageJobLog();
            created.setJobId(job.id());
            return created;
        });
    }

    private MessageJobLog findOrCreateByJobId(String jobId) {
        return repository.findByJobId(jobId).orElseGet(() -> {
            MessageJobLog created = new MessageJobLog();
            created.setJobId(jobId);
            return created;
        });
    }

    private void applyJobSnapshot(MessageJobLog log, ScheduleJob job) {
        log.setCampaignId(job.campaignId());
        log.setType(job.type());
        log.setRetryCount(job.retryCount());
        if (job.createdAt() != null) {
            log.setCreatedAt(toInstant(job.createdAt()));
        }
        if (job.scheduledAt() != null) {
            log.setScheduledAt(toInstant(job.scheduledAt()));
        }
        if (job.updatedAt() != null) {
            log.setRiseUpdatedAt(toInstant(job.updatedAt()));
        }
        if (job.processedAt() != null) {
            log.setRiseProcessedAt(toInstant(job.processedAt()));
        }
        JobMetadata meta = job.metadata();
        if (meta != null) {
            log.setMessage(meta.message());
            log.setFileUrl(meta.fileUrl());
            log.setMentionAll(meta.mentionAll());
            log.setScheduleDate(meta.scheduleDate());
            log.setScheduleTime(meta.scheduleTime());
        }
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value.toInstant();
    }

    /** Captures event time at enqueue so async delay does not inflate audit timestamps. */
    private void safeRun(String action, String jobId, Consumer<Instant> work) {
        Instant at = clock.instant();
        try {
            logExecutor.execute(() -> {
                try {
                    work.accept(at);
                } catch (RuntimeException e) {
                    System.err.printf("[LOGS] Failed to persist %s | job=%s | error=%s: %s%n",
                            action, jobId, e.getClass().getSimpleName(), e.getMessage());
                }
            });
        } catch (RuntimeException e) {
            System.err.printf("[LOGS] Failed to queue %s | job=%s | error=%s: %s%n",
                    action, jobId, e.getClass().getSimpleName(), e.getMessage());
        }
    }
}
