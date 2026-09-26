package com.example.campaign.delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TemplateRendererTest {

    @Test
    void replacesKnownPlaceholders() {
        assertEquals("Hi r1, we'll text +6012 and mail a@b.com",
                TemplateRenderer.render("Hi {{recipientId}}, we'll text {{phone}} and mail {{email}}",
                        "r1", "a@b.com", "+6012"));
    }

    @Test
    void missingValues_becomeEmpty_unknownPlaceholdersStay() {
        assertEquals("Hi , code {{code}}", TemplateRenderer.render("Hi {{email}}, code {{code}}", "r1", null, null));
    }
}
