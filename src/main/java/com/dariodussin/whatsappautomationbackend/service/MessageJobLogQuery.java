package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.model.MessageJobLogStatus;

import java.time.Instant;

public record MessageJobLogQuery(
        String campaignId,
        MessageJobLogStatus status,
        String jobId,
        String instanceName,
        Instant scheduledFrom,
        Instant scheduledTo
) {
}
