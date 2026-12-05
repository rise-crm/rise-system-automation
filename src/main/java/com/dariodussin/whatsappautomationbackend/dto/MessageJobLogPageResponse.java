package com.dariodussin.whatsappautomationbackend.dto;

import com.dariodussin.whatsappautomationbackend.model.MessageJobLog;

import java.util.List;

public record MessageJobLogPageResponse(
        List<MessageJobLog> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
