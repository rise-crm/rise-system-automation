package com.dariodussin.whatsappautomationbackend.repository;

import com.dariodussin.whatsappautomationbackend.model.ModerationLog;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ModerationLogRepository extends MongoRepository<ModerationLog, String> {
}
