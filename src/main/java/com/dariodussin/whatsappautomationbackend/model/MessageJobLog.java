package com.dariodussin.whatsappautomationbackend.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "message_job_logs")
@CompoundIndex(name = "campaign_scheduled", def = "{'campaignId': 1, 'scheduledAt': 1}")
@CompoundIndex(name = "status_polled", def = "{'status': 1, 'polledAt': 1}")
public class MessageJobLog {

    @Id
    private String id;

    @Indexed(unique = true)
    private String jobId;

    private String campaignId;
    private JobType type;
    private MessageJobLogStatus status;

    private Instant createdAt;
    private Instant scheduledAt;
    private Instant riseUpdatedAt;
    private Instant riseProcessedAt;

    private Instant polledAt;
    private Instant claimedAt;
    private Instant completedAt;
    private Instant failedAt;

    private Long scheduleLagMs;

    private String instanceName;
    private Integer retryCount;
    private String errorMessage;

    private String message;
    private String fileUrl;
    private Boolean mentionAll;
    private String scheduleDate;
    private String scheduleTime;

    private List<GroupSendLog> groups = new ArrayList<>();

    @Indexed
    private List<String> evolutionMessageIds = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getJobId() { return jobId; }
    public void setJobId(String jobId) { this.jobId = jobId; }
    public String getCampaignId() { return campaignId; }
    public void setCampaignId(String campaignId) { this.campaignId = campaignId; }
    public JobType getType() { return type; }
    public void setType(JobType type) { this.type = type; }
    public MessageJobLogStatus getStatus() { return status; }
    public void setStatus(MessageJobLogStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(Instant scheduledAt) { this.scheduledAt = scheduledAt; }
    public Instant getRiseUpdatedAt() { return riseUpdatedAt; }
    public void setRiseUpdatedAt(Instant riseUpdatedAt) { this.riseUpdatedAt = riseUpdatedAt; }
    public Instant getRiseProcessedAt() { return riseProcessedAt; }
    public void setRiseProcessedAt(Instant riseProcessedAt) { this.riseProcessedAt = riseProcessedAt; }
    public Instant getPolledAt() { return polledAt; }
    public void setPolledAt(Instant polledAt) { this.polledAt = polledAt; }
    public Instant getClaimedAt() { return claimedAt; }
    public void setClaimedAt(Instant claimedAt) { this.claimedAt = claimedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public Instant getFailedAt() { return failedAt; }
    public void setFailedAt(Instant failedAt) { this.failedAt = failedAt; }
    public Long getScheduleLagMs() { return scheduleLagMs; }
    public void setScheduleLagMs(Long scheduleLagMs) { this.scheduleLagMs = scheduleLagMs; }
    public String getInstanceName() { return instanceName; }
    public void setInstanceName(String instanceName) { this.instanceName = instanceName; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getFileUrl() { return fileUrl; }
    public void setFileUrl(String fileUrl) { this.fileUrl = fileUrl; }
    public Boolean getMentionAll() { return mentionAll; }
    public void setMentionAll(Boolean mentionAll) { this.mentionAll = mentionAll; }
    public String getScheduleDate() { return scheduleDate; }
    public void setScheduleDate(String scheduleDate) { this.scheduleDate = scheduleDate; }
    public String getScheduleTime() { return scheduleTime; }
    public void setScheduleTime(String scheduleTime) { this.scheduleTime = scheduleTime; }
    public List<GroupSendLog> getGroups() { return groups; }
    public void setGroups(List<GroupSendLog> groups) { this.groups = groups != null ? groups : new ArrayList<>(); }
    public List<String> getEvolutionMessageIds() { return evolutionMessageIds; }
    public void setEvolutionMessageIds(List<String> evolutionMessageIds) {
        this.evolutionMessageIds = evolutionMessageIds != null ? evolutionMessageIds : new ArrayList<>();
    }
}
