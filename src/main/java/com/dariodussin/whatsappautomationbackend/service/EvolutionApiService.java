package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.dto.EvolutionInstance;
import com.dariodussin.whatsappautomationbackend.dto.GroupInfo;
import com.dariodussin.whatsappautomationbackend.dto.GroupParticipant;
import com.dariodussin.whatsappautomationbackend.dto.GroupParticipantsResponse;
import com.dariodussin.whatsappautomationbackend.dto.MessageKey;
import com.dariodussin.whatsappautomationbackend.model.JobType;
import com.dariodussin.whatsappautomationbackend.model.MediaType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import com.dariodussin.whatsappautomationbackend.model.JobMetadata;
import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.nio.file.Paths;

@Service
public class EvolutionApiService {
    private final WebClient evolutionClient;

    public EvolutionApiService(@Qualifier("evolutionClient") WebClient evolutionApiService) {
        this.evolutionClient = evolutionApiService;
    }

    // 1. SEND TEXT
    public String sendTextMessage(String instance, String number, JobMetadata meta) {
        long startTime = System.currentTimeMillis();
        String messagePreview = meta.message() != null && meta.message().length() > 30
                ? meta.message().substring(0, 30) + "..."
                : meta.message();

        // 1. Log the Attempt
        System.out.printf("[INFO] [Evolution] Sending Text | Instance: %s | To: %s | Mentions: %b | Preview: \"%s\"%n",
                instance, number, meta.mentionAll(), messagePreview);

        try {
            JsonNode response = evolutionClient.post()
                    .uri("/message/sendText/{instance}", instance)
                    .bodyValue(Map.of(
                            "number", number,
                            "text", meta.message(),
                            // "delay", 1200,
                            "linkPreview", false,
                            "mentionsEveryOne", Objects.requireNonNullElse(meta.mentionAll(), false)
                    ))
                    .retrieve()
                    // Capture 4xx/5xx errors specifically
                    .onStatus(status -> status.isError(), responseStatus ->
                            responseStatus.bodyToMono(String.class).flatMap(body -> {
                                return Mono.error(new RuntimeException("API Error: " + body));
                            })
                    )
                    .bodyToMono(JsonNode.class)
                    .block();

            String messageId = extractMessageId(response);
            // 2. Log Success with Latency
            long duration = System.currentTimeMillis() - startTime;
            System.out.printf("[SUCCESS] [Evolution] Text sent to %s in %dms | msgId=%s%n",
                    number, duration, messageId);
            return messageId;

        } catch (RuntimeException e) {
            // 3. Log Critical Failure
            System.err.printf("[CRITICAL] [Evolution] Failed to dispatch message to %s! Reason: %s%n",
                    number, e.getMessage());

            // Rethrow so your calling service (like a Queue listener) knows the job failed
            throw e;
        }
    }

    // 2. SEND MEDIA (Images, Audio, Video, Documents)
    public String sendMediaMessage(String instance, String number, JobType jobType, JobMetadata meta) {
        MediaType type = MediaType.fromJobType(jobType);

        // The error says it wants "mediatype" (lowercase)
        // Let's ensure the payload matches exactly what the validator requested
        Map<String, Object> payload = Map.of(
                "number", number,
                "mediatype", type.getEvolutionValue(), // Must be "image", "video", etc.
                "media", meta.fileUrl(),
                //"delay", 1200,
                "caption", meta.message() != null ? meta.message() : "",
                "fileName", Paths.get(meta.fileUrl()).getFileName().toString()
        );

        System.out.println("[INFO] [EvolutionAPI] Sending Media | Type: " + type.getEvolutionValue());

        try {
            JsonNode response = evolutionClient.post()
                    .uri("/message/sendMedia/{instance}", instance)
                    .bodyValue(payload)
                    .retrieve()
                    .onStatus(status -> status.isError(), responseStatus ->
                            responseStatus.bodyToMono(String.class).flatMap(body -> {
                                // This will now catch and throw the error correctly
                                return Mono.error(new RuntimeException("Evolution API Error: " + body));
                            })
                    )
                    .bodyToMono(JsonNode.class)
                    .block();

            String messageId = extractMessageId(response);
            System.out.printf("[SUCCESS] Media sent to %s | msgId=%s%n", number, messageId);
            return messageId;

        } catch (RuntimeException e) {
            System.err.println("[CRITICAL] Media Send Failed: " + e.getMessage());
            throw e;
        }
    }

