package com.dariodussin.whatsappautomationbackend.repository;

import com.dariodussin.whatsappautomationbackend.model.MessageJobLog;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface MessageJobLogRepository extends MongoRepository<MessageJobLog, String> {
    Optional<MessageJobLog> findByJobId(String jobId);
}
