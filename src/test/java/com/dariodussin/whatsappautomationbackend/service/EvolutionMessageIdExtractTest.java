package com.dariodussin.whatsappautomationbackend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EvolutionMessageIdExtractTest {

    private final ObjectMapper mapper = new ObjectMapper();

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
