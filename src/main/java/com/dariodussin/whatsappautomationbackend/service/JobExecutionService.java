package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.model.JobMetadata;
import com.dariodussin.whatsappautomationbackend.model.ScheduleJob;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class JobExecutionService {

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final RiseApiService riseApiService;
    private final EvolutionApiService evolutionApiService;
    private final ObjectProvider<LogService> logService;
    private final Sleeper sleeper;

    @Autowired
    public JobExecutionService(RiseApiService riseApiService,
                               EvolutionApiService evolutionApiService,
                               ObjectProvider<LogService> logService) {
        this(riseApiService, evolutionApiService, logService, Thread::sleep);
    }

    JobExecutionService(RiseApiService riseApiService,
                        EvolutionApiService evolutionApiService,
                        ObjectProvider<LogService> logService,
                        Sleeper sleeper) {
        this.riseApiService = riseApiService;
        this.evolutionApiService = evolutionApiService;
        this.logService = logService;
        this.sleeper = sleeper;
    }

    public void execute(ScheduleJob task) throws Exception {
        String instanceName = riseApiService.getInstanceNameByCampaignId(task.campaignId());
        if (instanceName == null) {
            throw new Exception("Config Error: No WhatsApp instance for campaign " + task.campaignId());
        }
        logService.ifAvailable(logs -> logs.logJobInstance(task.id(), instanceName));
        handleTaskExecution(instanceName, task);
    }

    private void handleTaskExecution(String instance, ScheduleJob task) throws Exception {
        JobMetadata meta = task.metadata();
        String jobId = task.id();

        List<String> groupIds = riseApiService.getGroupIdsByCampaignId(task.campaignId());

        if (groupIds == null || groupIds.isEmpty()) {
            System.err.println("No groups found for campaign: " + task.campaignId());
            return;
        }

        for (String groupId : groupIds) {
            try {
                String evolutionMessageId = executeSingleTask(instance, groupId, task, meta);
                logService.ifAvailable(logs -> logs.logGroupSent(jobId, groupId, evolutionMessageId));

                long humanDelay = (long) (Math.random() * (5000 - 3000) + 3000);
                System.out.println("Sleeping for " + (humanDelay / 1000) + "s to avoid ban...");
                sleeper.sleep(humanDelay);

                System.out.println("Successfully executed " + task.type() + " for group " + groupId);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Exception("Interrupted at group " + groupId, e);
            } catch (Exception e) {
                System.err.println("Failed for group " + groupId + ": " + e.getMessage());
                logService.ifAvailable(logs -> logs.logGroupFailed(jobId, groupId, e.getMessage()));
                throw new Exception("Failed at group " + groupId + ": " + e.getMessage());
            }
        }
    }

    private String executeSingleTask(String instance, String groupId, ScheduleJob task, JobMetadata meta) {
        return switch (task.type()) {
            case SEND_MESSAGE -> evolutionApiService.sendTextMessage(instance, groupId, meta);
            case SEND_IMAGE, SEND_VIDEO, SEND_DOCUMENT ->
                    evolutionApiService.sendMediaMessage(instance, groupId, task.type(), meta);
            case SEND_AUDIO -> evolutionApiService.sendAudioMessage(instance, groupId, meta);
            case RENAME_GROUP -> {
                evolutionApiService.updateGroupSubject(instance, groupId, meta);
                yield null;
            }
            case OPEN_GROUP -> {
                evolutionApiService.updateGroupSettings(instance, groupId, "not_announcement");
                yield null;
            }
            case CLOSE_GROUP -> {
                evolutionApiService.updateGroupSettings(instance, groupId, "announcement");
                yield null;
            }
        };
    }
}
