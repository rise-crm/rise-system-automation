package com.dariodussin.whatsappautomationbackend.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EvolutionMessageIdExtractTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void prefersKeyId() {
        ObjectNode root = mapper.createObjectNode();
        root.putObject("key").put("id", "KEY-1");
        root.put("messageId", "MID-1");
        root.put("id", "ID-1");
        assertEquals("KEY-1", EvolutionApiService.extractMessageId(root));
    }

    @Test
    void fallsBackToMessageId() {
        ObjectNode root = mapper.createObjectNode();
        root.put("messageId", "MID-2");
        assertEquals("MID-2", EvolutionApiService.extractMessageId(root));
    }

    @Test
    void fallsBackToNestedDataKey() {
        ObjectNode root = mapper.createObjectNode();
        root.putObject("data").putObject("key").put("id", "NESTED-3");
        assertEquals("NESTED-3", EvolutionApiService.extractMessageId(root));
    }

    @Test
    void nullSafe() {
        assertNull(EvolutionApiService.extractMessageId(null));
        assertNull(EvolutionApiService.extractMessageId(mapper.nullNode()));
        assertNull(EvolutionApiService.extractMessageId(mapper.createObjectNode()));
    }
}