    // 3. RENAME GROUP
    public void updateGroupSubject(String instance, String groupJid, JobMetadata meta) {
        evolutionClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/group/updateGroupSubject/{instance}")
                        .queryParam("groupJid", groupJid) // Adds ?groupJid=... automatically
                        .build(instance))
                .bodyValue(Map.of("subject", meta.groupName()))
                .retrieve()
                .bodyToMono(Void.class)
                .block();
    }

    // 4. OPEN/CLOSE GROUP (updateSettings)
    public void updateGroupSettings(String instance, String groupJid, String action) {
        // action: "announcement" (Close) or "not_announcement" (Open)
        evolutionClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/group/updateSetting/{instance}")
                        .queryParam("groupJid", groupJid)
                        .build(instance))
                .bodyValue(Map.of("action", action))
                .retrieve()
                .bodyToMono(Void.class)
                .block();
    }

    // 5. SEND AUDIO MESSAGE (separate endpoint)
    public String sendAudioMessage(String instance, String number, JobMetadata meta) {
        // Prepare payload for WhatsApp audio message
        Map<String, Object> payload = Map.of(
                "number", number,
                "audio", meta.fileUrl(),
                // "delay", 1200,
                "linkPreview", false,
                "mentionsEveryOne", Objects.requireNonNullElse(meta.mentionAll(), false)
        );

        System.out.println("[INFO] [EvolutionAPI] Sending Audio | Instance: " + instance);

        try {
            JsonNode response = evolutionClient.post()
                    .uri("/message/sendWhatsAppAudio/{instance}", instance)
                    .bodyValue(payload)
                    .retrieve()
                    .onStatus(status -> status.isError(), responseStatus ->
                            responseStatus.bodyToMono(String.class).flatMap(body -> {
                                return Mono.error(new RuntimeException("Evolution API Error: " + body));
                            })
                    )
                    .bodyToMono(JsonNode.class)
                    .block();

            String messageId = extractMessageId(response);
            System.out.printf("[SUCCESS] Audio sent to %s | msgId=%s%n", number, messageId);
            return messageId;

        } catch (RuntimeException e) {
            System.err.println("[CRITICAL] Audio Send Failed: " + e.getMessage());
            throw e;
        }
    }

    static String extractMessageId(JsonNode response) {
        if (response == null || response.isNull()) {
            return null;
        }
        String fromKey = textOrNull(response.path("key").path("id"));
        if (fromKey != null) {
            return fromKey;
        }
        String fromMessageId = textOrNull(response.path("messageId"));
        if (fromMessageId != null) {
            return fromMessageId;
        }
        String fromId = textOrNull(response.path("id"));
        if (fromId != null) {
            return fromId;
        }
        return textOrNull(response.path("data").path("key").path("id"));
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String value = node.asText(null);
        return value == null || value.isBlank() ? null : value;
    }

    public GroupInfo findGroupInfo(String instance, String groupJid) {
        long started = System.currentTimeMillis();
        try {
            GroupInfo info = evolutionClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/group/findGroupInfos/{instance}")
                            .queryParam("groupJid", groupJid)
                            .build(instance))
                    .retrieve()
                    .onStatus(status -> status.isError(), responseStatus ->
                            responseStatus.bodyToMono(String.class).flatMap(body ->
                                    Mono.error(new RuntimeException("Evolution API Error: " + body))))
                    .bodyToMono(GroupInfo.class)
                    .block();
            System.out.printf("[INFO] [Evolution] findGroupInfos | instance=%s | group=%s | found=%s | duration=%dms%n",
                    instance, groupJid, info != null, System.currentTimeMillis() - started);
            return info;
        } catch (Exception e) {
            System.err.printf("[CRITICAL] [Evolution] findGroupInfos failed | instance=%s | group=%s | error=%s: %s%n",
                    instance, groupJid, e.getClass().getSimpleName(), e.getMessage());
            throw e;
        }
    }

    public List<GroupParticipant> findGroupParticipants(String instance, String groupJid) {
        long started = System.currentTimeMillis();
        GroupParticipantsResponse response;
        try {
            response = evolutionClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/group/participants/{instance}")
                            .queryParam("groupJid", groupJid)
                            .build(instance))
                    .retrieve()
                    .onStatus(status -> status.isError(), responseStatus ->
                            responseStatus.bodyToMono(String.class).flatMap(body ->
                                    Mono.error(new RuntimeException("Evolution API Error: " + body))))
                    .bodyToMono(GroupParticipantsResponse.class)
                    .block();
        } catch (Exception e) {
            System.err.printf("[CRITICAL] [Evolution] participants failed | instance=%s | group=%s | error=%s: %s%n",
                    instance, groupJid, e.getClass().getSimpleName(), e.getMessage());
            throw e;
        }

        int count = response == null || response.participants() == null ? 0 : response.participants().size();
        System.out.printf("[INFO] [Evolution] participants | instance=%s | group=%s | count=%d | duration=%dms%n",
                instance, groupJid, count, System.currentTimeMillis() - started);
        if (response == null || response.participants() == null) {
            return List.of();
        }
        return response.participants();
    }

    public void deleteMessageForEveryone(String instance, MessageKey key, String participantJid) {
        if (key == null || key.id() == null || key.remoteJid() == null) {
            throw new IllegalArgumentException("Message key is incomplete for deletion");
        }
        if (participantJid == null || participantJid.isBlank()) {
            throw new IllegalArgumentException("Participant JID is required for deletion");
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("id", key.id());
        payload.put("remoteJid", key.remoteJid());
        payload.put("fromMe", false);
        payload.put("participant", participantJid);

        System.out.printf("[INFO] [Evolution] Deleting message | instance=%s | group=%s | msgId=%s | participant=%s%n",
                instance, key.remoteJid(), key.id(), participantJid);

        try {
            evolutionClient.method(HttpMethod.DELETE)
                    .uri("/chat/deleteMessageForEveryone/{instance}", instance)
                    .bodyValue(payload)
                    .retrieve()
                    .onStatus(status -> status.isError(), response ->
                            response.bodyToMono(String.class).flatMap(body ->
                                    Mono.error(new RuntimeException("Evolution API Error: " + body))))
                    .bodyToMono(Void.class)
                    .block();

            System.out.println("[SUCCESS] [Evolution] Deleted message");
        } catch (Exception e) {
            System.err.printf("[CRITICAL] [Evolution] Failed to delete message | instance=%s | msgId=%s | error=%s: %s%n",
                    instance, key.id(), e.getClass().getSimpleName(), e.getMessage());
            throw e;
        }
    }

    public void removeGroupParticipant(String instance, String groupJid, String participantJid) {
        System.out.printf("[INFO] [Evolution] Removing participant | instance=%s | group=%s | participant=%s%n",
                instance, groupJid, participantJid);

        try {
            evolutionClient.post()
                    .uri(uriBuilder -> uriBuilder
                            .path("/group/updateParticipant/{instance}")
                            .queryParam("groupJid", groupJid)
                            .build(instance))
                    .bodyValue(Map.of(
                            "groupJid", groupJid,
                            "action", "remove",
                            "participants", List.of(participantJid)
                    ))
                    .retrieve()
                    .onStatus(status -> status.isError(), response ->
                            response.bodyToMono(String.class).flatMap(body ->
                                    Mono.error(new RuntimeException("Evolution API Error: " + body))))
                    .bodyToMono(Void.class)
                    .block();

            System.out.println("[SUCCESS] [Evolution] Removed participant");
        } catch (Exception e) {
            System.err.printf("[CRITICAL] [Evolution] Failed to remove participant | instance=%s | group=%s | participant=%s | error=%s: %s%n",
                    instance, groupJid, participantJid, e.getClass().getSimpleName(), e.getMessage());
            throw e;
        }
    }

    public EvolutionInstance fetchInstance(String instance) {
        EvolutionInstance[] instances = evolutionClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/instance/fetchInstances")
                        .queryParam("instanceName", instance)
                        .build())
                .exchangeToMono(response -> {
                    if (response.statusCode().value() == 404) {
                        return Mono.<EvolutionInstance[]>empty();
                    }
                    if (response.statusCode().isError()) {
                        return response.bodyToMono(String.class).defaultIfEmpty("").flatMap(body ->
                                Mono.error(new RuntimeException("Evolution API Error: " + body)));
                    }
                    return response.bodyToMono(EvolutionInstance[].class);
                })
                .block();

        if (instances == null) {
            return null;
        }
        for (EvolutionInstance candidate : instances) {
            if (candidate != null && instance.equals(candidate.name())) {
                return candidate;
            }
        }
        return null;
    }

    public void setWebhook(String instance, String url, List<String> events) {
        Map<String, Object> webhook = new HashMap<>();
        webhook.put("enabled", true);
        webhook.put("url", url);
        webhook.put("events", events);
        webhook.put("headers", Map.of());
        webhook.put("byEvents", false);
        webhook.put("base64", false);

        System.out.printf("[INFO] [Evolution] Setting webhook | Instance: %s | Events: %s%n", instance, events);

        try {
            evolutionClient.post()
                    .uri("/webhook/set/{instance}", instance)
                    .bodyValue(Map.of("webhook", webhook))
                    .retrieve()
                    .onStatus(status -> status.isError(), response ->
                            response.bodyToMono(String.class).flatMap(body ->
                                    Mono.error(new RuntimeException("Evolution API Error: " + body))))
                    .bodyToMono(Void.class)
                    .block();

            System.out.printf("[SUCCESS] [Evolution] Webhook set for %s%n", instance);
        } catch (Exception e) {
            System.err.printf("[CRITICAL] [Evolution] Failed to set webhook for %s: %s%n",
                    instance, e.getMessage());
            throw e;
        }
    }

}