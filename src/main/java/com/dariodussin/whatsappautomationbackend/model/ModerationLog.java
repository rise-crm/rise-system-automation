package com.dariodussin.whatsappautomationbackend.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "moderation_logs")
@CompoundIndex(name = "group_at", def = "{'groupJid': 1, 'at': -1}")
@CompoundIndex(name = "campaign_at", def = "{'campaignId': 1, 'at': -1}")
public class ModerationLog {

    @Id
    private String id;

    private Instant at;

    @Indexed
    private String campaignId;

    @Indexed
    private String groupJid;

    private String participantJid;
    private String deleteJid;

    @Indexed
    private String evolutionMessageId;

    private String reason;
    private String guardianInstance;
    private String adminInstance;
    private String messageType;

    private boolean messageDeleted;
    private boolean participantRemoved;
    private boolean removalSkipped;

    private boolean hasLink;
    private boolean template;
    private boolean spam;
    private boolean groupClosed;

    private String error;
    private String messagePreview;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Instant getAt() {
        return at;
    }

    public void setAt(Instant at) {
        this.at = at;
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = campaignId;
    }

    public String getGroupJid() {
        return groupJid;
    }

    public void setGroupJid(String groupJid) {
        this.groupJid = groupJid;
    }

    public String getParticipantJid() {
        return participantJid;
    }

    public void setParticipantJid(String participantJid) {
        this.participantJid = participantJid;
    }

    public String getDeleteJid() {
        return deleteJid;
    }

    public void setDeleteJid(String deleteJid) {
        this.deleteJid = deleteJid;
    }

    public String getEvolutionMessageId() {
        return evolutionMessageId;
    }

    public void setEvolutionMessageId(String evolutionMessageId) {
        this.evolutionMessageId = evolutionMessageId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getGuardianInstance() {
        return guardianInstance;
    }

    public void setGuardianInstance(String guardianInstance) {
        this.guardianInstance = guardianInstance;
    }

    public String getAdminInstance() {
        return adminInstance;
    }

    public void setAdminInstance(String adminInstance) {
        this.adminInstance = adminInstance;
    }

    public String getMessageType() {
        return messageType;
    }

    public void setMessageType(String messageType) {
        this.messageType = messageType;
    }

    public boolean isMessageDeleted() {
        return messageDeleted;
    }

    public void setMessageDeleted(boolean messageDeleted) {
        this.messageDeleted = messageDeleted;
    }

    public boolean isParticipantRemoved() {
        return participantRemoved;
    }

    public void setParticipantRemoved(boolean participantRemoved) {
        this.participantRemoved = participantRemoved;
    }

    public boolean isRemovalSkipped() {
        return removalSkipped;
    }

    public void setRemovalSkipped(boolean removalSkipped) {
        this.removalSkipped = removalSkipped;
    }

    public boolean isHasLink() {
        return hasLink;
    }

    public void setHasLink(boolean hasLink) {
        this.hasLink = hasLink;
    }

    public boolean isTemplate() {
        return template;
    }

    public void setTemplate(boolean template) {
        this.template = template;
    }

    public boolean isSpam() {
        return spam;
    }

    public void setSpam(boolean spam) {
        this.spam = spam;
    }

    public boolean isGroupClosed() {
        return groupClosed;
    }

    public void setGroupClosed(boolean groupClosed) {
        this.groupClosed = groupClosed;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getMessagePreview() {
        return messagePreview;
    }

    public void setMessagePreview(String messagePreview) {
        this.messagePreview = messagePreview;
    }
}
