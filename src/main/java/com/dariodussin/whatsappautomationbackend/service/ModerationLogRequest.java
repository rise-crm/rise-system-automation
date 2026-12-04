package com.dariodussin.whatsappautomationbackend.service;

public record ModerationLogRequest(
        String campaignId,
        String groupJid,
        String participantJid,
        String deleteJid,
        String evolutionMessageId,
        String reason,
        String guardianInstance,
        String adminInstance,
        String messageType,
        boolean messageDeleted,
        boolean participantRemoved,
        boolean removalSkipped,
        boolean hasLink,
        boolean template,
        boolean spam,
        boolean groupClosed,
        String error,
        String messagePreview
) {
}
