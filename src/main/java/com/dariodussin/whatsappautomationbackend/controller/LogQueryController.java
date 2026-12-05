package com.dariodussin.whatsappautomationbackend.controller;

import com.dariodussin.whatsappautomationbackend.dto.MessageJobLogPageResponse;
import com.dariodussin.whatsappautomationbackend.model.MessageJobLogStatus;
import com.dariodussin.whatsappautomationbackend.repository.MessageJobLogRepository;
import com.dariodussin.whatsappautomationbackend.service.LogService;
import com.dariodussin.whatsappautomationbackend.service.MessageJobLogQuery;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/admin/logs")
@ConditionalOnBean(MessageJobLogRepository.class)
public class LogQueryController {

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private static final Set<String> SORT_FIELDS = Set.of(
            "scheduledAt", "polledAt", "completedAt", "createdAt", "status");

    private final LogService logService;

    public LogQueryController(LogService logService) {
        this.logService = logService;
    }

    @GetMapping("/message-jobs")
    public MessageJobLogPageResponse messageJobs(
            @RequestParam(required = false) String campaignId,
            @RequestParam(required = false) MessageJobLogStatus status,
            @RequestParam(required = false) String jobId,
            @RequestParam(required = false) String instanceName,
            @RequestParam(required = false) Instant scheduledFrom,
            @RequestParam(required = false) Instant scheduledTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "scheduledAt,desc") String sort) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be >= 0");
        }
        int pageSize = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        Sort pageSort = parseSort(sort);
        MessageJobLogQuery query = new MessageJobLogQuery(
                blankToNull(campaignId),
                status,
                blankToNull(jobId),
                blankToNull(instanceName),
                scheduledFrom,
                scheduledTo);
        return logService.searchMessageJobs(query, PageRequest.of(page, pageSize, pageSort));
    }

    static Sort parseSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return Sort.by(Sort.Direction.DESC, "scheduledAt");
        }
        String[] parts = sort.split(",", 2);
        String field = parts[0].trim();
        if (!SORT_FIELDS.contains(field)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort field: " + field);
        }
        Sort.Direction direction = Sort.Direction.DESC;
        if (parts.length > 1 && !parts[1].isBlank()) {
            try {
                direction = Sort.Direction.fromString(parts[1].trim().toLowerCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort direction");
            }
        }
        return Sort.by(direction, field);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
