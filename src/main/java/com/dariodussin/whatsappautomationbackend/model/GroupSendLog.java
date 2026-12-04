package com.dariodussin.whatsappautomationbackend.model;

import java.time.Instant;

public class GroupSendLog {
    private String groupId;
    private GroupSendStatus status;
    private Instant at;
    private String error;
    private String evolutionMessageId;

    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }
    public GroupSendStatus getStatus() { return status; }
    public void setStatus(GroupSendStatus status) { this.status = status; }
    public Instant getAt() { return at; }
    public void setAt(Instant at) { this.at = at; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public String getEvolutionMessageId() { return evolutionMessageId; }
    public void setEvolutionMessageId(String evolutionMessageId) { this.evolutionMessageId = evolutionMessageId; }
}
