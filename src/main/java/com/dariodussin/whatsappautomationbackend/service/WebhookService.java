package com.dariodussin.whatsappautomationbackend.service;

import com.dariodussin.whatsappautomationbackend.dto.EvolutionMessageEvent;
import com.dariodussin.whatsappautomationbackend.dto.EvolutionWebhookPayload;
import com.dariodussin.whatsappautomationbackend.dto.GroupInfo;
import com.dariodussin.whatsappautomationbackend.dto.GroupParticipant;
import com.dariodussin.whatsappautomationbackend.dto.MessageKey;
import com.dariodussin.whatsappautomationbackend.dto.MessageUpdateData;
import com.dariodussin.whatsappautomationbackend.dto.MessageUpsertData;
import com.dariodussin.whatsappautomationbackend.model.WorkerGroupCampaignResponse;
import com.dariodussin.whatsappautomationbackend.model.WorkerInstanceByGroup;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class WebhookService {

    /** Domínio sem esquema conta como link, exceto quando faz parte de um e-mail. */
    private static final Pattern LINK_PATTERN = Pattern.compile(
            "(?i)((https?://|www\\.)\\S+"
                    + "|\\b(wa\\.me|t\\.me|bit\\.ly)/\\S+"
                    + "|(?<![@\\w.-])(?:[a-z0-9][a-z0-9-]*\\.)+(com\\.br|com|net|org|io|app|me|co|xyz|link)\\b(?![\\w.-]*@)(/\\S*)?)"
    );

    private static final Set<String> TEXT_KEYS = Set.of(
            "conversation", "text", "caption", "matchedText", "canonicalUrl", "description"
    );

    /** Mensagem citada e metadados de resposta ficam nessas chaves; só a mensagem nova é moderada. */
    private static final Set<String> QUOTED_CONTENT_KEYS = Set.of("contextInfo", "quotedMessage");

    private final JsonMapper jsonMapper;
    private final EvolutionApiService evolutionApiService;
    private final RiseApiService riseApiService;
    private final SpamTracker spamTracker;
    private final RemovalLock removalLock;
    private final ObjectProvider<LogService> logService;

    public WebhookService(JsonMapper jsonMapper,
                          EvolutionApiService evolutionApiService,
                          RiseApiService riseApiService,
                          SpamTracker spamTracker,
                          RemovalLock removalLock,
                          ObjectProvider<LogService> logService) {
        this.jsonMapper = jsonMapper;
        this.evolutionApiService = evolutionApiService;
        this.riseApiService = riseApiService;
        this.spamTracker = spamTracker;
        this.removalLock = removalLock;
        this.logService = logService;
    }

    public void checkMessage(EvolutionWebhookPayload payload) {
        EvolutionMessageEvent event = EvolutionMessageEvent.from(payload.event());
        if (event == null) {
            System.out.printf("[WEBHOOK] Ignoring unhandled event: %s%n", payload.event());
            return;
        }

        switch (event) {
            case MESSAGES_UPSERT -> handleUpsert(payload);
            case MESSAGES_UPDATE -> handleUpdate(payload);
        }
    }

    private void handleUpsert(EvolutionWebhookPayload payload) {
        MessageUpsertData data = jsonMapper.convertValue(payload.data(), MessageUpsertData.class);
        MessageKey key = data != null ? data.key() : null;
        String messageText = data != null
                ? extractOwnText(data.message())
                : "";

        String ctx = String.format("instance=%s | group=%s | msgId=%s",
                payload.instance(),
                key != null ? key.remoteJid() : null,
                key != null ? key.id() : null);

        System.out.printf(
                "[WEBHOOK] messages.upsert | %s | FromMe: %s | Type: %s | Status: %s%n",
                ctx,
                key != null ? key.fromMe() : null,
                data != null ? data.messageType() : null,
                data != null ? data.status() : null);

        if (data == null || key == null) {
            System.out.printf("[WEBHOOK] Skipping | %s | upsert payload missing data/key%n", ctx);
            return;
        }
        if (Boolean.TRUE.equals(key.fromMe())) {
            System.out.printf("[WEBHOOK] Skipping | %s | fromMe%n", ctx);
            return;
        }

        if (!isGroupJid(key.remoteJid())) {
            System.out.printf("[WEBHOOK] Skipping | %s | not a group chat%n", ctx);
            return;
        }

        String groupJid = key.remoteJid();
        boolean isTemplate = isTemplateMessage(data);
        boolean hasLink = containsLink(messageText);
        boolean isScamTrigger = hasLink || isTemplate;

        System.out.printf("[WEBHOOK] Triggers | %s | text_len=%d | has_link=%s | template=%s | participant=%s | participantAlt=%s | senderPn=%s%n",
                ctx, messageText.length(), hasLink, isTemplate,
                key.participant(), key.participantAlt(), key.senderPn());

        WorkerGroupCampaignResponse groupCampaign = riseApiService.getGuardianGroupCampaign(groupJid);
        if (groupCampaign == null || !groupCampaign.isGuardianLinked()) {
            System.out.printf("[WEBHOOK] Skipping | %s | group is not linked to a guardian campaign (response=%s, linked=%s, guardian_linked=%s)%n",
                    ctx,
                    groupCampaign != null,
                    groupCampaign != null ? groupCampaign.linked() : null,
                    groupCampaign != null ? groupCampaign.guardianLinked() : null);
            return;
        }
        if (!riseApiService.isGuardianInstanceForGroup(payload.instance(), groupCampaign)) {
            System.out.printf("[WEBHOOK] Skipping | %s | instance is not the guardian for the group%n", ctx);
            return;
        }

        List<GroupParticipant> participants;
        SenderMatch match;
        String participantJid;
        boolean isSpam;
        try {
            participants = evolutionApiService.findGroupParticipants(payload.instance(), groupJid);
            match = matchSender(participants, key);
            System.out.printf("[WEBHOOK] Sender match | %s | participants=%d | status=%s | cluster=%s%n",
                    ctx, participants.size(), match.status(), describeCluster(match.cluster()));
            if (match.status() == SenderMatchStatus.ADMIN) {
                System.out.printf("[WEBHOOK] Skipping | %s | sender is admin%n", ctx);
                return;
            }
            if (match.status() == SenderMatchStatus.CONFLICT) {
                System.out.printf("[WEBHOOK] Skipping | %s | sender JIDs do not identify one participant%n", ctx);
                return;
            }
            if (match.status() != SenderMatchStatus.OK) {
                System.out.printf("[WEBHOOK] Skipping | %s | sender not found in group%n", ctx);
                return;
            }

            participantJid = canonicalClusterJid(match.cluster());
            if (!isUsableContactJid(participantJid) || belongsToAdmin(participants, participantJid)) {
                System.out.printf("[WEBHOOK] Skipping | %s | refusing to remove participant %s%n", ctx, participantJid);
                return;
            }
            isSpam = recordSpam(groupJid, participantJid, key.id());
            System.out.printf("[WEBHOOK] Spam check | %s | participant=%s | spam=%s%n", ctx, participantJid, isSpam);
        } catch (Exception e) {
            System.err.printf("[WEBHOOK] Failed to identify sender | %s | error=%s: %s%n",
                    ctx, e.getClass().getSimpleName(), e.getMessage());
            return;
        }

        boolean groupClosed = false;
        if (!isScamTrigger && !isSpam) {
            groupClosed = isGroupClosed(payload.instance(), groupJid);
            if (!groupClosed) {
                System.out.printf("[WEBHOOK] Skipping | %s | no moderation trigger (link=false, template=false, spam=false, closed=false)%n", ctx);
                return;
            }
        }

        String triggerReason = triggerReason(isTemplate, hasLink, groupClosed);

        WorkerInstanceByGroup adminInstance = riseApiService.getAdminInstanceByGroupId(groupJid);
        if (adminInstance == null) {
            System.out.printf("[WEBHOOK] Skipping | %s | group is not linked to any campaign admin instance%n", ctx);
            return;
        }
        if (!adminInstance.isConnected()) {
            System.out.printf("[WEBHOOK] Skipping | %s | admin instance %s is not connected (status: %s)%n",
                    ctx, adminInstance.instanceName(), adminInstance.status());
            return;
        }
        if (adminInstance.instanceName().equalsIgnoreCase(payload.instance())) {
            System.out.printf("[WEBHOOK] Skipping | %s | admin instance %s is the guardian itself, no separate admin instance%n",
                    ctx, adminInstance.instanceName());
            return;
        }

        String adminInstanceName = adminInstance.instanceName();
        String campaignId = adminInstance.campaignId();

        boolean messageDeleted = false;
        boolean participantRemoved = false;
        boolean removalSkipped = false;
        String deleteJid = firstOwnedJid(match.cluster(), key.participant(), key.participantAlt(), key.senderPn());
        if (!isUsableContactJid(deleteJid) || belongsToAdmin(participants, deleteJid)) {
            deleteJid = participantJid;
        }

        try {
            System.out.printf("[WEBHOOK] Moderating | %s | campaign: %s | admin_instance: %s | participant: %s | reason: %s%n",
                    ctx, campaignId, adminInstanceName, participantJid, triggerReason);

            evolutionApiService.deleteMessageForEveryone(adminInstanceName, key, deleteJid);
            messageDeleted = true;
            if (removalLock.tryAcquire(groupJid, participantJid)) {
                try {
                    evolutionApiService.removeGroupParticipant(adminInstanceName, groupJid, participantJid);
                    participantRemoved = true;
                } catch (RuntimeException e) {
                    removalLock.release(groupJid, participantJid);
                    throw e;
                }
            } else {
                removalSkipped = true;
                System.out.printf("[WEBHOOK] Removal already requested | %s | participant: %s%n", ctx, participantJid);
            }
            System.out.printf("[WEBHOOK] Moderation done | %s | reason: %s%n", ctx, triggerReason);
            logModerationAction(
                    campaignId, groupJid, participantJid, deleteJid, key, payload.instance(), adminInstanceName,
                    data.messageType(), triggerReason, messageDeleted, participantRemoved, removalSkipped,
                    hasLink, isTemplate, isSpam, groupClosed, null, messageText);
        } catch (Exception e) {
            System.err.printf("[WEBHOOK] Failed guard action | %s | reason=%s | campaign=%s | error=%s: %s%n",
                    ctx, triggerReason, campaignId, e.getClass().getSimpleName(), e.getMessage());
            logModerationAction(
                    campaignId, groupJid, participantJid, deleteJid, key, payload.instance(), adminInstanceName,
                    data.messageType(), triggerReason, messageDeleted, participantRemoved, removalSkipped,
                    hasLink, isTemplate, isSpam, groupClosed, e.getMessage(), messageText);
        }
    }

    private void logModerationAction(String campaignId,
                                     String groupJid,
                                     String participantJid,
                                     String deleteJid,
                                     MessageKey key,
                                     String guardianInstance,
                                     String adminInstance,
                                     String messageType,
                                     String reason,
                                     boolean messageDeleted,
                                     boolean participantRemoved,
                                     boolean removalSkipped,
                                     boolean hasLink,
                                     boolean template,
                                     boolean spam,
                                     boolean groupClosed,
                                     String error,
                                     String messagePreview) {
        logService.ifAvailable(logs -> logs.logModeration(new ModerationLogRequest(
                campaignId,
                groupJid,
                participantJid,
                deleteJid,
                key != null ? key.id() : null,
                reason,
                guardianInstance,
                adminInstance,
                messageType,
                messageDeleted,
                participantRemoved,
                removalSkipped,
                hasLink,
                template,
                spam,
                groupClosed,
                error,
                messagePreview
        )));
    }

    private static String describeCluster(List<GroupParticipant> cluster) {
        return cluster.stream()
                .map(p -> String.format("{id=%s, jid=%s, phone=%s, admin=%s}",
                        p.id(), p.jid(), p.phoneNumber(), p.isGroupAdmin()))
                .toList()
                .toString();
    }

    private boolean recordSpam(String groupJid, String contactJid, String messageId) {
        if (contactJid == null || messageId == null || messageId.isBlank()) {
            return false;
        }
        try {
            return spamTracker.record(groupJid, contactJid, messageId);
        } catch (RuntimeException e) {
            System.err.printf("[WEBHOOK] Spam window unavailable | group=%s | error=%s: %s%n",
                    groupJid, e.getClass().getSimpleName(), e.getMessage());
            return false;
        }
    }

    private static String triggerReason(boolean isTemplate, boolean hasLink, boolean groupClosed) {
        if (isTemplate) {
            return "template";
        }
        if (hasLink) {
            return "link";
        }
        if (groupClosed) {
            return "closed_group";
        }
        return "spam";
    }

    private boolean isGroupClosed(String instance, String groupJid) {
        try {
            GroupInfo groupInfo = evolutionApiService.findGroupInfo(instance, groupJid);
            boolean closed = groupInfo != null && groupInfo.isClosed();
            System.out.printf("[WEBHOOK] Group announce/closed=%s%n", closed);
            return closed;
        } catch (Exception e) {
            System.err.printf("[WEBHOOK] Failed to read group settings | instance=%s | group=%s | error=%s: %s%n",
                    instance, groupJid, e.getClass().getSimpleName(), e.getMessage());
            return false;
        }
    }

    private void handleUpdate(EvolutionWebhookPayload payload) {
        MessageUpdateData data = jsonMapper.convertValue(payload.data(), MessageUpdateData.class);

        System.out.printf("[WEBHOOK] messages.update | FromMe: %s | Status: %s%n",
                data != null ? data.fromMe() : null,
                data != null ? data.status() : null);
    }

    private static boolean isGroupJid(String jid) {
        return jid != null && jid.endsWith("@g.us");
    }

    private static String resolveContactJid(MessageKey key) {
        if (isUsableContactJid(key.participantAlt())) {
            return key.participantAlt();
        }
        if (isUsableContactJid(key.senderPn())) {
            return key.senderPn();
        }
        if (isUsableContactJid(key.participant())) {
            return key.participant();
        }
        return null;
    }

    private static boolean isUsableContactJid(String jid) {
        return jid != null && !jid.isBlank() && !jid.endsWith("@g.us");
    }

    private enum SenderMatchStatus {
        OK, ADMIN, NOT_FOUND, CONFLICT
    }

    private record SenderMatch(SenderMatchStatus status, List<GroupParticipant> cluster) {
        private static SenderMatch of(SenderMatchStatus status) {
            return new SenderMatch(status, List.of());
        }
    }

    private static SenderMatch matchSender(List<GroupParticipant> participants, MessageKey key) {
        List<String> aliases = contactAliases(key);
        if (participants == null || participants.isEmpty() || aliases.isEmpty()) {
            return SenderMatch.of(SenderMatchStatus.NOT_FOUND);
        }

        List<GroupParticipant> matched = new ArrayList<>();
        for (GroupParticipant participant : participants) {
            if (ownsAnyAlias(participant, aliases)) {
                matched.add(participant);
            }
        }
        if (matched.isEmpty()) {
            return SenderMatch.of(SenderMatchStatus.NOT_FOUND);
        }

        List<GroupParticipant> cluster = identityCluster(participants, matched);
        if (!isSingleIdentity(cluster)) {
            return SenderMatch.of(SenderMatchStatus.CONFLICT);
        }
        if (cluster.stream().anyMatch(GroupParticipant::isGroupAdmin)) {
            return new SenderMatch(SenderMatchStatus.ADMIN, cluster);
        }

        String preferred = resolveContactJid(key);
        if (isUsableContactJid(preferred) && rosterContains(participants, preferred) && !clusterOwns(cluster, preferred)) {
            return SenderMatch.of(SenderMatchStatus.CONFLICT);
        }
        return new SenderMatch(SenderMatchStatus.OK, cluster);
    }

    private static List<GroupParticipant> identityCluster(List<GroupParticipant> participants,
                                                          List<GroupParticipant> seeds) {
        List<GroupParticipant> cluster = new ArrayList<>(seeds);
        boolean expanded = true;
        while (expanded) {
            expanded = false;
            List<GroupParticipant> additions = new ArrayList<>();
            for (GroupParticipant candidate : participants) {
                if (cluster.contains(candidate) || additions.contains(candidate)) {
                    continue;
                }
                for (int i = 0; i < cluster.size(); i++) {
                    if (sameRosterIdentity(cluster.get(i), candidate)) {
                        additions.add(candidate);
                        break;
                    }
                }
            }
            if (!additions.isEmpty()) {
                cluster.addAll(additions);
                expanded = true;
            }
        }
        return cluster;
    }

    private static boolean isSingleIdentity(List<GroupParticipant> cluster) {
        if (cluster.isEmpty()) {
            return false;
        }
        GroupParticipant anchor = cluster.get(0);
        for (int i = 1; i < cluster.size(); i++) {
            if (!sameRosterIdentity(anchor, cluster.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameRosterIdentity(GroupParticipant left, GroupParticipant right) {
        for (String leftId : identifiers(left)) {
            for (String rightId : identifiers(right)) {
                if (sameContact(leftId, rightId)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> identifiers(GroupParticipant participant) {
        List<String> ids = new ArrayList<>(3);
        addAlias(ids, participant.id());
        addAlias(ids, participant.jid());
        addAlias(ids, participant.phoneNumber());
        return ids;
    }

    private static boolean ownsAnyAlias(GroupParticipant participant, List<String> aliases) {
        return matchesAny(aliases, participant.id(), participant.jid(), participant.phoneNumber());
    }

    private static boolean rosterContains(List<GroupParticipant> participants, String jid) {
        for (GroupParticipant participant : participants) {
            if (matchesAny(List.of(jid), participant.id(), participant.jid(), participant.phoneNumber())) {
                return true;
            }
        }
        return false;
    }

    private static boolean clusterOwns(List<GroupParticipant> cluster, String jid) {
        for (GroupParticipant participant : cluster) {
            if (matchesAny(List.of(jid), participant.id(), participant.jid(), participant.phoneNumber())) {
                return true;
            }
        }
        return false;
    }

    private static boolean belongsToAdmin(List<GroupParticipant> participants, String jid) {
        for (GroupParticipant participant : participants) {
            if (participant.isGroupAdmin()
                    && matchesAny(List.of(jid), participant.id(), participant.jid(), participant.phoneNumber())) {
                return true;
            }
        }
        return false;
    }

    private static String canonicalClusterJid(List<GroupParticipant> cluster) {
        for (GroupParticipant participant : cluster) {
            if (isUsableContactJid(participant.jid())) {
                return participant.jid();
            }
        }
        for (GroupParticipant participant : cluster) {
            if (isUsableContactJid(participant.id())) {
                return participant.id();
            }
        }
        for (GroupParticipant participant : cluster) {
            if (isUsableContactJid(participant.phoneNumber())) {
                return participant.phoneNumber();
            }
        }
        return null;
    }

    private static String firstOwnedJid(List<GroupParticipant> cluster, String... candidates) {
        for (String candidate : candidates) {
            if (isUsableContactJid(candidate) && clusterOwns(cluster, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static List<String> contactAliases(MessageKey key) {
        List<String> aliases = new ArrayList<>();
        addAlias(aliases, key.participant());
        addAlias(aliases, key.participantAlt());
        addAlias(aliases, key.senderPn());
        return aliases;
    }

    private static void addAlias(List<String> aliases, String value) {
        if (isUsableContactJid(value)) {
            aliases.add(value);
        }
    }

    private static boolean matchesAny(List<String> aliases, String... candidateIds) {
        for (String candidate : candidateIds) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            for (String alias : aliases) {
                if (sameContact(alias, candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean sameContact(String left, String right) {
        if (left == null || right == null || left.isBlank() || right.isBlank()) {
            return false;
        }
        if (left.equalsIgnoreCase(right)) {
            return true;
        }
        String leftNamespace = namespace(left);
        String rightNamespace = namespace(right);
        if (leftNamespace.isEmpty() || !leftNamespace.equals(rightNamespace)) {
            return false;
        }
        return userPart(left).equalsIgnoreCase(userPart(right));
    }

    private static String namespace(String jid) {
        int at = jid.indexOf('@');
        if (at < 0 || at == jid.length() - 1) {
            return "";
        }
        String domain = jid.substring(at + 1).toLowerCase();
        return switch (domain) {
            case "s.whatsapp.net", "c.us" -> "pn";
            default -> domain;
        };
    }

    private static String userPart(String jid) {
        int at = jid.indexOf('@');
        String user = at >= 0 ? jid.substring(0, at) : jid;
        int colon = user.indexOf(':');
        return colon >= 0 ? user.substring(0, colon) : user;
    }

    private static String extractOwnText(Map<String, Object> message) {
        StringBuilder text = new StringBuilder();
        collectText(message, text);
        return text.toString();
    }

    private static void collectText(Object node, StringBuilder out) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String field = String.valueOf(entry.getKey());
                Object value = entry.getValue();
                if (QUOTED_CONTENT_KEYS.contains(field)) {
                    continue;
                }
                if (TEXT_KEYS.contains(field) && value instanceof String string && !string.isBlank()) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(string);
                } else {
                    collectText(value, out);
                }
            }
            return;
        }
        if (node instanceof List<?> list) {
            for (Object item : list) {
                collectText(item, out);
            }
        }
    }

    private static final Set<String> TEMPLATE_MESSAGE_KEYS = Set.of(
            "templateMessage",
            "templateButtonReplyMessage",
            "hydratedTemplate",
            "highlyStructuredMessage",
            "templateMessageReply"
    );

    private static boolean isTemplateMessage(MessageUpsertData data) {
        if (data == null) {
            return false;
        }

        String messageType = data.messageType();
        if (messageType != null && messageType.toLowerCase().contains("template")) {
            return true;
        }

        return containsTemplatePayload(data.message());
    }

    private static boolean containsTemplatePayload(Object node) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (QUOTED_CONTENT_KEYS.contains(key)) {
                    continue;
                }
                if (TEMPLATE_MESSAGE_KEYS.contains(key) || key.toLowerCase().contains("template")) {
                    return true;
                }
                if (containsTemplatePayload(entry.getValue())) {
                    return true;
                }
            }
            return false;
        }
        if (node instanceof List<?> list) {
            for (Object item : list) {
                if (containsTemplatePayload(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsLink(String text) {
        return text != null && !text.isBlank() && LINK_PATTERN.matcher(text).find();
    }
}
