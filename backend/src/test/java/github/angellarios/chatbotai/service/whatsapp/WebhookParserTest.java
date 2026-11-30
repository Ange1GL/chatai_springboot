package github.angellarios.chatbotai.service.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WebhookParserTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

    static WebhookParser.Parsed parse(String json, String phoneNumberId) {
        return WebhookParser.parse(JSON.readValue(json, WebhookPayload.class), phoneNumberId, NOW);
    }

    /** A webhook with one change carrying {@code messagesJson}, for the number {@code 1234567890}. */
    static String webhook(String messagesJson) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{"field":"messages","value":{
                  "messaging_product":"whatsapp","metadata":{"display_phone_number":"15550001111","phone_number_id":"1234567890"},
                  "contacts":[{"profile":{"name":" Ana López "},"wa_id":"5215512345678"}],
                  "messages":[%s]}}]}]}
                """.formatted(messagesJson);
    }

    @Test
    void readsATextMessageWithTheProfileName() {
        var parsed = parse(webhook("{\"id\":\"wamid.1\",\"from\":\"5215512345678\",\"timestamp\":\"1795867200\",\"type\":\"text\",\"text\":{\"body\":\"hola\"}}"), "1234567890");
        assertThat(parsed.messages()).singleElement().satisfies(m -> {
            assertThat(m.waMessageId()).isEqualTo("wamid.1");
            assertThat(m.from()).isEqualTo("5215512345678");
            assertThat(m.profileName()).isEqualTo("Ana López");
            assertThat(m.kind()).isEqualTo(IncomingMessage.Kind.TEXT);
            assertThat(m.text()).isEqualTo("hola");
            assertThat(m.replyId()).isNull();
            assertThat(m.sentAt()).isEqualTo(Instant.ofEpochSecond(1795867200L).toString());
        });
    }

    @Test
    void readsButtonAndListTaps() {
        var parsed = parse(webhook("""
                {"id":"wamid.2","from":"5215512345678","type":"interactive","interactive":{"type":"button_reply","button_reply":{"id":"confirm","title":"Confirmar"}}},
                {"id":"wamid.3","from":"5215512345678","type":"interactive","interactive":{"type":"list_reply","list_reply":{"id":"slot_1600","title":"10:00"}}}
                """), "1234567890");
        assertThat(parsed.messages()).extracting(IncomingMessage::kind).containsExactly(IncomingMessage.Kind.BUTTON, IncomingMessage.Kind.LIST);
        assertThat(parsed.messages()).extracting(IncomingMessage::replyId).containsExactly("confirm", "slot_1600");
        assertThat(parsed.messages()).extracting(IncomingMessage::text).containsExactly("Confirmar", "10:00");
    }

    @Test
    void anythingElseIsKindOtherWithNoText() {
        var parsed = parse(webhook("{\"id\":\"wamid.4\",\"from\":\"5215512345678\",\"type\":\"image\",\"image\":{\"id\":\"m1\"}}"), "1234567890");
        assertThat(parsed.messages()).singleElement().satisfies(m -> {
            assertThat(m.kind()).isEqualTo(IncomingMessage.Kind.OTHER);
            assertThat(m.text()).isNull();
        });
    }

    @Test
    void keepsMetasRawTypeAndTheMessageAnsweredForDiagnosis() {
        var parsed = parse(webhook("""
                {"id":"wamid.20","from":"5215512345678","type":"reaction","reaction":{"emoji":"x"}},
                {"id":"wamid.21","from":"5215512345678","type":"interactive","context":{"id":"wamid.OLD"},"interactive":{"type":"list_reply","list_reply":{"id":"menu:mine","title":"Mis citas"}}}
                """), "1234567890");
        assertThat(parsed.messages()).extracting(IncomingMessage::rawType).containsExactly("reaction", "interactive");
        assertThat(parsed.messages()).extracting(IncomingMessage::contextId).containsExactly(null, "wamid.OLD");
    }

    @Test
    void messagesForAnotherPhoneNumberOfTheSameAppAreSkippedAndCounted() {
        var parsed = parse(webhook("{\"id\":\"wamid.5\",\"from\":\"5215512345678\",\"type\":\"text\",\"text\":{\"body\":\"hola\"}}"), "999999");
        assertThat(parsed.messages()).isEmpty();
        assertThat(parsed.skipped()).isEqualTo(1);
    }

    @Test
    void withNoConfiguredNumberEverythingIsRead() {
        assertThat(parse(webhook("{\"id\":\"wamid.6\",\"from\":\"5215512345678\",\"type\":\"text\",\"text\":{\"body\":\"hola\"}}"), null).messages()).hasSize(1);
    }

    @Test
    void deliveryReceiptsAndOtherFieldsAreIgnored() {
        String statuses = """
                {"object":"whatsapp_business_account","entry":[{"changes":[{"field":"messages","value":{
                  "metadata":{"phone_number_id":"1234567890"},"statuses":[{"id":"wamid.x","status":"delivered"}]}}]}]}
                """;
        assertThat(parse(statuses, "1234567890").messages()).isEmpty();
        String otherField = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"field\":\"account_update\",\"value\":{}}]}]}";
        assertThat(parse(otherField, "1234567890").messages()).isEmpty();
    }

    @Test
    void aPayloadFromAnotherProductOrWithMissingPiecesNeverBreaksTheParser() {
        assertThat(parse("{\"object\":\"page\",\"entry\":[]}", null).messages()).isEmpty();
        assertThat(parse("{}", null).messages()).isEmpty();
        assertThat(parse("{\"object\":\"whatsapp_business_account\"}", null).messages()).isEmpty();
        assertThat(parse("{\"object\":\"whatsapp_business_account\",\"entry\":[{}]}", null).messages()).isEmpty();
        assertThat(parse(webhook("{\"from\":\"5215512345678\",\"type\":\"text\"}"), null).messages()).isEmpty();                 // no id
        assertThat(parse(webhook("{\"id\":\"wamid.7\",\"type\":\"text\",\"text\":{\"body\":\"x\"}}"), null).messages()).isEmpty();  // no sender
        assertThat(WebhookParser.parse(null, null, NOW).messages()).isEmpty();
    }

    @Test
    void unknownFieldsAreToleratedBecauseMetaAddsThemOverTime() {
        var parsed = parse(webhook("{\"id\":\"wamid.8\",\"from\":\"5215512345678\",\"type\":\"text\",\"text\":{\"body\":\"hola\",\"new_field\":1},\"context\":{\"x\":1},\"future\":true}"), "1234567890");
        assertThat(parsed.messages()).hasSize(1);
    }

    @Test
    void aBadOrMissingTimestampFallsBackToNow() {
        var bad = parse(webhook("{\"id\":\"wamid.9\",\"from\":\"5215512345678\",\"timestamp\":\"soon\",\"type\":\"text\",\"text\":{\"body\":\"a\"}}"), null);
        var missing = parse(webhook("{\"id\":\"wamid.10\",\"from\":\"5215512345678\",\"type\":\"text\",\"text\":{\"body\":\"a\"}}"), null);
        assertThat(bad.messages().getFirst().sentAt()).isEqualTo(NOW.toString());
        assertThat(missing.messages().getFirst().sentAt()).isEqualTo(NOW.toString());
    }

    @Test
    void aMessageFromSomeoneNotInContactsHasNoProfileName() {
        var parsed = parse(webhook("{\"id\":\"wamid.11\",\"from\":\"5215599999999\",\"type\":\"text\",\"text\":{\"body\":\"hola\"}}"), null);
        assertThat(parsed.messages().getFirst().profileName()).isNull();
    }
}
